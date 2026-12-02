import { computed, getCurrentScope, onScopeDispose, reactive, watch, type Ref } from 'vue'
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

/** Registers one automatic refresh; returns the function that withdraws it again. */
export function registerRefreshActivity(updating: Ref<boolean>, failed: Ref<boolean>): () => void {
  const id = Symbol('refresh')
  activity.set(id, { updating: updating.value, failed: failed.value })
  const stop = watch([updating, failed], ([u, f]) => { activity.set(id, { updating: u, failed: f }) }, { flush: 'sync' })
  return () => { stop(); activity.delete(id) }
}

/**
 * Reports a page's own account-data refresh (Discovery inputs, Ecto Luck, crafting bootstrap, Profit
 * recovery) to the shared status. The activity ends with the calling scope, so leaving the page
 * returns the icon to what the shell itself tracks.
 */
export function useRefreshActivity(updating: Ref<boolean>, failed: Ref<boolean>): void {
  const unregister = registerRefreshActivity(updating, failed)
  if (getCurrentScope()) onScopeDispose(unregister)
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
