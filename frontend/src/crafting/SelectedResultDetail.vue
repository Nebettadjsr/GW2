<script setup lang="ts">
import { UNVALUED_MATERIAL_NOTE } from './unvaluedMaterial'
import { computed, provide } from 'vue'
import type {
  CraftingProfitResolutionResponse,
  CraftingRow,
  EffectiveSettings,
  MissingItem,
  ResolutionNode
} from '@/api/types'
import ItemIcon from '@/items/ItemIcon.vue'
import AboutTradingPostPrices from '@/items/AboutTradingPostPrices.vue'
import StockSaleBlock from './StockSaleBlock.vue'
import ResearchNoteEstimatePopup from './ResearchNoteEstimatePopup.vue'
import CraftingResolution from './CraftingResolution.vue'
import {
  formatCopper,
  formatCount,
  formatSignedCopper,
  moneyTone,
  NO_VALUE
} from './formatCopper'
import { keepTargetNote, RESOLUTION_SETTINGS_KEY } from './resolutionPresentation'
import { incompleteNote, isForgeRow, materialLabel, recipeLabel, wikiUrl, yieldSummary } from './recipeLabel'
import {
  itemCountText,
  isOrderBookUnavailable,
  ORDER_BOOK_UNAVAILABLE_NOTE,
  stopReasonText
} from './orderBookPresentation'
import { formatStackQuantity } from './formatStackQuantity'
import { NOT_TRADEABLE_NOTE, NOT_TRADEABLE_VALUE, unsignedCopper } from './marketTable'
import type { SelectionHiddenReason } from './useProfitTableView'
import type { ResolutionPhase } from './useResolutionDetail'

const props = defineProps<{
  row: CraftingRow | null
  hiddenReason: SelectionHiddenReason
  settings: EffectiveSettings | null
  placeholder: string
  resolutionPhase: ResolutionPhase
  resolutionDetail: CraftingProfitResolutionResponse | null
  resolutionFailure: string | null
  resolutionRecipeId: number | null
}>()

const wikiHref = computed(() =>
  props.row === null ? null : wikiUrl(props.row.outputName)
)

const notTradeable = computed(() => props.row?.outputTradeable === false)
const bookUnavailable = computed(() => props.row !== null && isOrderBookUnavailable(props.row))
const stopReason = computed(() =>
  props.row === null ? null : stopReasonText(props.row, props.resolutionDetail?.tree ?? null)
)

const countText = computed(() =>
  props.row === null ? formatCount(outputItemCount.value) : itemCountText(props.row, outputItemCount.value)
)

const totalsLabel = computed(() => {
  const count = props.row?.craftableCount ?? null

  if (count === null) return 'For every craft the calculation counted'
  return count === 1
    ? 'For the 1 craft counted'
    : `For all ${count} crafts counted`
})

const outputItemCount = computed(() => {
  const row = props.row
  if (row === null || row.craftableCount === null) return null
  // A variable Forge output's sellable net comes from the backend; outputCount x crafts would claim the gross.
  if (row.expectedYield?.expectedSellableUnitsTotal != null && row.expectedYield.guaranteedSellableUnitsTotal != null) {
    return row.expectedYield.guaranteedSellableUnitsTotal
  }
  return row.craftableCount * row.outputCount
})

/** Backend expected sellable summary for a variable Forge output; null for every ordinary result. */
const expectedSellableNote = computed(() => {
  const y = props.row?.expectedYield
  if (!y || y.expectedSellableUnitsTotal == null) return null
  return `≈ ${y.expectedSellableUnitsTotal} expected (estimate; ${y.guaranteedSellableUnitsTotal ?? 0} guaranteed)`
})

const missingForAllCrafts = computed<MissingItem[] | null>(
  () => props.row?.missingToBuy ?? null
)

const outputQuoteUnavailable = computed(() => {
  const quote = props.row?.outputPrice
  return quote === null || quote === undefined || (quote.buyUnitCopper === null && quote.sellUnitCopper === null)
})

/** Names the sell price mode of the average per item; generic until the settings are known. */
const averageSellLabel = computed(() => {
  const settings = props.settings

  if (settings === null) return 'Average sell'

  return settings.listingSell ? 'Average listing sell' : 'Average instant sell'
})

