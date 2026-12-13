<script setup lang="ts">
import { computed, onActivated, onDeactivated, onMounted, watch } from 'vue'
import { hasStoredKey } from '@/api/accountSession'
import { craftingApi, type CraftingApi } from '@/api/craftingApi'
import { syncApi, type SyncApi } from '@/api/syncApi'
import type { EffectiveDiscoverySettings } from '@/api/types'
import TradingPostPriceDisclaimer from '@/items/TradingPostPriceDisclaimer.vue'
import DetailsForNerds from '@/shell/DetailsForNerds.vue'
import PageHeader from '@/shell/PageHeader.vue'
import StaleDataStatus from '@/shell/StaleDataStatus.vue'
import HiddenByFilters from '@/shell/HiddenByFilters.vue'
import ListLimitControls from './ListLimitControls.vue'
import DiscoveryScopeSelector from './DiscoveryScopeSelector.vue'
import DiscoverySettingsForm from './DiscoverySettingsForm.vue'
import DiscoveryTable from './DiscoveryTable.vue'
import SelectedDiscoveryDetail from './SelectedDiscoveryDetail.vue'
import { useCraftingDiscovery } from './useCraftingDiscovery'
import {
  discoveryCalculationKey,
  useDiscoveryResolution,
  type DiscoveryCalculationInputs
} from './useDiscoveryResolution'
import { useDiscoveryTableView, type DiscoverySortKey } from './useDiscoveryTableView'
import { useIngredientSearch } from './useIngredientSearch'
import { ref } from 'vue'

/** Crafting Discovery evaluates one attempt per missing recipe for the selected character. Eligibility and all calculation inputs remain backend-owned; search and sort are view state. */
const props = withDefaults(defineProps<{ api?: CraftingApi; refreshApi?: SyncApi; waiting?: boolean; reloadKey?: number }>(), {
  waiting: false,
  reloadKey: 0,
  api: () => craftingApi,
  refreshApi: () => syncApi
})

const discovery = useCraftingDiscovery(props.api, {
  startAccountRefresh: () => props.refreshApi.startProfitDataRefresh(),
  readTaskStatus: (statusUrl: string) => props.refreshApi.readTaskStatus(statusUrl),
  hasKey: hasStoredKey
})
const ingredientRecipeIds = ref<ReadonlySet<number>>(new Set())
const table = useDiscoveryTableView(discovery.rows, ingredientRecipeIds, discovery.ownedRecipeIds)
useIngredientSearch(props.api, table.searchText, ingredientRecipeIds)
const resolution = useDiscoveryResolution(props.api)

// While the account bootstrap runs the screen stands in its final frame, inert, and asks for nothing.
let openRequested = false
function openOnce(): void {
  if (openRequested || props.waiting) return
  openRequested = true
  void discovery.open()
}
onMounted(openOnce)
watch(() => props.waiting, openOnce)
// "Try again" after a failed bootstrap: the one load that follows the successful retry.
watch(() => props.reloadKey, () => { void discovery.open() })

/** Effective inputs echoed by the backend; detail is never calculated from browser defaults or row values. */
const calculationInputs = computed<DiscoveryCalculationInputs | null>(() => {
  if (discovery.isLoading.value || !discovery.hasResult.value) return null
  const scope = discovery.effectiveScope.value
  const settings = discovery.settings.value
  if (scope === null || settings === null) return null
  return {
    scope,
    settings
  }
})

/**
 * Whether this screen is the one the user is looking at. It is kept alive behind another destination,
 * so "left the view" has to be tracked rather than assumed from unmounting.
 */
let isViewActive = true

/**
 * Asks for the selected recipe's detail, or invalidates the one on screen when there is nothing valid
 * to ask about. One request per selection, never one per row: the comparison list itself causes no
 * detail request at all.
 */
function syncResolution(): void {
  const recipeId = table.selectedRecipeId.value
  const inputs = calculationInputs.value
  if (!isViewActive || recipeId === null || inputs === null) {
    resolution.invalidate()
    return
  }
  void resolution.request(recipeId, inputs)
}

/**
 * The events `docs/ARCHITECTURE.md` section 7 (context/generation guards) names for invalidating a detail,
 * and nothing else. The key deliberately
 * contains the selected recipe, backend's echoed scope/settings and applied result version —
 * sorting and searching are absent from it, so re-ordering the list leaves a valid detail alone. A
 * started reload empties `calculationInputs` while it is in flight, which clears the tree immediately
 * and asks again against the answer that replaces it.
 */
watch(
  () =>
    `${table.selectedRecipeId.value ?? 'none'}|${discoveryCalculationKey(calculationInputs.value)}|${discovery.resultVersion.value}`,
  () => syncResolution()
)

// Leaving invalidates the detail even though the page survives; returning asks again, freshly.
onDeactivated(() => {
  isViewActive = false
  resolution.invalidate()
})

onActivated(() => {
  isViewActive = true
  syncResolution()
})

/** Empty means the backend answered successfully with no candidates, not that nothing was asked. */
const isEmptyResult = computed(() => discovery.hasResult.value && discovery.rows.value.length === 0)
const isSearchEmpty = computed(
  () => discovery.rows.value.length > 0 && table.matchingRows.value.length === 0
)

