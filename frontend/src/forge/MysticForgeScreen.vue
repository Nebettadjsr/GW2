<script setup lang="ts">
import { computed, nextTick, provide, onActivated, onDeactivated, onMounted, ref, watch } from 'vue'
import { connection } from '@/api/accountSession'
import { mysticForgeApi, type MysticForgeApi } from '@/api/mysticForgeApi'
import type { ForgeCurrency, ForgeNotes, ForgeRecipeRow, NoteEstimate } from '@/api/types'
import { formatCopper } from '@/crafting/formatCopper'
import ItemIcon from '@/items/ItemIcon.vue'
import CoinAmount from '@/items/CoinAmount.vue'
import { itemRarityColor } from '@/items/itemRarity'
import ResultsTitleRow from '@/shell/ResultsTitleRow.vue'
import TradingPostPriceDisclaimer from '@/items/TradingPostPriceDisclaimer.vue'
import PageHeader from '@/shell/PageHeader.vue'
import StaleDataStatus from '@/shell/StaleDataStatus.vue'
import DetailsForNerds from '@/shell/DetailsForNerds.vue'
import HiddenByFilters from '@/shell/HiddenByFilters.vue'
import ResearchNoteEstimatePopup from '@/crafting/ResearchNoteEstimatePopup.vue'
import MysticForgeNode from './MysticForgeNode.vue'
import ForgeEquipmentDetail from './ForgeEquipmentDetail.vue'
import ForgeItemSummary from './ForgeItemSummary.vue'
import ForgeStarButton from './ForgeStarButton.vue'
import ForgeBrowseFilters from './ForgeBrowseFilters.vue'
import ForgeRecipePaths from './ForgeRecipePaths.vue'
import { pendingForgeSearch, takeForgeSearch } from './forgeSearchIntent'
import { forgeItemTypeLabel, forgeTileName, TARGET_DEBOUNCE_MS, parseTarget, useMysticForge } from './useMysticForge'
import { forgeAmountText, forgeTileAmount } from './forgeAmount'
import { forgeItemName } from './forgeItemName'
import { FORGE_INGREDIENT_NAMER, forgeIngredientNamer } from './forgeIngredientName'
import { isCompactDetail } from './forgeLayout'

/**
 * Mystic Forge: a Forge-only recipe overview built from cached catalogue metadata, and one selected
 * project planned by the backend for an exact target. Filtering, searching and paging only touch the
 * loaded catalogue; the planner runs once for the opened recipe and again only when its target changes.
 * No amount here is computed in the browser: costs, margins and quantities are the backend's.
 */
const props = withDefaults(defineProps<{ api?: MysticForgeApi }>(), { api: () => mysticForgeApi })
const f = useMysticForge(props.api)
const listScroll = ref(0)
const focusedRecipe = ref<number | null>(null)
const list = ref<HTMLElement | null>(null)
void TARGET_DEBOUNCE_MS

onMounted(() => f.activate())
/** Item id handed over by another screen: written into the search field, consumed once. */
function takeSearchIntent(): void {
  const itemId = takeForgeSearch(connection.accountId)
  if (itemId === null) return
  // KeepAlive may preserve an open project: close it so the requested overview is visible at once.
  if (f.selectedRecipeId.value !== null) f.back()
  // Only this entry resets: category, type, rarity and the calculation settings return to their defaults.
  f.resetToDefaults()
  f.setQuery(String(itemId))
}
watch(pendingForgeSearch, takeSearchIntent, { immediate: true })
onActivated(() => { takeSearchIntent(); f.activate() })
onDeactivated(() => f.deactivate())

