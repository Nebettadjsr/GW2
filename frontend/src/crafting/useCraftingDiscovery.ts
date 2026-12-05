import { useRefreshActivity } from '@/shell/accountStatus'
import { computed, onScopeDispose, ref, shallowRef, type ComputedRef, type Ref } from 'vue'
import type { CraftingApi } from '@/api/craftingApi'
import type {
  CraftingDiscoveryRequest,
  CraftingDiscoveryResponse,
  CraftingRow,
  DiscoverySettingsRequest,
  EffectiveDiscoveryScope,
  EffectiveDiscoverySettings,
  SyncTaskAccepted,
  SyncTaskStatus
} from '@/api/types'
import {
  buildDiscoveryScopeOptions,
  type DiscoveryScopeOption
} from './discoveryScopeOptions'
import { describeFailure } from './useResolutionDetail'

/**
 * Screen state for Crafting Discovery: the selector facts, one selected character discipline,
 * settings, and the backend's answer for that selection.
 *
 * It decides nothing about crafting or discovery. Recipe eligibility, the account-wide
 * recipe-knowledge rule, the rating filter and the normal-discovery restriction are all the backend's
 * (`DOMAIN_SPEC.md` 34/35); this state only submits a scope and displays what comes back, negative
 * profits included (`DOMAIN_SPEC.md` 37). Every displayed number, state and default comes from a
 * response — the initial settings are read from the first answer's echo instead of being repeated
 * here, and they are Discovery's own defaults, not Profit's.
 *
 * Because the route has no default scope, an opened screen with no character discipline to offer sends
 * **no** request at all rather than an invalid one.
 */

/** Ports for the one keyed refresh Discovery may admit when a keyless read reports it needs one. */
export interface DiscoveryRefreshPorts {
  startAccountRefresh(): Promise<SyncTaskAccepted>
  readTaskStatus(statusUrl: string): Promise<SyncTaskStatus>
  hasKey(): boolean
  sleep?(milliseconds: number): Promise<void>
}

/** The refresh follow-up is bounded: at most this many status reads, one second apart. */
export const DISCOVERY_REFRESH_MAX_POLLS = 120
const DISCOVERY_POLL_INTERVAL_MS = 1_000

export interface CraftingDiscoveryState {
  scopeOptions: ComputedRef<DiscoveryScopeOption[]>
  selectedScopeId: Ref<string | null>
  settings: Ref<EffectiveDiscoverySettings | null>
  rows: Ref<readonly CraftingRow[]>
  /** Recipe ids the selected character can discover with owned materials alone (the display filter). */
  ownedRecipeIds: Ref<ReadonlySet<number>>
  effectiveScope: Ref<EffectiveDiscoveryScope | null>
  isLoading: Ref<boolean>
  /** True while `refreshNow()` runs (account refresh, polling, recalculation). */
  isRefreshing: Ref<boolean>
  /** True when the last `refreshNow()` ended without refreshing (failed, timed out, waiting). */
  refreshFailed: Ref<boolean>
  hasResult: Ref<boolean>
  /** Changes whenever a calculation is applied, including a background refresh of the same scope. */
  resultVersion: Ref<number>
  requestError: Ref<string | null>
  selectorError: Ref<string | null>
  /** Whether a complete, valid scope can be submitted at all. */
  canCalculate: ComputedRef<boolean>
  /** Why account data could not be refreshed (usable cached rows stay); null when nothing is amiss. */
  refreshNotice: Ref<string | null>

  open(): Promise<void>
  reload(): Promise<void>
  /** The Refresh button: forces the page-scoped account refresh, then asks for the calculation again. */
  refreshNow(): Promise<void>
  selectScope(scopeOptionId: string): Promise<void>
  applySettings(settings: EffectiveDiscoverySettings): Promise<void>
}

