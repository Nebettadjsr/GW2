/*
 * Ecto Salvage priced along the Trading Post order book (DOMAIN_SPEC 2.3 "Order book", 20.1, 46).
 * Pure arithmetic: levels come in API order (sell listings cheapest first, buy orders highest first),
 * each with the cumulative quantity up to and including it.
 */

export interface BookLevel {
  unitPrice: number
  cumulativeQuantity: number
}

export interface BookAnswer {
  itemId: number
  state: 'READY' | 'EMPTY' | 'MISSING'
  fresh: boolean
  sells: BookLevel[]
  buys: BookLevel[]
}

export interface DepthPrice {
  /** Copper along the levels plus the uncovered part at the unit quote; null when that part cannot be priced. */
  total: number | null
  /** Quantity the levels did not cover (priced at the unit quote). */
  uncovered: number
}

/** Prices `quantity` along `levels`; the part the levels do not cover costs the unit quote. */
export function priceAlongLevels(levels: BookLevel[], quantity: number, unitQuote: number | null): DepthPrice {
  if (!(quantity > 0)) return { total: 0, uncovered: 0 }
  let sum = 0
  let taken = 0
  for (const level of levels) {
    if (taken >= quantity) break
    const upTo = Math.min(quantity, level.cumulativeQuantity)
    if (upTo > taken) {
      sum += level.unitPrice * (upTo - taken)
      taken = upTo
    }
  }
  const uncovered = Math.max(0, quantity - taken)
  if (uncovered === 0) return { total: sum, uncovered: 0 }
  return { total: unitQuote == null ? null : sum + uncovered * unitQuote, uncovered }
}

/** How a side was priced: along the book, partly (book shorter than the amount), or at the unit quote only. */
export type DepthState = 'depth' | 'partial' | 'unit'

export function depthState(levels: BookLevel[], uncovered: number): DepthState {
  if (levels.length === 0) return 'unit'
  return uncovered > 0 ? 'partial' : 'depth'
}
