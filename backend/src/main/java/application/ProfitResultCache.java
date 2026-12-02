package application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * A short-lived, bounded result cache with single-flight for identical Crafting Profit calculations.
 *
 * <p>An entry is keyed by the account and a fingerprint of every input of the calculation (request,
 * account generations, price snapshot, order-book failure state). It lives at most {@link #MAX_TTL},
 * which is below the ten-minute order-book reuse window, and the cache holds at most
 * {@link #PER_ACCOUNT} entries per account and {@link #OVERALL} overall (least recently used goes
 * first). While a calculation of a key runs, an identical request waits for it instead of starting a
 * second one; a failure is delivered to every waiter and never stored.
 *
 * @param <V> the stored calculation result; shared read-only between requests
 */
final class ProfitResultCache<V> {

    static final Duration MAX_TTL = Duration.ofSeconds(60);
    static final int PER_ACCOUNT = 2;
    static final int OVERALL = 300;

    /** Account and input fingerprint. */
    record Key(String accountId, String fingerprint) { }

    /** The outcome of {@link #claim}: a hit, a running calculation to wait for, or the lead. */
    record Claim<V>(V hit, CompletableFuture<V> flight, boolean leader, long epoch) { }

    private record Entry<V>(V value, Instant expiresAt) { }

    private final Clock clock;
    private final Duration ttl;
    private final int perAccount;
    private final int overall;
    private final LinkedHashMap<Key, Entry<V>> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<Key, CompletableFuture<V>> inFlight = new HashMap<>();
    private long epoch;

    ProfitResultCache(Clock clock) {
        this(clock, MAX_TTL, PER_ACCOUNT, OVERALL);
    }

    ProfitResultCache(Clock clock, Duration ttl, int perAccount, int overall) {
        this.clock = clock;
        this.ttl = ttl.compareTo(MAX_TTL) > 0 ? MAX_TTL : ttl;
        this.perAccount = perAccount;
        this.overall = overall;
    }

    /** Returns a live entry, the running calculation of the key, or makes the caller its leader. */
    synchronized Claim<V> claim(Key key) {
        Entry<V> entry = entries.get(key);
        if (entry != null) {
            if (clock.instant().isBefore(entry.expiresAt())) return new Claim<>(entry.value(), null, false, 0);
            entries.remove(key);
        }
        CompletableFuture<V> running = inFlight.get(key);
        if (running != null) return new Claim<>(null, running, false, 0);
        CompletableFuture<V> mine = new CompletableFuture<>();
        inFlight.put(key, mine);
        return new Claim<>(null, mine, true, epoch);
    }

    /** The leader's result: delivered to waiters and, when {@code cacheable} and still valid, stored. */
    synchronized void complete(Key key, Claim<V> claim, V value, boolean cacheable) {
        inFlight.remove(key, claim.flight());
        if (cacheable && claim.epoch() == epoch) store(key, value);
        claim.flight().complete(value);
    }

    /** The leader's failure: delivered to every waiter, nothing stored. */
    synchronized void fail(Key key, Claim<V> claim, Throwable failure) {
        inFlight.remove(key, claim.flight());
        claim.flight().completeExceptionally(failure);
    }

    /** Removes every entry of an account and keeps calculations running now from being stored. */
    synchronized void invalidateAccount(String accountId) {
        epoch++;
        entries.keySet().removeIf(k -> k.accountId().equals(accountId));
    }

    /** Drops one entry (a hit that turned out to be priced from other order books). */
    synchronized void discard(Key key) {
        entries.remove(key);
    }

    synchronized int size() {
        return entries.size();
    }

    private void store(Key key, V value) {
        Instant now = clock.instant();
        entries.values().removeIf(e -> !now.isBefore(e.expiresAt()));
        entries.put(key, new Entry<>(value, now.plus(ttl)));
        List<Key> own = new ArrayList<>();
        entries.keySet().forEach(k -> { if (k.accountId().equals(key.accountId())) own.add(k); });
        for (int i = 0; own.size() - i > perAccount; i++) entries.remove(own.get(i));
        Iterator<Key> oldest = entries.keySet().iterator();
        while (entries.size() > overall && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
    }
}
