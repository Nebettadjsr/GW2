import type { CraftingRow, ResolutionNode } from '@/api/types'
import { formatCount } from './formatCopper'

/** Wording of the price display (UI_SPEC section 9). The backend's values are shown, never recomputed. */
export const ORDER_BOOK_LOADING_MARKER = 'checking prices'
export const ORDER_BOOK_UNAVAILABLE_NOTE = 'best offer only'

/** True when the row's totals were priced at order-book depth. */
export function isDepthPriced(row: CraftingRow): boolean {
  return row.orderBook?.state === 'APPLIED'
}

export function isOrderBookLoading(row: CraftingRow): boolean {
  return row.orderBook?.state === 'LOADING'
}

export function isOrderBookUnavailable(row: CraftingRow): boolean {
  return row.orderBook?.state === 'UNAVAILABLE'
}

/** "8 of 250" when fewer crafts are planned than possible; the count alone otherwise (never "0 of …"). */
export function craftCountText(row: CraftingRow): string {
  const book = row.orderBook
  if (book?.state === 'APPLIED') {
    const planned = book.plannedCount ?? null
    const possible = book.possibleCount ?? null
    if (planned !== null && possible !== null && planned > 0 && planned < possible) {
      return `${formatCount(planned)} of ${formatCount(possible)}`
    }
  }
  return formatCount(row.craftableCount)
}

/** "70 of 250" items when fewer crafts are planned than possible; the item count alone otherwise (never "0 of …"). */
export function itemCountText(row: CraftingRow, itemCount: number | null): string {
  const book = row.orderBook
  if (book?.state === 'APPLIED' && itemCount !== null) {
    const planned = book.plannedCount ?? null
    const possible = book.possibleCount ?? null
    if (planned !== null && possible !== null && planned > 0 && planned < possible) {
      return `${formatCount(itemCount)} of ${formatCount(possible * row.outputCount)}`
    }
  }
  return formatCount(itemCount)
}

function findItemName(node: ResolutionNode | null, itemId: number): string | null {
  if (node === null) return null
  if (node.itemId === itemId && node.itemName !== null) return node.itemName
  for (const child of node.children ?? []) {
    const found = findItemName(child, itemId)
    if (found !== null) return found
  }
  return null
}

function limitingItemName(row: CraftingRow, tree: ResolutionNode | null): string {
  const id = row.orderBook?.limitingItemId ?? null
  if (id === null) return 'an ingredient'
  const bought = row.missingToBuy?.find((m) => m.itemId === id && m.itemName !== null)?.itemName
  return bought ?? findItemName(tree, id) ?? `item ${id}`
}

/** The one stop-reason line of a depth-priced row, or null when the row has nothing to explain. */
export function stopReasonText(row: CraftingRow, tree: ResolutionNode | null = null): string | null {
  const book = row.orderBook
  if (book?.state !== 'APPLIED') return null
  const planned = book.plannedCount ?? 0
  const possible = book.possibleCount ?? 0
  // A loss row shows no line: the red total already says it. Nothing to explain when every craft is planned.
  if ((book.totalProfitCopper ?? 0) <= 0 || planned >= possible) return null

  switch (book.stopReason) {
    case 'LOSS':
      return `Craft ${book.lossPoint ?? planned + 1} would lower the total profit`
    case 'NO_GAIN':
      return 'More crafts add no profit'
    case 'MARKET':
      return `Trading Post runs out of ${limitingItemName(row, tree)}`
    case 'BUDGET':
      return 'Max buy reached'
    default:
      return null
  }
}
