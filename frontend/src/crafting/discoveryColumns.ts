import type { DiscoverySortKey } from './useDiscoveryTableView'

/**
 * The market-based column structure: Recipe | Level | Materials | Sell value | Profit | ROI.
 * Kept apart from the table component so Crafting Profit can share the definitions.
 */
export interface DiscoveryColumn {
  key: DiscoverySortKey
  label: string
  /** A qualifier for the recipe level. */
  note?: string
  numeric: boolean
}

export const DISCOVERY_COLUMNS: readonly DiscoveryColumn[] = [
  { key: 'outputName', label: 'Recipe', numeric: false },
  { key: 'minRating', label: 'Level', note: 'recipe minimum', numeric: true },
  { key: 'buyCostCopper', label: 'Materials', numeric: true },
  { key: 'totalSellValueCopper', label: 'Sell value', numeric: true },
  { key: 'totalProfitCopper', label: 'Profit', numeric: true },
  { key: 'roiPercent', label: 'ROI', numeric: true }
]
