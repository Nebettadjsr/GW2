import { computed, ref, watch, type ComputedRef, type Ref } from 'vue'
import type { CraftingRow } from '@/api/types'
import { defaultDirectionFor, type SortDirection } from './marketTable'

/** The sort order and the selected recipe both lists keep; presentation only, nothing is recalculated. */
export interface MarketListState<K extends string> {
  sortKey: Ref<K>
  sortDirection: Ref<SortDirection>
  /** The selected recipe's identity - never a row number, which sorting and filtering would move. */
  selectedRecipeId: Ref<number | null>
  /** The selected recipe as the *current* result set supplies it, or null when it is not in it. */
  selectedRow: ComputedRef<CraftingRow | null>
  toggleSort(key: K): void
  select(recipeId: number): void
}

export function useMarketListState<K extends string>(
  rows: Ref<readonly CraftingRow[]>,
  initialKey: K,
  initialDirection: SortDirection
): MarketListState<K> {
  const sortKey = ref(initialKey) as Ref<K>
  const sortDirection = ref<SortDirection>(initialDirection)
  const selectedRecipeId = ref<number | null>(null)

  /**
   * Read from the current rows rather than copied when the row was clicked, so a replacement
   * calculation cannot leave an earlier answer's numbers on screen under the newer result.
   */
  const selectedRow = computed<CraftingRow | null>(() =>
    selectedRecipeId.value === null
      ? null
      : (rows.value.find((row) => row.recipeId === selectedRecipeId.value) ?? null)
  )

  // A recipe the newest result set no longer contains stops being selected, rather than lying
  // dormant and silently reappearing if some later calculation happens to contain it again.
  watch(rows, (current) => {
    if (selectedRecipeId.value === null) return
    if (!current.some((row) => row.recipeId === selectedRecipeId.value)) selectedRecipeId.value = null
  })

  function toggleSort(key: K): void {
    if (sortKey.value === key) {
      sortDirection.value = sortDirection.value === 'asc' ? 'desc' : 'asc'
      return
    }
    sortKey.value = key
    sortDirection.value = defaultDirectionFor(key)
  }

  function select(recipeId: number): void {
    selectedRecipeId.value = recipeId
  }

  return { sortKey, sortDirection, selectedRecipeId, selectedRow, toggleSort, select }
}
