import { useRefreshActivity } from '@/shell/accountStatus'
import { computed, getCurrentInstance, onActivated, onDeactivated, onScopeDispose, ref, shallowRef, watch, type ComputedRef, type Ref } from 'vue'
import type { BankAllocation, CharacterAllocation } from '@/api/types'
import type { CraftingApi } from '@/api/craftingApi'
import { ApiRequestError } from '@/api/http'
import {
  PROFIT_STATUS_PENDING,
  type CalculationFreshness,
  type CraftingProfitRequest,
  type CraftingProfitResponse,
  type CraftingRow,
  type EffectiveScope,
  type EffectiveSettings,
  type OutstandingRefresh,
  type SyncTaskAccepted,
  type SyncTaskStatus
} from '@/api/types'
import { canonicalAllocationKey, canonicalCharacterAllocationKey, canonicalCharacterQuantityKey, canonicalIds, canonicalQuantityKey, useMaterialProtection, type MaterialProtectionState } from '@/materials/materialProtectionState'
import { buildScopeOptions, defaultScopeOptionId, type ScopeOption } from './scopeOptions'

/**
 * Screen state for Crafting Profit: the selector facts, the current scope/settings selection, the
 * backend's answer for that selection, and the bounded automatic recovery that replaces a
 * provisional answer with the final one (UD-015, `docs/ARCHITECTURE.md` section 7).
 *
 * It decides nothing about crafting and nothing about freshness. Every displayed number, state and
 * default comes from a backend response — including the initial settings, which are read from the
 * first response's echo instead of being repeated here — and whether a result is provisional,
 * which refresh work is outstanding and which task to follow are all read from the response's
 * freshness envelope rather than inferred.
 */

/** One overall budget for the whole automatic recovery cycle (UD-015 item 6, AC4). */
export const RECOVERY_BUDGET_MS = 5 * 60_000

/** How long to wait between two reads of an advertised task's status resource. */
export const RECOVERY_POLL_INTERVAL_MS = 1_000

/** Wording for the one case where recovery ran out of its own budget. */
export const RECOVERY_TIMED_OUT =
  'The automatic refresh did not finish within five minutes. It may still be running in the backend.'

/** Wording for a task reference the backend can no longer resolve. */
export const RECOVERY_TASK_UNKNOWN =
  'The refresh task the backend advertised is no longer known to it.'

/** Wording for a needed account refresh with no retained key to admit it with. */
export const RECOVERY_KEY_NEEDED =
  'Account data needs a refresh, but no GW2 API key is connected. Connect a key to refresh; the cached result stays.'

/** Wording for a refresh that could not be admitted right now; the key and result are kept. */
export const RECOVERY_REFRESH_UNAVAILABLE =
  'The account refresh could not be started right now. The cached result and your key are kept; retry shortly.'

/** Wording for a refresh that only joined an unrelated narrower task. */
export const PROTECTION_UNCONFIRMED =
  'Set-aside items could not be excluded for this result.'

export const RECOVERY_REFRESH_NOT_COVERED =
  'The account refresh is waiting behind another task and has not started. Retry shortly.'

/** The backend code for an account refresh a keyless read could not admit. */
const CREDENTIAL_REQUIRED = 'CREDENTIAL_REQUIRED'

/** Wording for a provisional answer that advertised no refresh work to follow at all. */
export const RECOVERY_NOTHING_ADMITTED =
  'The backend reported the inputs as not current but admitted no refresh work for them.'

/**
 * A one-shot timer the recovery budget runs on, cancelled when the cycle ends before it.
 *
 * It is what makes the budget independent of the requests in flight: checks between awaits can
 * only fire once a request answered, so a task-status read or a recalculation that never answers
 * would otherwise keep recovery animating indefinitely (AC4).
 */
export interface RecoveryAlarm {
  /** Resolves once the requested time has passed; stays pending forever after `cancel()`. */
  expired: Promise<void>
  cancel(): void
}

/** The browser timer. Used whenever no alarm port is injected. */
export function timerAlarm(milliseconds: number): RecoveryAlarm {
  let handle = 0
  const expired = new Promise<void>((resolve) => {
    handle = window.setTimeout(resolve, milliseconds)
  })
  return { expired, cancel: () => window.clearTimeout(handle) }
}

/**
 * Ports the recovery cycle needs: the advertised task-status read, and the clock, the waiting and
 * the budget timer it is bounded by. Injected so a test drives the five-minute budget
 * deterministically — including while a request it never answers is pending — instead of waiting
 * for it.
 */
export interface ProfitRefreshPorts {
  readTaskStatus(statusUrl: string): Promise<SyncTaskStatus>
  /**
   * The explicit keyed refresh of the Profit account sources. Calculations are keyless cached reads;
   * only this call carries the key, and only when the backend reported a needed refresh it could not
   * admit without one. Absent means the page cannot admit account work.
   */
  startAccountRefresh?(): Promise<SyncTaskAccepted>
  /** Whether a key is retained for this browser session. */
  hasKey?(): boolean
  now?(): number
  sleep?(milliseconds: number): Promise<void>
  alarm?(milliseconds: number): RecoveryAlarm
}

