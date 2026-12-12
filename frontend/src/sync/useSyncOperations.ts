/**
 * Trigger and task-tracking state for the backend synchronization operations
 * (`ARCHITECTURE.md` 6, `DOMAIN_SPEC.md`).
 *
 * It orchestrates nothing: a trigger is one POST, and everything afterwards is read from the task
 * status the backend reports. No sequence, ordering, item selection or outcome is decided here, and
 * no progress is invented — the backend reports lifecycle states, not steps or counts.
 *
 * One instance is created by the application shell (`provideSyncOperations`), not by the screen that
 * renders it: opening another application area therefore keeps an unfinished task tracked, without a
 * second trigger and without a second polling loop. The timers are cleared when that owning scope is
 * disposed — the tracking really going away — which for the shell means the application unmounting.
 * Nothing is persisted, so a browser reload starts with no tracked task at all.
 */
import { onScopeDispose, reactive, watch } from 'vue'
import { connection } from '@/api/accountSession'
import { API_BASE_PATH, ApiRequestError, UNREACHABLE_CODE } from '@/api/http'
import { syncApi, type SyncApi } from '@/api/syncApi'
import type { SyncTaskAccepted, SyncTaskStatus } from '@/api/types'
import { SYNC_OPERATIONS, type SyncOperation, type SyncOperationKey } from './operations'

/** Delay between two status lookups of the same task. */
export const STATUS_POLL_INTERVAL_MS = 3_000

/**
 * Upper bound on the status lookups one tracked task gets; 600 at the interval above is half an
 * hour. A task this client never sees finish is not a reason to keep asking forever, and reaching
 * the bound reports an outcome that could not be established here — never a result.
 */
export const MAX_STATUS_POLLS = 600

/**
 * How often one trigger may follow "a narrower earlier run is active" before giving up. A 202 with
 * `coversRequest: false` names a task that does not refresh everything requested: its success is
 * waited for, then the original request is repeated — never reported as this request's success.
 */
export const MAX_COVER_RETRIES = 3

const TERMINAL_STATES: readonly string[] = ['SUCCEEDED', 'FAILED']

/** What the panel renders for one operation. Every lifecycle fact comes from `status`. */
export interface SyncOperationView {
  readonly key: SyncOperationKey
  readonly label: string
  /** The trigger request is in flight; the backend has not accepted or refused it yet. */
  isSubmitting: boolean
  /** A task of this operation is tracked and has not reached a terminal state here. */
  isTracking: boolean
  readonly isBusy: boolean
  taskId: string | null
  /** The last status body read for `taskId`. */
  status: SyncTaskStatus | null
  /** The trigger was refused or never answered, so no task of this client's is running. */
  submissionError: string | null
  /** Backend error code / HTTP status of a refused trigger, when it answered. */
  submissionCode: string | null
  submissionStatus: number | null
  /** The trigger failed in transport: whether the backend admitted it is unknown. */
  isAdmissionUnknown: boolean
  /** The status lookup failed — distinct from a task that ran and failed. */
  lookupError: string | null
  /** HTTP status of a failed status lookup, when the backend answered. */
  lookupStatus: number | null
  /** The backend cannot resolve the identifier, so asking it again cannot establish the outcome. */
  isTaskUnresolvable: boolean
  readonly canRetryStatus: boolean
}

export interface SyncOperationsState {
  operations: readonly SyncOperationView[]
  trigger(key: SyncOperationKey): Promise<void>
  retryStatus(key: SyncOperationKey): Promise<void>
  /**
   * Adopts a task the backend already started (for example at session start) as if this operation had
   * been triggered here: no POST, only the status lookups. A busy operation, or one that already
   * tracked this task, is left alone.
   */
  follow(key: SyncOperationKey, taskId: string): void
  /** Forgets every owner-only task: stops lookups and discards late answers. */
  resetOwnerOperations(): void
}

interface OperationRuntime {
  readonly operation: SyncOperation
  readonly view: SyncOperationView
  /** Identifies the tracked task; an answer carrying a superseded token is discarded. */
  token: number
  timer: ReturnType<typeof setTimeout> | null
  statusUrl: string | null
  remainingPolls: number
  /** The tracked task is a narrower run; the original request must be repeated after it ends. */
  awaitingCover: boolean
  coverRetriesLeft: number
}