const catalogueRows = computed(() => f.catalogue.value?.recipes ?? [])
const tileName = (r: ForgeRecipeRow) => forgeTileName(r, f.suffixes.value)
/** The tile's amount line: a span over all its recipes when they differ, else the representative recipe's own text. */
function tileQuantity(r: ForgeRecipeRow): { text: string, random: boolean } | null {
  const paths = f.tilePaths(r)
  const span = forgeTileAmount(paths)
  if (span !== null) return { text: span, random: paths.some(path => path.outcome !== 'FIXED') }
  if (r.outcome === 'EXPECTED') return { text: forgeAmountText(r).tile, random: true }
  return r.outcome === 'UNKNOWN_QUANTITY' ? { text: '?', random: true } : null
}
provide(FORGE_INGREDIENT_NAMER, (item) => forgeIngredientNamer(project.value?.output ?? null, catalogueRows.value)(item))
const detail = computed(() => f.selectedRecipeId.value !== null)
const row = computed(() => f.selectedRow.value)
const amountLabel = computed(() => {
  if (row.value?.outcome === 'UNKNOWN_QUANTITY' || row.value?.outcome === 'RANDOM_ITEM') return 'Batches'
  return row.value?.category === 'MATERIALS' ? 'Desired output quantity' : 'Amount'
})
const noFavorites = computed(() => f.tab.value === 'FAVORITES' && f.favoriteCount.value === 0)
const project = computed(() => f.currentProject.value)
const projectLayout = computed(() => row.value !== null)
/** Weapon/Armor details whose direct-input comparison is only unknown bound Gifts carry no usable economics. */
const showEconomics = computed(() => {
  const e = project.value?.economics
  if (!e) return false
  const gearOnlyUnknown = (row.value?.category === 'WEAPONS' || row.value?.category === 'ARMOR')
    && e.unpricedInputs.length > 0 && e.goldInputCopper === 0 && e.currencyInputs.length === 0
  return !gearOnlyUnknown
})
const referenceOnly = computed(() => project.value?.outcome === 'REFERENCE_RANDOM')
const batchTarget = computed(() => project.value?.targetKind === 'BATCHES' || row.value?.outcome !== 'FIXED')
/** The item summary reports its own bounded price rereads: running = `refreshing`, failed or stalled = `failed`. */
const summaryStatus = ref<'idle' | 'refreshing' | 'failed'>('idle')
const summaries = ref<{ start(): void } | null>(null)
/**
 * The one place that maps every loading flag to the header (failed > refreshing > loading > idle).
 * Running states (rereads, synchronisation) are `refreshing`; stalled or failed ones are `failed`.
 */
const headerState = computed<'idle' | 'refreshing' | 'loading' | 'failed'>(() => {
  const inDetail = detail.value
  if (f.catalogueError.value || f.catalogueStalled.value) return 'failed'
  if (inDetail && (f.stalled.value || f.sourceError.value || f.projectError.value || summaryStatus.value === 'failed')) return 'failed'
  if (f.catalogue.value?.completing === true) return 'refreshing'
  if (inDetail && (f.sourceRefreshing.value || f.pending.value || summaryStatus.value === 'refreshing')) return 'refreshing'
  if (f.catalogueLoading.value || (inDetail && f.projectLoading.value)) return 'loading'
  return 'idle'
})
/** Detail: account refresh and replan; a catalogue that failed or gave up completing is reloaded with it, since no other control is left. */
function refresh(): void {
  if (!detail.value) { f.retryCatalogue(); return }
  f.retry()
  summaries.value?.start()
  if (f.catalogueStalled.value || f.catalogueError.value) f.retryCatalogue()
}
const targetValid = computed(() => parseTarget(f.targetText.value) !== null)

function noteEstimate(n: ForgeNotes): NoteEstimate {
  return { perCraftNotes: 0, totalNotes: n.walletUsed ?? 0, perCraftCopper: 0, totalCopper: n.estimateCopper ?? 0,
    basisRecipeId: n.basisRecipeId, variants: n.variants }
}
function quote(value: number | null): string { return value === null ? 'Not traded / price unavailable' : formatCopper(value) }
function recipeNote(r: ForgeRecipeRow): string {
  return [r.materialTier ? `T${r.materialTier}` : null, r.weightClass, forgeItemTypeLabel(r)].filter(Boolean).join(' · ')
}
function moneyClass(v: number | null | undefined): string { return v == null ? '' : v < 0 ? 'money--loss' : 'money--gain' }
function signed(v: number | null | undefined): string { return v == null ? '—' : `${v > 0 ? '+' : ''}${formatCopper(v)}` }
function currencyDetail(c: ForgeCurrency): string {
  if (c.owned === null) return `need ${c.needed}, wallet unknown`
  return c.missing === null ? `need ${c.needed}, have ${c.owned}` : `need ${c.needed}, have ${c.owned}, missing ${c.missing}`
}

