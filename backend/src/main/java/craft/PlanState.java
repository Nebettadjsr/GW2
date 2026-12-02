package craft;

import java.util.HashMap;
import java.util.Map;

/**
 * Mutable planning state for one recipe's simulation: what is still owned, which items are
 * currently being resolved, and the daily-craft allowance left.
 *
 * <h2>Speculation without copying (STORY-PERF-001 / UD-005)</h2>
 * The planner is speculative: it tries a craft, compares it against buying, tries one eligible
 * character after another, and keeps only the winner. That used to be expressed by deep-copying
 * the whole state before each attempt and copying the winner back - over four million full copies
 * of ~800 inventory entries for a single All-scope page load, which profiling showed to be the
 * dominant cost of the page.
 *
 * <p>The same speculation is now expressed with an undo journal. Every mutation records the
 * previous value of the slot it touches, so {@link #mark()} plus {@link #rollbackTo(int)} restores
 * an earlier state in time proportional to the number of changes actually made, not to the size of
 * the inventory. {@link #captureDelta(int)}/{@link #applyDelta(Delta)} cover the one case that
 * needs a winner chosen among several speculative attempts. Nothing about which quantities are
 * consumed, in what order, or at what cost changed: the journal only records and reverses the same
 * writes the copying version performed on its throwaway copies.
 *
 * <p>Not thread-safe, by design: each recipe's simulation owns its own instance.
 */
public class PlanState {

    private final IntIntMap inventory;
    private final IntIntMap initialSellableInventory;
    private final IntIntMap initialBoundTotals;
    /**
     * Immutable INITIAL owner facts, shared by every copy (never another account's data): sorted Bank keys and
     * item -> carried (non-Bank) owners holding it initially. Consumption/rollback only ever lowers or restores
     * quantities, so these stay a safe superset; callers must still check CURRENT journalled quantities.
     */
    private final java.util.List<String> initialBankKeys;
    private final Map<Integer, java.util.List<String>> initialCarriedOwners;

    /**
     * Owned quantity that is account-bound or soulbound-and-usable-by-the-selected-character
     * (DOMAIN_SPEC.md section 11.1 / DQ-007). Consumed before {@link #inventory} and never
     * charged Trading-Post opportunity cost. Empty for callers that only ever populate
     * {@link #inventory} (today's production call path), so existing behavior is unchanged.
     */
    private final IntIntMap boundInventory;

    /**
     * Soulbound-and-usable owned quantity, per owning character (DOMAIN_SPEC.md section 2.2.1's
     * coordinated multi-character planning / STORY-DOM-014). Usable only when the craft step
     * consuming it is assigned to that exact character - unlike {@link #boundInventory}, which
     * (for callers that populate it) is usable by whichever character performs the step, and
     * {@link #inventory}, which is shared account-wide. Empty for callers that only ever
     * populate {@link #boundInventory} directly (today's single-character call path), so
     * existing behavior is unchanged for them.
     */
    private final Map<String, IntIntMap> characterBoundInventory;

    /** Prefix of {@link #characterBoundInventory} keys holding character-bound stock that sits in the Bank. */
    static final String BANK_PREFIX = "\u0000bank:";
    /** Prefix of an assignee string marking a Mystic Forge step (optionally followed by the performing character). */
    static final String FORGE_PREFIX = "\u0000forge:";

    /** Key under which a character's Bank-resident soulbound stock lives (owner may be null/unknown/off-roster). */
    public static String bankOwnerKey(String owner) {
        return BANK_PREFIX + (owner == null ? "" : owner);
    }

    /** Assignee for a Forge step: Bank-bound stock of every owner is usable, carried stock only of {@code character}. */
    public static String forgeAssignee(String character) {
        return FORGE_PREFIX + (character == null ? "" : character);
    }

    /** The real character behind an assignee (null for none/shared), stripping the Forge marker. */
    public static String characterOf(String assignee) {
        if (assignee == null) return null;
        if (assignee.startsWith(FORGE_PREFIX)) {
            String name = assignee.substring(FORGE_PREFIX.length());
            return name.isEmpty() ? null : name;
        }
        return assignee;
    }

