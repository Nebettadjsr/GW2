<script setup lang="ts">
import { computed } from 'vue'
import type { CraftingRow } from '@/api/types'
import ItemIcon from '@/items/ItemIcon.vue'
import { formatCopper, formatSignedCopper, moneyTone } from './formatCopper'
import { estimatedHint, incompleteNote, isForgeRow, isWorkLimited, recipeLabel, sourceLabel } from './recipeLabel'
import { craftCountText, isOrderBookLoading, ORDER_BOOK_LOADING_MARKER } from './orderBookPresentation'
import type { SortDirection, SortKey } from './useProfitTableView'

/**
 * The comparison table: one row per recipe the backend returned, in the columns
 * `DOMAIN_SPEC.md` 2.1.1 requires for comparing opportunities — recipe/item, craftable count, own
 * materials value, profit per craft, total sell value and total profit
 * (`FRONTEND_UX_GUIDELINES.md` 4).
 *
 * The trading-post quote, buy cost and material lists are in the selected-result detail. Generic
 * row-state labels and diagnostics are not part of this comparison table.
 *
 * Every cell shows a supplied value or the explicit "not supplied" marker; nothing is derived,
 * defaulted to zero, or recomputed here. `totalSellValueCopper` and `totalProfitCopper` in
 * particular are the backend's own totals, not this table's product of a count and a per-craft
 * value, and the supplied own-materials value keeps its per-craft basis rather than being scaled
 * into a total it was never stated as. Selecting a row is a real button carrying the recipe's
 * name, so selection is keyboard-operable without a custom widget; clicking anywhere else on the
 * row does the same thing with the mouse. The row itself is deliberately not a control — the button
 * stays the one thing in the tab order and the one thing with an accessible name, and the row click
 * is an additional pointer affordance rather than a second, nameless widget.
 */
const props = defineProps<{
  rows: readonly CraftingRow[]
  sortKey: SortKey
  sortDirection: SortDirection
  selectedRecipeId: number | null
}>()

const emit = defineEmits<{ sort: [key: SortKey]; select: [recipeId: number] }>()

/** Each row's rendered text, prepared once per row set rather than on every re-render. */
/** Output names that more than one row in the current result carries; only those rows show their id. */
const sharedNames = computed(() => {
  const seen = new Set<string>()
  const shared = new Set<string>()
  for (const row of props.rows) {
    const name = recipeLabel(row)
    if (seen.has(name)) shared.add(name)
    seen.add(name)
  }
  return shared
})

const displayRows = computed(() =>
  props.rows.map((row) => ({
    recipeId: row.recipeId,
    sharesName: sharedNames.value.has(recipeLabel(row)),
    // The recipe's *output item* — a recipe has no icon of its own, and no URL is built from an id.
    outputItemId: row.outputItemId,
    iconUrl: row.iconUrl,
    name: recipeLabel(row),
    disciplines: sourceLabel(row),
    forge: isForgeRow(row),
    estimated: row.expectedYield?.estimated === true,
    estimatedTitle: estimatedHint(row),
    incomplete: isWorkLimited(row),
    incompleteTitle: incompleteNote(row) ?? '',
    craftable: craftCountText(row),
    checkingBook: isOrderBookLoading(row),
    ownMaterials: formatCopper(row.matsSellValueCopper),
    unvalued: row.unvaluedOwnedInput === true,
    profit: formatSignedCopper(row.profitCopper),
    // Only while a consumed currency still has no gold value (wallet-owned units): crafted units are charged in the costs.
    noteEstimated: row.currencyCosts?.estimate != null,
    conditionalCurrencies: row.currencyCosts?.goldMarginIsConditional === true
      ? row.currencyCosts.costs
          .filter((c) => (row.currencyCosts?.unpricedCurrencyIds ?? []).includes(c.currencyId))
          .map((c) => c.name)
      : [],
    profitTone: moneyTone(row.profitCopper),
    sellValue: formatCopper(row.totalSellValueCopper),
    total: formatSignedCopper(row.totalProfitCopper),
    totalTone: moneyTone(row.totalProfitCopper)
  }))
)

interface Column {
  key: SortKey
  label: string
  /** The basis of a money column, so a per-craft value is never read as a total. */
  note?: string
  numeric: boolean
  /** A total: emphasized, because these are the two figures the table exists to compare. */
  total?: boolean
}

