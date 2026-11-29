import { ref } from 'vue'

/**
 * A small account-scoped navigation intent: "open the Mystic Forge filtered by this item id". It carries no
 * authentication data, is never written to the URL and is consumed exactly once by the Forge page.
 */
const intent = ref<{ accountId: string; itemId: number } | null>(null)

export function requestForgeSearch(accountId: string, itemId: number): void {
  intent.value = { accountId, itemId }
}

/** Returns and clears the pending item id when it belongs to `accountId`; otherwise leaves it alone. */
export function takeForgeSearch(accountId: string | null): number | null {
  const pending = intent.value
  if (pending === null || accountId === null || pending.accountId !== accountId) return null
  intent.value = null
  return pending.itemId
}

export const pendingForgeSearch = intent