/** The player-facing empty state: names the level the search covered, so the answer is self-explanatory. */
const emptyText = computed(() => {
  const rating = discovery.effectiveScope.value?.rating
  return rating === undefined
    ? 'Nothing left to discover.'
    : `Nothing left to discover up to level ${rating}.`
})

/** How many candidates the search keeps, and how many the backend actually calculated. */
const matchingCount = computed(() => table.matchingRows.value.length)
const maximumRejected = ref(false)
const calculatedCount = computed(() => discovery.rows.value.length)

const LIMIT_TEST_IDS = {
  limit: 'discovery-limit',
  max: 'discovery-max-displayed',
  showAll: 'discovery-show-all',
  rejected: 'discovery-max-displayed-rejected',
  summary: 'discovery-summary'
}

/** The counts are known only while a result is shown; otherwise the line keeps its space, empty. */
const showSummary = computed(
  () => !discovery.isLoading.value && discovery.canCalculate.value && discovery.requestError.value === null
    && discovery.hasResult.value && !isEmptyResult.value
)
/** The shown list is being refreshed: the last counts stay and pulse. */
const summaryUpdating = computed(() => showSummary.value && discovery.isRefreshing.value)

/** What the detail region says when nothing is selected, in the results region's own situation. */
const detailPlaceholder = computed(() => {
  // Loading first, for the same reason the results region orders its states that way: while the
  // selector is still being read, "no character is available" is not yet known to be true.
  if (discovery.isLoading.value) return 'Details appear once the calculation has answered.'
  if (!discovery.canCalculate.value)
    return 'Nothing to show: no character has a crafting discipline yet.'
  if (discovery.requestError.value !== null)
    return 'Nothing to show yet: the recipes could not be loaded.'
  if (isEmptyResult.value)
    return 'Nothing left to discover for this character and discipline.'
  return 'Choose a recipe to see what one discovery costs.'
})

function onSearchInput(event: Event): void {
  const target = event.target
  if (target instanceof HTMLInputElement) table.searchText.value = target.value
}

function onScopeSelected(scopeOptionId: string): void {
  void discovery.selectScope(scopeOptionId)
}

/** Stands in for the settings until the first answer so the controls panel has its final size. */
const placeholderSettings: EffectiveDiscoverySettings = { priceMode: 'INSTANT', allowDailyCrafts: false }
const formSettings = computed(() => discovery.settings.value ?? placeholderSettings)
/** The placeholder values are not editable until the backend has answered once. */
const settingsInert = computed(() => discovery.settings.value === null || undefined)

function onSettingsApplied(settings: EffectiveDiscoverySettings): void {
  if (discovery.settings.value === null) return
  void discovery.applySettings(settings)
}

function onSort(key: DiscoverySortKey): void {
  table.toggleSort(key)
}

function onOnlyOwnedChange(event: Event): void {
  if (event.target instanceof HTMLInputElement) table.onlyOwned.value = event.target.checked
}

function onSelect(recipeId: number): void {
  table.select(recipeId)
}

function onMaximumDisplayedChange(event: Event): void {
  const target = event.target
  if (!(target instanceof HTMLInputElement)) return
  maximumRejected.value = !table.setMaxDisplayed(Number(target.value))
  if (maximumRejected.value) target.value = String(table.maxDisplayed.value)
}

function onReload(): void {
  void discovery.reload()
}

function onRefresh(): void {
  void discovery.refreshNow()
}

/** Loading only for opening/scope/settings; the Refresh button shows the refreshing state. */
const refreshState = computed<'idle' | 'refreshing' | 'loading' | 'failed'>(() => {
  if (discovery.isLoading.value || props.waiting) return 'loading'
  if (discovery.isRefreshing.value) return 'refreshing'
  return discovery.refreshFailed.value ? 'failed' : 'idle'
})
</script>

