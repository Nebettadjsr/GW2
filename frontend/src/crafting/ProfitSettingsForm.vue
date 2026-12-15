<script setup lang="ts">
import { computed, ref } from 'vue'
import type { EffectiveSettings } from '@/api/types'
import InfoHint from '@/shell/InfoHint.vue'
import ExpertModeInfo from './ExpertModeInfo.vue'

const props = withDefaults(
  defineProps<{
    settings: EffectiveSettings | null
    layoutPart?: 'values' | 'checks' | 'all'
  }>(),
  {
    layoutPart: 'all'
  }
)

const emit = defineEmits<{ apply: [settings: EffectiveSettings]; calculate: [] }>()

const showValues = computed(
  () => props.layoutPart === 'values' || props.layoutPart === 'all'
)

const showChecks = computed(
  () => props.layoutPart === 'checks' || props.layoutPart === 'all'
)

const maxBuyGold = computed(() => {
  if (props.settings === null) return 0
  return Math.floor(props.settings.maxBuyCopper / 10000)
})

const maxBuySilver = computed(() => {
  if (props.settings === null) return 0
  return Math.floor((props.settings.maxBuyCopper % 10000) / 100)
})

const maxBuyCopperPart = computed(() => {
  if (props.settings === null) return 0
  return props.settings.maxBuyCopper % 100
})

/**
 * Text typed into a coin input but not yet committed. Vue re-applies a bound `value` on every
 * re-render (also when a backend echo replaces `settings`), so the input shows the draft while it exists.
 * It ends on change, Enter and blur; the input then shows the (clamped) settings value again.
 */
const draft = ref<{ gold: string | null; silver: string | null; copper: string | null }>({
  gold: null,
  silver: null,
  copper: null
})
type CoinPart = 'gold' | 'silver' | 'copper'

function onDraftInput(part: CoinPart, event: Event): void {
  if (event.target instanceof HTMLInputElement) draft.value[part] = event.target.value
}

function endDraft(part: CoinPart): void {
  draft.value[part] = null
}

function emitWith(changed: Partial<EffectiveSettings>): void {
  if (props.settings === null) return
  emit('apply', { ...props.settings, ...changed })
}

function checkedValue(event: Event): boolean | null {
  const target = event.target
  return target instanceof HTMLInputElement ? target.checked : null
}

function isListingMode(event: Event): boolean | null {
  const target = event.target
  return target instanceof HTMLSelectElement
    ? target.value === 'listing'
    : null
}

function numberValue(event: Event): number | null {
  const target = event.target
  if (!(target instanceof HTMLInputElement)) return null

  const value = Number(target.value)
  if (!Number.isFinite(value)) return null

  return value
}

function onUseOwnMatsChange(event: Event): void {
  const useOwnMats = checkedValue(event)
  if (useOwnMats !== null) {
    emitWith({ useOwnMats })
  }
}

function onAllowBuyingChange(event: Event): void {
  const allowBuying = checkedValue(event)
  if (allowBuying !== null) {
    emitWith({ allowBuying })
  }
}

function onAllowDailyCraftsChange(event: Event): void {
  const allowDailyCrafts = checkedValue(event)
  if (allowDailyCrafts !== null) {
    emitWith({ allowDailyCrafts })
  }
}

const expertEnabled = computed(
  () => props.settings !== null && props.settings.useOwnMats && props.settings.allowBuying
)

function onExpertModeChange(event: Event): void {
  const expertMode = checkedValue(event)
  if (expertMode !== null) {
    emitWith({ expertMode })
  }
}

function onListingSellChange(event: Event): void {
  const listingSell = isListingMode(event)
  if (listingSell !== null) {
    emitWith({ listingSell })
  }
}

function onListingBuyChange(event: Event): void {
  const listingBuy = isListingMode(event)
  if (listingBuy !== null) {
    emitWith({ listingBuy })
  }
}

function emitMaxBuy(gold: number, silver: number, copper: number): void {
  const normalizedGold = Math.max(0, Math.trunc(gold))
  const normalizedSilver = Math.max(0, Math.min(99, Math.trunc(silver)))
  const normalizedCopper = Math.max(0, Math.min(99, Math.trunc(copper)))

  emitWith({
    maxBuyCopper:
      normalizedGold * 10000 +
      normalizedSilver * 100 +
      normalizedCopper
  })
}

function onMaxBuyGoldChange(event: Event): void {
  const value = numberValue(event)
  if (value === null) return

  emitMaxBuy(
    value,
    maxBuySilver.value,
    maxBuyCopperPart.value
  )
}

function onMaxBuySilverChange(event: Event): void {
  const value = numberValue(event)
  if (value === null) return

  emitMaxBuy(
    maxBuyGold.value,
    value,
    maxBuyCopperPart.value
  )
}

function onMaxBuyCopperChange(event: Event): void {
  const value = numberValue(event)
  if (value === null) return

  emitMaxBuy(
    maxBuyGold.value,
    maxBuySilver.value,
    value
  )
}

/** Enter takes over the typed value first (it is not committed by `change` yet), then asks to calculate. */
function onMaxBuyGoldEnter(event: Event): void {
  onMaxBuyGoldChange(event)
  emit('calculate')
}

function onMaxBuySilverEnter(event: Event): void {
  onMaxBuySilverChange(event)
  emit('calculate')
}

