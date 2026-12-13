<script setup lang="ts">
import { computed, onActivated, onDeactivated, onMounted, ref, watch } from 'vue'
import { craftingApi, type CraftingApi } from '@/api/craftingApi'
import {
  CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS,
  type CraftingRow,
  type EffectiveSettings
} from '@/api/types'
import PageHeader from '@/shell/PageHeader.vue'
import HiddenByFilters from '@/shell/HiddenByFilters.vue'
import { pendingProfitSearch, takeProfitSearch } from '@/materials/profitSearchIntent'
import { useMaterialProtection } from '@/materials/materialProtectionState'
import AboutTradingPostPrices from '@/items/AboutTradingPostPrices.vue'
import DetailsForNerds from '@/shell/DetailsForNerds.vue'
import CraftingProfitTable from './CraftingProfitTable.vue'
import MaterialProtectionControl from './MaterialProtectionControl.vue'
import ProfitRefreshStatus from './ProfitRefreshStatus.vue'
import StaleDataStatus from '@/shell/StaleDataStatus.vue'
import ProfitSettingsForm from './ProfitSettingsForm.vue'
import ResultDisplayControls from './ResultDisplayControls.vue'
import ListLimitControls from './ListLimitControls.vue'
import ScopeSelector from './ScopeSelector.vue'
import SelectedResultDetail from './SelectedResultDetail.vue'
import { timerAlarm, useCraftingProfit, type RecoveryAlarm } from './useCraftingProfit'
import { calculationKey, useProfitResolution, type CalculationInputs } from './useProfitResolution'
import { useProfitTableView, type SortKey } from './useProfitTableView'
import { useIngredientSearch } from './useIngredientSearch'
import { hasStoredKey } from '@/api/accountSession'
import { syncApi } from '@/api/syncApi'
import type { SyncApi } from '@/api/syncApi'

/**
 * The clock, the waiting and the budget timer the bounded refresh recovery is measured by.
 * Injectable so a test can drive the five-minute budget deterministically — including while a
 * request it never answers is pending; in the browser they are the real ones.
 */
export interface RefreshClock {
  now(): number
  sleep(milliseconds: number): Promise<void>
  alarm(milliseconds: number): RecoveryAlarm
}

const props = withDefaults(
  defineProps<{ api?: CraftingApi; refreshApi?: SyncApi; refreshClock?: RefreshClock | null; waiting?: boolean; reloadKey?: number }>(),
  {
    waiting: false,
    reloadKey: 0,
    api: () => craftingApi,
    refreshApi: () => syncApi,
    refreshClock: null
  }
)

const profit = useCraftingProfit(props.api, {
  readTaskStatus: (statusUrl: string) => props.refreshApi.readTaskStatus(statusUrl),
  startAccountRefresh: () => props.refreshApi.startProfitDataRefresh(),
  hasKey: hasStoredKey,
  now: () => props.refreshClock?.now() ?? Date.now(),
  sleep: (milliseconds: number) =>
    props.refreshClock === null
      ? new Promise<void>((resolve) => window.setTimeout(resolve, milliseconds))
      : props.refreshClock.sleep(milliseconds),
  alarm: (milliseconds: number) =>
    props.refreshClock === null ? timerAlarm(milliseconds) : props.refreshClock.alarm(milliseconds)
})
const protection = useMaterialProtection()
const ingredientRecipeIds = ref<ReadonlySet<number>>(new Set())
const table = useProfitTableView(profit.rows, ingredientRecipeIds)
useIngredientSearch(props.api, table.searchText, ingredientRecipeIds)
const resolution = useProfitResolution(props.api)

// While the account bootstrap runs the screen stands in its final frame, inert, and asks for nothing.
let openRequested = false
function openOnce(): void {
  if (openRequested || props.waiting) return
  openRequested = true
  void profit.open()
}
onMounted(openOnce)
watch(() => props.waiting, openOnce)
// "Try again" after a failed bootstrap: the one load that follows the successful retry.
watch(() => props.reloadKey, () => { void profit.open() })

const calculationInputs = computed<CalculationInputs | null>(() => {
  if (profit.isLoading.value || !profit.hasResult.value) return null
  const scope = profit.effectiveScope.value
  const settings = profit.appliedSettings.value
  if (scope === null || settings === null) return null
  return { scope, settings, calculationId: profit.freshness.value?.calculationId ?? null }
})