<template>
  <div class="screen">
    <PageHeader heading="Crafting Discovery">
      <template #buttons>
        <StaleDataStatus :state="refreshState" :has-data="discovery.hasResult.value" :disabled="waiting" @refresh="onRefresh">
          <template v-if="discovery.refreshNotice.value !== null" #details>
            <p data-test="discovery-refresh-notice">{{ discovery.refreshNotice.value }}</p>
          </template>
        </StaleDataStatus>
      </template>
      <template #info>
        <TradingPostPriceDisclaimer v-if="discovery.hasResult.value" />
        <DetailsForNerds page="discovery" />
      </template>
    </PageHeader>

    <section class="controls-panel" aria-label="Discovery controls" :inert="waiting || undefined">
      <div class="controls-grid">
        <!-- Discovery always evaluates one craft per recipe. These are the only calculation
             controls; search affects the displayed rows, not the backend calculation. -->
        <section
          class="control-column control-column--calculation"
          aria-labelledby="discovery-calculation-heading"
          data-test="discovery-calculation-controls"
        >
          <h3 id="discovery-calculation-heading" class="box-title">Calculation</h3>
          <div class="calculation-body">
            <DiscoveryScopeSelector
              :options="discovery.scopeOptions.value"
              :selected-id="discovery.selectedScopeId.value"
              @select="onScopeSelected"
            />
            <DiscoverySettingsForm :settings="formSettings" :inert="settingsInert" @apply="onSettingsApplied" />
          </div>
        </section>

        <section
          class="control-column control-column--display"
          aria-labelledby="discovery-display-heading"
          data-test="discovery-display-controls"
        >
          <h3 id="discovery-display-heading" class="box-title">Displayed results</h3>
          <label class="search">
            <span>Search</span>
            <input
              type="search"
              data-test="discovery-search"
              placeholder="Recipe, level, item id, discipline"
              :value="table.searchText.value"
              @input="onSearchInput"
            />
          </label>
          <label class="check-row">
            <input
              type="checkbox"
              data-test="discovery-only-owned"
              :checked="table.onlyOwned.value"
              @change="onOnlyOwnedChange"
            />
            <span>Only with owned materials</span>
          </label>
          <ListLimitControls
            :max-displayed="table.maxDisplayed.value"
            :show-all="table.showAll.value"
            :maximum-rejected="maximumRejected"
            :matching-count="matchingCount"
            :calculated-count="calculatedCount"
            :summary-visible="showSummary"
            :summary-updating="summaryUpdating"
            :test-ids="LIMIT_TEST_IDS"
            @max-change="onMaximumDisplayedChange"
            @update:show-all="table.showAll.value = $event"
          />
        </section>
      </div>

      <p
        v-if="discovery.selectorError.value !== null"
        class="notice notice--warning"
        data-test="discovery-selector-error"
      >
        The character and discipline options could not be loaded, so no discovery calculation was
        requested — this page has no default character to fall back on.
        <span class="notice__actions">
          <button type="button" data-test="discovery-selector-retry" @click="onReload">Try again</button>
        </span>
      </p>
    </section>

    <div class="results-split">
      <section
        class="results-split__main stack"
        aria-label="Discoverable recipes"
        data-test="discovery-results-region"
      >
        <!--
          Loading comes first on purpose: the selector read is part of it, and until that has answered
          the page does not yet know whether there is a character discipline to offer. Claiming there
          is none while still looking would state something nothing has established.
        -->
        <p
          v-if="discovery.isLoading.value || waiting"
          class="notice notice--info"
          role="status"
          data-test="discovery-loading"
        >
          Looking for recipes this character can discover…
        </p>

        <p
          v-else-if="!discovery.canCalculate.value && discovery.selectorError.value === null"
          class="notice notice--warning"
          data-test="discovery-no-character"
        >
          No character has a crafting discipline yet.
        </p>

        <p
          v-else-if="discovery.requestError.value !== null"
          class="notice notice--error"
          data-test="discovery-request-error"
        >
          The calculation could not be loaded, so no result is shown for this character.
          <span class="notice__actions">
            <button type="button" data-test="discovery-request-retry" @click="onReload">
              Try again
            </button>
          </span>
        </p>

        <p v-else-if="isEmptyResult" class="notice" data-test="discovery-empty">
          {{ emptyText }}
        </p>

        <template v-else-if="discovery.hasResult.value">
          <p v-if="isSearchEmpty" class="notice" data-test="discovery-no-matches">
            No recipe matches the current search. The calculation returned {{ calculatedCount }}
            {{ calculatedCount === 1 ? 'recipe' : 'recipes' }} and still holds all of them; change the
            search to see them again.
          </p>

          <div
            v-else
            class="table-region"
            role="region"
            aria-label="Discoverable recipes, scrollable"
            tabindex="0"
          >
            <DiscoveryTable
              :rows="table.visibleRows.value"
              :sort-key="table.sortKey.value"
              :sort-direction="table.sortDirection.value"
              :selected-recipe-id="table.selectedRecipeId.value"
              @sort="onSort"
              @select="onSelect"
            />
          </div>
          <HiddenByFilters :count="table.hiddenByFiltersCount.value" @show="table.showHiddenByFilters()" />
        </template>
      </section>

      <!--
        `tabindex` because the panel becomes its own scroll container on a wide viewport: a detail
        taller than the viewport has to be scrollable by keyboard as well as by pointer.
      -->
      <SelectedDiscoveryDetail
        class="results-split__aside"
        tabindex="0"
        :row="table.selectedRow.value"
        :hidden-by-search="table.selectionHiddenBySearch.value"
        :placeholder="detailPlaceholder"
        :price-mode="discovery.settings.value?.priceMode ?? null"
        :resolution-phase="resolution.phase.value"
        :resolution-detail="resolution.detail.value"
        :resolution-failure="resolution.failure.value"
        :resolution-recipe-id="resolution.requestedRecipeId.value"
      />
    </div>
  </div>
</template>

<style scoped src="./resultScreenControls.css"></style>

<style scoped>
.control-column--display {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-3);
}

.control-column--display > .box-title {
  margin-bottom: 0;
  gap: var(--space-2);
}

.calculation-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.check-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}
</style>
