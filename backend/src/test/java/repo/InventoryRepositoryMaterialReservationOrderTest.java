package repo;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure test of the Materials reservation order (DOMAIN_SPEC.md section 9.1). */
class InventoryRepositoryMaterialReservationOrderTest {

    private static InventoryRepository.Row row(int count, String binding, String boundTo) {
        return new InventoryRepository.Row(0, 7, count, binding, boundTo);
    }

    private static Map<String, Integer> remaining(List<InventoryRepository.Row> rows, int target) {
        Map<String, Integer> out = new java.util.TreeMap<>();
        for (var r : InventoryRepository.remainingAfterReservation(rows, Map.of(7, target))) {
            out.merge(r.binding() + "/" + r.boundTo(), r.count(), Integer::sum);
        }
        return out;
    }

    private List<InventoryRepository.Row> mixed() {
        return new ArrayList<>(List.of(row(5, null, null), row(3, "Account", null), row(4, "Character", "Alice")));
    }

    @Test
    void mixedBindingPartialTargetReservesCharacterThenAccountThenTradeable() {
        // 4 Character + 3 Account + 5 tradeable; reserve 9 = 4 + 3 + 2 tradeable.
        assertEquals(Map.of("null/null", 3), remaining(mixed(), 9));
        // reserve 5 = 4 Character + 1 Account.
        assertEquals(Map.of("Account/null", 2, "null/null", 5), remaining(mixed(), 5));
    }

    @Test
    void resultDoesNotDependOnRowOrder() {
        List<InventoryRepository.Row> a = mixed();
        List<InventoryRepository.Row> b = mixed();
        Collections.reverse(b);
        assertEquals(remaining(a, 6), remaining(b, 6));
        assertEquals(Map.of("null/null", 5, "Account/null", 1), remaining(b, 6));
    }

    @Test
    void tiesBreakByOwnerThenLargerStack() {
        List<InventoryRepository.Row> rows = List.of(row(2, "Character", "Bea"), row(2, "Character", "Alice"),
                row(6, "Character", "Alice"));
        assertEquals(Map.of("Character/Alice", 2, "Character/Bea", 2),
                remaining(new ArrayList<>(rows), 6));
    }

    @Test
    void targetAtOrAboveTotalReservesEverythingAndZeroReservesNothing() {
        assertTrue(remaining(mixed(), 12).isEmpty());
        assertTrue(remaining(mixed(), 99).isEmpty());
        assertEquals(12, remaining(mixed(), 0).values().stream().mapToInt(Integer::intValue).sum());
    }
}
