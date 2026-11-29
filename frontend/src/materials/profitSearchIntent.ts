import { createAccountIntent } from '@/navigation/accountIntent'

/** "Open Crafting Profit searching for this text"; consumed exactly once by the Profit screen. */
const intent = createAccountIntent<{ text: string }>()

export function requestProfitSearch(accountId: string, text: string): void {
  intent.request(accountId, { text })
}

/** Returns and clears the pending search when it belongs to `accountId`; otherwise leaves it alone. */
export function takeProfitSearch(accountId: string | null): string | null {
  return intent.take(accountId)?.text ?? null
}

export const pendingProfitSearch = intent.pending