    /**
     * Stock version per owner key: set to a fresh, never reused value on every write to that owner's stock
     * (consumption, rollback and applyDelta all go through {@link #writeRaw}). Equal versions therefore mean an
     * unchanged stock, which lets {@link #ownsAnyOf} reuse an earlier answer.
     */
    private final long[] ownerVersion;
    /** Stock of each owner key by dense index (the same objects as in {@link #characterBoundInventory}). */
    private final IntIntMap[] stockByOwner;
    private long versionClock = 0;
    /** Dense index of every owner key; immutable and shared with copies because owner keys never change. */
    private final OwnerIndex ownerIndex;
    /**
     * Memoized {@link #ownsAnyOf} answers: closure (by identity) -> per character slot {charVersion, bankVersion,
     * answer} (stride 3, charVersion -1 = not yet computed).
     */
    private final java.util.IdentityHashMap<IntSet, long[]> ownsCache = new java.util.IdentityHashMap<>();

    /**
     * Dense int index for each owner key (characters and Bank keys), plus, per character name, the index of its
     * carried stock and of its Bank stock ({@code -1} when absent). Built once from the owner key set.
     */
    static final class OwnerIndex {
        private final Map<String, Integer> keyIndex = new HashMap<>();
        /** Character name -> {characterSlot, carriedKeyIndex, bankKeyIndex}. */
        private final Map<String, int[]> byCharacter = new HashMap<>();
        private final int characterCount;

        OwnerIndex(java.util.Collection<String> ownerKeys) {
            for (String key : ownerKeys) keyIndex.put(key, keyIndex.size());
            for (String key : ownerKeys) {
                String name = key.startsWith(BANK_PREFIX) ? key.substring(BANK_PREFIX.length()) : key;
                byCharacter.computeIfAbsent(name, n -> {
                    Integer carried = keyIndex.get(n);
                    Integer bank = keyIndex.get(bankOwnerKey(n));
                    return new int[] {byCharacter.size(), carried == null ? -1 : carried, bank == null ? -1 : bank};
                });
            }
            this.characterCount = byCharacter.size();
        }

        int size() {
            return keyIndex.size();
        }

        /** Index of {@code ownerKey}, or -1 when it holds no stock. */
        int indexOf(String ownerKey) {
            Integer i = keyIndex.get(ownerKey);
            return i == null ? -1 : i;
        }
    }

    /** Owner keys never change after construction (writes only touch existing stocks), so the sorted list is built once. */
    private final java.util.List<String> sortedOwnerKeyList;
    private final IntSet visiting;
    private final IntIntMap dailyLeft;
    // Already paid for by earlier steps of this simulation, never valued as owned stock.
    private final IntIntMap surplus;

    /** DOMAIN_SPEC.md: most units of one material item ID one candidate recipe plan may require. */
    public static final int MAX_MATERIAL_UNITS = 2_500;

    /**
     * Deterministic bound on speculative craft-step attempts ({@code tryCraftAssigned} calls) one root may make,
     * across every rollback, nested ordinary/Forge candidate, owner trial and seed-preserving alternative.
     * It counts attempts, never time, so the outcome is reproducible. Exhaustion is a limited outcome
     * ({@link BlockedReason#WORK_LIMIT}), never an exact result.
     */
    public static final int MAX_WORK_UNITS = 50_000;

    /**
     * One root's work authority. Shared by reference with every copy of the state (simulation, wallet-ignored and
     * hypothetical retries), so spending in any copy charges the same root; never journalled, so rollback cannot
     * refund it. {@link #resetWork(int)} installs a fresh authority, which is only done for a NEW root.
     */
    private static final class WorkCounter {
        int used = 0;
        int limit = MAX_WORK_UNITS;
        boolean refused = false;
    }

    private WorkCounter work = new WorkCounter();

    /** Charges one attempt; false (and permanently exhausted) once the budget is spent. */
    boolean chargeWork() {
        if (work.refused) return false;
        if (work.used >= work.limit) {
            work.refused = true;
            return false;
        }
        work.used++;
        return true;
    }

    /** True once an attempt was refused: some alternatives were never evaluated, so the plan is limited. */
    boolean isWorkExhausted() { return work.refused; }

    int workUsed() { return work.used; }

    int workLimit() { return work.limit; }

    /** Starts a fresh authority for the next root evaluated on a reused worker state (copies made earlier keep the old one). */
    void resetWork(int limit) {
        work = new WorkCounter();
        work.limit = limit;
    }

    // Required units per material item ID in this plan, owned and purchased alike. Journalled.
    private final IntIntMap demand;

    // Currency units consumed so far by this plan, per currency id (not item id). One account-wide pool
    // shared by nested and repeated crafts; journalled so a failed attempt/alternative restores it.
    private final IntIntMap currencySpent;
    // Currency units credited so far by production batches in this plan (for example Peer Reviewed Research
    // awarding Research Notes); journalled with everything else so a rejected attempt leaves no credit behind.
    private final IntIntMap currencyProduced;