/** Confirmed effective settings: the detail's own calculation when present, else the table's echo. */
const effectiveSettings = computed(() => props.resolutionDetail?.calculation?.settings ?? props.settings)
provide(RESOLUTION_SETTINGS_KEY, effectiveSettings)

/**
 * The estimate the popup explains. Table rows carry only compact amounts; both producer variants come with the
 * detail response's own row, so for the same recipe and same amounts the detail's variants are used.
 */
const noteEstimate = computed(() => {
  const own = props.row?.currencyCosts?.estimate ?? null
  if (own === null || own.variants.length > 0) return own
  const fromDetail = props.resolutionDetail?.row?.currencyCosts?.estimate ?? null
  if (fromDetail === null || fromDetail.variants.length === 0) return own
  const sameRecipe = props.resolutionDetail?.row?.recipeId === props.row?.recipeId
  const sameAmounts = fromDetail.totalNotes === own.totalNotes && fromDetail.totalCopper === own.totalCopper
    && fromDetail.perCraftCopper === own.perCraftCopper && fromDetail.basisRecipeId === own.basisRecipeId
  return sameRecipe && sameAmounts ? { ...own, variants: fromDetail.variants } : own
})
function keepNote(itemId: number): string | null { return keepTargetNote(effectiveSettings.value, itemId) }

/** Item ids the backend's own resolution tree shows as bought from a vendor (currency-paid, no Trading Post quote). */
const vendorItemIds = computed(() => {
  const ids = new Set<number>()
  const walk = (n: ResolutionNode) => {
    if (n.forgeStep?.source === 'VENDOR') ids.add(n.itemId)
    n.children.forEach(walk)
  }
  const root = props.resolutionDetail?.tree
  if (root) walk(root)
  return ids
})

function materialQuoteText(item: MissingItem): string {
  if (vendorItemIds.value.has(item.itemId)) {
    if (item.purchaseUnitPriceCopper === null) return 'Bought from a vendor with currency · no Trading Post price'
    return `Average price / item: ${formatCopper(item.purchaseUnitPriceCopper)} · Total: ${item.totalPurchaseCostCopper === null ? 'Unavailable' : formatCopper(item.totalPurchaseCostCopper)} (vendor purchases included)`
  }
  const unit = item.purchaseUnitPriceCopper === null ? 'Unavailable' : formatCopper(item.purchaseUnitPriceCopper)
  const total = item.totalPurchaseCostCopper === null ? 'Unavailable' : formatCopper(item.totalPurchaseCostCopper)
  return `Price / item: ${unit} · Total: ${total}`
}
</script>