async function open(r: ForgeRecipeRow): Promise<void> {
  listScroll.value = window.scrollY
  focusedRecipe.value = r.recipeId
  f.open(r.recipeId)
  await nextTick()
  window.scrollTo?.(0, 0)
}
async function back(): Promise<void> {
  f.back()
  await nextTick()
  window.scrollTo?.(0, listScroll.value)
  list.value?.querySelector<HTMLElement>(`[data-recipe-id="${focusedRecipe.value}"]`)?.focus()
}
</script>

<template>
  <section class="screen forge" data-test="forge-screen">
    <PageHeader heading="Mystic Forge">
      <template #buttons>
        <StaleDataStatus :state="headerState" :has-data="detail ? project !== null : f.catalogue.value !== null" @refresh="refresh()">
          <button v-if="detail" type="button" class="button--refresh" data-test="forge-back" @click="back()">← All Mystic Forge recipes</button>
        </StaleDataStatus>
      </template>
      <template #info>
        <TradingPostPriceDisclaimer />
        <DetailsForNerds page="forge" />
      </template>
    </PageHeader>
    <p v-if="f.preferencesUnavailable.value" role="status" class="forge-note" data-test="forge-preferences-unavailable">Settings are kept for this visit; browser storage is unavailable.</p>

    <!-- The list stays mounted while a project is open so its filters, scroll and focus survive. -->
    <div v-show="!detail" ref="list" class="forge-overview" data-test="forge-overview">
      <ForgeBrowseFilters :category="f.tab.value" :subtype="f.subtype.value" :subtypes="f.subtypeOptions.value"
        :rarity="f.rarity.value" :rarities="f.rarityOptions.value" :query="f.query.value" :favorite-count="f.favoriteCount.value"
        @category="f.setTab($event)" @subtype="f.setSubtype($event)" @rarity="f.setRarity($event)" @query="f.setQuery($event)" />
      <div v-if="f.catalogue.value" id="forge-results" class="forge-results">
        <ResultsTitleRow data-test="forge-title-row">
          <template #title><h2 class="box-title">Recipes</h2></template>
        </ResultsTitleRow>
        <p class="forge-count" data-test="forge-count" aria-live="polite">{{ f.filtered.value.length }} items</p>
        <p v-if="noFavorites" class="forge-note" data-test="forge-no-favorites">No favorites yet. Click ☆ on a recipe.</p>
        <p v-else-if="!f.filtered.value.length && f.hiddenByFilters.value === 0" class="forge-note">No matching recipes.</p>
        <ul class="forge-list">
          <li v-for="r in f.visible.value" :key="r.recipeId" class="forge-card">
            <button type="button" class="forge-row" :data-recipe-id="r.recipeId" data-test="forge-row" @click="open(r)">
              <span class="forge-row__header">
                <ItemIcon :icon-url="r.iconUrl" :item-id="r.outputItemId" :size="48" />
                <span class="forge-row__main">
                  <strong :data-rarity="r.rarity" :style="{ color: itemRarityColor(r.rarity) }" :title="tileName(r)">{{ tileName(r) }}</strong>
                  <span class="forge-row__note" :title="recipeNote(r)" data-test="forge-row-note">{{ recipeNote(r) }}</span>
                  <span v-if="r.outcome === 'RANDOM_ITEM'" class="forge-row__quantity" data-test="forge-row-random-item">One of several items <span class="random-quantity-note" data-test="random-quantity-note" title="Random output">⚠</span></span>
                  <span v-if="tileQuantity(r)" class="forge-row__quantity" data-test="forge-row-quantity">{{ tileQuantity(r)!.text }} per batch <span v-if="tileQuantity(r)!.random" class="random-quantity-note" data-test="random-quantity-note" title="Random output quantity">⚠</span></span>
                </span>
              </span>
              <span v-if="r.outcome !== 'REFERENCE_RANDOM' && (r.buyUnitCopper != null || r.sellUnitCopper != null)" class="forge-row__prices" aria-label="Trading Post prices" data-test="forge-row-prices">
                <span v-if="r.sellUnitCopper != null" class="forge-row__price"><span>Instant buy</span><CoinAmount :copper="r.sellUnitCopper" /></span>
                <span v-if="r.buyUnitCopper != null" class="forge-row__price"><span>Instant sell</span><CoinAmount :copper="r.buyUnitCopper" /></span>
              </span>
            </button>
            <ForgeStarButton class="forge-card-star" :favorite="f.isFavorite(r)" data-test="forge-star" @toggle="f.toggleFavorite(r)" />
          </li>
        </ul>
        <button v-if="f.filtered.value.length > f.visible.value.length" type="button" data-test="forge-more" @click="f.showMore()">
          Show more ({{ f.filtered.value.length - f.visible.value.length }} more)
        </button>
        <HiddenByFilters v-if="!noFavorites" :count="f.hiddenByFilters.value" @show="f.showHiddenByFilters()" />
      </div>
    </div>

    <div v-if="detail" class="forge-detail" data-test="forge-detail">
      <ResultsTitleRow data-test="forge-detail-title-row">
        <template #title><h2 class="box-title">Recipe</h2></template>
      </ResultsTitleRow>
      <header v-if="row && !projectLayout" class="forge-detail__title">
        <ItemIcon :icon-url="row.iconUrl" :item-id="row.outputItemId" :size="40" loading="eager" />
        <h2 class="sub-title">{{ tileName(row) }}</h2>
        <a v-if="row.wikiUrl" :href="row.wikiUrl" target="_blank" rel="noopener noreferrer">Wiki</a>
      </header>
      <ForgeItemSummary v-if="projectLayout && row && !isCompactDetail(row)" ref="summaries" :key="row.outputItemId" :row="row" :name="tileName(row)" :output-acquisition="project?.outputAcquisition" :favorite="f.isFavorite(row)" @toggle-favorite="f.toggleFavorite(row)" @status="summaryStatus = $event" />
      <ForgeRecipePaths v-if="!projectLayout && row && f.selectedPaths.value.length > 1" :paths="f.selectedPaths.value" :selected="row.recipeId" :margins="f.pathMargins.value" @select="f.selectPath($event)" />
      <label v-if="!projectLayout" class="forge-target">
        {{ batchTarget ? 'Batches to run (output varies)' : 'Desired total output' }}
        <input type="text" inputmode="numeric" :value="f.targetText.value" data-test="forge-target"
          :aria-invalid="!targetValid" @input="f.setTarget(($event.target as HTMLInputElement).value)" />
      </label>
      <p v-if="!targetValid" role="alert" class="forge-missing">Enter a whole number from 1 to 1,000,000,000.</p>
      <p v-if="f.projectError.value" role="alert" data-test="forge-error">{{ f.projectError.value }}</p>

      <template v-if="project">
        <p v-if="project.incompleteReason" role="status" class="forge-note" data-test="forge-incomplete">{{ project.incompleteReason }}</p>
      </template>

      <ForgeEquipmentDetail v-if="projectLayout && row" :key="row.recipeId" :row="row" :project="project" :settings="f.settings.value" @update:settings="f.setSettings($event)" @refresh="refresh()">
        <template #item-summary>
          <ForgeItemSummary v-if="isCompactDetail(row)" ref="summaries" :key="row.outputItemId" :row="row" :name="tileName(row)" :output-acquisition="project?.outputAcquisition" compact :favorite="f.isFavorite(row)" @toggle-favorite="f.toggleFavorite(row)" @status="summaryStatus = $event" />
        </template>
        <template #recipe-path>
          <ForgeRecipePaths v-if="f.selectedPaths.value.length > 1" :paths="f.selectedPaths.value" :selected="row.recipeId" :margins="f.pathMargins.value" @select="f.selectPath($event)" />
        </template>
        <template #amount>
          <label class="forge-target forge-target--equipment">{{ amountLabel }}
            <input type="text" inputmode="numeric" :value="f.targetText.value" data-test="forge-target"
              :aria-invalid="!targetValid" @input="f.setTarget(($event.target as HTMLInputElement).value)" />
          </label>
        </template>
      </ForgeEquipmentDetail>

      <template v-if="project && !projectLayout">
        <section class="forge-summary" data-test="forge-summary">
          <h3 class="sub-title">Cost</h3>
          <p data-test="forge-known-gold">Known remaining gold cost{{ referenceOnly ? ' of the inputs' : '' }}: <strong class="numeric">{{ formatCopper(project.knownGoldCopper) }}</strong>
            <template v-if="project.goldCostPartial"> (partial: {{ project.complete ? 'some requirements are unpriced' : 'the plan is incomplete, so this is only the priced part' }})</template></p>
          <p v-if="project.unpricedItems.length" data-test="forge-unpriced">Unpriced: {{ project.unpricedItems.map((i) => forgeItemName(i.name)).join(', ') }}</p>
          <p v-if="row?.outcome === 'EXPECTED' && row.expectedMax !== null" data-test="forge-yield">Per batch: {{ forgeAmountText(row).text }}{{ forgeAmountText(row).calculatedWith ? `, expected ${row.expectedMean ?? '?'}` : '' }}. Only the guaranteed minimum counts as stock.</p>
          <p v-if="project.guaranteedOutput !== null && !referenceOnly" data-test="forge-output">Guaranteed output: {{ project.guaranteedOutput }}</p>
          <p v-else-if="project.batches > 0" data-test="forge-batches">{{ referenceOnly ? 'Inputs for ' : '' }}{{ project.batches }} requested batch{{ project.batches === 1 ? '' : 'es' }}</p>
        </section>

        <section v-if="project.currencies.length" data-test="forge-currencies">
          <h3 class="sub-title">Currencies</h3>
          <p v-if="!project.walletKnown" class="forge-note">Wallet unknown: balances are not available.</p>
          <ul><li v-for="c in project.currencies" :key="c.currencyId" data-test="forge-currency">
            <ItemIcon :icon-url="c.iconUrl" :item-id="null" :size="20" />
            <a v-if="c.wikiUrl" :href="c.wikiUrl" target="_blank" rel="noopener noreferrer">{{ c.name }}</a><template v-else>{{ c.name }}</template>
            — {{ currencyDetail(c) }}
          </li></ul>
        </section>

        <section v-if="project.notes" data-test="forge-notes">
          <h3 class="sub-title">Research Notes</h3>
          <p data-test="forge-notes-needed">Needed {{ project.notes.needed }}<template v-if="project.notes.walletKnown">; wallet used {{ project.notes.walletUsed }}, missing {{ project.notes.shortfall }} before production.</template><template v-else>; wallet unknown, so no production count or deficit is claimed.</template></p>
          <p v-if="project.notes.ownedContainers > 0" data-test="forge-notes-owned">Already owned: {{ project.notes.ownedContainers }} Peer Reviewed Research to open = {{ project.notes.ownedNotes }} Notes.</p>
          <p v-if="project.notes.containersCrafted > 0" data-test="forge-notes-production">Planned work{{ project.notes.producerLocked ? ' (recipe locked)' : '' }}: craft {{ project.notes.containersCrafted }} Peer Reviewed Research (150 Notes each) = {{ project.notes.producedNotes }} Notes.</p>
          <p v-if="project.notes.acquireContainers > 0" class="forge-missing" data-test="forge-notes-acquire">Still to acquire: {{ project.notes.acquireContainers }} Peer Reviewed Research with no available producer; {{ project.notes.uncoveredNotes }} Notes remain uncovered.</p>
          <p v-if="project.notes.surplus > 0" data-test="forge-notes-surplus">{{ project.notes.surplus }} Notes left over after covering the shortfall.</p>
          <p v-if="project.notes.walletUsed" data-test="forge-notes-estimate">
            Wallet Notes value: <template v-if="project.notes.estimateCopper !== null">≈ {{ formatCopper(project.notes.estimateCopper) }} <ResearchNoteEstimatePopup :estimate="noteEstimate(project.notes)" /></template>
            <template v-else>unavailable ({{ project.notes.estimateIssue }})</template>
          </p>
        </section>

        <section v-if="project.economics && showEconomics" data-test="forge-economics">
          <h3 class="sub-title">{{ project.economics.conditional ? 'Estimated conditional economics' : 'Economics' }}</h3>
          <p class="forge-note">Direct-input buy-all comparison for the whole project; {{ project.economics.fixedOutput ? 'output is fixed' : 'an estimate, not a guarantee' }}. Excludes unpriced inputs and currencies.</p>
          <dl class="forge-dl">
            <dt>Per-item bid quote</dt><dd data-test="forge-unit-quote">{{ quote(project.economics.outputUnitSellCopper) }}</dd>
            <template v-if="project.economics.expectedGrossProceedsCopper !== null">
              <dt>{{ project.economics.fixedOutput ? 'Total project proceeds' : `Estimated total proceeds (${project.batches} batch${project.batches === 1 ? '' : 'es'})` }}</dt>
              <dd data-test="forge-total-proceeds">{{ formatCopper(project.economics.expectedGrossProceedsCopper) }}</dd>
              <dt>Total Trading Post fees</dt><dd>{{ quote(project.economics.feeCopper) }}</dd>
              <dt>Total net proceeds</dt><dd>{{ quote(project.economics.expectedNetProceedsCopper) }}</dd>
            </template>
            <dt>Gold inputs</dt><dd>{{ formatCopper(project.economics.goldInputCopper) }}</dd>
            <template v-if="project.economics.marginCopper !== null">
              <dt>{{ project.economics.fixedOutput ? 'Margin' : 'Estimated margin' }}<template v-if="project.economics.conditional"> (conditional)</template></dt>
              <dd data-test="forge-margin" :class="['money', moneyClass(project.economics.marginCopper)]">{{ signed(project.economics.marginCopper) }}</dd>
            </template>
          </dl>
          <p v-if="project.economics.expectedGrossProceedsCopper === null" class="forge-note" data-test="forge-no-comparison">
            No Trading Post sell quote for the output, so no proceeds or margin comparison is shown. Use the known remaining costs, unpriced requirements and path below.</p>
          <p v-for="c in project.economics.currencyInputs" :key="c.currencyId" class="forge-note">Plus {{ c.needed }} {{ c.name }} (not priced in gold)</p>
        </section>
        <section v-if="project.seed" data-test="forge-seed">
          <h3 class="sub-title">Seed reuse</h3>
          <p>External seed units {{ project.seed.externalSeedUnits }}, reused {{ project.seed.reusedSeedUnits }}.
            Guaranteed net {{ project.seed.netGuaranteedOutput }} (gross {{ project.seed.grossGuaranteedOutput }});
            expected net ≈ {{ project.seed.netExpectedOutput }} (estimate).</p>
        </section>

        <section v-if="project.shopping.length" data-test="forge-shopping">
          <h3 class="sub-title">Shopping</h3>
          <ul><li v-for="s in project.shopping" :key="`${s.source}-${s.item.itemId}`" data-test="forge-shopping-line">
            <ItemIcon :icon-url="s.item.iconUrl" :item-id="s.item.itemId" :size="20" />
            {{ forgeItemName(s.item.name) }} × {{ s.toAcquire }} —
            <template v-if="s.source === 'VENDOR'">
              <span data-test="forge-shopping-vendor">vendor purchase ({{ s.purchases }} {{ s.purchases === 1 ? 'buy' : 'buys' }})</span><template v-if="s.knownCopper !== null"> for {{ formatCopper(s.knownCopper) }}</template><template v-for="c in s.currencyCosts" :key="c.currencyId"> for {{ c.count }} {{ c.name }}</template><template v-if="s.hint"> — {{ s.hint }}</template>
            </template>
            <template v-else-if="s.unitCopper === null">price unavailable</template>
            <template v-else>{{ formatCopper(s.unitCopper) }} each = {{ formatCopper(s.knownCopper) }}</template>
          </li></ul>
        </section>

        <section v-if="project.tree" data-test="forge-tree">
          <h3 class="sub-title">How to make it</h3>
          <ul class="forge-tree"><MysticForgeNode :node="project.tree" :depth="0" :reference="referenceOnly" /></ul>
        </section>
      </template>
    </div>
  </section>