    public int buyCostCopper = 0;

    // ---------------- undo journal ----------------

    private static final int SELLABLE = 0;
    private static final int ACCOUNT_BOUND = 1;
    private static final int CHARACTER_BOUND = 2;
    private static final int DAILY = 3;
    private static final int VISITING = 4;
    private static final int BUY_COST = 5;
    private static final int SURPLUS = 6;
    private static final int DEMAND = 7;
    private static final int CURRENCY_SPENT = 8;
    private static final int CURRENCY_PRODUCED = 9;

    /** Journalled "this slot had no value before", distinguishable from every real quantity. */
    private static final int ABSENT = Integer.MIN_VALUE;

    private int[] journalKind = new int[64];
    private int[] journalKey = new int[64];
    private int[] journalOldValue = new int[64];
    private String[] journalOwner = new String[64];
    private int journalSize = 0;
    private boolean retainCommittedChanges;

    /** One request's worker scratch state; accepted crafts remain undoable until root completion. */
    static PlanState reusable(Map<Integer, Integer> sellable, Map<Integer, Integer> bound,
                              Map<String, Map<Integer, Integer>> characterBound) {
        PlanState state = new PlanState(sellable, bound, characterBound);
        state.retainCommittedChanges = true;
        return state;
    }

    /** Independent copy that keeps its journal across accepted crafts, so a candidate can be rolled back past them. */
    static PlanState journalledCopy(PlanState other) {
        PlanState copy = new PlanState(other);
        copy.retainCommittedChanges = true;
        return copy;
    }

    boolean isReusable() { return retainCommittedChanges; }

    public PlanState(Map<Integer, Integer> baseInventory) {
        this(baseInventory, Map.of());
    }

    /**
     * @param sellableInventory ordinary unbound/tradable owned quantity, priced exactly as
     *                          {@link #PlanState(Map)} always has.
     * @param boundInventory    account-bound/soulbound-and-usable owned quantity; no TP
     *                          opportunity cost, consumed first.
     */
    public PlanState(Map<Integer, Integer> sellableInventory, Map<Integer, Integer> boundInventory) {
        this(sellableInventory, boundInventory, Map.of());
    }

    /**
     * @param sellableInventory       ordinary unbound/tradable owned quantity, shared account-wide.
     * @param accountBoundInventory   account-bound owned quantity; shared account-wide, no TP
     *                                opportunity cost, consumed before {@code sellableInventory}.
     * @param characterBoundInventory soulbound-and-usable owned quantity, keyed by owning
     *                                character name; usable only by a craft step assigned to
     *                                that exact character (see {@link #characterBoundInventory}).
     */
    public PlanState(Map<Integer, Integer> sellableInventory,
                      Map<Integer, Integer> accountBoundInventory,
                      Map<String, Map<Integer, Integer>> characterBoundInventory) {
        this.initialSellableInventory = IntIntMap.copyOf(sellableInventory);
        this.inventory = initialSellableInventory.copy();
        IntIntMap boundTotals = IntIntMap.copyOf(accountBoundInventory);
        for (var stock : characterBoundInventory.values()) {
            for (var item : stock.entrySet()) boundTotals.add(item.getKey(), item.getValue());
        }
        this.initialBoundTotals = boundTotals;
        this.boundInventory = IntIntMap.copyOf(accountBoundInventory);
        this.characterBoundInventory = new HashMap<>();
        for (var e : characterBoundInventory.entrySet()) {
            this.characterBoundInventory.put(e.getKey(), IntIntMap.copyOf(e.getValue()));
        }
        this.ownerIndex = new OwnerIndex(this.characterBoundInventory.keySet());
        this.ownerVersion = new long[ownerIndex.size()];
        this.stockByOwner = stocksByIndex();
        this.sortedOwnerKeyList = java.util.List.copyOf(new java.util.TreeSet<>(this.characterBoundInventory.keySet()));
        this.visiting = new IntSet();
        this.dailyLeft = new IntIntMap();
        this.surplus = new IntIntMap();
        this.demand = new IntIntMap();
        this.currencySpent = new IntIntMap();
        this.currencyProduced = new IntIntMap();
        java.util.List<String> bank = new java.util.ArrayList<>();
        Map<Integer, java.util.List<String>> carried = new HashMap<>();
        // Owner order is the order of this state's own HashMap, exactly as before the primitive maps.
        for (var e : this.characterBoundInventory.entrySet()) {
            if (e.getKey().startsWith(BANK_PREFIX)) { bank.add(e.getKey()); continue; }
            IntIntMap stock = e.getValue();
            for (int sl = 0, n = stock.slotCount(); sl < n; sl++) {
                if (stock.slotUsed(sl) && stock.slotValue(sl) > 0) {
                    carried.computeIfAbsent(stock.slotKey(sl), k -> new java.util.ArrayList<>()).add(e.getKey());
                }
            }
        }
        java.util.Collections.sort(bank);
        this.initialBankKeys = java.util.List.copyOf(bank);
        this.initialCarriedOwners = carried;
    }