<template>
  <section
    class="panel detail"
    aria-labelledby="crafting-detail-heading"
    data-test="selected-detail"
  >
    <h2 id="crafting-detail-heading" class="box-title">
      Selected result
    </h2>

    <p
      v-if="row === null"
      class="meta"
      data-test="detail-placeholder"
    >
      {{ placeholder }}
    </p>

    <template v-else>
      <!-- Item header -->
      <div class="stack">
        <div class="detail__heading">
          <ItemIcon
            :icon-url="row.iconUrl"
            :item-id="row.outputItemId"
            loading="eager"
            :size="32"
          />

          <h3 class="detail__name" data-test="detail-name">
            {{ recipeLabel(row) }}
          </h3>
        </div>

        <p class="meta" data-test="detail-identity">
          <template v-if="isForgeRow(row)">Mystic Forge</template>
          <template v-else>{{ row.disciplines }} · minimum rating {{ row.minRating }}</template>
        </p>

        <p v-if="yieldSummary(row) !== null" class="meta" data-test="detail-yield">
          <template v-if="row.expectedYield?.expectedOutputPerCraft != null || row.expectedYield?.expectedSellableUnitsTotal != null">
            ≈ Estimated: {{ yieldSummary(row) }}. Only the guaranteed minimum counts as stock.
          </template>
          <template v-else>
            Conservative minimum-yield input plan. Only the guaranteed minimum counts as stock.
          </template>
        </p>

        <p v-if="incompleteNote(row) !== null" class="meta" data-test="detail-incomplete">
          {{ incompleteNote(row) }}
        </p>

        <p v-if="wikiHref !== null" class="meta">
          <a
            :href="wikiHref"
            target="_blank"
            rel="noopener noreferrer"
            data-test="detail-wiki"
          >
            GW2 Wiki: {{ recipeLabel(row) }}
            <span class="visually-hidden">(opens in a new tab)</span>
          </a>
        </p>

        <p
          v-else
          class="meta"
          data-test="detail-wiki-absent"
        >
          No wiki link: the backend supplied no name for this item, and its ID is
          not a reliable wiki address.
        </p>
      </div>

      <!-- A selected row can remain available while hidden by the current display controls. -->
      <p
        v-if="hiddenReason !== null"
        class="notice notice--info"
        data-test="detail-hidden"
      >
        This recipe is not in the displayed list:

        <template v-if="hiddenReason === 'limited'">
          it is further down the matching results than the display maximum reaches.
          Switch on Show all to list it.
        </template>

        <template v-else>
          the current search or display filters hide its row. Change them to list it
          again.
        </template>
      </p>

      <!-- Calculation -->
      <section
        class="detail__section"
        aria-labelledby="detail-summary-heading"
      >
        <h3 class="sub-title" id="detail-summary-heading">
          Calculation
        </h3>

        <dl class="calculation" data-test="detail-calculation">
          <!-- Informational -->
          <dt class="calculation__info">
            {{ averageSellLabel }}
            <AboutTradingPostPrices lone test-id="detail-average-sell-info" />
          </dt>
          <dd class="numeric calculation__info">
            <span v-if="outputQuoteUnavailable" data-test="detail-output-unavailable">
              {{ NO_VALUE }}
              <a v-if="wikiHref !== null" :href="wikiHref" target="_blank" rel="noopener noreferrer">Not available on TP<span class="visually-hidden"> (GW2 Wiki: {{ recipeLabel(row) }})</span></a>
              <template v-else>Not available on TP</template>
            </span>
            <template v-else>{{ row.averageSellUnitCopper == null ? NO_VALUE : formatCopper(row.averageSellUnitCopper) }}</template>
          </dd>

          <dt class="calculation__info">
            No. craftable Items
          </dt>
          <dd class="numeric calculation__info">
            {{ countText }}
            <span v-if="expectedSellableNote !== null" class="meta expected-note" data-test="expected-sellable">{{ expectedSellableNote }}</span>
          </dd>
          <dd v-if="stopReason !== null" class="calculation__reason" data-test="order-book-stop-reason">{{ stopReason }}</dd>

          <!-- Revenue -->
          <dt class="calculation__subtotal calculation__strong">
            Total sell value
          </dt>
          <dd class="numeric calculation__subtotal calculation__strong">
            <span
              class="calc-positive"
              data-test="detail-total-sell-value"
            >
              {{ notTradeable ? NOT_TRADEABLE_VALUE : formatCopper(row.totalSellValueCopper) }}
            </span>
          </dd>

          <!-- Costs -->
          <dt class="calculation__subtotal">
            Own materials
          </dt>
          <dd class="numeric calculation__subtotal">
            <span
              v-if="row.totalMatsSellValueCopper !== null"
              class="calc-negative"
              data-test="detail-own-material-cost"
            >
              {{ formatCopper(row.totalMatsSellValueCopper) }}
            </span>

            <span v-else class="meta">
              {{ NO_VALUE }}
            </span>
          </dd>

          <template v-for="cost in row.currencyCosts?.costs ?? []" :key="cost.currencyId">
            <dt data-test="detail-currency-label">
              {{ cost.currencyId === 61 ? 'Research Notes' : cost.name }}
            </dt>
            <dd class="numeric">
              <span class="calc-negative" data-test="detail-currency-cost">
                {{ formatCount(row.currencyCosts?.economicsFromHypotheticalCraft ? cost.perCraft : cost.total) }}
              </span>
            </dd>
            <template v-if="cost.currencyId === 61 && row.currencyCosts?.estimate">
              <dt class="calculation__sub" data-test="detail-note-estimate-label">
                <ResearchNoteEstimatePopup :estimate="noteEstimate ?? row.currencyCosts.estimate" />
              </dt>
              <dd class="numeric">
                <span class="calc-negative" data-test="detail-note-estimate-cost">
                  {{ formatCopper(row.currencyCosts.economicsFromHypotheticalCraft ? row.currencyCosts.estimate.perCraftCopper : row.currencyCosts.estimate.totalCopper) }}
                </span>
              </dd>
            </template>
          </template>

          <dt>
            Bought materials
          </dt>
          <dd class="numeric">
            <span
              class="calc-negative"
              data-test="detail-buy-cost"
            >
              {{ formatCopper(row.buyCostCopper) }}
            </span>
          </dd>

          <!-- All materials = Own materials + Bought materials (+ estimated notes): the table's Materials column. -->
          <dt class="calculation__strong">
            All materials
          </dt>
          <dd class="numeric calculation__strong">
            <span class="calc-negative" data-test="detail-materials">
              {{ formatCopper(row.totalMaterialsCopper) }}
            </span>
          </dd>

          <!-- Result -->
          <dt class="calculation__quiet" data-test="detail-profit-before-fee-label">
            Profit before TP fees
          </dt>
          <dd class="numeric calculation__quiet" data-test="detail-profit-before-fee">
            <span v-if="notTradeable" class="money money--none not-tradeable-amount" data-test="detail-profit-before-fee-not-tradeable">{{ unsignedCopper(row.totalProfitBeforeFeeCopper) }} *</span>
            <template v-else>{{ formatSignedCopper(row.totalProfitBeforeFeeCopper) }}</template>
          </dd>

          <dt class="calculation__strong">
            Profit <span data-test="detail-total-profit-fee-note">after 15% TP fees</span>
            <span
              v-if="row.currencyCosts && row.currencyCosts.costs.length && row.currencyCosts.goldMarginIsConditional"
              class="value-note"
              data-test="detail-currency-exclusion"
            >
              Excluding costs for other currencies
            </span>
          </dt>

          <dd class="numeric calculation__strong">
            <span
              :class="notTradeable ? 'money money--none not-tradeable-amount' : `money money--${moneyTone(row.totalProfitCopper)}`"
              data-test="detail-total-profit"
            >
              <template v-if="notTradeable">{{ unsignedCopper(row.totalProfitCopper) }} *</template>
              <template v-else>{{ formatSignedCopper(row.totalProfitCopper) }}</template>
            </span>
          </dd>
        </dl>

        <p v-if="notTradeable" class="meta" data-test="detail-not-tradeable-note">* {{ NOT_TRADEABLE_NOTE }}</p>

        <StockSaleBlock
          v-if="resolutionDetail?.sellFromStock && resolutionDetail.sellFromStock.items.length > 0"
          :stock="resolutionDetail.sellFromStock"
        />

        <p v-if="bookUnavailable" class="meta" data-test="order-book-unavailable">{{ ORDER_BOOK_UNAVAILABLE_NOTE }}</p>

        <p
          v-if="row.unvaluedOwnedInput"
          class="value-note"
          data-test="detail-unvalued-owned-input"
        >
          {{ UNVALUED_MATERIAL_NOTE }}
        </p>

        <p
          v-if="row.currencyCosts && row.currencyCosts.costs.length && row.currencyCosts.goldMarginIsConditional && row.currencyCosts.walletState !== 'KNOWN'"
          class="value-note"
          data-test="detail-wallet-unknown"
        >
          Wallet balance unavailable; craftable count unconfirmed.
        </p>
        <p
          v-if="row.currencyCosts && row.currencyCosts.economicsFromHypotheticalCraft"
          class="value-note"
          data-test="detail-hypothetical"
        >
          No craft is currently possible; figures describe one hypothetical craft.
        </p>
      </section>

      <!-- Crafting resolution -->
      <section
        class="detail__section"
        aria-labelledby="detail-tree-heading"
      >
        <h3 class="sub-title" id="detail-tree-heading">
          Crafting resolution
        </h3>

        <CraftingResolution
          :phase="resolutionPhase"
          :detail="resolutionDetail"
          :failure="resolutionFailure"
          :requested-recipe-id="resolutionRecipeId"
        />
      </section>

      <!-- Shopping list -->
      <section
        class="detail__section"
        aria-labelledby="detail-materials-heading"
      >
        <h3 class="sub-title" id="detail-materials-heading">
          Materials still to buy
        </h3>

        <h4 class="detail__basis">
          {{ totalsLabel }}
        </h4>

        <p
          v-if="missingForAllCrafts === null"
          class="meta"
          data-test="missing-all-none"
        >
          Not supplied for this recipe.
        </p>

        <p
          v-else-if="missingForAllCrafts.length === 0"
          class="meta"
          data-test="missing-all-none"
        >
          Nothing needs to be bought.
        </p>

        <ul
          v-else
          class="material-list"
          data-test="missing-all"
        >
          <li
            v-for="item in missingForAllCrafts"
            :key="item.itemId"
            data-test="missing-item"
          >
            <span class="material-name">
              <ItemIcon
                :icon-url="item.iconUrl"
                :item-id="item.itemId"
                loading="lazy"
              />

              {{ materialLabel(item) }}
            </span>

            <span class="material-quantity numeric">
              {{ formatStackQuantity(item.quantity) }}
            </span>

            <span class="meta">
              {{ materialQuoteText(item) }}
            </span>

            <span v-if="keepNote(item.itemId) !== null" class="meta" data-test="keep-target-note">
              {{ keepNote(item.itemId) }}
            </span>
          </li>
        </ul>
      </section>

    </template>
  </section>