export function useSyncOperations(api: SyncApi = syncApi): SyncOperationsState {
  const runtimes: OperationRuntime[] = SYNC_OPERATIONS.map((operation) => ({
    operation,
    view: createView(operation),
    token: 0,
    timer: null,
    statusUrl: null,
    remainingPolls: 0,
    awaitingCover: false,
    coverRetriesLeft: MAX_COVER_RETRIES
  }))
  let isDisposed = false

  /**
   * Submits one operation. A click while this operation is submitting or still tracking an
   * unfinished task of its own is ignored; the other operations stay independently triggerable,
   * exactly as the backend's per-key admission rule allows.
   */
  async function trigger(key: SyncOperationKey): Promise<void> {
    const runtime = runtimeOf(key)
    if (runtime.view.isBusy) return

    stopPolling(runtime)
    // Any still-pending answer belonging to the previous task of this operation is now stale.
    const token = ++runtime.token
    clearOutcome(runtime)
    runtime.view.isSubmitting = true

    try {
      const accepted = await runtime.operation.submit(api)
      if (isStale(runtime, token)) return
      runtime.coverRetriesLeft = MAX_COVER_RETRIES
      track(runtime, accepted, token)
    } catch (cause) {
      if (isStale(runtime, token)) return
      recordSubmissionFailure(runtime, cause)
      // A trigger that never got an answer may or may not have been admitted. This client never
      // resubmits on its own; a further run stays a deliberate decision of the user's.
    } finally {
      if (token === runtime.token) runtime.view.isSubmitting = false
    }
  }

  function follow(key: SyncOperationKey, taskId: string): void {
    const runtime = runtimeOf(key)
    if (runtime.view.isBusy || runtime.view.taskId === taskId) return
    stopPolling(runtime)
    const token = ++runtime.token
    clearOutcome(runtime)
    runtime.coverRetriesLeft = MAX_COVER_RETRIES
    track(runtime, {
      taskId,
      operation: key,
      statusUrl: `${API_BASE_PATH}/sync/tasks/${encodeURIComponent(taskId)}`
    }, token)
  }

  /** Looks the tracked task up again. The trigger is never repeated — the task already exists. */
  async function retryStatus(key: SyncOperationKey): Promise<void> {
    const runtime = runtimeOf(key)
    if (!runtime.view.canRetryStatus) return

    runtime.view.lookupError = null
    runtime.view.isTracking = true
    runtime.remainingPolls = MAX_STATUS_POLLS
    await readStatus(runtime, runtime.token)
  }

  function recordSubmissionFailure(runtime: OperationRuntime, cause: unknown): void {
    runtime.view.submissionError = describeFailure(cause)
    runtime.view.isAdmissionUnknown = isTransportFailure(cause)
    if (cause instanceof ApiRequestError) {
      runtime.view.submissionCode = cause.code
      runtime.view.submissionStatus = cause.status
    }
  }

  function track(runtime: OperationRuntime, accepted: SyncTaskAccepted, token: number): void {
    if (runtime.operation.ownerOnly === true &&
        (accepted.operation !== runtime.operation.key || accepted.coversRequest === false)) {
      // A different or narrower task is not this full operation, and is neither followed nor repeated.
      runtime.view.submissionError = NOT_THE_REQUESTED_OPERATION
      return
    }
    runtime.view.taskId = accepted.taskId
    runtime.view.isTracking = true
    runtime.statusUrl = accepted.statusUrl
    runtime.awaitingCover = accepted.coversRequest === false
    runtime.remainingPolls = MAX_STATUS_POLLS
    void readStatus(runtime, token)
  }

  async function readStatus(runtime: OperationRuntime, token: number): Promise<void> {
    const statusUrl = runtime.statusUrl
    if (statusUrl === null) return
    if (runtime.remainingPolls <= 0) {
      stopTracking(runtime, boundReachedMessage(), false)
      return
    }
    runtime.remainingPolls -= 1

    try {
      const status = await api.readTaskStatus(statusUrl)
      if (isStale(runtime, token)) return
      if (runtime.operation.ownerOnly === true && status.operation !== runtime.operation.key) {
        stopTracking(runtime, NOT_THE_REQUESTED_OPERATION, true)
        return
      }
      runtime.view.status = status
      runtime.view.lookupError = null
      if (TERMINAL_STATES.includes(status.state)) {
        if (runtime.awaitingCover) {
          await repeatRequest(runtime, token)
          return
        }
        runtime.view.isTracking = false
        return
      }
      // Scheduled only now that this lookup answered, so two status requests never overlap.
      runtime.timer = setTimeout(() => void readStatus(runtime, token), STATUS_POLL_INTERVAL_MS)
    } catch (cause) {
      if (isStale(runtime, token)) return
      stopTracking(runtime, describeFailure(cause), isUnresolvableTask(cause))
      runtime.view.lookupStatus = cause instanceof ApiRequestError ? cause.status : null
    }
  }

  /** The narrower run ended; submit the original request again, within the retry bound. */
  async function repeatRequest(runtime: OperationRuntime, token: number): Promise<void> {
    if (runtime.coverRetriesLeft <= 0) {
      stopTracking(runtime, COVER_BOUND_MESSAGE, false)
      return
    }
    runtime.coverRetriesLeft -= 1
    runtime.awaitingCover = false
    try {
      const accepted = await runtime.operation.submit(api)
      if (isStale(runtime, token)) return
      runtime.view.status = null
      track(runtime, accepted, token)
    } catch (cause) {
      if (isStale(runtime, token)) return
      runtime.view.isTracking = false
      recordSubmissionFailure(runtime, cause)
    }
  }

  function stopTracking(runtime: OperationRuntime, lookupError: string, isUnresolvable: boolean): void {
    stopPolling(runtime)
    runtime.view.isTracking = false
    runtime.view.lookupError = lookupError
    runtime.view.isTaskUnresolvable = isUnresolvable
  }

  function stopPolling(runtime: OperationRuntime): void {
    if (runtime.timer === null) return
    clearTimeout(runtime.timer)
    runtime.timer = null
  }

  function clearOutcome(runtime: OperationRuntime): void {
    runtime.statusUrl = null
    runtime.view.taskId = null
    runtime.view.status = null
    runtime.view.submissionError = null
    runtime.view.submissionCode = null
    runtime.view.submissionStatus = null
    runtime.view.isAdmissionUnknown = false
    runtime.view.lookupError = null
    runtime.view.lookupStatus = null
    runtime.view.isTaskUnresolvable = false
  }

  /** True once the owning UI is gone, or once this answer belongs to a task no longer tracked. */
  function isStale(runtime: OperationRuntime, token: number): boolean {
    return isDisposed || token !== runtime.token
  }

  function runtimeOf(key: SyncOperationKey): OperationRuntime {
    const runtime = runtimes.find((candidate) => candidate.operation.key === key)
    if (runtime === undefined) throw new Error(`Unknown synchronization operation: ${key}`)
    return runtime
  }

  function resetOwnerOperations(): void {
    for (const runtime of runtimes) {
      if (runtime.operation.ownerOnly !== true) continue
      stopPolling(runtime)
      runtime.token += 1
      runtime.awaitingCover = false
      clearOutcome(runtime)
      runtime.view.isSubmitting = false
      runtime.view.isTracking = false
    }
  }

  // Owner presentation belongs to one connected account generation; nothing survives a change.
  watch(() => [connection.generation, connection.phase, connection.leaseVersion], resetOwnerOperations)

  onScopeDispose(() => {
    isDisposed = true
    runtimes.forEach((runtime) => stopPolling(runtime))
  })

  return {
    operations: runtimes.map((runtime) => runtime.view),
    trigger,
    retryStatus,
    follow,
    resetOwnerOperations
  }
}