export interface CraftingProfitState {
  scopeOptions: ComputedRef<ScopeOption[]>
  selectedScopeId: Ref<string | null>
  /** The form as shown: pending edits that no request has used yet. */
  settings: Ref<EffectiveSettings | null>
  /** The settings the displayed result was calculated with, as the backend echoed them. */
  appliedSettings: Ref<EffectiveSettings | null>
  /** The form differs from the last requested calculation, so Calculate has something to do. */
  hasPendingChanges: ComputedRef<boolean>
  rows: Ref<readonly CraftingRow[]>
  effectiveScope: Ref<EffectiveScope | null>
  isLoading: Ref<boolean>
  hasResult: Ref<boolean>
  requestError: Ref<string | null>
  selectorError: Ref<string | null>

  /** The inputs the displayed result was calculated from, exactly as the backend reported them. */
  freshness: Ref<CalculationFreshness | null>
  /** The backend had no usable synchronized inputs, so there is no result and no fabricated row. */
  isPending: Ref<boolean>
  /** A result is displayed and its inputs are not confirmed current: the stale-data case. */
  isProvisional: ComputedRef<boolean>
  /** The automatic recovery cycle is running; this is what the loading animation follows. */
  isRecovering: Ref<boolean>
  /** Why recovery stopped without reaching a final result; null while it may still get there. */
  recoveryFailure: Ref<string | null>

  open(): Promise<void>
  reload(): Promise<void>
  /** Only changes the form; a calculation starts with `calculate()`. */
  selectScope(scopeOptionId: string): void
  /** Only changes the form; a calculation starts with `calculate()`. */
  applySettings(settings: EffectiveSettings): void
  /** The explicit Calculate: one request with the form as shown, only while the form has pending changes. */
  calculate(): Promise<void>
  /**
   * The right-click entry: scope and calculation settings return to the backend's defaults with one
   * request (none when the page has not opened yet — its opening request already uses them).
   */
  resetToDefaults(): Promise<void>
  /** Starts one new bounded recovery cycle for the current selection. */
  retryRefresh(): Promise<void>
}

/** What one calculation request did, told apart so a late or failed answer cannot be mistaken. */
type RequestOutcome =
  | { kind: 'applied'; response: CraftingProfitResponse }
  | { kind: 'superseded' }
  | { kind: 'failed'; message: string }

/** Whether a wait inside the recovery cycle may continue, was abandoned, or used up the budget. */
type Tick = 'continue' | 'abandoned' | 'expired'

type TaskOutcome =
  | { kind: 'succeeded' }
  | { kind: 'abandoned' }
  | { kind: 'expired' }
  | { kind: 'failed'; message: string }