let isViewActive = true
/** Reactive mirror of `isViewActive`, so watchers reconsider work on (de)activation. */
const viewActive = ref(true)
/** Identity of the detail held across a deactivation, so an unchanged return does not ask again. */
let heldDetailKey: string | null = null

function detailKey(recipeId: number, inputs: CalculationInputs): string {
  return `${recipeId}|${calculationKey(inputs)}|${inputs.calculationId ?? 'none'}`
}

function syncResolution(): void {
  const recipeId = table.selectedRecipeId.value
  const inputs = calculationInputs.value

  if (!isViewActive || recipeId === null || inputs === null) {
    heldDetailKey = null
    resolution.invalidate()
    return
  }

  const key = detailKey(recipeId, inputs)
  if (heldDetailKey === key && resolution.requestedRecipeId.value === recipeId && isSettled(resolution.phase.value)) {
    heldDetailKey = null
    return // unchanged return: the completed matching detail is still the right one
  }
  heldDetailKey = null
  void resolution.request(recipeId, {
    ...inputs,
    orderBookVersion: table.selectedRow.value?.orderBook?.booksVersion ?? null
  })
}

/*
 * The detail is re-requested for a changed selection, changed effective inputs and — since
 * STORY-WEB-034 — a changed input *generation*: a replacement calculation computed the row from
 * newer inputs, so the explanation beside it has to be the new generation's as well. The display
 * controls are still not part of this, so re-ordering or filtering the table invalidates nothing
 * (`docs/ARCHITECTURE.md` section 7: context, generation and request guards reject late
 * detail answers; an unchanged completed detail is reused on return).
 */
watch(
  () =>
    `${table.selectedRecipeId.value ?? 'none'}|${calculationKey(calculationInputs.value)}` +
    `|${calculationInputs.value?.calculationId ?? 'none'}`,
  () => syncResolution()
)

function isSettled(phase: string): boolean {
  return phase === 'ready' || phase === 'unavailable' || phase === 'absent'
}

onDeactivated(() => {
  isViewActive = false
  viewActive.value = false
  const recipeId = table.selectedRecipeId.value
  const inputs = calculationInputs.value
  if (recipeId !== null && inputs !== null && isSettled(resolution.phase.value)
    && resolution.requestedRecipeId.value === recipeId) {
    // Completed work cannot produce a late answer; keep it only to compare on return.
    heldDetailKey = detailKey(recipeId, inputs)
  } else {
    heldDetailKey = null
    resolution.invalidate() // pending or failed work is abandoned; late answers are rejected
  }
})

/**
 * Search handed over by Bank/Materials "Open Crafting Profit": the calculation settings and display
 * filters return to their defaults and the item is put in the search (`docs/UI_SPEC.md` section 1).
 * Kept items (material protection) are not part of this and stay as they are.
 */
function takeSearchIntent(): void {
  const text = takeProfitSearch(protection.state.accountId)
  if (text === null) return
  table.resetDisplayFilters()
  table.searchText.value = text
  void profit.resetToDefaults()
}
watch(pendingProfitSearch, takeSearchIntent, { immediate: true })
onActivated(() => {
  takeSearchIntent()
  isViewActive = true
  viewActive.value = true
  syncResolution()
})

/**
 * The row the displayed explanation actually belongs to.
 *
 * Normally the selected table row. When the backend answered the detail request with
 * `RECALCULATED_FOR_CHANGED_INPUTS`, the inputs moved on since the table result, so its tree does
 * **not** explain the provisional row that is still in the table — the response's own row is the
 * matching context, and that is what the panel reads (AC3). The table itself keeps the result it
 * was given until a whole replacement calculation arrives; only this one panel follows the detail.
 */
const detailRow = computed<CraftingRow | null>(() => {
  const selected = table.selectedRow.value
  if (selected === null) return null

  const detail = resolution.detail.value
  if (detail === null || detail.consistency !== CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS) {
    return selected
  }
  return detail.row ?? selected
})

/** True while the panel is showing the detail's own row rather than the table's, as above. */
const isDetailRecalculated = computed(
  () =>
    table.selectedRow.value !== null &&
    resolution.detail.value?.consistency === CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS
)