function onMaxBuyCopperEnter(event: Event): void {
  onMaxBuyCopperChange(event)
  emit('calculate')
}
</script>

<template>
  <div
    v-if="settings !== null"
    class="settings"
    data-test="settings-form"
  >
    <!-- LEFT SIDE -->
    <div v-if="showValues" class="settings__values">
      <div class="setting-row setting-row--max-buy">
        <span class="setting-row__label">Max buy</span>

        <label class="coin-input">
          <input
            type="number"
            min="0"
            step="1"
            data-test="setting-maxBuyGold"
            :value="draft.gold ?? maxBuyGold"
            aria-label="Maximum buy price in gold"
            @input="onDraftInput('gold', $event)"
            @change="onMaxBuyGoldChange($event); endDraft('gold')"
            @blur="endDraft('gold')"
            @keydown.enter="onMaxBuyGoldEnter($event); endDraft('gold')"
          />
          <span>g</span>
        </label>

        <label class="coin-input">
          <input
            type="number"
            min="0"
            max="99"
            step="1"
            data-test="setting-maxBuySilver"
            :value="draft.silver ?? maxBuySilver"
            aria-label="Maximum buy price in silver"
            @input="onDraftInput('silver', $event)"
            @change="onMaxBuySilverChange($event); endDraft('silver')"
            @blur="endDraft('silver')"
            @keydown.enter="onMaxBuySilverEnter($event); endDraft('silver')"
          />
          <span>s</span>
        </label>

        <label class="coin-input">
          <input
            type="number"
            min="0"
            max="99"
            step="1"
            data-test="setting-maxBuyCopper"
            :value="draft.copper ?? maxBuyCopperPart"
            aria-label="Maximum buy price in copper"
            @input="onDraftInput('copper', $event)"
            @change="onMaxBuyCopperChange($event); endDraft('copper')"
            @blur="endDraft('copper')"
            @keydown.enter="onMaxBuyCopperEnter($event); endDraft('copper')"
          />
          <span>c</span>
        </label>
      </div>

      <div class="price-settings">
        <div class="price-setting">
          <label for="sell-price">Sell price</label>

          <select
            id="sell-price"
            data-test="setting-listingSell"
            :value="settings.listingSell ? 'listing' : 'instant'"
            @change="onListingSellChange"
          >
            <option value="instant">Instant sell</option>
            <option value="listing">Listing sell</option>
          </select>
        </div>

        <div class="price-setting">
          <label for="buy-price">Buy price</label>

          <select
            id="buy-price"
            data-test="setting-listingBuy"
            :value="settings.listingBuy ? 'listing' : 'instant'"
            @change="onListingBuyChange"
          >
            <option value="instant">Instant buy</option>
            <option value="listing">Listing buy</option>
          </select>
        </div>
      </div>
    </div>

    <!-- RIGHT SIDE -->
    <div v-if="showChecks" class="settings__checks">
      <label class="check-row">
        <input
          type="checkbox"
          data-test="setting-useOwnMats"
          :checked="settings.useOwnMats"
          @change="onUseOwnMatsChange"
        />
        <span>Use own materials</span>
      </label>

      <label class="check-row">
        <input
          type="checkbox"
          data-test="setting-allowBuying"
          :checked="settings.allowBuying"
          @change="onAllowBuyingChange"
        />
        <span>Allow buying</span>
      </label>

      <slot name="after-allow-buying" />

      <span class="check-row">
        <label class="check-row">
          <input
            type="checkbox"
            data-test="setting-allowDailyCrafts"
            :checked="settings.allowDailyCrafts"
            @change="onAllowDailyCraftsChange"
          />
          <span>Craft time-gated items</span>
        </label>
        <InfoHint
          label="About time-gated items"
          text="Some materials can be crafted only once a day. Ticked: they are crafted as often as needed."
          data-test="daily-craft-info"
        />
      </span>

      <span class="check-row" :class="{ 'check-row--disabled': !expertEnabled }">
        <label class="check-row">
          <input
            type="checkbox"
            data-test="setting-expertMode"
            :checked="expertEnabled && settings.expertMode === true"
            :disabled="!expertEnabled"
            @change="onExpertModeChange"
          />
          <span>Expert mode</span>
        </label>
        <ExpertModeInfo />
      </span>

    </div>
  </div>
</template>

<style scoped>
.settings {
  min-width: 0;
}

.settings__checks {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-2);
}

.settings__values{
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.setting-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 2.5rem;
}

.setting-row__label {
  white-space: nowrap;
}

.setting-row--max-buy .setting-row__label {
  margin-right: 0.25rem;
}

.coin-input {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
}

.coin-input input {
  width: 3.25rem;
}

.coin-input:first-of-type input {
  width: 6.5rem; /* at least 4 digits plus the browser number spinner */
}

.price-settings {
  display: flex;
  flex-direction: row;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-5);
  min-width: 0;
}

.price-setting {
  display: flex;
  flex-direction: row;
  align-items: center;
  gap: var(--space-2);
  white-space: nowrap;
}

.price-setting label {
  display: inline;
  margin: 0;
}

.price-setting select {
  width: 9rem;
}

.check-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 0;
}

.check-row--disabled {
  color: var(--color-muted);
}

@media (max-width: 700px) {
  .price-settings {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
