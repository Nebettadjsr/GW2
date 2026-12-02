package craft;

import java.util.Arrays;
import java.util.Map;

/**
 * Small primitive {@code int -> int} open-addressing hash map (linear probing, backward-shift removal) for the
 * planner's hot state. It exists to avoid boxing and node allocation in {@code HashMap<Integer,Integer>}; it has no
 * dependency and is deliberately minimal: get-with-default, put, remove, contains, size, copy and allocation-free
 * iteration.
 *
 * <p>Iteration order is the slot order, which depends on the key hashes and the insertion history. It is
 * deterministic for one history but is NOT a contract: callers whose result could depend on order must sort the keys
 * (see {@link #sortedKeys()}). Not thread-safe.
 */
final class IntIntMap {

    /** Receives each entry of {@link #forEach(Visitor)}. */
    @FunctionalInterface
    interface Visitor {
        void accept(int key, int value);
    }

    private static final int MIN_CAPACITY = 8;

    private int[] keys;
    private int[] values;
    private boolean[] used;
    private int size;
    private int mask;
    private int threshold;

    IntIntMap() {
        this(MIN_CAPACITY);
    }

    /** @param expectedSize number of entries the map should hold before it first grows */
    IntIntMap(int expectedSize) {
        int capacity = MIN_CAPACITY;
        while (capacity * 3L / 4 < expectedSize) capacity <<= 1;
        allocate(capacity);
    }

    private IntIntMap(IntIntMap other) {
        this.keys = other.keys.clone();
        this.values = other.values.clone();
        this.used = other.used.clone();
        this.size = other.size;
        this.mask = other.mask;
        this.threshold = other.threshold;
    }

    static IntIntMap copyOf(Map<Integer, Integer> source) {
        IntIntMap map = new IntIntMap(source.size());
        for (Map.Entry<Integer, Integer> e : source.entrySet()) map.put(e.getKey(), e.getValue());
        return map;
    }

    /** Independent copy: later writes to either map never show in the other. */
    IntIntMap copy() {
        return new IntIntMap(this);
    }

    private void allocate(int capacity) {
        keys = new int[capacity];
        values = new int[capacity];
        used = new boolean[capacity];
        mask = capacity - 1;
        threshold = capacity * 3 / 4;
    }

    private int slotOf(int key) {
        int h = key * 0x9E3779B9;
        return (h ^ (h >>> 16)) & mask;
    }

    /** Slot holding {@code key}, or {@code -1}. */
    private int find(int key) {
        int i = slotOf(key);
        while (used[i]) {
            if (keys[i] == key) return i;
            i = (i + 1) & mask;
        }
        return -1;
    }

    int get(int key, int ifAbsent) {
        int i = find(key);
        return i < 0 ? ifAbsent : values[i];
    }

    boolean containsKey(int key) {
        return find(key) >= 0;
    }

    int size() {
        return size;
    }

    boolean isEmpty() {
        return size == 0;
    }

    void put(int key, int value) {
        int i = slotOf(key);
        while (used[i]) {
            if (keys[i] == key) {
                values[i] = value;
                return;
            }
            i = (i + 1) & mask;
        }
        keys[i] = key;
        values[i] = value;
        used[i] = true;
        if (++size > threshold) grow();
    }

    /** Adds {@code delta} to the value of {@code key} (absent counts as 0) and returns the new value. */
    int add(int key, int delta) {
        int i = find(key);
        if (i >= 0) return values[i] += delta;
        put(key, delta);
        return delta;
    }

    /** Removes {@code key}; returns whether it was present. */
    boolean remove(int key) {
        int i = find(key);
        if (i < 0) return false;
        // Backward-shift deletion keeps every remaining key reachable without tombstones.
        int hole = i;
        int j = i;
        while (true) {
            j = (j + 1) & mask;
            if (!used[j]) break;
            int home = slotOf(keys[j]);
            // Move j into the hole unless its home slot lies cyclically within (hole, j].
            boolean stays = hole <= j ? (hole < home && home <= j) : (hole < home || home <= j);
            if (!stays) {
                keys[hole] = keys[j];
                values[hole] = values[j];
                hole = j;
            }
        }
        used[hole] = false;
        size--;
        return true;
    }

    private void grow() {
        int[] oldKeys = keys;
        int[] oldValues = values;
        boolean[] oldUsed = used;
        allocate(oldKeys.length << 1);
        size = 0;
        for (int i = 0; i < oldKeys.length; i++) {
            if (oldUsed[i]) put(oldKeys[i], oldValues[i]);
        }
    }

    /** Allocation-free iteration (pass a non-capturing or reused visitor). Do not modify the map inside. */
    void forEach(Visitor visitor) {
        for (int i = 0; i < keys.length; i++) {
            if (used[i]) visitor.accept(keys[i], values[i]);
        }
    }

    // Index-based iteration without a callback: for (int s = 0; s < slotCount(); s++) if (slotUsed(s)) ...
    int slotCount() {
        return keys.length;
    }

    boolean slotUsed(int slot) {
        return used[slot];
    }

    int slotKey(int slot) {
        return keys[slot];
    }

    int slotValue(int slot) {
        return values[slot];
    }

    /** Keys in ascending order: the defined order for any caller whose result depends on iteration order. */
    int[] sortedKeys() {
        int[] out = new int[size];
        int n = 0;
        for (int i = 0; i < keys.length; i++) if (used[i]) out[n++] = keys[i];
        Arrays.sort(out);
        return out;
    }

    /** Boxed copy for tests and cold callers. */
    Map<Integer, Integer> toMap() {
        Map<Integer, Integer> out = new java.util.HashMap<>();
        forEach(out::put);
        return out;
    }
}