    /**
     * Independent copy of {@code other}'s current values, with an empty journal - the copy cannot
     * be rolled back past its own creation, which is exactly what its users want.
     */
    public PlanState(PlanState other) {
        this.inventory = other.inventory.copy();
        this.initialSellableInventory = other.initialSellableInventory;
        this.initialBoundTotals = other.initialBoundTotals;
        this.initialBankKeys = other.initialBankKeys;
        this.initialCarriedOwners = other.initialCarriedOwners;
        this.boundInventory = other.boundInventory.copy();
        this.characterBoundInventory = new HashMap<>();
        for (var e : other.characterBoundInventory.entrySet()) {
            this.characterBoundInventory.put(e.getKey(), e.getValue().copy());
        }
        this.ownerIndex = other.ownerIndex;
        this.ownerVersion = new long[ownerIndex.size()];
        this.stockByOwner = stocksByIndex();
        this.sortedOwnerKeyList = other.sortedOwnerKeyList;
        this.visiting = other.visiting.copy();
        this.dailyLeft = other.dailyLeft.copy();
        this.buyCostCopper = other.buyCostCopper;
        this.surplus = other.surplus.copy();
        this.demand = other.demand.copy();
        this.currencySpent = other.currencySpent.copy();
        this.currencyProduced = other.currencyProduced.copy();
        this.work = other.work;
    }

    /**
     * A position in this state's history. Pass it to {@link #rollbackTo(int)} to undo every change
     * made since, or to {@link #commitTo(int)} to make those changes permanent and forget them.
     */
    public int mark() {
        return journalSize;
    }

    /** Undoes every change made since {@code mark}, restoring the exact values held at that point. */
    public void rollbackTo(int mark) {
        for (int i = journalSize - 1; i >= mark; i--) {
            undo(i);
            journalOwner[i] = null;
        }
        journalSize = mark;
    }

    /**
     * Declares every change made since {@code mark} permanent, dropping the undo information for
     * it. Only valid when no caller still holds an older mark on this state - the per-recipe
     * simulation loop, whose committed crafts are never revisited, is the intended user; it keeps
     * the journal from growing across up to 250 accepted craft iterations.
     */
    public void commitTo(int mark) {
        if (retainCommittedChanges) return;
        for (int i = mark; i < journalSize; i++) {
            journalOwner[i] = null;
        }
        journalSize = mark;
    }

    /**
     * The net effect of everything changed since {@code mark}, so one speculative attempt can be
     * set aside, other attempts tried from the same starting point, and the winner re-applied via
     * {@link #applyDelta(Delta)} without re-running it.
     */
    public Delta captureDelta(int mark) {
        int count = journalSize - mark;
        int[] kinds = new int[count];
        int[] keys = new int[count];
        int[] values = new int[count];
        String[] owners = new String[count];

        for (int i = 0; i < count; i++) {
            int j = mark + i;
            kinds[i] = journalKind[j];
            keys[i] = journalKey[j];
            owners[i] = journalOwner[j];
            values[i] = currentValue(journalKind[j], journalKey[j], journalOwner[j]);
        }
        return new Delta(kinds, keys, values, owners);
    }

    /**
     * Re-applies a previously {@link #captureDelta(int) captured} net effect. Recorded in this
     * state's journal like any other change, so an enclosing speculation can still undo it.
     */
    public void applyDelta(Delta delta) {
        if (delta == null) return;
        for (int i = 0; i < delta.kinds.length; i++) {
            setValue(delta.kinds[i], delta.keys[i], delta.owners[i], delta.values[i]);
        }
    }

    /** Opaque net effect of a span of changes; see {@link #captureDelta(int)}. */
    public static final class Delta {
        private final int[] kinds;
        private final int[] keys;
        private final int[] values;
        private final String[] owners;

        private Delta(int[] kinds, int[] keys, int[] values, String[] owners) {
            this.kinds = kinds;
            this.keys = keys;
            this.values = values;
            this.owners = owners;
        }
    }

