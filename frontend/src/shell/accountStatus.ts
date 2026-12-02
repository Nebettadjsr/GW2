import { computed, getCurrentInstance, getCurrentScope, onActivated, onDeactivated, onScopeDispose, reactive, watch, type Ref } from 'vue'
import { connection } from '@/api/accountSession'
import type { SharedSyncOperations } from '@/sync/provideSyncOperations'

/**
 * The status of the player's account as the account icon in the top navigation shows it:
 * `none` without a key, `current` when account data is up to date, `running` while a refresh runs
 * and `problem` for an invalid or unreachable key or a failed refresh.
 */
export type AccountStatus = 'none' | 'current' | 'running' | 'problem'

/** Screens' automatic refreshes report here, so the icon reflects the shared refresh state. */
const activity = reactive(new Map<symbol, { updating: boolean; failed: boolean }>())

/** Counts successful refreshes; a failure older than the latest success is replaced and no longer shown. */
let successes = 0

interface RefreshRegistration {
  /** Withdraws the contribution for good. */
  stop: () => void
  /** Withdraws the contribution while the page is cached but not shown. */
  suspend: () => void
  /** Contributes again with what is still current: a running refresh or a failure no success replaced. */
  resume: () => void
}

function registerRefresh(updating: Ref<boolean>, failed: Ref<boolean>): RefreshRegistration {
  const id = Symbol('refresh')
  let failedAt = successes
  let wasUpdating = updating.value
  const current = () => ({ updating: updating.value, failed: failed.value && failedAt === successes })
  activity.set(id, current())
  const stop = watch([updating, failed], ([u, f]) => {
    if (f) failedAt = successes
    if (wasUpdating && !u && !f) {
      successes += 1
      // A later successful refresh of the same account data replaces failures reported elsewhere.
      for (const [other, entry] of activity) if (other !== id) entry.failed = false
    }
    wasUpdating = u
    // A suspended page keeps tracking its state but stays out of the shared status.
    if (activity.has(id)) activity.set(id, current())
  }, { flush: 'sync' })
  return {
    stop: () => { stop(); activity.delete(id) },
    suspend: () => { activity.delete(id) },
    resume: () => { activity.set(id, current()) }
  }
}

/** Registers one automatic refresh; returns the function that withdraws it again. */
export function registerRefreshActivity(updating: Ref<boolean>, failed: Ref<boolean>): () => void {
  return registerRefresh(updating, failed).stop
}

/**
 * Reports a page's own account-data refresh (Discovery inputs, Ecto Luck, crafting bootstrap, Profit
 * recovery) to the shared status. The activity ends with the calling scope; inside a cached
 * (KeepAlive) component it is also withdrawn on deactivation and restored on activation while it is
 * still current, so leaving the page returns the icon to what the shell itself tracks.
 */
export function useRefreshActivity(updating: Ref<boolean>, failed: Ref<boolean>): void {
  const registration = registerRefresh(updating, failed)
  if (getCurrentInstance()) {
    onDeactivated(registration.suspend)
    onActivated(registration.resume)
  }
  if (getCurrentScope()) onScopeDispose(registration.stop)
}

export const ACCOUNT_STATUS_TEXT: Readonly<Record<AccountStatus, string>> = {
  none: '',
  current: 'account data is current',
  running: 'refreshing account data',
  problem: 'there is a problem with the account'
}

/** Derives the icon status from the connection and the shared synchronization state. */
export function useAccountStatus(sync: SharedSyncOperations) {
  const status = computed<AccountStatus>(() => {
    if (connection.phase === 'unavailable') return 'problem'
    if (connection.phase === 'disconnected') return connection.error !== null && connection.errorIsDefinitive ? 'problem' : 'none'
    if (connection.phase !== 'connected') return 'running'
    const refreshes = [...activity.values()]
    // Every task the shell tracks counts, so leaving a page cannot hide its running or failed refresh.
    if (sync.operations.some((operation) => operation.isBusy) || refreshes.some((refresh) => refresh.updating)) return 'running'
    if (refreshes.some((refresh) => refresh.failed)) return 'problem'
    if (sync.operations.some((operation) => operation.submissionError !== null || operation.lookupError !== null || operation.status?.state === 'FAILED')) return 'problem'
    return 'current'
  })
  const name = computed(() => connection.accountName)
  return { status, name }
}