</template>

<style scoped>
.forge-detail, .forge-detail > section { display: flex; flex-direction: column; gap: var(--space-3); }
.forge-detail > section { padding: var(--space-3) 0; }
.forge-detail h3, .forge-detail p, .forge-detail dl { margin: 0; }
.forge-overview, .forge-results { display: flex; flex-direction: column; gap: var(--space-3); }
.forge-list { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); grid-auto-rows: 12rem; gap: var(--space-4); list-style: none; padding: 0; margin: 0.5rem 0; }
.forge-list > li { display: flex; min-width: 0; }
.forge-card { position: relative; }
.forge-card-star { position: absolute; top: var(--space-2); right: var(--space-2); }
.forge-row { display: flex; flex-direction: column; align-items: stretch; justify-content: flex-start; gap: var(--space-3); width: 100%; height: 100%; min-width: 0; padding: var(--space-4); text-align: left; background: var(--color-raised); border: 1px solid var(--color-border); border-radius: var(--radius-panel); transition: border-color 150ms, background-color 150ms; }
.forge-row:hover { border-color: var(--color-secondary); background: color-mix(in srgb, var(--color-raised) 94%, var(--color-secondary)); }
.forge-row__header { padding-right: 28px; display: grid; grid-template-columns: 48px minmax(0, 1fr); align-items: start; gap: var(--space-3); min-width: 0; }
.forge-row__main { display: flex; flex-direction: column; gap: var(--space-1); min-width: 0; }
.forge-row__quantity { color: var(--color-muted); font-size: var(--text-sm); line-height: 1.4; }
.random-quantity-note { color: var(--warning, #b26a00); font-size: 0.8em; }
.forge-row__main strong { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 3; overflow: hidden; overflow-wrap: anywhere; line-height: 1.35; }
.forge-row__note { color: var(--color-muted); font-size: var(--text-sm); line-height: 1.4; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; min-width: 0; }
.forge-row__prices { display: flex; flex-direction: column; gap: var(--space-1); margin-top: auto; padding-top: var(--space-2); border-top: 1px solid var(--color-border); font-size: var(--text-sm); }
.forge-row__price { display: flex; justify-content: space-between; align-items: baseline; gap: var(--space-2); }
.forge-row__price > span:first-child { color: var(--color-muted); white-space: nowrap; }
.forge-row__price :deep(.coin-amount) { gap: 6px; }
.forge-row__price :deep(.coin) { width: 14px; height: 14px; }
.forge-detail { max-width: 100%; }
.forge-detail__title { display: flex; align-items: center; gap: 0.75rem; }
.forge-target input { width: 10ch; }
.forge-target--equipment { display: flex; flex-direction: column; gap: var(--space-2); }
.forge-target--equipment input { width: 100%; }
.forge-dl { display: grid; grid-template-columns: minmax(12rem, max-content) 1fr; gap: 0.25rem 1rem; }
.forge-note { color: var(--color-muted); white-space: normal; min-width: 0; }
.forge-missing { color: var(--color-warning); }
.forge-tree { padding: 0; }
</style>