    private void record(int kind, int key, String owner, int oldValue) {
        if (journalSize == journalKind.length) {
            int grown = journalKind.length * 2;
            journalKind = java.util.Arrays.copyOf(journalKind, grown);
            journalKey = java.util.Arrays.copyOf(journalKey, grown);
            journalOldValue = java.util.Arrays.copyOf(journalOldValue, grown);
            journalOwner = java.util.Arrays.copyOf(journalOwner, grown);
        }
        journalKind[journalSize] = kind;
        journalKey[journalSize] = key;
        journalOwner[journalSize] = owner;
        journalOldValue[journalSize] = oldValue;
        journalSize++;
    }

    private void undo(int index) {
        writeRaw(journalKind[index], journalKey[index], journalOwner[index], journalOldValue[index]);
    }

    private void setValue(int kind, int key, String owner, int value) {
        record(kind, key, owner, currentValue(kind, key, owner));
        writeRaw(kind, key, owner, value);
    }

    private int currentValue(int kind, int key, String owner) {
        return switch (kind) {
            case SELLABLE -> valueOrAbsent(inventory, key);
            case ACCOUNT_BOUND -> valueOrAbsent(boundInventory, key);
            case CHARACTER_BOUND -> {
                IntIntMap stock = characterBoundInventory.get(owner);
                yield stock == null ? ABSENT : valueOrAbsent(stock, key);
            }
            case DAILY -> valueOrAbsent(dailyLeft, key);
            case VISITING -> visiting.contains(key) ? 1 : ABSENT;
            case BUY_COST -> buyCostCopper;
            case SURPLUS -> valueOrAbsent(surplus, key);
            case DEMAND -> valueOrAbsent(demand, key);
            case CURRENCY_SPENT -> valueOrAbsent(currencySpent, key);
            case CURRENCY_PRODUCED -> valueOrAbsent(currencyProduced, key);
            default -> throw new IllegalStateException("unknown journal kind " + kind);
        };
    }

    private void writeRaw(int kind, int key, String owner, int value) {
        switch (kind) {
            case SELLABLE -> writeOrRemove(inventory, key, value);
            case ACCOUNT_BOUND -> writeOrRemove(boundInventory, key, value);
            case CHARACTER_BOUND -> {
                IntIntMap stock = characterBoundInventory.get(owner);
                if (stock != null) {
                    writeOrRemove(stock, key, value);
                    ownerVersion[ownerIndex.indexOf(owner)] = ++versionClock;
                }
            }
            case DAILY -> writeOrRemove(dailyLeft, key, value);
            case VISITING -> {
                if (value == ABSENT) visiting.remove(key);
                else visiting.add(key);
            }
            case BUY_COST -> buyCostCopper = value;
            case SURPLUS -> writeOrRemove(surplus, key, value);
            case DEMAND -> writeOrRemove(demand, key, value);
            case CURRENCY_SPENT -> writeOrRemove(currencySpent, key, value);
            case CURRENCY_PRODUCED -> writeOrRemove(currencyProduced, key, value);
            default -> throw new IllegalStateException("unknown journal kind " + kind);
        }
    }

    private static int valueOrAbsent(IntIntMap map, int key) {
        return map.get(key, ABSENT);
    }

    private static void writeOrRemove(IntIntMap map, int key, int value) {
        if (value == ABSENT) map.remove(key);
        else map.put(key, value);
    }

    // ---------------- journalled mutations ----------------

    public void addSurplus(int itemId, int quantity) {
        if (quantity > 0) setValue(SURPLUS, itemId, null, Math.addExact(surplus.get(itemId, 0), quantity));
    }

    public int surplusOf(int itemId) {
        return surplus.get(itemId, 0);
    }

    public int consumeSurplus(int itemId, int wanted) {
        int have = surplus.get(itemId, 0);
        int used = Math.min(have, wanted);
        if (used > 0) setValue(SURPLUS, itemId, null, have == used ? ABSENT : have - used);
        return used;
    }

    /** Adds {@code delta} copper to the running cash cost of this plan. */
    public void addBuyCost(int delta) {
        setValue(BUY_COST, 0, null, Math.addExact(buyCostCopper, delta));
    }

    /**
     * Adds {@code quantity} required units of {@code itemId} to this plan's demand, unless the
     * total would exceed {@link #MAX_MATERIAL_UNITS}; then nothing changes and false is returned.
     * Journalled, so a rolled-back attempt leaves no demand behind.
     */
    public boolean reserveDemand(int itemId, long quantity) {
        if (quantity < 0 || quantity > MAX_MATERIAL_UNITS) return false;
        long total = demand.get(itemId, 0) + quantity;
        if (total > MAX_MATERIAL_UNITS) return false;
        if (quantity > 0) setValue(DEMAND, itemId, null, (int) total);
        return true;
    }

