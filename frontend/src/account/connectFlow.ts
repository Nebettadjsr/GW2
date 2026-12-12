import { reactive } from 'vue'
import { connection } from '@/api/accountSession'
import { getAccountMaxAgeMs } from '@/api/http'

/**
 * What an explicit Connect press shows: a dialog while the key is checked, the welcome for a new
 * player, or a short "welcome back" toast for a returning one. It lives outside the account
 * workspace, which a connect attempt re-creates, and is rendered by `ConnectFlow.vue` in the app
 * root. Only `submitDraft` begins it; a restore at page load, a lease renewal or a stale-context
 * recovery never does, whatever their answers say.
 */
export const TOAST_MS = 4_000

export type ConnectStage = 'closed' | 'checking' | 'welcome'

export const connectFlow = reactive({
  stage: 'closed' as ConnectStage,
  accountName: null as string | null,
  /** The backend started or joined an account refresh for this visit. */
  refreshing: false,
  /** After closing, focus the key input (a refused key) instead of the page heading. */
  focusInput: false,
  toast: null as string | null
})

let toastTimer: ReturnType<typeof setTimeout> | undefined

export function beginChecking(): void {
  dismissToast()
  connectFlow.stage = 'checking'
  connectFlow.focusInput = false
}

export function closeDialog(): void {
  connectFlow.stage = 'closed'
}

export function dismissToast(): void {
  clearTimeout(toastTimer)
  connectFlow.toast = null
}

/** Applies the session answer of the explicit attempt that began the flow. */
export function finishChecking(accepted: boolean): void {
  if (!accepted) {
    connectFlow.focusInput = true
    closeDialog()
    return
  }
  const refreshing = connection.refreshTask !== null
  if (connection.visitor === 'NEW') {
    connectFlow.accountName = connection.accountName
    connectFlow.refreshing = refreshing
    connectFlow.stage = 'welcome'
  } else if (connection.visitor === 'RETURNING_FRESH' || connection.visitor === 'RETURNING_STALE') {
    closeDialog()
    const name = connection.accountName
    connectFlow.toast = `Welcome back${name === null ? '' : `, ${name}`}${refreshing ? ' · updating your data' : ''}`
    toastTimer = setTimeout(dismissToast, TOAST_MS)
  } else {
    closeDialog()
  }
}

/** The configured max-age in whole minutes, or null while it is not known. */
export function maxAgeMinutes(): number | null {
  const ms = getAccountMaxAgeMs()
  return ms === null ? null : Math.max(1, Math.round(ms / 60_000))
}
