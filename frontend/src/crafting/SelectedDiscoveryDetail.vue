<script setup lang="ts">
import { UNVALUED_MATERIAL_NOTE } from './unvaluedMaterial'
import { computed } from 'vue'
import type { CraftingDiscoveryResolutionResponse, CraftingRow, DiscoveryPriceMode, MissingItem } from '@/api/types'
import ItemIcon from '@/items/ItemIcon.vue'
import CraftingResolution from './CraftingResolution.vue'
import { formatCopper, formatSignedCopper, moneyTone, NO_VALUE } from './formatCopper'
import { materialLabel, recipeLabel, wikiUrl } from './recipeLabel'
import { formatStackQuantity } from './formatStackQuantity'
import { NOT_TRADEABLE_NOTE, NOT_TRADEABLE_VALUE } from './marketTable'
import type { ResolutionPhase } from './useResolutionDetail'

const props = defineProps<{
  row: CraftingRow | null
  hiddenBySearch: boolean
  placeholder: string
  /** The page's Prices setting: INSTANT (worst case) or LISTING (best case). */
  priceMode: DiscoveryPriceMode | null
  resolutionPhase: ResolutionPhase
  resolutionDetail: CraftingDiscoveryResolutionResponse | null
  resolutionFailure: string | null
  resolutionRecipeId: number | null
}>()

const wikiHref = computed(() => props.row === null ? null : wikiUrl(props.row.outputName))
/**
 * The personal view (own materials used, missing parts bought) is the resolution response's row,
 * not the table's market row; it is absent until that response for this recipe has arrived.
 */
const personalRow = computed<CraftingRow | null>(() => {
  const detailRow = props.resolutionDetail?.row ?? null
  return detailRow !== null && detailRow.recipeId === props.row?.recipeId ? detailRow : null
})
const purchases = computed<MissingItem[] | null>(() => personalRow.value?.missingToBuyOne ?? null)
const quote = computed(() => personalRow.value?.outputPrice ?? null)
const listingMode = computed(() => props.priceMode === 'LISTING')
const priceLabel = computed(() => `Price 1 item (${listingMode.value ? 'Listing sell' : 'Instant sell'})`)
/** The quote's value for the page's Prices setting; Instant sell is the quote's buy side, Listing sell its sell side. */
const unitPrice = computed(() => (listingMode.value ? quote.value?.sellUnitCopper : quote.value?.buyUnitCopper) ?? null)
/** Only a loaded personal row without any quote is untradeable; while loading the value is just missing. */
const outputQuoteUnavailable = computed(() =>
  personalRow.value !== null && quote.value?.buyUnitCopper == null && quote.value?.sellUnitCopper == null
)

</script>