    /**
     * Spends {@code quantity} of one currency from the shared wallet pool. Fails (changing nothing) when
     * {@code balance} (null = unknown) cannot cover it; {@code enforce=false} tallies without limiting.
     */
    public boolean spendCurrency(int currencyId, long quantity, Integer balance, boolean enforce) {
        long total = currencySpent.get(currencyId, 0) + quantity;
        if (total > Integer.MAX_VALUE) throw new ArithmeticException("currency spending out of range");
        if (enforce && (balance == null || total > balance)) return false;
        if (quantity > 0) setValue(CURRENCY_SPENT, currencyId, null, (int) total);
        return true;
    }

    /** Credits {@code quantity} units of a currency produced by an accepted production batch of this plan. */
    public void creditCurrency(int currencyId, long quantity) {
        long total = currencyProduced.get(currencyId, 0) + quantity;
        if (total > Integer.MAX_VALUE) throw new ArithmeticException("currency credit out of range");
        if (quantity > 0) setValue(CURRENCY_PRODUCED, currencyId, null, (int) total);
    }

    /** Units of this currency credited by production batches so far (not the account wallet balance). */
    public int currencyProduced(int currencyId) {
        return currencyProduced.get(currencyId, 0);
    }

    public int currencySpent(int currencyId) {
        return currencySpent.get(currencyId, 0);
    }

    /** Immutable copy of cumulative currency spending, following journalled rollback. */
    public Map<Integer, Integer> currencySpentSnapshot() {
        return currencySpent.isEmpty() ? Map.of() : Map.copyOf(currencySpent.toMap());
    }

    /** True while {@code itemId} is being resolved higher up the current recursion (cycle guard). */
    public boolean isVisiting(int itemId) {
        return visiting.contains(itemId);
    }

    public void beginVisiting(int itemId) {
        setValue(VISITING, itemId, null, 1);
    }

    public void endVisiting(int itemId) {
        setValue(VISITING, itemId, null, ABSENT);
    }

    /** Daily-craft operations still available for {@code itemId}, defaulting to {@code ifAbsent}. */
    public int dailyLeft(int itemId, int ifAbsent) {
        return dailyLeft.get(itemId, ifAbsent);
    }

    public void setDailyLeft(int itemId, int value) {
        setValue(DAILY, itemId, null, value);
    }

    public int consumeInventory(int itemId, int qtyWanted) {
        return consumeFrom(SELLABLE, inventory, null, itemId, qtyWanted);
    }

    /** Takes up to {@code wanted} from a sellable/account-bound pool (returns 0 when nothing is taken), journalling the new value. */
    private int consumeFrom(int kind, IntIntMap pool, String owner, int itemId, int wanted) {
        int have = pool.get(itemId, 0);
        int used = Math.min(have, wanted);
        if (used <= 0) return 0;

        int left = have - used;
        setValue(kind, itemId, owner, left > 0 ? left : ABSENT);
        return used;
    }

    /** Cumulative consumption follows the journalled inventory, including speculative rollback. */
    public int consumedSellableQuantity(int itemId) {
        return initialSellableInventory.get(itemId, 0) - inventory.get(itemId, 0);
    }

    /** Cumulative account-bound plus soulbound consumption, following journalled rollback. */
    public int consumedBoundQuantity(int itemId) {
        int remaining = boundInventory.get(itemId, 0);
        for (IntIntMap stock : characterBoundInventory.values()) remaining += stock.get(itemId, 0);
        return initialBoundTotals.get(itemId, 0) - remaining;
    }

    /**
     * Consumes {@link #boundInventory} first (no TP opportunity cost), then falls back to
     * ordinary {@link #inventory} for any remaining wanted quantity. For callers that never
     * populate {@link #boundInventory}, {@code usedBound()} is always 0 and {@code usedSellable()}
     * equals what {@link #consumeInventory(int, int)} alone would have returned.
     */
    public InventoryConsumption consumeInventoryWithBinding(int itemId, int qtyWanted) {
        return consumeInventoryWithBinding(itemId, qtyWanted, null);
    }

