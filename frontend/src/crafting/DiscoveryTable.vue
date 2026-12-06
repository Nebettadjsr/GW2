<script setup lang="ts">
import { computed } from 'vue'
import type { CraftingRow } from '@/api/types'
import MarketMoneyCells from './MarketMoneyCells.vue'
import MarketRecipeCell from './MarketRecipeCell.vue'
import MarketTableHead from './MarketTableHead.vue'
import { isRowClick, moneyColumns, moneyDisplay, sharedRecipeNames, type MarketColumn } from './marketTable'
import { UNVALUED_MATERIAL_HINT } from './unvaluedMaterial'
import { estimatedHint, incompleteNote, isWorkLimited, recipeLabel } from './recipeLabel'
import type { DiscoverySortKey, SortDirection } from './useDiscoveryTableView'

/**
 * One row per missing discoverable recipe. Every amount describes one discovery attempt; the sell
 * value includes the recipe output quantity. Values come from the backend, and unprofitable
 * discoveries remain visible because profit is not an eligibility rule.
 *
 * Selecting a row is keyboard-operable through its recipe button and also works by clicking the row.
 */
const props = defineProps<{
  rows: readonly CraftingRow[]
  sortKey: DiscoverySortKey
  sortDirection: SortDirection
  selectedRecipeId: number | null
}>()

const emit = defineEmits<{ sort: [key: DiscoverySortKey]; select: [recipeId: number] }>()

const sharedNames = computed(() => sharedRecipeNames(props.rows.map(recipeLabel)))

const displayRows = computed(() =>
  props.rows.map((row) => ({
    recipeId: row.recipeId,
    sharesName: sharedNames.value.has(recipeLabel(row)),
    // The recipe's *output item* — a recipe has no icon of its own, and no URL is built from an id.
    outputItemId: row.outputItemId,
    iconUrl: row.iconUrl,
    name: recipeLabel(row),
    level: row.minRating,
    money: moneyDisplay(row, false),
    estimated: row.expectedYield?.estimated === true,
    estimatedTitle: estimatedHint(row),
    incomplete: isWorkLimited(row),
    incompleteTitle: incompleteNote(row) ?? '',
    unvalued: row.unvaluedOwnedInput === true
  }))
)

const columns: MarketColumn<DiscoverySortKey>[] = [
  { key: 'outputName', label: 'Recipe', numeric: false },
  { key: 'minRating', label: 'Level', numeric: true },
  ...moneyColumns()
]

const MONEY_IDS = {
  materials: 'discovery-materials',
  sellValue: 'discovery-sell-value',
  profit: 'discovery-profit',
  roi: 'discovery-roi'
}

function onRowClick(event: MouseEvent, recipeId: number): void {
  if (isRowClick(event)) emit('select', recipeId)
}
</script>

<template>
  <table class="market-table" data-test="discovery-table">
    <!--
      The table's accessible description, visually hidden because this table is the horizontal scroll
      container's content: a visible caption would be laid out at the full column width and would stop
      wrapping.
    -->
    <caption class="visually-hidden">
      Recipes this character can still discover. Each row describes one discovery craft, and its
      output sell value includes the recipe's output quantity. A negative profit does not disqualify a discovery. Each recipe name is a button that
      opens its details; a click anywhere else on a row does the same.
    </caption>
    <MarketTableHead
      :columns="columns"
      :sort-key="sortKey"
      :sort-direction="sortDirection"
      test-prefix="discovery-"
      @sort="emit('sort', $event)"
    />
    <tbody>
      <tr
        v-for="row in displayRows"
        :key="row.recipeId"
        data-test="discovery-row"
        :data-recipe-id="row.recipeId"
        :class="{ selected: row.recipeId === selectedRecipeId }"
        :aria-current="row.recipeId === selectedRecipeId ? 'true' : undefined"
        @click="onRowClick($event, row.recipeId)"
      >
        <MarketRecipeCell
          :recipe-id="row.recipeId"
          :output-item-id="row.outputItemId"
          :icon-url="row.iconUrl"
          :name="row.name"
          :selected="row.recipeId === selectedRecipeId"
          test-prefix="discovery-"
          :show-recipe-id="row.sharesName"
          :estimated="row.estimated"
          :estimated-title="row.estimatedTitle"
          :incomplete="row.incomplete"
          :incomplete-title="row.incompleteTitle"
          @select="emit('select', $event)"
        />
        <td class="numeric" data-test="discovery-level">{{ row.level }}</td>
        <MarketMoneyCells :money="row.money" :ids="MONEY_IDS">
          <template #materials>
            <span
              v-if="row.unvalued"
              class="unvalued-note"
              data-test="discovery-unvalued-owned-input"
              :title="UNVALUED_MATERIAL_HINT"
              tabindex="0"
            >⚠</span>
          </template>
        </MarketMoneyCells>
      </tr>
    </tbody>
  </table>
</template>

<style src="./marketTable.css"></style>