/**
 * A detail recalculated for newer inputs than the list means the list is older than the data
 * (`docs/UI_SPEC.md` section 4, "Newer detail, older list"). The page then starts the same list
 * refresh as the Refresh button, once per list generation and never while a load or recovery runs.
 * Selection, search, filters and sort live outside the profit state and are not touched.
 */
let refreshStartedForList: string | null | undefined
watch(
  [
    isDetailRecalculated,
    () => profit.freshness.value?.calculationId ?? null,
    profit.isLoading,
    profit.isRecovering,
    viewActive
  ],
  ([recalculated, listId, loading, recovering, active]) => {
    // Never offscreen (deactivation stops recovery); reconsidered on activation.
    if (!active || !recalculated || loading || recovering) return
    if (refreshStartedForList === listId) return
    refreshStartedForList = listId
    // Background refresh (isRecovering, never isLoading): the list stays on screen.
    void profit.retryRefresh()
  }
)

const isEmptyResult = computed(() => profit.hasResult.value && profit.rows.value.length === 0)

/** Nothing is listed and no display filter is why: the search itself finds nothing. */
const isFilteredEmpty = computed(
  () => profit.rows.value.length > 0 && table.matchingRows.value.length === 0
    && table.hiddenByFiltersCount.value === 0
)

const matchingCount = computed(() => table.matchingRows.value.length)
const calculatedCount = computed(() => profit.rows.value.length)
const maximumRejected = ref(false)

const LIMIT_TEST_IDS = {
  limit: 'opportunities-limit',
  max: 'max-displayed',
  showAll: 'show-all',
  rejected: 'max-displayed-rejected',
  summary: 'summary'
}

/** The counts are shown whenever a result is shown; while that list is being refreshed they are the last ones. */
const showSummary = computed(
  () => !profit.isLoading.value && profit.requestError.value === null && !profit.isPending.value
    && !isEmptyResult.value && profit.hasResult.value
)
/** Pulses exactly when the refresh status chip does: a background refresh runs and has not failed. */
const summaryUpdating = computed(
  () => showSummary.value && profit.isRecovering.value && profit.recoveryFailure.value === null
)

const activeRestrictions = computed<string[]>(() => {
  const active: string[] = []
  const needle = table.searchText.value.trim()

  if (needle !== '') active.push(`search “${needle}”`)
  if (table.hideZeroCraftable.value) active.push('hiding a craftable count of 0')
  if (table.hideNotAllowed.value) active.push('hiding recipes reported as not allowed')
  if (table.hideNonPositiveProfit.value) active.push('hiding a profit of 0 or less')

  return active
})

const detailPlaceholder = computed(() => {
  if (profit.isLoading.value) return 'Details appear once the calculation has answered.'

  if (profit.requestError.value !== null) {
    return 'Nothing to show yet: the opportunities could not be loaded.'
  }

  if (profit.isPending.value) {
    return 'Nothing to show yet: your account data is still loading.'
  }

  if (isEmptyResult.value) {
    return 'Nothing to show: no recipe fits these settings.'
  }

  return 'Choose a recipe to see what to buy and how to craft it.'
})

function onSearchInput(event: Event): void {
  const target = event.target
  if (target instanceof HTMLInputElement) table.searchText.value = target.value
}

function onScopeSelected(scopeOptionId: string): void {
  void profit.selectScope(scopeOptionId)
}

/** Stands in for the settings until the first answer so the controls panel has its final size. */
const placeholderSettings: EffectiveSettings = {
  useOwnMats: true,
  allowBuying: true,
  maxBuyCopper: 0,
  listingSell: false,
  listingBuy: false,
  allowDailyCrafts: false
}
const formSettings = computed(() => profit.settings.value ?? placeholderSettings)
/** The placeholder values are not editable until the backend has answered once. */
const settingsInert = computed(() => profit.settings.value === null || undefined)

function onSettingsApplied(settings: EffectiveSettings): void {
  if (profit.settings.value === null) return
  void profit.applySettings(settings)
}

function onCalculate(): void {
  void profit.calculate()
}

function onSort(key: SortKey): void {
  table.toggleSort(key)
}

function onSelect(recipeId: number): void {
  table.select(recipeId)
}

/**
 * Both the header's refresh control and the failed-request retry. Each asks for the calculation
 * again and nothing else: the backend answers from its last successfully synchronized inputs and
 * admits the refresh those inputs still need, so these controls start no synchronization of their own and
 * no System Status visit is involved. What happens after the answer — polling the advertised tasks
 * and replacing the result, including the one explicit keyed admission when the backend reports a
 * credential is needed — is the bounded recovery cycle in `useCraftingProfit`.
 */
