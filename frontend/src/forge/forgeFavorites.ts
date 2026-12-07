import { registerDeletionCleanup } from '@/api/accountSession'

const KEY_PREFIX = 'gw2.mysticForge.favorites.v1.'

/** Favorite output item ids of one account, kept in the browser like the Forge settings. */
export function readForgeFavorites(accountId: string | null): { ids: number[]; unavailable: boolean } {
  if (accountId === null) return { ids: [], unavailable: false }
  let stored: string | null
  try { stored = window.localStorage.getItem(KEY_PREFIX + accountId) }
  catch { return { ids: [], unavailable: true } }
  if (stored === null) return { ids: [], unavailable: false }
  let value: unknown
  try { value = JSON.parse(stored) }
  catch { return { ids: [], unavailable: false } }
  if (!Array.isArray(value)) return { ids: [], unavailable: false }
  return { ids: value.filter((id): id is number => Number.isInteger(id) && id > 0), unavailable: false }
}

export function saveForgeFavorites(accountId: string | null, ids: readonly number[]): boolean {
  if (accountId === null) return true
  try {
    window.localStorage.setItem(KEY_PREFIX + accountId, JSON.stringify(ids))
    return true
  } catch { return false }
}

/** Removes only this account's favorites; a storage failure never breaks the deletion. */
export function forgetForgeFavorites(accountId: string): boolean {
  try {
    window.localStorage.removeItem(KEY_PREFIX + accountId)
    return true
  } catch { return false }
}

registerDeletionCleanup(accountId => { forgetForgeFavorites(accountId) })