</template>

<style scoped>
.not-tradeable-amount { color: var(--color-muted); }
.detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.detail > * + * {
  margin-top: 0;
}

/* Item */

.detail__heading {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.detail__name {
  font-size: var(--text-lg);
  overflow-wrap: anywhere;
}

/* Sections */

.detail__section {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.detail__basis {
  color: var(--color-muted);
  font-size: var(--text-sm);
  font-weight: 500;
}

/* Calculation */

.calculation {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: var(--space-2) var(--space-3);
  margin: 0;
  align-items: baseline;
}

.calculation dt,
.calculation dd {
  margin: 0;
}

.calculation dt .info-dialog {
  display: inline-flex;
  vertical-align: middle;
}

.calculation dd {
  white-space: nowrap;
}

/* The stop reason sits directly under the count, across the full calculation width, in body text. */
.calculation dd.calculation__reason {
  grid-column: 1 / -1;
  white-space: normal;
}

/* Second row of a currency: small, slightly indented beneath its label. */
.calculation dt.calculation__sub {
  padding-left: var(--space-4);
  font-size: var(--text-sm);
}

/*
 * Price per item and item count are inputs/context rather than
 * profit/cost results, so keep them visually quiet.
 */
.calculation__info {
  color: var(--color-muted);
}

/* A group of the accounting list starts under a rule. */
.calculation__subtotal {
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.calculation__strong {
  font-weight: 700;
}

/* Profit before fees is a stepping stone, so it is smaller and grey. */
.calculation__quiet {
  color: var(--color-muted);
  font-size: var(--text-sm);
}

.calculation dd a {
  margin-left: var(--space-2);
  font-size: var(--text-sm);
}

.value-note {
  display: block;
  color: var(--color-muted);
  font-size: var(--text-sm);
  font-weight: 400;
}

/*
 * Explicit colors for this accounting view.
 * These use the same semantic CSS variables as the application.
 */
.calc-positive {
  color: var(--color-success, #6fdc9a);
}

.calc-negative {
  color: var(--color-danger, #ff7b72);
}

/* Shopping list */

.material-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
  font-size: var(--text-sm);
}

.material-list li {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 0 var(--space-3);
}

.material-name {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  overflow-wrap: anywhere;
}

.material-quantity {
  white-space: nowrap;
}

.material-list .meta {
  grid-column: 1 / -1;
}
.expected-note {
  display: block;
  min-width: 0;
  white-space: normal; /* the parent .numeric cell is nowrap; the note wraps on its own line */
  text-align: left;
  overflow-wrap: anywhere;
}
</style>