export function useCraftingDiscovery(
  api: CraftingApi,
  refresh: DiscoveryRefreshPorts | null = null
): CraftingDiscoveryState {
  const scopeOptions = shallowRef<DiscoveryScopeOption[]>([])
  const selectedScopeId = ref<string | null>(null)
  const settings = ref<EffectiveDiscoverySettings | null>(null)
  const rows = shallowRef<readonly CraftingRow[]>([])
  const ownedRecipeIds = shallowRef<ReadonlySet<number>>(new Set())
  const effectiveScope = ref<EffectiveDiscoveryScope | null>(null)
  const isLoading = ref(false)
  const isRefreshing = ref(false)
  const refreshFailed = ref(false)
  const reportSucceeded = useRefreshActivity(isRefreshing, refreshFailed)
  const hasResult = ref(false)
  const resultVersion = ref(0)
  const requestError = ref<string | null>(null)
  const selectorError = ref<string | null>(null)
  const refreshNotice = ref<string | null>(null)

  /**
   * Identifies the newest requested selection. A response whose id is no longer the newest belongs
   * to a superseded selection and is discarded, so a slow earlier answer can never overwrite the
   * current selection's results.
   */
  let newestRequestId = 0
  let disposed = false
  onScopeDispose(() => {
    disposed = true
    newestRequestId += 1
  })

  /** The currently selected character/discipline option, or null when no option is available. */
  const selectedScope = computed<DiscoveryScopeOption | null>(
    () => scopeOptions.value.find((option) => option.id === selectedScopeId.value) ?? null
  )

  const canCalculate = computed(() => selectedScope.value !== null)

  /** Resolves true when the options were loaded (or the owner is gone); false when the read failed. */
  async function loadSelectorOptions(): Promise<boolean> {
    selectorError.value = null
    try {
      const loaded = await api.loadSelectorOptions()
      if (disposed) return true
      const options = buildDiscoveryScopeOptions(loaded)
      const previous = scopeOptions.value.find((option) => option.id === selectedScopeId.value)
      scopeOptions.value = options
      // The id contains the mutable rating, so the earlier selection is matched by character and
      // discipline and adopts the new rating. Only when that pair is gone does the selection fall back
      // to the first entry offered; with no entry at all it is emptied rather than left naming a
      // character that is not there.
      const same = previous
        ? options.find(
            (option) =>
              option.request.characterName === previous.request.characterName &&
              option.request.discipline === previous.request.discipline
          )
        : undefined
      if (same) selectedScopeId.value = same.id
      else if (!options.some((option) => option.id === selectedScopeId.value)) {
        selectedScopeId.value = options[0]?.id ?? null
      }
      return true
    } catch (cause) {
      if (disposed) return true
      selectorError.value = describeFailure(cause)
      return false
    }
  }

  /** The no-scope state shared by every path that finds no selectable scope: no earlier answer stays. */
  function clearResultForNoScope(): void {
    rows.value = []
    hasResult.value = false
    effectiveScope.value = null
    isLoading.value = false
    requestError.value = null
  }

  /** Keep the selected option when still available; otherwise use the first available character/discipline. */
  async function requestDiscovery(mode: 'load' | 'refresh' = 'load'): Promise<number> {
    if (disposed) return newestRequestId
    const scope = selectedScope.value
    if (scope === null) {
      // Nothing valid to ask: the route requires a complete scope, so no request is sent and no
      // earlier answer is left standing as if it described the current (absent) selection.
      newestRequestId += 1
      clearResultForNoScope()
      isRefreshing.value = false
      return newestRequestId
    }

    const requestId = ++newestRequestId
    // A newer calculation supersedes an earlier refresh failure; it must not be attributed to this result.
    refreshFailed.value = false
    if (mode === 'load') {
      isLoading.value = true
      isRefreshing.value = false
    }
    requestError.value = null
    refreshNotice.value = null

    try {
      const response = await api.calculateDiscovery(currentRequest(scope))
      if (requestId !== newestRequestId) return requestId
      if (mode === 'refresh' && isPending(response)) {
        // Not a completed replacement calculation: the saved rows stay, the attempt is incomplete.
        refreshNotice.value = PENDING_NOTICE
        refreshFailed.value = true
        return requestId
      }
      apply(response)
      if (needsKeyedRefresh(response)) {
        isLoading.value = false
        await runAutomaticRefresh(requestId)
      }
    } catch (cause) {
      if (requestId !== newestRequestId) return requestId
      requestError.value = describeFailure(cause)
      if (mode === 'refresh') {
        // The same selection's last successful rows stay; the shared failed state reports it.
        refreshFailed.value = true
      } else {
        // Cleared rather than kept: an earlier selection's rows are not this selection's answer.
        rows.value = []
        hasResult.value = false
      }
    } finally {
      if (requestId === newestRequestId) {
        isLoading.value = false
        isRefreshing.value = false
      }
    }
    return requestId
  }

  /**
   * The automatic refresh a load answer asked for reports like the manual one: running while it runs,
   * failed when it was not admitted or its task failed, a shared success only when it completed.
   * Without a retained key nothing is run, so nothing is reported.
   */
  async function runAutomaticRefresh(requestId: number): Promise<void> {
    const reports = refresh !== null && refresh.hasKey()
    if (reports) isRefreshing.value = true
    await refreshThenRecalculate(requestId)
    if (!reports || requestId !== newestRequestId) return
    refreshFailed.value = refreshNotice.value !== null
    if (!refreshFailed.value && requestError.value === null) reportSucceeded()
  }

  const NO_KEY_NOTICE = 'Account data needs a refresh, but no GW2 API key is connected. Connect a key to refresh.'

  const PENDING_NOTICE = 'Account data still needs a refresh. Reload to try again.'

  async function runRefreshNow(): Promise<void> {
    if (disposed || isRefreshing.value) return
    const requestId = ++newestRequestId
    isRefreshing.value = true
    refreshFailed.value = false
    refreshNotice.value = null
    requestError.value = null
    try {
      // The scope options are reloaded only when they failed to load before.
      if (selectorError.value !== null) {
        await loadSelectorOptions()
        if (requestId !== newestRequestId) return
      }
      if (refresh === null || !refresh.hasKey()) {
        // No account refresh is possible; the calculation still refreshes the Trading Post prices.
        const answered = await requestDiscovery('refresh')
        if (!disposed && answered === newestRequestId && requestError.value === null && refreshNotice.value === null) refreshNotice.value = NO_KEY_NOTICE
        return
      }
      await refreshThenRecalculate(requestId)
      if (requestId !== newestRequestId) return
      if (selectedScope.value === null) {
        // Still no character discipline: nothing can be calculated; keep the refresh notice, if any.
        const notice = refreshNotice.value
        await requestDiscovery()
        refreshNotice.value = notice
      }
      refreshFailed.value = refreshNotice.value !== null
      if (!refreshFailed.value && requestError.value === null) reportSucceeded()
    } finally {
      if (requestId === newestRequestId) isRefreshing.value = false
    }
  }

  /**
   * The keyless read reported account inputs it could not refresh. The usable rows are already on
   * screen; with a retained key the explicit account sync is admitted, its advertised task followed
   * for a bounded number of reads, and the calculation asked once more (still keyless). Any newer
   * selection ends the follow-up. Nothing is claimed fresh here: the recalculated answer says so.
   */
  async function refreshThenRecalculate(requestId: number): Promise<void> {
    if (refresh === null || !refresh.hasKey()) {
      refreshNotice.value = NO_KEY_NOTICE
      return
    }
    const sleep = refresh.sleep ?? ((ms: number) => new Promise<void>((resolve) => window.setTimeout(resolve, ms)))
    try {
      const accepted = await refresh.startAccountRefresh()
      if (requestId !== newestRequestId) return
      if (accepted.coversRequest === false) {
        refreshNotice.value = 'The account refresh is waiting behind another task and has not started. Reload shortly.'
        return
      }
      for (let polls = 0; polls < DISCOVERY_REFRESH_MAX_POLLS; polls += 1) {
        const status = await refresh.readTaskStatus(accepted.statusUrl)
        if (requestId !== newestRequestId) return
        if (status.state === 'FAILED') {
          refreshNotice.value = `The account refresh failed (${status.failure?.error ?? 'unknown'}). The cached result is kept; reload to retry.`
          return
        }
        if (status.state === 'SUCCEEDED') {
          // The refresh may have changed ratings, disciplines or characters: reload the options and
          // keep the selected id when it is still offered (else the first one, DOMAIN_SPEC 2.2.1).
          const reloaded = await loadSelectorOptions()
          if (requestId !== newestRequestId) return
          if (!reloaded) {
            // The old rating/discipline could be stale (the rating is the recipe ceiling): no calculation
            // with it. The saved rows stay and the refresh counts as failed.
            refreshNotice.value =
              'The account was refreshed, but the character options could not be reloaded, so nothing was recalculated. The saved result is kept; reload to retry.'
            return
          }
          // Only a scope the reloaded options still offer is calculated; with none left the refresh
          // stays a success and the caller applies the no-scope clearing.
          const scope = selectedScope.value
          if (scope === null) {
            clearResultForNoScope()
            return
          }
          const recalculated = await api.calculateDiscovery(currentRequest(scope))
          if (requestId !== newestRequestId) return
          if (isPending(recalculated)) {
            // Not a completed replacement calculation: the saved rows stay, the attempt is incomplete.
            refreshNotice.value = PENDING_NOTICE
            refreshFailed.value = true
            return
          }
          apply(recalculated)
          if (needsKeyedRefresh(recalculated)) {
            refreshNotice.value = 'Account data still needs a refresh. Reload to try again.'
          }
          return
        }
        await sleep(DISCOVERY_POLL_INTERVAL_MS)
        if (requestId !== newestRequestId) return
      }
      refreshNotice.value = 'The account refresh did not finish in time. It may still be running; reload later.'
    } catch (cause) {
      if (requestId !== newestRequestId) return
      refreshNotice.value =
        `The account refresh could not be completed right now. The cached result and your key are kept; reload to retry. (${describeFailure(cause)})`
    }
  }

  function apply(response: CraftingDiscoveryResponse): void {
    resultVersion.value += 1
    effectiveScope.value = response.scope
    settings.value = response.settings
    // No usable result (HTTP 202 / PENDING): the inputs are still being synchronized. Never present
    // that as a completed calculation with an empty list.
    if (response.rows === null || response.rows === undefined) {
      rows.value = []
      hasResult.value = false
      requestError.value =
        'Account data for this character is still being synchronized, so nothing was calculated yet. Reload in a moment.'
      return
    }
    rows.value = response.rows
    ownedRecipeIds.value = new Set(response.ownedRecipeIds ?? [])
    hasResult.value = true
    requestError.value = null
  }

  /** The selected character/discipline is the only Discovery scope and inventory source. */
  function currentRequest(scope: DiscoveryScopeOption): CraftingDiscoveryRequest {
    const request: CraftingDiscoveryRequest = { scope: scope.request }
    if (settings.value !== null) request.settings = settingsRequestOf(settings.value)
    return request
  }

  return {
    scopeOptions: computed(() => scopeOptions.value),
    selectedScopeId,
    settings,
    rows,
    ownedRecipeIds,
    effectiveScope,
    isLoading,
    isRefreshing,
    refreshFailed,
    hasResult,
    resultVersion,
    requestError,
    selectorError,
    canCalculate,
    refreshNotice,

    /**
     * Opening the screen loads the selector facts first and only then calculates: the route needs a
     * character discipline, so the request cannot be issued in parallel the way Profit's default one
     * is. Nothing is sent when the selector supplied no character or failed.
     *
     * The selector read is part of the page's loading state. Until it has answered, whether there is
     * a character discipline at all is simply not known yet — reporting "no character" there would
     * state something the page has not established, so `requestDiscovery` is what clears this again.
     */
    async open(): Promise<void> {
      isLoading.value = true
      await loadSelectorOptions()
      await requestDiscovery()
    },

    /** Manual reload. Keeps the current scope and settings; search and sort too. */
    async reload(): Promise<void> {
      isLoading.value = true
      await loadSelectorOptions()
      await requestDiscovery()
    },

    refreshNow: runRefreshNow,

    async selectScope(scopeOptionId: string): Promise<void> {
      selectedScopeId.value = scopeOptionId
      await requestDiscovery()
    },

    async applySettings(next: EffectiveDiscoverySettings): Promise<void> {
      settings.value = next
      await requestDiscovery()
    }
  }
}

/**
 * The setting the Discovery route accepts, taken from its own echo.
 *
 * `allowDailyCrafts` is dropped on purpose: Discovery fixes it and does not accept it as an
 * input, so echoing it back would send the route a field it does not have. No Profit-only setting is
 * reachable from here at all — this client cannot build one.
 */
export function settingsRequestOf(settings: EffectiveDiscoverySettings): DiscoverySettingsRequest {
  return { priceMode: settings.priceMode }
}

/** The backend's own signal that a refresh is needed which this keyless read could not admit. */
function isPending(response: CraftingDiscoveryResponse): boolean {
  return response.rows === null || response.rows === undefined
}

function needsKeyedRefresh(response: CraftingDiscoveryResponse): boolean {
  return response.freshness?.refresh === 'CREDENTIAL_REQUIRED'
}