function onReload(): void {
  void profit.reload()
}

/**
 * The one shared refresh button: normally the page's reload; after a recovery failed it is the page's bounded
 * explicit retry of that recovery (the same two actions the page had behind two separate buttons).
 */
function onRefresh(): void {
  if (profit.recoveryFailure.value !== null) void profit.retryRefresh()
  else void profit.reload()
}

const staleState = computed<'idle' | 'refreshing' | 'loading' | 'failed'>(() =>
  profit.recoveryFailure.value !== null ? 'failed'
    : profit.isRecovering.value ? 'refreshing'
      : profit.isLoading.value || props.waiting ? 'loading' : 'idle')

/** The backend's freshness detail lines: only while a refresh runs on a pending result or after it failed. */
const showStatusDetails = computed(() =>
  profit.recoveryFailure.value !== null || (profit.isPending.value && profit.isRecovering.value))

function onMaximumDisplayedChange(event: Event): void {
  const target = event.target
  if (!(target instanceof HTMLInputElement)) return
  maximumRejected.value = !table.setMaxDisplayed(Number(target.value))
}
</script>

<template>
  <div class="screen">
    <PageHeader heading="Crafting Profit">
      <!-- The shared stale-data convention; its one button is this page's refresh (the calculation is
           asked for again and the backend admits the refresh its inputs still need). -->
      <template #buttons>
        <StaleDataStatus :state="staleState" :has-data="profit.hasResult.value" :disabled="waiting" @refresh="onRefresh">
          <template v-if="showStatusDetails" #details>
            <ProfitRefreshStatus
              :is-recovering="profit.isRecovering.value"
              :is-provisional="profit.isProvisional.value"
              :is-pending="profit.isPending.value"
              :failure="profit.recoveryFailure.value"
              :freshness="profit.freshness.value"
            />
          </template>
        </StaleDataStatus>
      </template>
      <template #info>
        <AboutTradingPostPrices v-if="profit.hasResult.value" />
        <DetailsForNerds page="profit" />
      </template>
    </PageHeader>

    <section class="controls-panel" aria-label="Crafting profit controls" :inert="waiting || undefined">
      <div class="controls-grid">
        <section
          class="control-column control-column--calculation"
          aria-labelledby="calculation-heading"
          data-test="calculation-controls"
        >
          <h3 id="calculation-heading" class="box-title">Calculation</h3>

          <div class="calculation-layout">
            <div class="calculation-layout__main">
              <ScopeSelector
                :options="profit.scopeOptions.value"
                :selected-id="profit.selectedScopeId.value"
                @select="onScopeSelected"
              />

              <ProfitSettingsForm
                :settings="formSettings"
                :inert="settingsInert"
                layout-part="values"
                @apply="onSettingsApplied"
                @calculate="onCalculate"
              />
            </div>

            <div class="calculation-layout__checks">
              <ProfitSettingsForm
                :settings="formSettings"
                :inert="settingsInert"
                layout-part="checks"
                @apply="onSettingsApplied"
              >
                <template #after-allow-buying>
                  <MaterialProtectionControl />
                </template>
              </ProfitSettingsForm>
            </div>
          </div>

          <button
            type="button"
            class="button--primary calculate-button"
            data-test="profit-calculate"
            :disabled="profit.settings.value === null || !profit.hasPendingChanges.value || profit.isLoading.value"
            :aria-busy="profit.isLoading.value"
            @click="onCalculate"
          >
            Calculate
          </button>
        </section>

        <section class="control-column control-column--display">
          <ResultDisplayControls
            :hide-zero-craftable="table.hideZeroCraftable.value"
            :hide-not-allowed="table.hideNotAllowed.value"
            :hide-non-positive-profit="table.hideNonPositiveProfit.value"
            @update:hide-zero-craftable="table.hideZeroCraftable.value = $event"
            @update:hide-not-allowed="table.hideNotAllowed.value = $event"
            @update:hide-non-positive-profit="table.hideNonPositiveProfit.value = $event"
          >
            <template #search>
              <label class="search">
                <span>Search</span>
                <input
                  type="search"
                  data-test="search"
                  placeholder="Recipe, level, item id, discipline"
                  :value="table.searchText.value"
                  @input="onSearchInput"
                />
              </label>
            </template>

            <template #list>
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
            </template>
          </ResultDisplayControls>
        </section>
      </div>

      <p
        v-if="profit.selectorError.value !== null"
        class="notice notice--warning"
        data-test="selector-error"
      >
        The scope options could not be loaded, so only the backend's default scope is offered.
      </p>
    </section>

    <div class="results-split">
      <section
        class="results-split__main stack"
        aria-label="Crafting opportunities"
        data-test="results-region"
      >
        <p
          v-if="profit.isLoading.value || waiting"
          class="notice notice--info"
          role="status"
          data-test="loading"
        >
          Loading crafting opportunities…
        </p>

        <p
          v-else-if="profit.requestError.value !== null"
          class="notice notice--error"
          data-test="request-error"
        >
          The calculation could not be loaded, so no result is shown for this scope.


          <span class="notice__actions">
            <button type="button" data-test="request-retry" @click="onReload">
              Try again
            </button>
          </span>
        </p>

        <!--
          HTTP 202: there were no usable synchronized inputs, so the backend calculated nothing.
          That is not an empty result and no row is invented from it (AC1) — the refresh status
          above says what is missing and what is running.
        -->
        <p
          v-else-if="profit.isPending.value"
          class="notice notice--info"
          role="status"
          data-test="pending"
        >
          No crafting opportunities have been calculated yet, because the account data they need has
          not finished synchronizing. The results appear here as soon as it has.
        </p>

        <p v-else-if="isEmptyResult" class="notice" data-test="empty">
          No recipe fits these settings. Try another discipline or allow buying.
        </p>

        <template v-else-if="profit.hasResult.value">
          <p v-if="isFilteredEmpty" class="notice" data-test="no-matches">
            No recipe matches the current search and display filters. The calculation returned
            {{ calculatedCount }}
            {{ calculatedCount === 1 ? 'recipe' : 'recipes' }} and still holds all
            of them; change the search or switch a filter off to see them again.

            <span
              class="meta detail-line"
              data-test="active-restrictions"
            >
              Currently applied: {{ activeRestrictions.join(' · ') }}
            </span>
          </p>

          <template v-else>
            <div
              v-if="table.matchingRows.value.length > 0"
              class="table-region"
              role="region"
              aria-label="Crafting opportunities, scrollable"
              tabindex="0"
            >
              <CraftingProfitTable
                :rows="table.visibleRows.value"
                :sort-key="table.sortKey.value"
                :sort-direction="table.sortDirection.value"
                :selected-recipe-id="table.selectedRecipeId.value"
                @sort="onSort"
                @select="onSelect"
              />
            </div>
            <HiddenByFilters
              :count="table.hiddenByFiltersCount.value"
              @show="table.showHiddenByFilters()"
            />
          </template>
        </template>
      </section>

      <SelectedResultDetail
        class="results-split__aside"
        tabindex="0"
        :row="detailRow"
        :hidden-reason="table.selectionHiddenReason.value"
        :settings="profit.appliedSettings.value"
        :placeholder="detailPlaceholder"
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
/* The heading spans both input columns; controls start together on the next row. */
.control-column--calculation {
  display: grid;
  grid-template-columns: minmax(0, 55fr) minmax(0, 45fr);
  column-gap: var(--space-5);
  align-items: start;
}

.control-column--calculation > .box-title {
  grid-column: 1 / -1;
  grid-row: 1;
}

.calculation-layout {
  display: contents;
}

.calculation-layout__main,
.calculation-layout__checks {
  min-width: 0;
}

.calculation-layout__checks {
  grid-column: 2;
  grid-row: 2;
}

.calculation-layout__main {
  grid-column: 1;
  grid-row: 2;
}

.calculation-layout__main {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.calculate-button {
  grid-column: 1 / -1;
  grid-row: 3;
  justify-self: end;
  margin-top: var(--space-3);
}

@media (max-width: 1100px) {
  .control-column--calculation {
    grid-template-columns: 1fr;
  }
  .calculation-layout__checks,
  .calculation-layout__main {
    grid-column: 1;
    grid-row: auto;
  }
  .calculate-button {
    grid-row: auto;
  }
}


.control-column--display {
  display: flex;
  align-items: flex-start;
}
</style>
