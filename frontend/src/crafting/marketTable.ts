import type { CraftingRow } from '@/api/types'
import { NO_VALUE, formatCopper, formatPercent, formatSignedCopper, moneyTone, type MoneyTone } from './formatCopper'

/**
 * What the Crafting Profit and Crafting Discovery lists share: the four money columns
 * (Materials | Sell value | Profit | ROI), the money cells' display values, and search and ordering
 * over the rows the backend returned (`UI_SPEC.md` shared table section). Everything here is
 * presentation: nothing is recalculated, and a value the backend did not supply stays "—".
 */
export type SortDirection = 'asc' | 'desc'

/** The sort keys of the four shared money columns. */
export type MoneySortKey = 'totalMaterialsCopper' | 'totalSellValueCopper' | 'totalProfitCopper' | 'roiPercent'

export interface MarketColumn<K extends string> {
  key: K
  label: string
  /** The basis of the column, so a value is never read as a different basis. */
  note?: string
  numeric: boolean
}

/** Materials | Sell value | Profit | ROI; `basis` is the note the three amount columns carry. */
export function moneyColumns(basis?: string): MarketColumn<MoneySortKey>[] {
  return [
    { key: 'totalMaterialsCopper', label: 'Materials', note: basis, numeric: true },
    { key: 'totalSellValueCopper', label: 'Sell value', note: basis, numeric: true },
    { key: 'totalProfitCopper', label: 'Profit', note: basis, numeric: true },
    { key: 'roiPercent', label: 'ROI', numeric: true }
  ]
}

export interface MoneyDisplay {
  materials: string
  sellValue: string
  profit: string
  profitTone: MoneyTone
  roi: string
  roiTone: MoneyTone
  /** True for an output that cannot be sold: sell value and ROI are unknown ("?"), profit is marked "*". */
  notTradeable: boolean
}

export const NOT_TRADEABLE_VALUE = '?'
export const NOT_TRADEABLE_NOTE = 'Item not tradeable'

export function isNotTradeable(row: CraftingRow): boolean {
  return row.outputTradeable === false
}

/**
 * A not tradeable output has an unknown value, not a loss: "?" for sell value and ROI, and the profit
 * amount without its minus sign. `showProfitAmount` is false where the list has no amount (Discovery).
 */
export function moneyDisplay(row: CraftingRow, showProfitAmount = true): MoneyDisplay {
  if (isNotTradeable(row)) {
    return {
      materials: formatCopper(row.totalMaterialsCopper),
      sellValue: NOT_TRADEABLE_VALUE,
      profit: showProfitAmount ? unsignedCopper(row.totalProfitCopper) : NOT_TRADEABLE_VALUE,
      profitTone: 'none',
      roi: NOT_TRADEABLE_VALUE,
      roiTone: 'none',
      notTradeable: true
    }
  }
  return {
    materials: formatCopper(row.totalMaterialsCopper),
    sellValue: formatCopper(row.totalSellValueCopper),
    profit: formatSignedCopper(row.totalProfitCopper),
    profitTone: moneyTone(row.totalProfitCopper),
    roi: formatPercent(row.roiPercent),
    roiTone: moneyTone(row.roiPercent),
    notTradeable: false
  }
}

/** The amount of a copper value without its sign; "—" when unknown. */
export function unsignedCopper(copper: number | null | undefined): string {
  return copper == null ? NO_VALUE : formatCopper(Math.abs(copper))
}

/** Output names that more than one row carries; only those rows show their recipe id. */
export function sharedRecipeNames(labels: readonly string[]): Set<string> {
  const seen = new Set<string>()
  const shared = new Set<string>()
  for (const name of labels) {
    if (seen.has(name)) shared.add(name)
    seen.add(name)
  }
  return shared
}

export function ariaSort(
  columnKey: string,
  activeKey: string,
  direction: SortDirection
): 'ascending' | 'descending' | 'none' {
  if (columnKey !== activeKey) return 'none'
  return direction === 'asc' ? 'ascending' : 'descending'
}

/** Search over the values a user can see (the raw blocked-reason code is shown nowhere). */
export function matchesSearch(row: CraftingRow, searchText: string): boolean {
  const needle = searchText.trim().toLowerCase()
  if (needle === '') return true

  return [
    row.outputName ?? '',
    ...(row.ingredientNames ?? []),
    row.disciplines,
    String(row.recipeId),
    String(row.outputItemId),
    String(row.minRating)
  ]
    .join(' ')
    .toLowerCase()
    .includes(needle)
}

/** Keys whose value is unknown for a not tradeable output; such rows sort as if just above 0. */
const NOT_TRADEABLE_SORT_KEYS: readonly string[] = ['totalSellValueCopper', 'totalProfitCopper', 'roiPercent']
const NOT_TRADEABLE_SORT_VALUE = 0.5

function sortValue(row: CraftingRow, key: string): string | number | null {
  if (isNotTradeable(row) && NOT_TRADEABLE_SORT_KEYS.includes(key)) return NOT_TRADEABLE_SORT_VALUE
  const value = (row as unknown as Record<string, string | number | null | undefined>)[key]
  return value ?? null
}

/**
 * Orders by one supplied value. A row without a value for the key sorts after valued rows in both
 * directions rather than being treated as zero (DOMAIN_SPEC 21); the recipe id breaks every tie.
 */
export function compareRows(left: CraftingRow, right: CraftingRow, key: string, direction: SortDirection): number {
  const leftValue = sortValue(left, key)
  const rightValue = sortValue(right, key)

  if (leftValue === null && rightValue === null) return left.recipeId - right.recipeId
  if (leftValue === null) return 1
  if (rightValue === null) return -1

  const ordering =
    typeof leftValue === 'string' && typeof rightValue === 'string'
      ? leftValue.localeCompare(rightValue)
      : Number(leftValue) - Number(rightValue)

  if (ordering !== 0) return direction === 'asc' ? ordering : -ordering
  return left.recipeId - right.recipeId
}

/** Text columns open ascending, numeric ones highest first. */
export function defaultDirectionFor(key: string): SortDirection {
  return key === 'outputName' || key === 'disciplines' ? 'asc' : 'desc'
}

/**
 * Anything a row nests that is interactive in its own right. A click that started inside one of
 * these is that control's click, so the row leaves it alone: the recipe button selects once rather
 * than twice, and a link added later keeps following its own href.
 */
const NESTED_CONTROLS = 'a, button, input, select, textarea, label, summary, [role="button"], [role="link"]'

/** The row's own click selects it, unless the click started in a control nested in the row. */
export function isRowClick(event: MouseEvent): boolean {
  const target = event.target
  return !(target instanceof Element && target.closest(NESTED_CONTROLS) !== null)
}