    /**
     * As {@link #consumeInventoryWithBinding(int, int)}, but consumes {@code assignedCharacter}'s
     * entry in {@link #characterBoundInventory} first (no TP opportunity cost, since soulbound
     * items cannot be sold either way) before falling back to the shared
     * {@link #boundInventory}/{@link #inventory} pools. {@code assignedCharacter} identifies
     * which character is executing the craft step consuming this ingredient (DOMAIN_SPEC.md
     * section 2.2.1); {@code null} skips the per-character pool entirely (used by the
     * single-character/legacy path and by any consumption not attributable to one character).
     */
    public InventoryConsumption consumeInventoryWithBinding(int itemId, int qtyWanted, String assignedCharacter) {
        boolean forge = assignedCharacter != null && assignedCharacter.startsWith(FORGE_PREFIX);
        String character = characterOf(assignedCharacter);
        int usedCharacterBound = 0;
        if (character != null) {
            usedCharacterBound += consumeCharacterStock(character, itemId, qtyWanted);
        }
        if (forge) {
            // Bank-resident soulbound stock of every owner, deterministic order; carried stock of others is never touched.
            for (String key : bankKeys()) {
                if (usedCharacterBound >= qtyWanted) break;
                usedCharacterBound += consumeCharacterStock(key, itemId, qtyWanted - usedCharacterBound);
            }
        } else if (character != null && usedCharacterBound < qtyWanted) {
            usedCharacterBound += consumeCharacterStock(bankOwnerKey(character), itemId, qtyWanted - usedCharacterBound);
        }

        int usedAccountBound = consumeFrom(ACCOUNT_BOUND, boundInventory, null, itemId, qtyWanted - usedCharacterBound);
        int usedSellable = consumeInventory(itemId, qtyWanted - usedCharacterBound - usedAccountBound);
        return new InventoryConsumption(usedCharacterBound + usedAccountBound, usedSellable);
    }

    /**
     * Consumes already-owned stock of a goal item regardless of which character would perform the step: carried and
     * Bank stock of every owner (deterministic key order), then account-bound, then sellable. Used for the fixed
     * Forge root output, whose ownership is independent of who holds the inputs.
     */
    public InventoryConsumption consumeOwnedOutput(int itemId, int qtyWanted) {
        int used = 0;
        for (String key : sortedOwnerKeyList) {
            if (used >= qtyWanted) break;
            used += consumeCharacterStock(key, itemId, qtyWanted - used);
        }
        int usedAccountBound = consumeFrom(ACCOUNT_BOUND, boundInventory, null, itemId, qtyWanted - used);
        int usedSellable = consumeInventory(itemId, qtyWanted - used - usedAccountBound);
        return new InventoryConsumption(used + usedAccountBound, usedSellable);
    }

    /** Tradable-only root reduction: sellable stock alone. */
    public int consumeSellableOutput(int itemId, int qtyWanted) {
        return consumeInventory(itemId, qtyWanted);
    }

    /** Untradable-only root reduction: character/Bank-bound then account-bound stock, never sellable stock. */
    public int consumeBoundOutput(int itemId, int qtyWanted) {
        int used = 0;
        for (String key : sortedOwnerKeyList) {
            if (used >= qtyWanted) break;
            used += consumeCharacterStock(key, itemId, qtyWanted - used);
        }
        return used + consumeFrom(ACCOUNT_BOUND, boundInventory, null, itemId, qtyWanted - used);
    }

    private int consumeCharacterStock(String key, int itemId, int wanted) {
        IntIntMap stock = characterBoundInventory.get(key);
        if (stock == null) return 0;
        int have = stock.get(itemId, 0);
        int used = Math.min(have, wanted);
        if (used > 0) setValue(CHARACTER_BOUND, itemId, key, have > used ? have - used : ABSENT);
        return used;
    }

    /** Initial sorted Bank keys (superset of current ones; absent keys simply have no stock). */
    private java.util.List<String> bankKeys() {
        return initialBankKeys;
    }

    /** Carried owners that held {@code itemId} initially (a superset: check current stock before use). */
    java.util.List<String> initialCarriedOwnersOf(int itemId) {
        return initialCarriedOwners.getOrDefault(itemId, java.util.List.of());
    }

    /** Current carried quantity of {@code itemId} for owner key {@code owner}. */
    int carriedQuantity(String owner, int itemId) {
        IntIntMap stock = characterBoundInventory.get(owner);
        return stock == null ? 0 : stock.get(itemId, 0);
    }

    // ---------------- narrow read access (replaces the former public map fields) ----------------

    /** Current sellable quantity of {@code itemId}. */
    public int inventoryQuantity(int itemId) {
        return inventory.get(itemId, 0);
    }

