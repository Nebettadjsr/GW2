import { connection } from './accountSession'
import { getJson, postJson } from './http'
import type {
  CraftingDiscoveryRequest,
  CraftingDiscoveryResolutionRequest,
  CraftingDiscoveryResolutionResponse,
  CraftingDiscoveryResponse,
  CraftingIngredientSearchResponse,
  CraftingProfitRequest,
  CraftingProfitResolutionRequest,
  CraftingProfitResolutionResponse,
  CraftingProfitResponse,
  SelectorOptions
} from './types'

/**
 * The backend crafting routes the browser uses: the shared selector options
 * (`docs/ARCHITECTURE.md` section 7), Crafting Profit's table and fresh detail and Crafting
 * Discovery's own table and fresh detail.
 *
 * The two features' calculation routes stay separate members because they are separate contracts:
 * Discovery requires an individual scope, has its own settings defaults, accepts neither the
 * fixed daily setting, and carries a separate inventory
 * character. Nothing here merges or translates between them.
 *
 * An interface rather than bare functions so a test can supply controlled responses without
 * stubbing the global `fetch`.
 */
export interface CraftingApi {
  loadSelectorOptions(): Promise<SelectorOptions>
  calculateProfit(request: CraftingProfitRequest, signal?: AbortSignal): Promise<CraftingProfitResponse>
  resolveProfitDetail(
    request: CraftingProfitResolutionRequest
  ): Promise<CraftingProfitResolutionResponse>
  calculateDiscovery(request: CraftingDiscoveryRequest): Promise<CraftingDiscoveryResponse>
  searchIngredientRecipes(query: string): Promise<number[]>
  resolveDiscoveryDetail(
    request: CraftingDiscoveryResolutionRequest
  ): Promise<CraftingDiscoveryResolutionResponse>
}

/** One selector answer (or the request still producing it) and what it is valid for. */
interface SelectorEntry {
  accountGeneration: number
  epoch: number
  request: Promise<SelectorOptions>
}

let selectorEntry: SelectorEntry | null = null
/** Bumped by every finished sync, so an answer requested before it is never reused. */
let selectorEpoch = 0

/**
 * Drops the stored selector answer. Called when a sync or refresh task finishes, because it may have
 * added characters or disciplines.
 */
export function forgetSelectorOptions(): void {
  selectorEpoch += 1
  selectorEntry = null
}

async function requestSelectorOptions(): Promise<SelectorOptions> {
  const loaded = await getJson<SelectorOptions>('/crafting/selector-options')
  if (loaded.characterOptions === null || loaded.characterOptions === undefined) {
    return { ...loaded, characterOptions: [], characterOptionCount: 0, pending: true }
  }
  return loaded
}

export const craftingApi: CraftingApi = {
  /**
   * Concurrent calls share one request; its answer is reused while the connected account is the same,
   * the answer was not `pending` and no sync has finished since. A failed request is never kept.
   *
   * HTTP 202 means the characters were never synchronized: the body carries no character list. That is
   * reported as `pending` with an empty list, so it can never read as "this account has no characters".
   */
  loadSelectorOptions(): Promise<SelectorOptions> {
    const accountGeneration = connection.generation
    if (selectorEntry?.accountGeneration === accountGeneration && selectorEntry.epoch === selectorEpoch) {
      return selectorEntry.request
    }
    const entry: SelectorEntry = { accountGeneration, epoch: selectorEpoch, request: requestSelectorOptions() }
    selectorEntry = entry
    const discard = () => {
      if (selectorEntry === entry) selectorEntry = null
    }
    entry.request.then((loaded) => { if (loaded.pending) discard() }, discard)
    return entry.request
  },

  /** An empty `request` asks the backend for its own documented default scope and settings. */
  calculateProfit(request: CraftingProfitRequest, signal?: AbortSignal): Promise<CraftingProfitResponse> {
    return postJson<CraftingProfitResponse>('/crafting/profit', request, signal)
  },

  /**
   * Detail for one selected recipe. A fresh calculation the backend completes synchronously with
   * HTTP 200 (see `docs/ARCHITECTURE.md` section 7), so there is no task, no
   * status resource and nothing to poll here.
   */
  resolveProfitDetail(
    request: CraftingProfitResolutionRequest
  ): Promise<CraftingProfitResolutionResponse> {
    return postJson<CraftingProfitResolutionResponse>('/crafting/profit/resolution', request)
  },

  /**
   * The still-missing discoverable recipes for one character+discipline, with the calculation for
   * each. The body is required and carries a complete scope — this route has no default scope to fall
   * back on — so the caller never posts an empty body here.
   */
  calculateDiscovery(request: CraftingDiscoveryRequest): Promise<CraftingDiscoveryResponse> {
    return postJson<CraftingDiscoveryResponse>('/crafting/discovery', request)
  },

  /** Cached static parent-recipe lookup; this route performs no crafting calculation. */
  async searchIngredientRecipes(query: string): Promise<number[]> {
    const response = await getJson<CraftingIngredientSearchResponse>(
      `/crafting/ingredient-search?query=${encodeURIComponent(query)}`
    )
    return response.recipeIds
  },

  /** Detail for one selected Discovery recipe; synchronous and complete, exactly like Profit's. */
  resolveDiscoveryDetail(
    request: CraftingDiscoveryResolutionRequest
  ): Promise<CraftingDiscoveryResolutionResponse> {
    return postJson<CraftingDiscoveryResolutionResponse>('/crafting/discovery/resolution', request)
  }
}