export function useCraftingProfit(
  api: CraftingApi,
  refresh: ProfitRefreshPorts,
  protection: MaterialProtectionState = useMaterialProtection()
): CraftingProfitState {
  const scopeOptions = shallowRef<ScopeOption[]>([])
  const selectedScopeId = ref<string | null>(null)
  const settings = ref<EffectiveSettings | null>(null)
  const appliedSettings = ref<EffectiveSettings | null>(null)
  /** The request key of the last requested calculation; the form is pending while its own key differs. */
  const calculatedKey = ref<string | null>(null)
  const rows = shallowRef<readonly CraftingRow[]>([])
  const effectiveScope = ref<EffectiveScope | null>(null)
  const isLoading = ref(false)
  const hasResult = ref(false)
  const requestError = ref<string | null>(null)
  const selectorError = ref<string | null>(null)
  const freshness = shallowRef<CalculationFreshness | null>(null)
  const isPending = ref(false)
  const isRecovering = ref(false)
  const recoveryFailure = ref<string | null>(null)
  const reportSucceeded = useRefreshActivity(isRecovering, computed(() => recoveryFailure.value !== null))

  const now = refresh.now ?? (() => Date.now())
  const sleep =
    refresh.sleep ?? ((milliseconds: number) => new Promise<void>((resolve) => window.setTimeout(resolve, milliseconds)))
  const alarm = refresh.alarm ?? timerAlarm

  /**
   * Identifies the newest requested calculation, whatever asked for it. A response whose id is no
   * longer the newest belongs to a superseded request and is discarded, so neither a slow earlier
   * selection nor a recovery resubmission can overwrite a newer context's results.
   */
  let newestRequestId = 0
  /** The request on the wire, aborted as soon as anything supersedes it. */
  let inflight: AbortController | null = null

  /** Invalidates every earlier request: the wire request is aborted and its answer discarded. */
  function supersedeRequests(): void {
    newestRequestId += 1
    inflight?.abort()
    inflight = null
  }

  /**
   * The only recovery cycle whose steps may still act. Every event that invalidates a cycle — a new
   * foreground request, an explicit retry — increments it, so a cycle still mid-poll stops at its
   * next checkpoint instead of writing into a context that moved on.
   */
  let activeCycle = 0
  let disposed = false
  onScopeDispose(() => {
    disposed = true
    supersedeRequests()
    abandonRecovery()
  })

  let opened = false
  /** The calculation settings of a default (settings-less) request's answer: what "defaults" means here. */
  let defaultCalculation: string | null = null
  let captureDefaults = false
  let lastAppliedSettings: EffectiveSettings | null = null
  /** Scope and set-aside context the shown result was requested with (the key of its request). */
  let lastAppliedScopeId: unknown = null
  let lastAppliedContext: unknown = null
  let defaultScopeId: string | null = null
  let resetGeneration = 0
  function calculationPart(value: EffectiveSettings | null): string | null {
    if (value === null) return null
    const { useOwnMats, allowBuying, maxBuyCopper, listingSell, listingBuy, allowDailyCrafts } = value
    return JSON.stringify([
      useOwnMats, allowBuying, maxBuyCopper, listingSell, listingBuy, allowDailyCrafts, value.expertMode ?? false
    ])
  }
  /** False while a kept-alive host is deactivated: edits made offscreen must not calculate. */
  let active = true
  /** A context change happened while inactive; the latest context is calculated once on return. */
  let dirtyWhileInactive = false
  /** Work was in flight or provisional when the host was deactivated; recalculate once on return. */
  let interruptedWhileInactive = false
  if (getCurrentInstance() !== null) {
    onDeactivated(() => {
      active = false
      // Obsolete offscreen work is abandoned: in-flight answers are rejected and recovery stops
      // polling/resubmitting. A provisional or interrupted result is calculated once on return.
      if (opened && !disposed && (isLoading.value || isRecovering.value || isProvisional.value)) {
        interruptedWhileInactive = true
      }
      supersedeRequests()
      abandonRecovery()
      isLoading.value = false
    })
    onActivated(() => {
      active = true
      if (!dirtyWhileInactive && !interruptedWhileInactive) return
      dirtyWhileInactive = false
      interruptedWhileInactive = false
      if (opened && !disposed && effectiveKey() !== 'none' && protection.state.accountId === boundAccountId) {
        void requestProfit(currentRequest())
      }
    })
  }
  /** The verified account this composable's scope/settings belong to; bound on first sight. */
  let boundAccountId: string | null = null
  /**
   * An effective change of the committed protection context (account, activation, committed IDs)
   * supersedes everything in flight and recalculates at once; the selected detail follows because it
   * is only offered while no list request is loading.
   */
  watch(
    effectiveKey,
    (key, previousKey) => {
      if (!opened || disposed) return
      if (key === 'none') {
        // Identity is not (yet) validated: drop old in-flight work, but never submit a request built
        // from the previous account's scope/settings. The workspace/account transport reconnects.
        supersedeRequests()
        abandonRecovery()
        isLoading.value = false
        return
      }
      if (!active) {
        // Persisted already; invalidate obsolete work and remember to calculate the latest context once.
        supersedeRequests()
        abandonRecovery()
        isLoading.value = false
        dirtyWhileInactive = true
        return
      }
      const account = protection.state.accountId
      boundAccountId ??= account
      if (account !== boundAccountId) {
        // Another account became current before the connection generation moved on: this workspace's
        // scope/settings are the old account's. Submit nothing; the incoming workspace calculates itself.
        supersedeRequests()
        abandonRecovery()
        isLoading.value = false
        return
      }
      // An edit of the set-aside items is a pending change like any other: it waits for Calculate.
      // Only the step from an unknown identity to a known one calculates by itself.
      if (previousKey !== 'none') return
      void requestProfit(currentRequest())
    },
    { flush: 'sync' }
  )

  const selectedScope = computed<ScopeOption | null>(
    () => scopeOptions.value.find((option) => option.id === selectedScopeId.value) ?? null
  )

  /** Everything one request is built from: scope, calculation settings (effective Expert mode) and set-aside context. */
  function requestKey(scopeId: unknown = selectedScopeId.value, form: EffectiveSettings | null = settings.value): string {
    const effective = form === null ? null
      : { ...form, expertMode: form.expertMode === true && form.useOwnMats && form.allowBuying }
    return JSON.stringify([scopeId, calculationPart(effective), effectiveKey()])
  }

  const hasPendingChanges = computed(
    () => opened && settings.value !== null && requestKey() !== calculatedKey.value
  )

  const isProvisional = computed(
    () => hasResult.value && freshness.value !== null && freshness.value.provisional
  )

  async function loadSelectorOptions(): Promise<void> {
    selectorError.value = null
    try {
      const loaded = await api.loadSelectorOptions()
      if (disposed) return
      const options = buildScopeOptions(loaded)
      scopeOptions.value = options
      // A selection the backend no longer offers falls back to its documented default entry.
      if (!options.some((option) => option.id === selectedScopeId.value)) {
        // Falling back to the default entry is not an edit: it must not light the button.
        const wasCurrent = requestKey() === calculatedKey.value
        selectedScopeId.value = defaultScopeOptionId(loaded, options)
        if (wasCurrent) calculatedKey.value = requestKey()
      }
      defaultScopeId = defaultScopeOptionId(loaded, options)
    } catch (cause) {
      selectorError.value = describeFailure(cause)
    }
  }

  /**
   * The committed protection context for the verified account, or null while it is not restored.
   * Activation is effective only with at least one committed ID or finite quantity. Every protection
   * edit is autosaved straight into the committed state, so there is no separate pending selection.
   */
  function protectionContext(): { enabled: boolean; ids: number[]; bankIds: number[]; materialIds: number[];
    bankQuantities: Record<number, number>; materialQuantities: Record<number, number>;
    bankAllocations: BankAllocation[]; characterQuantities: Record<string, Record<number, number>>;
    characterAllocations: CharacterAllocation[] } | null {
    if (protection.state.status !== 'ready' || protection.state.accountId === null) return null
    const ids = [...protection.state.committed]
    const bankQuantities = protection.quantitiesFor('bank')
    const materialQuantities = protection.quantitiesFor('materials')
    const characterQuantities = protection.characterQuantitiesFor()
    const hasFinite = Object.keys(bankQuantities).length + Object.keys(materialQuantities).length + Object.keys(characterQuantities).length > 0
    return { enabled: protection.state.activation && (ids.length > 0 || hasFinite), ids,
      bankIds: [...protection.committedFor('bank')], materialIds: [...protection.committedFor('materials')],
      bankQuantities, materialQuantities, bankAllocations: protection.allocationsFor(),
      characterQuantities, characterAllocations: protection.characterAllocationsFor() }
  }

  /** Request-relevant context: saved IDs matter only while protection is effectively enabled. */
  function effectiveKey(): string {
    const context = protectionContext()
    if (context === null) return 'none'
    return `${protection.state.accountId}|${context.enabled}|${context.enabled ? JSON.stringify([context.bankIds, context.materialIds, canonicalQuantityKey(context.bankQuantities), canonicalQuantityKey(context.materialQuantities), canonicalAllocationKey(context.bankAllocations), canonicalCharacterQuantityKey(context.characterQuantities), canonicalCharacterAllocationKey(context.characterAllocations)]) : ''}`
  }

  /** Whether an enabled-protection request was echoed back as such (order/duplicate insensitive). */
  function echoConfirms(request: CraftingProfitRequest, response: CraftingProfitResponse): boolean {
    if (request.settings?.materialProtectionEnabled !== true) return true
    const echoed = response.settings
    if (echoed?.materialProtectionEnabled !== true || !Array.isArray(echoed.protectedItemIds)) return false
    return (['protectedItemIds', 'protectedBankItemIds', 'protectedMaterialItemIds'] as const).every(field => {
      if (!Array.isArray(echoed[field])) return false
      const wanted = canonicalIds(request.settings?.[field])
      const got = canonicalIds(echoed[field])
      return wanted.length === got.length && wanted.every((id, index) => id === got[index])
    }) && (['protectedBankQuantities', 'protectedMaterialQuantities'] as const).every(field => {
      const wanted = canonicalQuantityKey(request.settings?.[field])
      // An omitted map counts as empty; an unexpected nonempty or different map is rejected.
      return (echoed[field] === undefined ? '[]' : canonicalQuantityKey(echoed[field])) === wanted
    }) && canonicalAllocationKey(request.settings?.protectedBankAllocations)
      === canonicalAllocationKey(echoed.protectedBankAllocations)
      && canonicalCharacterQuantityKey(request.settings?.protectedCharacterQuantities) === canonicalCharacterQuantityKey(echoed.protectedCharacterQuantities)
      && canonicalCharacterAllocationKey(request.settings?.protectedCharacterAllocations) === canonicalCharacterAllocationKey(echoed.protectedCharacterAllocations)
  }

  /**
   * One calculation request. `foreground` is what the user asked for and owns the loading state; a
   * background request is a recovery resubmission and must leave the displayed cached result and
   * its controls alone until its own answer arrives.
   *
   * `cycle`, where a recovery cycle owns the request, is the second correlation: an answer that
   * arrives after that cycle was abandoned — or after its budget ran out while the request was
   * still pending — is discarded instead of applied. Nothing is assumed about the backend having
   * stopped; its answer simply can no longer change what is displayed.
   */
  async function sendProfit(
    request: CraftingProfitRequest,
    foreground: boolean,
    cycle?: number
  ): Promise<RequestOutcome> {
    if (disposed) return { kind: 'superseded' }
    inflight?.abort()
    const controller = new AbortController()
    inflight = controller
    const requestId = ++newestRequestId
    const dispatchedContext = effectiveKey()
    // A recovery round recalculates what is on screen; edits stay pending until the player asks.
    const sentKey = foreground || !hasApplied() ? requestKey() : requestKey(shownScopeId(), appliedSettings.value)
    if (foreground) calculatedKey.value = sentKey
    const token = protection.beginRequest()
    if (foreground) isLoading.value = true

    try {
      const response = await api.calculateProfit(request, controller.signal)
      if (requestId !== newestRequestId) return { kind: 'superseded' }
      if (cycle !== undefined && cycle !== activeCycle) return { kind: 'superseded' }
      if (dispatchedContext !== effectiveKey()) return { kind: 'superseded' }
      if (!echoConfirms(request, response)) {
        protection.reconcile(token, null)
        return { kind: 'failed', message: PROTECTION_UNCONFIRMED }
      }
      protection.reconcile(token, response.settings)
      apply(response, sentKey)
      return { kind: 'applied', response }
    } catch (cause) {
      // An aborted request is superseded work, never an error; its protection token simply never reconciles.
      if (controller.signal.aborted) return { kind: 'superseded' }
      if (requestId !== newestRequestId) return { kind: 'superseded' }
      if (cycle !== undefined && cycle !== activeCycle) return { kind: 'superseded' }
      if (dispatchedContext !== effectiveKey()) return { kind: 'superseded' }
      return { kind: 'failed', message: describeFailure(cause) }
    } finally {
      if (inflight === controller) inflight = null
      if (foreground && requestId === newestRequestId) isLoading.value = false
    }
  }

  /** A request the user asked for: it abandons any recovery cycle belonging to the old context. */
  async function requestProfit(request: CraftingProfitRequest): Promise<void> {
    abandonRecovery()
    recoveryFailure.value = null
    requestError.value = null

    const outcome = await sendProfit(request, true)
    if (outcome.kind === 'superseded') return

    if (outcome.kind === 'failed') {
      requestError.value = outcome.message
      // Cleared rather than kept: an earlier selection's rows are not this selection's answer.
      rows.value = []
      hasResult.value = false
      isPending.value = false
      freshness.value = null
      return
    }

    startRecoveryIfNeeded(outcome.response)
  }

  function apply(response: CraftingProfitResponse, sentKey: string): void {
    freshness.value = response.freshness ?? null
    effectiveScope.value = response.scope
    // A disabled Expert mode is not sent, so the backend echoes it off: keep the stored choice.
    const keepExpert = settings.value?.expertMode === true && response.settings.expertMode !== true
      && !(response.settings.useOwnMats && response.settings.allowBuying)
    const echoed = keepExpert ? { ...response.settings, expertMode: true } : response.settings
    appliedSettings.value = echoed
    // The echo fills the form only while the form still is what was sent (or empty, on the first
    // answer): edits made while the request ran stay pending instead of being overwritten.
    if (settings.value === null || requestKey() === sentKey) {
      settings.value = echoed
      // The backend's normalisation of the echo is not a user edit, but a scope picked while the
      // first request ran was not calculated: keep the scope that was sent.
      const sentScope: unknown = JSON.parse(calculatedKey.value ?? sentKey)[0]
      calculatedKey.value = JSON.stringify([sentScope, ...JSON.parse(requestKey()).slice(1)])
    }
    lastAppliedSettings = response.settings
    const [appliedScope, , appliedContext]: unknown[] = JSON.parse(sentKey)
    lastAppliedScopeId = appliedScope
    lastAppliedContext = appliedContext
    if (captureDefaults) {
      defaultCalculation = calculationPart(response.settings)
      captureDefaults = false
    }

    // A pending answer has no usable inputs behind it. Nothing is invented from it: no row, no
    // count and no empty result that would read as "nothing is craftable".
    if (response.status === PROFIT_STATUS_PENDING || response.rows === null) {
      rows.value = []
      hasResult.value = false
      isPending.value = true
      return
    }

    rows.value = response.rows
    hasResult.value = true
    isPending.value = false
  }

  function abandonRecovery(): void {
    activeCycle += 1
    isRecovering.value = false
  }

  function startRecoveryIfNeeded(response: CraftingProfitResponse): void {
    if (response.freshness === null || response.freshness === undefined) return
    if (!response.freshness.provisional) return
    // Not awaited: the provisional result is already on screen and recovery runs behind it.
    void runRecovery()
  }

  /**
   * One bounded recovery cycle. The deadline is taken once, here, and covers everything the cycle
   * does — polling, following successive tasks and recalculating — so admitting further work never
   * extends it (AC4).
   *
   * It is enforced two ways, because one of them is not enough. The checks between awaits end the
   * cycle promptly once a request answered; the alarm ends it while one has not, which is the only
   * thing that bounds a task-status read or a recalculation that never answers at all.
   *
   * `resubmitFirst` is the explicit-retry entry: its own calculation request is the cycle's first
   * step rather than something that happens before the budget starts.
   */
  function runRecovery(resubmitFirst = false): Promise<void> {
    const cycle = ++activeCycle
    const deadlineAt = now() + RECOVERY_BUDGET_MS
    isRecovering.value = true
    recoveryFailure.value = null

    let settled = false
    const budget = alarm(RECOVERY_BUDGET_MS)
    void budget.expired.then(() => {
      if (!settled) expire(cycle)
    })

    return recover(cycle, deadlineAt, resubmitFirst).finally(() => {
      settled = true
      budget.cancel()
      if (cycle === activeCycle) {
        isRecovering.value = false
        if (recoveryFailure.value === null) reportSucceeded()
      }
    })
  }

  /**
   * The budget ran out while the cycle was still waiting for an answer. The animation stops, the
   * reason and its retry appear and the rows on screen stay — and the cycle is abandoned, so
   * whatever it is still awaiting can no longer write into the page when it eventually answers.
   * Nothing is cancelled in the backend and nothing assumes it was.
   */
  function expire(cycle: number): void {
    if (cycle !== activeCycle) return
    recoveryFailure.value = RECOVERY_TIMED_OUT
    abandonRecovery()
  }

  async function recover(cycle: number, deadlineAt: number, resubmitFirst: boolean): Promise<void> {
    /**
     * The first round acts at once — the result on screen is already stale and the work is already
     * admitted. Every later round waits one interval first, which is what bounds the request rate:
     * a backend that keeps admitting fresh work, or answers a task as finished immediately while
     * its sources stay stale, would otherwise turn recovery into an unpaced resubmission loop. The
     * wait is inside the same budget, so pacing cannot extend the five minutes either.
     */
    let firstRound = true
    // One keyed admission per cycle: a backend that keeps reporting the need cannot loop it.
    let keyedAdmitted = false

    if (resubmitFirst) {
      const asked = await sendProfit(shownRequest(), false, cycle)
      if (asked.kind === 'superseded') return
      if (asked.kind === 'failed') return stop(cycle, asked.message)
    }

    while (true) {
      if (cycle !== activeCycle) return

      const envelope = freshness.value
      // Only a calculation for the current context that the backend itself reports as final ends
      // recovery. A succeeded task never does.
      if (envelope === null || !envelope.provisional) return

      if (now() >= deadlineAt) return stop(cycle, RECOVERY_TIMED_OUT)

      if (!firstRound) {
        const waited = await tick(cycle, deadlineAt)
        if (waited === 'abandoned') return
        if (waited === 'expired') return stop(cycle, RECOVERY_TIMED_OUT)
      }
      firstRound = false

      const followable = envelope.outstandingWork.filter(isFollowable)

      if (needsKeyedRefresh(envelope)) {
        if (keyedAdmitted) return stop(cycle, firstFailureOf(envelope) ?? RECOVERY_REFRESH_UNAVAILABLE)
        keyedAdmitted = true
        if (refresh.startAccountRefresh === undefined || !(refresh.hasKey?.() ?? false)) {
          return stop(cycle, RECOVERY_KEY_NEEDED)
        }
        let accepted: SyncTaskAccepted
        try {
          accepted = await refresh.startAccountRefresh()
        } catch (cause) {
          if (cycle !== activeCycle) return
          return stop(cycle, `${RECOVERY_REFRESH_UNAVAILABLE} (${describeFailure(cause)})`)
        }
        if (cycle !== activeCycle) return
        if (accepted.coversRequest === false) return stop(cycle, RECOVERY_REFRESH_NOT_COVERED)
        followable.push({
          kind: 'ACCOUNT',
          sources: [],
          taskId: accepted.taskId,
          taskState: null,
          taskStatusUrl: accepted.statusUrl,
          reuse: accepted.admission ?? null
        })
      } else if (followable.length === 0) {
        const reported = firstFailureOf(envelope)
        if (reported !== null) return stop(cycle, reported)
        if (envelope.outstandingWork.some((work) => work.taskState === 'UNKNOWN')) {
          return stop(cycle, RECOVERY_TASK_UNKNOWN)
        }
        if (envelope.outstandingWork.length === 0) return stop(cycle, RECOVERY_NOTHING_ADMITTED)

        // Work is outstanding but has no task to follow yet — another entry point holds the
        // mechanism. There is nothing to poll, so this round falls through to asking the
        // calculation again; the next round's wait is what keeps that paced.
      }

      for (const work of followable) {
        const outcome = await awaitTask(cycle, work, deadlineAt)
        if (outcome.kind === 'abandoned') return
        if (outcome.kind === 'expired') return stop(cycle, RECOVERY_TIMED_OUT)
        if (outcome.kind === 'failed') return stop(cycle, outcome.message)
      }

      if (cycle !== activeCycle) return

      // Task success is not evidence that the required sources are fresh: ask again with the
      // settings currently in effect and let the backend's own checks decide.
      const resubmitted = await sendProfit(shownRequest(), false, cycle)
      if (resubmitted.kind === 'superseded') return
      if (resubmitted.kind === 'failed') return stop(cycle, resubmitted.message)
    }
  }

  async function awaitTask(
    cycle: number,
    work: OutstandingRefresh,
    deadlineAt: number
  ): Promise<TaskOutcome> {
    const statusUrl = work.taskStatusUrl
    if (statusUrl === null) return { kind: 'succeeded' }

    while (true) {
      if (cycle !== activeCycle) return { kind: 'abandoned' }
      if (now() >= deadlineAt) return { kind: 'expired' }

      let status: SyncTaskStatus
      try {
        status = await refresh.readTaskStatus(statusUrl)
      } catch (cause) {
        return { kind: 'failed', message: describeFailure(cause) }
      }

      if (cycle !== activeCycle) return { kind: 'abandoned' }
      if (status.state === 'SUCCEEDED') return { kind: 'succeeded' }
      if (status.state === 'FAILED') {
        const failure = status.failure
        return {
          kind: 'failed',
          message:
            failure === null || failure === undefined
              ? 'The refresh task failed.'
              : `${failure.error}: ${failure.message}`
        }
      }

      const waited = await tick(cycle, deadlineAt)
      if (waited === 'abandoned') return { kind: 'abandoned' }
      if (waited === 'expired') return { kind: 'expired' }
    }
  }

  async function tick(cycle: number, deadlineAt: number): Promise<Tick> {
    await sleep(RECOVERY_POLL_INTERVAL_MS)
    if (cycle !== activeCycle) return 'abandoned'
    return now() < deadlineAt ? 'continue' : 'expired'
  }

  /**
   * Ends recovery without touching the result on screen: the last usable rows stay, the animation
   * stops, and the reason is offered with a retry.
   */
  function stop(cycle: number, message: string): void {
    if (cycle !== activeCycle) return
    recoveryFailure.value = message
  }

  /** A scope-less first request asked for the backend default: that is the default entry. */
  function shownScopeId(): unknown {
    return lastAppliedScopeId ?? defaultScopeId
  }

  function hasApplied(): boolean {
    return appliedSettings.value !== null
  }

  /** The request a recovery round sends: the last applied scope and settings, not the pending edits. */
  function shownRequest(): CraftingProfitRequest {
    if (!hasApplied()) return currentRequest()
    const scope = scopeOptions.value.find((option) => option.id === shownScopeId()) ?? null
    return currentRequest(scope, appliedSettings.value)
  }

  /** The current selection as a request body; omitted parts ask the backend for its own defaults. */
  function currentRequest(
    scope: ScopeOption | null = selectedScope.value,
    form: EffectiveSettings | null = settings.value
  ): CraftingProfitRequest {
    const request: CraftingProfitRequest = {}
    if (scope !== null) request.scope = scope.request
    const context = protectionContext()
    if (form !== null) {
      request.settings = { ...form }
      // Profit is ordinary crafting only: never send the retired Forge flag, even from stale echoes.
      delete request.settings.allowMysticForge
      // A disabled Expert mode keeps its stored choice but is never sent, so it costs no cache miss.
      // Off is the backend default, so only an effective Expert mode is sent.
      if (form.expertMode && form.useOwnMats && form.allowBuying) {
        request.settings.expertMode = true
      } else {
        delete request.settings.expertMode
      }
      if (context !== null) {
        request.settings.materialProtectionEnabled = context.enabled
        request.settings.protectedItemIds = []
        request.settings.protectedBankItemIds = context.bankIds
        request.settings.protectedMaterialItemIds = context.materialIds
        request.settings.protectedBankQuantities = { ...context.bankQuantities }
        request.settings.protectedMaterialQuantities = { ...context.materialQuantities }
        request.settings.protectedBankAllocations = context.bankAllocations.map(row => ({ ...row }))
        request.settings.protectedCharacterQuantities = Object.fromEntries(Object.entries(context.characterQuantities).map(([name, map]) => [name, { ...map }]))
        request.settings.protectedCharacterAllocations = context.characterAllocations.map(row => ({ ...row }))
      } else {
        delete request.settings.materialProtectionEnabled
        delete request.settings.protectedItemIds
        delete request.settings.protectedBankItemIds
        delete request.settings.protectedMaterialItemIds
        delete request.settings.protectedBankQuantities
        delete request.settings.protectedMaterialQuantities
        delete request.settings.protectedBankAllocations
        delete request.settings.protectedCharacterQuantities
        delete request.settings.protectedCharacterAllocations
      }
    } else if (context !== null && context.enabled) {
      // Backend defaults for everything else; only the committed protection and Forge flag are supplied.
      request.settings = { materialProtectionEnabled: context.enabled, protectedItemIds: [],
        protectedBankItemIds: context.bankIds, protectedMaterialItemIds: context.materialIds,
        protectedBankQuantities: { ...context.bankQuantities }, protectedMaterialQuantities: { ...context.materialQuantities },
        protectedBankAllocations: context.bankAllocations.map(row => ({ ...row })),
        protectedCharacterQuantities: Object.fromEntries(Object.entries(context.characterQuantities).map(([name, map]) => [name, { ...map }])),
        protectedCharacterAllocations: context.characterAllocations.map(row => ({ ...row })) }
    }
    return request
  }

  return {
    scopeOptions: computed(() => scopeOptions.value),
    selectedScopeId,
    settings,
    appliedSettings,
    hasPendingChanges,
    rows,
    effectiveScope,
    isLoading,
    hasResult,
    requestError,
    selectorError,
    freshness,
    isPending,
    isProvisional,
    isRecovering,
    recoveryFailure,

    /**
     * Opening the screen loads the selector facts and asks for the backend's default calculation.
     * The two run together so a selector failure still leaves a usable default result, and the
     * first request omits the ordinary scope and settings defaults — the defaults applied are the
     * backend's. It can still carry the saved enabled-protection fields from `currentRequest()`.
     */
    async open(): Promise<void> {
      opened = true
      captureDefaults = settings.value === null
      boundAccountId = protection.state.accountId
      await Promise.all([loadSelectorOptions(), requestProfit(currentRequest())])
    },

    /** Manual reload. Keeps the current scope and settings; search and sort are not touched. */
    async reload(): Promise<void> {
      await loadSelectorOptions()
      await requestProfit(currentRequest())
    },

    selectScope(scopeOptionId: string): void {
      selectedScopeId.value = scopeOptionId
    },

    async calculate(): Promise<void> {
      // Same rule as the button: nothing to calculate, or a calculation is already running.
      if (!hasPendingChanges.value || isLoading.value) return
      await requestProfit(currentRequest())
    },

    async resetToDefaults(): Promise<void> {
      const alreadyDefault = opened && hasResult.value && defaultCalculation !== null
        && calculationPart(lastAppliedSettings) === defaultCalculation
        && !isLoading.value && !interruptedWhileInactive && !dirtyWhileInactive
        && (lastAppliedScopeId === null || lastAppliedScopeId === defaultScopeId)
        && lastAppliedContext === effectiveKey()
      settings.value = null
      selectedScopeId.value = null
      // The arrival's single default calculation replaces any pending reactivation recalculation.
      dirtyWhileInactive = false
      interruptedWhileInactive = false
      if (!opened) return
      const generation = ++resetGeneration
      // Re-read the selector so the default scope entry is selected again; the request omits scope and settings.
      await loadSelectorOptions()
      if (disposed || generation !== resetGeneration) return
      if (alreadyDefault) {
        // The shown result already is the default calculation: reuse it, only the search changes.
        settings.value = lastAppliedSettings
        calculatedKey.value = requestKey()
        return
      }
      if (!active) {
        // Left the page meanwhile: calculate once on the next activation, never offscreen.
        dirtyWhileInactive = true
        return
      }
      captureDefaults = defaultCalculation === null
      await requestProfit(currentRequest())
    },

    applySettings(next: EffectiveSettings): void {
      settings.value = next
    },

    /**
     * An explicit retry after recovery stopped: one new bounded cycle whose first step asks for the
     * calculation again, which is what makes the backend recheck its own freshness and admit what
     * is still needed. The retry's own request is inside the new budget, so a recalculation that
     * never answers ends the same bounded way instead of leaving the page waiting silently. It
     * starts no refresh itself; the cycle admits at most one explicit keyed account refresh, and
     * only when the backend answers with a credential-needed signal and a key is retained. It
     * assumes nothing about whether earlier work was cancelled.
     */
    async retryRefresh(): Promise<void> {
      abandonRecovery()
      await runRecovery(true)
    }
  }
}

/**
 * Whether this outstanding work names a task whose status resource can be read. A task the backend
 * reports as `UNKNOWN`, or work it admitted without a task at all, is not something to poll.
 */
function isFollowable(work: OutstandingRefresh): boolean {
  return work.taskStatusUrl !== null && work.taskState !== 'UNKNOWN' && work.taskState !== 'NONE'
}

/** The keyless read reported an account refresh it could not admit without a key. */
function needsKeyedRefresh(envelope: CalculationFreshness): boolean {
  return envelope.failures.some((failure) => failure.kind === 'ACCOUNT' && failure.code === CREDENTIAL_REQUIRED)
}

/** The backend's own bounded recovery item, where it supplied one. */
function firstFailureOf(envelope: CalculationFreshness): string | null {
  const failure = envelope.failures.at(0)
  return failure === undefined ? null : `${failure.code}: ${failure.message}`
}

function describeFailure(cause: unknown): string {
  if (cause instanceof ApiRequestError) return `${cause.code}: ${cause.message}`
  return cause instanceof Error ? cause.message : String(cause)
}
