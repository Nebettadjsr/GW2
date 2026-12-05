package web.dto;

/** Request for Discovery candidates. The required scope's character also owns the inventory context. */
public record CraftingDiscoveryRequest(ScopeDto scope, SettingsDto settings) {
    public record ScopeDto(String discipline, String characterName, Integer rating) { }

    /** Discovery has one price mode for both sides: {@code INSTANT} (worst case) or {@code LISTING} (best case). */
    public record SettingsDto(String priceMode) { }
}
