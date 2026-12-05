import { computed, ref, type ComputedRef, type Ref } from 'vue'
import type { CraftingRow } from '@/api/types'
import { useMarketListState } from './useMarketListState'
import { compareRows, matchesSearch, type MoneySortKey, type SortDirection } from './marketTable'

/**
 * Search, sort and selection over the Discovery candidates the backend returned.
 *
 * All of it is presentation: rows are searched, ordered and pointed at, never recalculated and never
 * removed from the result set. In particular there is **no** profit filter. A discovery candidate with
 * zero or negative immediate profit stays listed, because profit is informational for Discovery and
 * not an eligibility rule (`DOMAIN_SPEC.md` 37) — Crafting Profit's own "hide profit ≤ 0" default is
 * that feature's, and importing it here would silently delete candidates the backend offered.
 *
 * Direct ingredient names are supplied on each row; recursive match IDs arrive separately from the
 * debounced cached-graph search and do not affect Discovery eligibility/acquisition calculations.
 *
 * The sortable keys are the columns the comparison list offers. Level sorting is one of them in both
 * directions and opens on highest first, because a recipe near the current rating is the one likely to
 * be useful for progression (`DOMAIN_SPEC.md` 38) — that is an ordering of one supplied value, not a
 * combined XP/profit score, of which this module computes none.
 */
export type DiscoverySortKey =
  | 'outputName'
  /** The recipe's own required level, which `web.dto.CraftingRowDto` carries as `minRating`. */
  | 'minRating'
  | MoneySortKey

export type { SortDirection }

export const INITIAL_MAX_DISPLAYED = 250
export const MIN_MAX_DISPLAYED = 1

export interface DiscoveryTableView {
  searchText: Ref<string>
  sortKey: Ref<DiscoverySortKey>
  sortDirection: Ref<SortDirection>

  /** Every row the search keeps, in the current sort order. */
  matchingRows: ComputedRef<CraftingRow[]>
  visibleRows: ComputedRef<CraftingRow[]>
  maxDisplayed: Ref<number>
  showAll: Ref<boolean>
  onlyOwned: Ref<boolean>
  /** Search matches the "Only with owned materials" filter holds back. */
  hiddenByFiltersCount: ComputedRef<number>
  showHiddenByFilters(): void
  setMaxDisplayed(value: number): boolean

  /** The selected recipe's identity — never a row number, which sorting and searching would move. */
  selectedRecipeId: Ref<number | null>
  /** The selected recipe as the *current* result set supplies it, or null when it is not in it. */
  selectedRow: ComputedRef<CraftingRow | null>
  /** True when the selected recipe is in the result set but the search is holding its row back. */
  selectionHiddenBySearch: ComputedRef<boolean>

  toggleSort(key: DiscoverySortKey): void
  select(recipeId: number): void
}

export function useDiscoveryTableView(
  rows: Ref<readonly CraftingRow[]>,
  recursiveMatchIds: Ref<ReadonlySet<number>> = ref(new Set()),
  ownedRecipeIds: Ref<ReadonlySet<number>> = ref(new Set())
): DiscoveryTableView {
  const searchText = ref('')
  const { sortKey, sortDirection, selectedRecipeId, selectedRow, toggleSort, select } = useMarketListState<DiscoverySortKey>(
    rows,
    'minRating',
    'desc'
  )
  const maxDisplayed = ref(INITIAL_MAX_DISPLAYED)
  const showAll = ref(false)
  const onlyOwned = ref(false)

  const searchedRows = computed<CraftingRow[]>(() =>
    rows.value.filter((row) => matchesSearch(row, searchText.value) || recursiveMatchIds.value.has(row.recipeId))
  )

  /** "Only with owned materials" is a display filter: it removes rows from the list and changes no number. */
  const matchingRows = computed<CraftingRow[]>(() => {
    const matching = onlyOwned.value
      ? searchedRows.value.filter((row) => ownedRecipeIds.value.has(row.recipeId))
      : [...searchedRows.value]
    return matching.sort((left, right) => compareRows(left, right, sortKey.value, sortDirection.value))
  })

  const visibleRows = computed<CraftingRow[]>(() =>
    showAll.value ? matchingRows.value : matchingRows.value.slice(0, maxDisplayed.value)
  )

  const hiddenByFiltersCount = computed(() => searchedRows.value.length - matchingRows.value.length)

  function showHiddenByFilters(): void {
    onlyOwned.value = false
  }

  function setMaxDisplayed(value: number): boolean {
    if (!Number.isFinite(value) || !Number.isInteger(value) || value < MIN_MAX_DISPLAYED) return false
    maxDisplayed.value = value
    return true
  }

  const selectionHiddenBySearch = computed<boolean>(() => {
    if (selectedRow.value === null) return false
    return !matchingRows.value.some((row) => row.recipeId === selectedRecipeId.value)
  })

  return {
    searchText,
    sortKey,
    sortDirection,
    matchingRows,
    visibleRows,
    maxDisplayed,
    showAll,
    onlyOwned,
    hiddenByFiltersCount,
    showHiddenByFilters,
    setMaxDisplayed,
    selectedRecipeId,
    selectedRow,
    selectionHiddenBySearch,
    toggleSort,
    select
  }
}
