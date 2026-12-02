package craft;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class IntIntMapTest {

    @Test
    void getReturnsDefaultForAbsentAndStoredValueOtherwise() {
        IntIntMap map = new IntIntMap();
        assertEquals(-7, map.get(5, -7));
        map.put(5, 0);
        assertEquals(0, map.get(5, -7), "a stored zero is present, not the default");
        assertTrue(map.containsKey(5));
        map.put(5, 9);
        assertEquals(9, map.get(5, -7));
        assertEquals(1, map.size());
    }

    @Test
    void collidingKeysStayReachableAfterRemovingEarlierOnes() {
        // Keys sharing one home slot form a probe chain; removing from the middle must not hide later members.
        IntIntMap map = new IntIntMap();
        int[] chain = collidingKeys(8, 6);
        for (int k : chain) map.put(k, k + 1);
        assertTrue(map.remove(chain[1]));
        assertTrue(map.remove(chain[0]));
        assertFalse(map.remove(chain[0]));
        for (int i = 2; i < chain.length; i++) assertEquals(chain[i] + 1, map.get(chain[i], -1));
        assertEquals(-1, map.get(chain[0], -1));
        assertEquals(chain.length - 2, map.size());
    }

    private static int[] collidingKeys(int capacity, int count) {
        int[] out = new int[count];
        int n = 0;
        int target = -1;
        for (int k = 1; n < count; k++) {
            int h = k * 0x9E3779B9;
            int slot = (h ^ (h >>> 16)) & (capacity - 1);
            if (target < 0) target = slot;
            if (slot == target) out[n++] = k;
        }
        return out;
    }

    @Test
    void growthKeepsEveryEntry() {
        IntIntMap map = new IntIntMap();
        for (int i = 0; i < 5_000; i++) map.put(i * 31 - 2_000, i);
        assertEquals(5_000, map.size());
        for (int i = 0; i < 5_000; i++) assertEquals(i, map.get(i * 31 - 2_000, -1));
    }

    @Test
    void randomOperationsMatchHashMap() {
        Random rnd = new Random(7);
        IntIntMap map = new IntIntMap();
        Map<Integer, Integer> ref = new HashMap<>();
        for (int i = 0; i < 20_000; i++) {
            int key = rnd.nextInt(300) - 100;
            switch (rnd.nextInt(3)) {
                case 0 -> { map.put(key, i); ref.put(key, i); }
                case 1 -> assertEquals(ref.remove(key) != null, map.remove(key));
                default -> assertEquals(ref.getOrDefault(key, -1), map.get(key, -1));
            }
            assertEquals(ref.size(), map.size());
        }
        assertEquals(ref, map.toMap());
    }

    @Test
    void copyIsIndependent() {
        IntIntMap map = new IntIntMap();
        map.put(1, 10);
        map.put(2, 20);
        IntIntMap copy = map.copy();
        copy.put(1, 11);
        copy.remove(2);
        copy.put(3, 30);
        map.put(4, 40);
        assertEquals(Map.of(1, 10, 2, 20, 4, 40), map.toMap());
        assertEquals(Map.of(1, 11, 3, 30), copy.toMap());
    }

    @Test
    void addAccumulatesAndIterationVisitsEachEntryOnce() {
        IntIntMap map = new IntIntMap();
        assertEquals(3, map.add(9, 3));
        assertEquals(5, map.add(9, 2));
        map.put(-4, 1);
        int[] seen = {0, 0};
        map.forEach((k, v) -> { seen[0]++; seen[1] += v; });
        assertEquals(2, seen[0]);
        assertEquals(6, seen[1]);
        int slots = 0;
        for (int s = 0; s < map.slotCount(); s++) if (map.slotUsed(s)) slots++;
        assertEquals(2, slots);
        assertArrayEquals(new int[] {-4, 9}, map.sortedKeys());
    }

    @Test
    void intSetBasics() {
        IntSet set = new IntSet();
        assertTrue(set.add(3));
        assertFalse(set.add(3));
        assertTrue(set.contains(3));
        IntSet copy = set.copy();
        assertTrue(set.remove(3));
        assertFalse(set.contains(3));
        assertTrue(copy.contains(3));
        assertEquals(1, copy.size());
        assertTrue(set.isEmpty());
    }
}