<template>
  <section class="panel detail" aria-labelledby="discovery-detail-heading" data-test="discovery-detail">
    <h2 id="discovery-detail-heading" class="box-title">Selected result</h2>

    <p v-if="row === null" class="meta" data-test="discovery-detail-placeholder">
      {{ placeholder }}
    </p>

    <template v-else>
      <div class="stack">
        <div class="detail__heading">
          <ItemIcon :icon-url="row.iconUrl" :item-id="row.outputItemId" loading="eager" :size="32" />
          <h3 class="detail__name" data-test="discovery-detail-name">{{ recipeLabel(row) }}</h3>
        </div>
        <p class="meta" data-test="discovery-detail-identity">
          {{ row.disciplines }} · recipe level {{ row.minRating }}<template v-if="row.outputCount > 1"> · produces {{ row.outputCount }}</template>
        </p>
        <a v-if="wikiHref !== null" class="meta" :href="wikiHref" target="_blank" rel="noopener noreferrer" data-test="discovery-detail-wiki">
          GW2 Wiki: {{ recipeLabel(row) }}
        </a>
      </div>

      <p v-if="hiddenBySearch" class="notice notice--info" data-test="discovery-detail-hidden">
        This recipe is hidden by the current search.
      </p>

      <section class="detail__section" aria-labelledby="discovery-calculation-heading">
        <h3 class="sub-title" id="discovery-calculation-heading">Calculation</h3>
        <dl class="detail-values" data-test="discovery-detail-calculation">
          <dt class="info">{{ priceLabel }}</dt>
          <dd class="numeric info" data-test="discovery-detail-unit-price">
            <span v-if="outputQuoteUnavailable" data-test="discovery-detail-output-unavailable">
              {{ NO_VALUE }}
              <a v-if="wikiHref !== null" :href="wikiHref" target="_blank" rel="noopener noreferrer">Not available on TP<span class="visually-hidden"> (GW2 Wiki: {{ recipeLabel(row) }})</span></a>
              <template v-else>Not available on TP</template>
            </span>
            <template v-else>{{ formatCopper(unitPrice) }}</template>
          </dd>
          <dt class="rule strong">Total sell value</dt>
          <dd class="numeric rule strong"><span class="calc-positive" data-test="discovery-detail-output-revenue">{{ row.outputTradeable === false ? NOT_TRADEABLE_VALUE : formatCopper(personalRow?.totalSellValueCopper ?? null) }}</span></dd>
          <dt class="rule">Own materials</dt>
          <dd class="numeric rule calc-negative" data-test="discovery-detail-own-materials">{{ formatCopper(personalRow?.totalMatsSellValueCopper ?? null) }}</dd>
          <dt>Bought materials</dt>
          <dd class="numeric calc-negative" data-test="discovery-detail-bought-materials">{{ formatCopper(personalRow?.buyCostCopper ?? null) }}</dd>
          <dt class="strong">All materials</dt>
          <dd class="numeric strong calc-negative" data-test="discovery-detail-all-materials">{{ formatCopper(personalRow?.totalMaterialsCopper ?? null) }}</dd>
          <dt class="meta rule" data-test="discovery-detail-profit-before-fee-label">Profit before TP fees</dt>
          <dd class="numeric meta rule" data-test="discovery-detail-profit-before-fee">{{ row.outputTradeable === false ? `${NOT_TRADEABLE_VALUE} *` : formatSignedCopper(personalRow?.totalProfitBeforeFeeCopper ?? null) }}</dd>
          <dt class="strong">Profit <span data-test="discovery-detail-fee-note">after 15% TP fees</span></dt>
          <dd class="numeric strong">
            <span :class="row.outputTradeable === false ? 'money money--none not-tradeable-amount' : `money money--${moneyTone(personalRow?.totalProfitCopper ?? null)}`" data-test="discovery-detail-profit">
              {{ row.outputTradeable === false ? `${NOT_TRADEABLE_VALUE} *` : formatSignedCopper(personalRow?.totalProfitCopper ?? null) }}
            </span>
          </dd>
        </dl>
        <p v-if="row.outputTradeable === false" class="meta" data-test="discovery-detail-not-tradeable-note">* {{ NOT_TRADEABLE_NOTE }}</p>
        <p v-if="row.unvaluedOwnedInput || personalRow?.unvaluedOwnedInput" class="value-note"
          data-test="discovery-detail-unvalued-owned-input">{{ UNVALUED_MATERIAL_NOTE }}</p>
      </section>

      <section class="detail__section" aria-labelledby="discovery-tree-heading">
        <h3 class="sub-title" id="discovery-tree-heading">Crafting resolution</h3>
        <CraftingResolution :phase="resolutionPhase" :detail="resolutionDetail" :failure="resolutionFailure"
          :requested-recipe-id="resolutionRecipeId" show-recipe-knowledge />
      </section>

      <section class="detail__section" aria-labelledby="discovery-materials-heading">
        <h3 class="sub-title" id="discovery-materials-heading">Materials still to buy</h3>
        <p v-if="purchases === null" class="meta">{{ NO_VALUE }}</p>
        <p v-else-if="purchases.length === 0" class="meta">Nothing needs to be bought.</p>
        <ul v-else class="material-list" data-test="discovery-missing-items">
          <li v-for="item in purchases" :key="item.itemId" data-test="discovery-missing-item">
            <span class="material-name"><ItemIcon :icon-url="item.iconUrl" :item-id="item.itemId" loading="lazy" />{{ materialLabel(item) }}</span>
            <span class="material-quantity numeric">{{ formatStackQuantity(item.quantity) }}</span>
            <span class="material-price">Price / item: {{ formatCopper(item.purchaseUnitPriceCopper) }}</span>
            <span class="material-total">Total: {{ formatCopper(item.totalPurchaseCostCopper) }}</span>
          </li>
        </ul>
      </section>

    </template>
  </section>
</template>

<style scoped>
.not-tradeable-amount { color: var(--color-muted); }
.detail { display: flex; flex-direction: column; gap: var(--space-4); }
.detail > * + * { margin-top: 0; }
.detail__heading { display: flex; align-items: center; gap: var(--space-2); }
.detail__name { font-size: var(--text-lg); overflow-wrap: anywhere; }
.detail__section { display: flex; flex-direction: column; gap: var(--space-2); padding-top: var(--space-3); border-top: 1px solid var(--color-border); }
.detail-values { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: var(--space-2) var(--space-3); margin: 0; align-items: baseline; }
.detail-values dt, .detail-values dd { margin: 0; white-space: nowrap; }
.detail-values dd a { margin-left: var(--space-2); font-size: var(--text-sm); }
.detail-values .rule { padding-top: var(--space-2); border-top: 1px solid var(--color-border); }
.detail-values .strong { font-weight: 700; }
.detail-values .info, .detail-values .quiet { color: var(--color-muted); }
.detail-values .quiet { font-size: var(--text-sm); }
.calc-positive { color: var(--color-success, #6fdc9a); }
.calc-negative { color: var(--color-danger, #ff7b72); }
.material-list { display: flex; flex-direction: column; gap: var(--space-2); margin: 0; padding: 0; list-style: none; font-size: var(--text-sm); }
.material-list li { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: var(--space-1) var(--space-3); }
.material-name { display: flex; align-items: center; gap: var(--space-2); overflow-wrap: anywhere; }
.material-price, .material-total { grid-column: 1 / -1; color: var(--color-muted); }
</style>