const columns: Column[] = [
  { key: 'outputName', label: 'Recipe', numeric: false },
  { key: 'disciplines', label: 'Disciplines', numeric: false },
  { key: 'craftableCount', label: 'Craftable', note: 'crafts', numeric: true },
  { key: 'matsSellValueCopper', label: 'Own materials', note: 'cost, per craft', numeric: true },
  { key: 'profitCopper', label: 'Profit', note: 'per craft', numeric: true },
  { key: 'totalSellValueCopper', label: 'Total sell value', note: 'all crafts', numeric: true, total: true },
  { key: 'totalProfitCopper', label: 'Total profit', note: 'all crafts', numeric: true, total: true }
]

function ariaSort(
  column: Column,
  activeKey: SortKey,
  direction: SortDirection
): 'ascending' | 'descending' | 'none' {
  if (column.key !== activeKey) return 'none'
  return direction === 'asc' ? 'ascending' : 'descending'
}

/**
 * Anything a row nests that is interactive in its own right. A click that started inside one of
 * these is that control's click, so the row leaves it alone: the recipe button selects once rather
 * than twice, and a link added later keeps following its own href.
 */
const NESTED_CONTROLS = 'a, button, input, select, textarea, label, summary, [role="button"], [role="link"]'

function onRowClick(event: MouseEvent, recipeId: number): void {
  const target = event.target
  if (target instanceof Element && target.closest(NESTED_CONTROLS) !== null) return
  emit('select', recipeId)
}
</script>

<template>
  <table class="profit-table" data-test="profit-table">
    <!--
      The table's accessible description. It is visually hidden because this table is the horizontal
      scroll container's content: a visible caption would be laid out at the full column width and
      would stop wrapping. It is the one place these sentences are stated: DOMAIN_SPEC 2.1.1 removed
      the permanent on-screen selection/keyboard instructions, not the accessible description of the
      table, and the column headings carry the per-craft/total basis visually.
    -->
    <caption class="visually-hidden">
      Crafting opportunities. Own materials value and profit are stated per single craft; total sell
      value and total profit are the backend's own totals for every craft it counted. Each recipe
      name is a button that opens its details; a click anywhere else on a row does the same.
    </caption>
    <thead>
      <tr>
        <th
          v-for="column in columns"
          :key="column.key"
          :class="{ numeric: column.numeric, sorted: column.key === sortKey, 'is-total': column.total }"
          :aria-sort="ariaSort(column, sortKey, sortDirection)"
          scope="col"
        >
          <button type="button" :data-test="`sort-${column.key}`" @click="emit('sort', column.key)">
            <span class="column-label">
              {{ column.label }}
              <span v-if="column.note !== undefined" class="column-note">{{ column.note }}</span>
            </span>
            <span v-if="column.key === sortKey" class="sort-marker" aria-hidden="true">
              {{ sortDirection === 'asc' ? '▲' : '▼' }}
            </span>
          </button>
        </th>
      </tr>
    </thead>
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
        <th scope="row" class="recipe">
          <button
            type="button"
            class="recipe-select"
            data-test="select-row"
            :aria-current="row.recipeId === selectedRecipeId ? 'true' : undefined"
            @click="emit('select', row.recipeId)"
          >
            <span class="recipe-marker" aria-hidden="true">{{
              row.recipeId === selectedRecipeId ? '▸' : ''
            }}</span>
            <!--
              Inside the button so it sits with the name it belongs to, and decorative, so the
              control's accessible name stays the recipe alone. The list can be thousands of rows
              long, so rows load their image lazily.
            -->
            <ItemIcon :icon-url="row.iconUrl" :item-id="row.outputItemId" loading="lazy" />
            <span class="recipe-text">
              <span class="recipe-name">{{ row.name }}</span>
              <span v-if="row.forge" class="recipe-ids" data-test="forge-source">Mystic Forge</span>
              <span v-else-if="row.sharesName" class="recipe-ids" data-test="recipe-id">recipe {{ row.recipeId }}</span>
              <span
                v-if="row.estimated"
                class="estimated-hint"
                data-test="estimated-hint"
                :title="row.estimatedTitle"
              >≈ est.</span>
              <span
                v-if="row.incomplete"
                class="estimated-hint"
                data-test="incomplete-hint"
                :title="row.incompleteTitle"
              >Incomplete</span>
            </span>
            <span v-if="row.recipeId === selectedRecipeId" class="visually-hidden">Selected</span>
          </button>
        </th>
        <td>{{ row.disciplines }}</td>
        <td class="numeric" data-test="craftable-count">
          <span class="craft-count">{{ row.craftable }}</span>
          <!-- The space is reserved in every row, so the marker appearing or going never shifts the list. -->
          <span class="book-marker" data-test="order-book-loading">{{ row.checkingBook ? ORDER_BOOK_LOADING_MARKER : '' }}</span>
        </td>
        <td class="numeric" data-test="own-materials">
          <span class="money money--cost">{{ row.ownMaterials }}</span>
          <span
            v-if="row.unvalued"
            class="unvalued-note"
            data-test="unvalued-owned-input"
            title="An owned material has no Trading Post, crafting or vendor value; it is counted as 0, not free. Profit is not reliable."
          > ⚠ unvalued material</span>
        </td>
        <td class="numeric" data-test="profit-per-craft">
          <span :class="`money money--${row.profitTone}`">{{ row.profit }}</span>
        </td>
        <td class="numeric is-total" data-test="total-sell-value">
          <span class="money">{{ row.sellValue }}</span>
        </td>
        <td class="numeric is-total" data-test="total-profit">
          <span :class="`money money--${row.totalTone}`">{{ row.total }}</span>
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
        </td>
      </tr>
    </tbody>
  </table>