function createView(operation: SyncOperation): SyncOperationView {
  return reactive({
    key: operation.key,
    label: operation.label,
    isSubmitting: false,
    isTracking: false,
    taskId: null as string | null,
    status: null as SyncTaskStatus | null,
    submissionError: null as string | null,
    submissionCode: null as string | null,
    submissionStatus: null as number | null,
    isAdmissionUnknown: false,
    lookupError: null as string | null,
    lookupStatus: null as number | null,
    isTaskUnresolvable: false,

    get isBusy(): boolean {
      return this.isSubmitting || this.isTracking
    },

    /** Retrying a lookup the backend answered with "unknown task" cannot establish anything. */
    get canRetryStatus(): boolean {
      return this.lookupError !== null && !this.isTaskUnresolvable && !this.isTracking
    }
  })
}

const NOT_THE_REQUESTED_OPERATION =
  'The backend did not report this full operation, so it is not shown as completing it.'

const COVER_BOUND_MESSAGE =
  'A smaller refresh kept running, so the requested full refresh did not start. Try again in a moment.'

function boundReachedMessage(): string {
  return `This client stopped polling after ${MAX_STATUS_POLLS} status lookups.`
}

function isUnresolvableTask(cause: unknown): boolean {
  return cause instanceof ApiRequestError && cause.status === 404
}

function isTransportFailure(cause: unknown): boolean {
  return cause instanceof ApiRequestError && cause.code === UNREACHABLE_CODE
}

function describeFailure(cause: unknown): string {
  if (cause instanceof ApiRequestError) return `${cause.code}: ${cause.message}`
  return cause instanceof Error ? cause.message : String(cause)
}
