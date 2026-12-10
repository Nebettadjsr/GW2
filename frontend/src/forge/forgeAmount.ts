import type { ForgeExpectedAmount, ForgeRecipeRow } from '@/api/types'

/** At most two decimals, no trailing zeros: 3.6, not 3.60. */
export function trimmedNumber(value: number | string): string {
  return Number(value).toLocaleString(undefined, { maximumFractionDigits: 2 })
}

function joinAmounts(parts: string[]): string {
  return parts.length < 2 ? parts.join('') : `${parts.slice(0, -1).join(', ')} or ${parts[parts.length - 1]}`
}

function hasChances(amounts: ForgeExpectedAmount[]): boolean {
  return amounts.some(amount => amount.chance !== null)
}

/** The normal (non-rare) amount a DISCRETE recipe is calculated with when it names no chances. */
function normalAmount(amounts: ForgeExpectedAmount[]): number {
  return (amounts.find(amount => !amount.rare) ?? amounts[0]!).count
}

export interface ForgeAmountText {
  /** The amount(s) per batch, e.g. "10 or 25 (rare)", "3, 5 or 15", "≈45", "1–7". */
  text: string
  /** "≈3.6" when the amount is calculated with a mean the reader cannot read off the text; else null. */
  calculatedWith: string | null
  /** Short form for a tile: "10 or 25", "≈3.6", "≈45", else the mean as sent. */
  tile: string
  /** Short form for the recipe path select. */
  path: string
}

/** One formatter for every place that shows a batch's output amount of a variable (EXPECTED) recipe. */
export function forgeAmountText(row: ForgeRecipeRow): ForgeAmountText {
  const amounts = row.expectedAmounts ?? []
  const mean = row.expectedMean === null ? '?' : trimmedNumber(row.expectedMean)
  if (amounts.length > 0 && row.meanSource === 'DISCRETE') {
    const withChances = hasChances(amounts)
    return {
      text: joinAmounts(amounts.map(amount => `${amount.count}${amount.rare ? ' (rare)' : ''}`)),
      calculatedWith: withChances ? `≈${mean}` : null,
      tile: withChances ? `≈${mean}` : joinAmounts(amounts.map(amount => String(amount.count))),
      path: withChances ? `≈${mean}` : String(normalAmount(amounts)),
    }
  }
  if (amounts.length > 0 && row.meanSource === 'TYPICAL') {
    const typical = `≈${amounts[0]!.count}`
    return { text: typical, calculatedWith: null, tile: typical, path: typical }
  }
  return { text: `${row.outputCount}–${row.expectedMax ?? '?'}`, calculatedWith: `≈${mean}`, tile: `≈${row.expectedMean ?? '?'}`, path: row.expectedMean === null ? '?' : `≈${mean}` }
}