</template>

<style scoped>
.profit-table {
  border-collapse: collapse;
  /* Sized by its content, not stretched: the region around it owns the available width. */
  min-width: 100%;
  font-size: var(--text-sm);
}

.profit-table th,
.profit-table td {
  border-bottom: 1px solid var(--color-border);
  padding: var(--space-2) var(--space-3);
  text-align: left;
  vertical-align: top;
}

.profit-table thead th {
  background: var(--color-raised);
  white-space: nowrap;
}

.profit-table thead button {
  align-items: flex-start;
  gap: var(--space-2);
  min-height: 0;
  padding: 0;
  border: none;
  border-radius: 0;
  background: none;
  color: inherit;
  font: inherit;
  font-weight: 600;
}

.profit-table thead button:hover {
  border: none;
  color: var(--color-secondary);
}

.column-label {
  display: inline-flex;
  flex-direction: column;
  align-items: inherit;
}

.column-note {
  color: var(--color-muted);
  font-size: var(--text-sm);
  font-weight: 400;
  text-transform: lowercase;
}

.numeric .column-label {
  align-items: flex-end;
}

.profit-table .unvalued-note {
  color: var(--warning, #b26a00);
  font-size: 0.8em;
}

.profit-table .is-total {
  font-weight: 600;
}

.profit-table tbody tr {
  cursor: pointer;
}

.profit-table tbody tr:hover {
  background: var(--color-raised);
}

.recipe {
  font-weight: 400;
}

.recipe-select {
  width: 100%;
  justify-content: flex-start;
  gap: var(--space-2);
  min-height: 0;
  padding: var(--space-1) var(--space-2);
  border-color: transparent;
  background: none;
  text-align: left;
}

/* Row hover is the pointer cue; the name button gets no box of its own (keyboard focus keeps the
   global :focus-visible outline). */
.recipe-select:hover:not(:disabled) {
  border-color: transparent;
}

.recipe-marker {
  width: 0.75rem;
  color: var(--color-highlight);
}

.recipe-text {
  display: flex;
  flex-direction: column;
}

.recipe-name {
  font-weight: 600;
}

.estimated-hint {
  color: var(--color-muted);
  font-size: var(--text-sm);
  margin-left: 0.25rem;
}

.recipe-ids {
  color: var(--color-muted);
  font-size: var(--text-sm);
}

.numeric .craft-count {
  display: inline-block;
  /* Reserved for the longer "8 of 250" form so rows do not shift. */
  min-width: 9ch;
}

.book-marker {
  display: block;
  /* One line of height reserved whether or not the marker shows. */
  min-height: 1.4em;
  color: var(--color-muted);
  font-size: var(--text-sm);
  white-space: nowrap;
}

tr.selected {
  background: var(--color-raised);
}

tr.selected th,
tr.selected td {
  border-bottom-color: var(--color-highlight);
}

</style>