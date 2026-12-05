import type { CraftingApi } from '@/api/craftingApi'
import type {
  CraftingProfitResolutionRequest,
  CraftingProfitResolutionResponse,
  EffectiveScope,
  EffectiveSettings,
  ResolutionCalculation,
  ScopeRequest
} from '@/api/types'
import { canonicalAllocationKey, canonicalCharacterAllocationKey, canonicalCharacterQuantityKey, canonicalIds, canonicalQuantityKey } from '@/materials/materialProtectionState'
import { useResolutionDetail, type ResolutionDetailState } from './useResolutionDetail'

/**
 * Crafting Profit's selected-recipe detail: the Profit route's request body and identity check, over
 * the shared lazy association rules (`useResolutionDetail`).
 *
 * The request carries the effective scope and settings the *table response echoed*, so the detail is
 * calculated with the inputs the list on screen was calculated with, rather than asking the backend
 * for its defaults a second time. Nothing else is sent — no row number, price, material list or
 * context identifier — because this is a fresh calculation and not retrieval of the earlier one.
 *
 * Nothing here calculates: the response is held as it arrived and read by the view.
 */

/** The effective inputs of the calculation on screen, as the table response echoed them. */
export interface CalculationInputs {
  scope: EffectiveScope
  settings: EffectiveSettings
  /**
   * The input generation the displayed table result reported (`freshness.calculationId`), or null
   * when the backend named none. Sent with the detail request so the backend can say whether its
   * answer still explains that generation; deliberately not part of {@link calculationKey}, because
   * what makes an answer *this request's* answer is the echoed scope and settings.
   */
  calculationId?: string | null
  /**
   * The selected row's `orderBook.booksVersion` (null/absent when it carried none). Sent as
   * `basedOnOrderBookVersion`; like `calculationId` it is not part of {@link calculationKey}.
   */
  orderBookVersion?: string | null
}

export type ProfitResolutionState = ResolutionDetailState<
  CraftingProfitResolutionResponse,
  CalculationInputs
>

export function useProfitResolution(api: CraftingApi): ProfitResolutionState {
  return useResolutionDetail<CraftingProfitResolutionResponse, CalculationInputs>(
    (recipeId, inputs) => {
      const request: CraftingProfitResolutionRequest = {
        recipeId,
        calculation: { scope: scopeRequestOf(inputs.scope), settings: inputs.settings }
      }
      // Omitted rather than sent as a null when the table response named no generation, which is
      // how this request contract carries "not supplied".
      const basedOn = inputs.calculationId ?? null
      if (basedOn !== null) request.basedOnCalculationId = basedOn
      const booksVersion = inputs.orderBookVersion ?? ''
      if (booksVersion !== '') request.basedOnOrderBookVersion = booksVersion
      return api.resolveProfitDetail(request)
    },
    (response, recipeId, inputs) =>
      response.recipeId === recipeId && sameCalculation(response.calculation, inputs)
  )
}

/**
 * The echoed scope as a request scope. An effective member the backend reported as absent is left
 * out rather than sent as a null, which is how the table request contract carries "not supplied".
 */
export function scopeRequestOf(scope: EffectiveScope): ScopeRequest {
  const request: ScopeRequest = { kind: scope.kind, rating: scope.rating }
  if (scope.discipline !== null) request.discipline = scope.discipline
  if (scope.characterName !== null) request.characterName = scope.characterName
  return request
}

/**
 * A stable key for the *calculation* a detail belongs to. Deliberately built from the backend's
 * echoed scope and settings only: sorting, searching, the display filters and the display maximum
 * are not part of it, so re-ordering the table does not invalidate a detail.
 */
export function calculationKey(
  inputs: { scope: EffectiveScope; settings: EffectiveSettings } | null
): string {
  if (inputs === null) return ''
  const { scope, settings } = inputs
  return JSON.stringify([
    scope.kind,
    scope.discipline,
    scope.characterName,
    scope.rating,
    settings.useOwnMats,
    settings.allowBuying,
    settings.maxBuyCopper,
    settings.listingSell,
    settings.listingBuy,
    settings.allowDailyCrafts,
    settings.allowMysticForge ?? false,
    settings.expertMode ?? false,
    settings.materialProtectionEnabled ?? null,
    settings.protectedItemIds === undefined ? null : canonicalIds(settings.protectedItemIds),
    settings.protectedBankItemIds === undefined ? null : canonicalIds(settings.protectedBankItemIds),
    settings.protectedMaterialItemIds === undefined ? null : canonicalIds(settings.protectedMaterialItemIds),
    canonicalQuantityKey(settings.protectedBankQuantities),
    canonicalQuantityKey(settings.protectedMaterialQuantities),
    canonicalAllocationKey(settings.protectedBankAllocations),
    canonicalCharacterQuantityKey(settings.protectedCharacterQuantities),
    canonicalCharacterAllocationKey(settings.protectedCharacterAllocations)
  ])
}

function sameCalculation(echoed: ResolutionCalculation, inputs: CalculationInputs): boolean {
  return calculationKey(echoed) === calculationKey(inputs)
}
