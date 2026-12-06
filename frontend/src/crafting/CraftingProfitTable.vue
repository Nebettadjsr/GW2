<script setup lang="ts">
import { computed } from 'vue'
import type { CraftingRow } from '@/api/types'
import { UNVALUED_MATERIAL_HINT } from './unvaluedMaterial'
import InfoHint from '@/shell/InfoHint.vue'
import MarketMoneyCells from './MarketMoneyCells.vue'
import MarketRecipeCell from './MarketRecipeCell.vue'
import MarketTableHead from './MarketTableHead.vue'
import { isRowClick, moneyColumns, moneyDisplay, sharedRecipeNames, type MarketColumn } from './marketTable'
import { estimatedHint, incompleteNote, isForgeRow, isWorkLimited, recipeLabel, sourceLabel } from './recipeLabel'
import { craftCountText, isOrderBookLoading, ORDER_BOOK_LOADING_MARKER } from './orderBookPresentation'
import type { SortDirection, SortKey } from './useProfitTableView'

/**
 * The comparison table: one row per recipe the backend returned, in the columns
 * `DOMAIN_SPEC.md` 2.1.1 requires for comparing opportunities - recipe, disciplines, craftable
 * count and the four shared money columns Materials, Sell value, Profit and ROI, all on the
 * all-crafts basis (`UI_SPEC.md`, `FRONTEND_UX_GUIDELINES.md` 4).
 *
 * The trading-post quote, buy cost and material lists are in the selected-result detail. Generic
 * row-state labels and diagnostics are not part of this comparison table.
 *
 * Every cell shows a supplied value or the explicit "not supplied" marker; nothing is derived,
 * defaulted to zero, or recomputed here. Materials, Sell value, Profit and ROI are the backend's own
 * values for every craft it counted. Selecting a row is a real button carrying the recipe's name, so
 * selection is keyboard-operable without a custom widget; clicking anywhere else on the row does the
 * same thing with the mouse. The row itself is deliberately not a control - the button stays the one
 * thing in the tab order and the one thing with an accessible name.
 */
const props = defineProps<{
  rows: readonly CraftingRow[]
  sortKey: SortKey
  sortDirection: SortDirection
  selectedRecipeId: number | null
}>()

const emit = defineEmits<{ sort: [key: SortKey]; select: [recipeId: number] }>()

const sharedNames = computed(() => sharedRecipeNames(props.rows.map(recipeLabel)))

const displayRows = computed(() =>
  props.rows.map((row) => ({
    recipeId: row.recipeId,
    sharesName: sharedNames.value.has(recipeLabel(row)),
    // The recipe's *output item* — a recipe has no icon of its own, and no URL is built from an id.
    outputItemId: row.outputItemId,
    iconUrl: row.iconUrl,
    name: recipeLabel(row),
    disciplines: sourceLabel(row).split(/,\s*/).filter((part) => part !== ''),
    forge: isForgeRow(row),
    estimated: row.expectedYield?.estimated === true,
    estimatedTitle: estimatedHint(row),
    stockSale: row.includesStockSale === true,
    incomplete: isWorkLimited(row),
    incompleteTitle: incompleteNote(row) ?? '',
    craftable: craftCountText(row),
    checkingBook: isOrderBookLoading(row),
    unvalued: row.unvaluedOwnedInput === true,
    // Only while a consumed currency still has no gold value (wallet-owned units): crafted units are charged in the costs.
    noteEstimated: row.currencyCosts?.estimate != null,
    conditionalCurrencies: row.currencyCosts?.goldMarginIsConditional === true
      ? row.currencyCosts.costs
          .filter((c) => (row.currencyCosts?.unpricedCurrencyIds ?? []).includes(c.currencyId))
          .map((c) => c.name)
      : [],
    money: moneyDisplay(row)
  }))
)

const columns: MarketColumn<SortKey>[] = [
  { key: 'outputName', label: 'Recipe', numeric: false },
  { key: 'disciplines', label: 'Disciplines', numeric: false },
  { key: 'craftableCount', label: 'Craftable', note: 'crafts', numeric: true },
  ...moneyColumns('all crafts')
]

const MONEY_IDS = { materials: 'materials', sellValue: 'total-sell-value', profit: 'total-profit', roi: 'roi' }

function onRowClick(event: MouseEvent, recipeId: number): void {
  if (isRowClick(event)) emit('select', recipeId)
}
</script>

<template>
  <table class="market-table" data-test="profit-table">
    <!--
      The table's accessible description. It is visually hidden because this table is the horizontal
      scroll container's content: a visible caption would be laid out at the full column width and
      would stop wrapping.
    -->
    <caption class="visually-hidden">
      Crafting opportunities. Materials, sell value and profit are the backend's own values for every
      craft it counted; ROI is profit divided by materials. Each recipe name is a button that opens
      its details; a click anywhere else on a row does the same.
    </caption>
    <MarketTableHead
      :columns="columns"
      :sort-key="sortKey"
      :sort-direction="sortDirection"
      test-prefix=""
      @sort="emit('sort', $event)"
    />
    <tbody>
      <tr
        v-for="row in displayRows"
        :key="row.recipeId"
        data-test="profit-row"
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
          test-prefix=""
          :show-recipe-id="row.sharesName"
          :forge="row.forge"
          :estimated="row.estimated"
          :estimated-title="row.estimatedTitle"
          :incomplete="row.incomplete"
          :incomplete-title="row.incompleteTitle"
          @select="emit('select', $event)"
        >
          <template v-if="row.stockSale" #after-name>
            <!-- Stops the click so neither the (i) nor its panel text selects the row. -->
            <span class="stock-sale-hint" @click.stop>
              <InfoHint
                label="About selling owned materials"
                text="More profit by selling some of your materials"
                data-test="stock-sale-info"
              />
            </span>
          </template>
        </MarketRecipeCell>
        <td>
          <span v-for="discipline in row.disciplines" :key="discipline" class="discipline">{{ discipline }}</span>
        </td>
        <td class="numeric" data-test="craftable-count">
          <span class="craft-count">{{ row.craftable }}</span>
          <!-- The space is reserved in every row, so the marker appearing or going never shifts the list. -->
          <span class="book-marker" data-test="order-book-loading">{{ row.checkingBook ? ORDER_BOOK_LOADING_MARKER : '' }}</span>
        </td>
        <MarketMoneyCells :money="row.money" :ids="MONEY_IDS">
          <template #materials>
            <span
              v-if="row.unvalued"
              class="unvalued-note"
              data-test="unvalued-owned-input"
              :title="UNVALUED_MATERIAL_HINT"
              tabindex="0"
            >⚠</span>
          </template>
          <template #profit>
            <span
              v-if="row.noteEstimated"
              class="unvalued-note"
              data-test="currency-estimated"
              title="Includes an estimated Research Note value"
            >≈</span>
            <span
              v-if="row.conditionalCurrencies.length"
              class="unvalued-note"
              data-test="currency-conditional"
              :title="`Excludes costs for other currencies: ${row.conditionalCurrencies.join(', ')}`"
            >*</span>
          </template>
        </MarketMoneyCells>
      </tr>
    </tbody>
  </table>
</template>

<style src="./marketTable.css"></style>
