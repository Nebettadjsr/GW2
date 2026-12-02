package craft;

/** Primitive {@code int} set on top of {@link IntIntMap}; same ordering caveats (iteration order is not a contract). */
final class IntSet {

    private final IntIntMap map;

    IntSet() {
        map = new IntIntMap();
    }

    private IntSet(IntIntMap map) {
        this.map = map;
    }

    boolean add(int key) {
        if (map.containsKey(key)) return false;
        map.put(key, 1);
        return true;
    }

    boolean remove(int key) {
        return map.remove(key);
    }

    boolean contains(int key) {
        return map.containsKey(key);
    }

    int size() {
        return map.size();
    }

    boolean isEmpty() {
        return map.isEmpty();
    }

    IntSet copy() {
        return new IntSet(map.copy());
    }

    int slotCount() {
        return map.slotCount();
    }

    boolean slotUsed(int slot) {
        return map.slotUsed(slot);
    }

    int slotKey(int slot) {
        return map.slotKey(slot);
    }

    int[] sortedKeys() {
        return map.sortedKeys();
    }
}
