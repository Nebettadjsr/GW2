package craft;

/**
 * One observed character inventory stack and how many of its units are reserved: a Bank hint plus the
 * owning character. {@code slot} is the stack's position in that character's inventory in in-game bag
 * order (bag capacities before it plus its slot in the bag). Like {@link BankAllocation} it is a guard
 * over the fixed target, never authority.
 */
public record CharacterAllocation(String character, int slot, int itemId, int reservedUnits, int observedCount,
                                  String binding, String boundTo) {

    /** The Bank-shaped hint used by the shared allocation rules. */
    public BankAllocation toBankAllocation() {
        return new BankAllocation(slot, itemId, reservedUnits, observedCount, binding, boundTo);
    }
}
