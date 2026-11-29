import { ref } from 'vue'

/**
 * A small account-scoped navigation intent ("open screen X for this payload"). It carries no authentication
 * data, is never written to the URL and is consumed exactly once by its screen.
 */
export function createAccountIntent<T extends object>() {
  const pending = ref<({ accountId: string } & T) | null>(null)

  function request(accountId: string, payload: T): void {
    pending.value = { accountId, ...payload }
  }

  /** Returns and clears the pending payload when it belongs to `accountId`; otherwise leaves it alone. */
  function take(accountId: string | null): T | null {
    const current = pending.value
    if (current === null || accountId === null || current.accountId !== accountId) return null
    pending.value = null
    return current
  }

  return { pending, request, take }
}