    /** Current account-bound quantity of {@code itemId}. */
    public int accountBoundQuantity(int itemId) {
        return boundInventory.get(itemId, 0);
    }

    /** True when any sellable, bound, character or surplus stock of {@code itemId} remains. */
    boolean hasOwned(int itemId) {
        if (inventory.get(itemId, 0) > 0 || boundInventory.get(itemId, 0) > 0 || surplusOf(itemId) > 0) return true;
        for (IntIntMap perCharacter : characterBoundInventory.values()) {
            if (perCharacter.get(itemId, 0) > 0) return true;
        }
        return false;
    }

    /** Owner keys (characters and Bank keys) in sorted order: the defined iteration order for owner-dependent results. */
    java.util.SortedSet<String> sortedOwnerKeys() {
        return new java.util.TreeSet<>(sortedOwnerKeyList);
    }

    /**
     * True when {@code character}'s carried stock or own Bank stock holds a positive quantity of any item in
     * {@code relevant}. Iterates the smaller side; the answer does not depend on iteration order.
     */
    boolean ownsAnyOf(String character, IntSet relevant) {
        int[] slots = ownerIndex.byCharacter.get(character);
        if (slots == null) return false; // neither carried nor Bank stock exists for this character
        long[] perCharacter = ownsCache.get(relevant);
        if (perCharacter == null) {
            perCharacter = new long[3 * ownerIndex.characterCount];
            for (int i = 0; i < perCharacter.length; i += 3) perCharacter[i] = -1;
            ownsCache.put(relevant, perCharacter);
        }
        long cv = slots[1] < 0 ? 0 : ownerVersion[slots[1]];
        long bv = slots[2] < 0 ? 0 : ownerVersion[slots[2]];
        int at = 3 * slots[0];
        if (perCharacter[at] == cv && perCharacter[at + 1] == bv) return perCharacter[at + 2] != 0;
        boolean answer = computeOwnsAnyOf(slots, relevant);
        perCharacter[at] = cv;
        perCharacter[at + 1] = bv;
        perCharacter[at + 2] = answer ? 1 : 0;
        return answer;
    }

    private IntIntMap[] stocksByIndex() {
        IntIntMap[] stocks = new IntIntMap[ownerIndex.size()];
        for (var e : characterBoundInventory.entrySet()) stocks[ownerIndex.indexOf(e.getKey())] = e.getValue();
        return stocks;
    }

    private boolean computeOwnsAnyOf(int[] slots, IntSet relevant) {
        return (slots[1] >= 0 && ownsAnyOf(stockByOwner[slots[1]], relevant))
                || (slots[2] >= 0 && ownsAnyOf(stockByOwner[slots[2]], relevant));
    }

    private static boolean ownsAnyOf(IntIntMap stock, IntSet relevant) {
        if (stock == null || stock.isEmpty()) return false;
        if (stock.size() < relevant.size()) {
            for (int s = 0, n = stock.slotCount(); s < n; s++) {
                if (stock.slotUsed(s) && stock.slotValue(s) > 0 && relevant.contains(stock.slotKey(s))) return true;
            }
        } else {
            for (int s = 0, n = relevant.slotCount(); s < n; s++) {
                if (relevant.slotUsed(s) && stock.get(relevant.slotKey(s), 0) > 0) return true;
            }
        }
        return false;
    }

    /** Boxed snapshot of the sellable inventory (tests and cold callers only). */
    public Map<Integer, Integer> inventorySnapshot() {
        return inventory.toMap();
    }

    /** Boxed snapshot of the account-bound inventory (tests and cold callers only). */
    public Map<Integer, Integer> boundInventorySnapshot() {
        return boundInventory.toMap();
    }

    /** Boxed snapshot of per-owner bound stock (tests and cold callers only). */
    public Map<String, Map<Integer, Integer>> characterBoundSnapshot() {
        Map<String, Map<Integer, Integer>> out = new HashMap<>();
        characterBoundInventory.forEach((k, v) -> out.put(k, v.toMap()));
        return out;
    }

    /** Boxed snapshot of remaining daily allowances (tests and cold callers only). */
    public Map<Integer, Integer> dailyLeftSnapshot() {
        return dailyLeft.toMap();
    }

    /** Sorted ids currently being resolved (tests and cold callers only). */
    public java.util.List<Integer> visitingSnapshot() {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (int id : visiting.sortedKeys()) out.add(id);
        return out;
    }

    public record InventoryConsumption(int usedBound, int usedSellable) {
        public int total() {
            return usedBound + usedSellable;
        }
    }
}
