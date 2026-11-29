/** The page state a `StaleDataStatus` shows for an automatic account refresh (`updating` wins over `failed`). */
export function automaticRefreshState(updating: boolean, failed: boolean): 'refreshing' | 'failed' | 'idle' {
  return updating ? 'refreshing' : failed ? 'failed' : 'idle'
}
