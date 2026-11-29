import { createAccountIntent } from '@/navigation/accountIntent'

/** "Open the Mystic Forge filtered by this item id"; consumed exactly once by the Forge page. */
const intent = createAccountIntent<{ itemId: number }>()

export function requestForgeSearch(accountId: string, itemId: number): void {
  intent.request(accountId, { itemId })
}

/** Returns and clears the pending item id when it belongs to `accountId`; otherwise leaves it alone. */
export function takeForgeSearch(accountId: string | null): number | null {
  return intent.take(accountId)?.itemId ?? null
}

export const pendingForgeSearch = intent.pending
