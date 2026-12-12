/**
 * The profit colour choice (Account & settings): red and green by default, or red and blue.
 * It is a browser-wide preference, stored under one key for all accounts and applied to the document
 * before the app first paints (`main.ts`). Without usable storage the default applies.
 */
export type ProfitColours = 'red-green' | 'red-blue'

export const PROFIT_COLOURS_KEY = 'gw2.profitColours.v1'

function show(choice: ProfitColours): void {
  if (choice === 'red-blue') document.documentElement.dataset.profitColours = 'red-blue'
  else delete document.documentElement.dataset.profitColours
}

export function readProfitColours(): ProfitColours {
  try {
    return localStorage.getItem(PROFIT_COLOURS_KEY) === 'red-blue' ? 'red-blue' : 'red-green'
  } catch {
    return 'red-green'
  }
}

export function applyStoredProfitColours(): void {
  show(readProfitColours())
}

export function setProfitColours(choice: ProfitColours): void {
  show(choice)
  try {
    localStorage.setItem(PROFIT_COLOURS_KEY, choice)
  } catch {
    // The choice still applies to this page view; it is just not remembered.
  }
}
