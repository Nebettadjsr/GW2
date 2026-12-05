package web.dto;

import java.util.List;

/** Response for one-craft Discovery candidates; the scope identifies both character eligibility and inventory. */
public record CraftingDiscoveryResponse(EffectiveScopeDto scope,
                                        EffectiveSettingsDto settings,
                                        int rowCount,
                                        List<CraftingRowDto> rows,
                                        List<Integer> ownedRecipeIds,
                                        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                        DiscoveryFreshnessDto freshness) {
    public CraftingDiscoveryResponse(EffectiveScopeDto scope, EffectiveSettingsDto settings, int rowCount,
                                     List<CraftingRowDto> rows, List<Integer> ownedRecipeIds) {
        this(scope, settings, rowCount, rows, ownedRecipeIds, null);
    }

    public record EffectiveScopeDto(String discipline, String characterName, int rating) { }

    /** {@code priceMode} is {@code INSTANT} or {@code LISTING}; daily crafts are fixed by the application. */
    public record EffectiveSettingsDto(String priceMode, boolean allowDailyCrafts) { }
}
