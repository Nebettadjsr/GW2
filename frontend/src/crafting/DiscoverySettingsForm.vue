<script setup lang="ts">
import type { EffectiveDiscoverySettings } from '@/api/types'

const props = defineProps<{ settings: EffectiveDiscoverySettings | null }>()
const emit = defineEmits<{ apply: [settings: EffectiveDiscoverySettings] }>()

function emitWith(changed: Partial<EffectiveDiscoverySettings>): void {
  if (props.settings !== null) emit('apply', { ...props.settings, ...changed })
}

function onPriceModeChange(event: Event): void {
  if (!(event.target instanceof HTMLSelectElement)) return
  const mode = event.target.value
  if (mode === 'INSTANT' || mode === 'LISTING') emitWith({ priceMode: mode })
}
</script>

<template>
  <div v-if="settings !== null" class="settings" data-test="discovery-settings-form">
    <label class="price-setting">
      <span>Prices</span>
      <select data-test="discovery-setting-priceMode" :value="settings.priceMode" @change="onPriceModeChange">
        <option value="LISTING">Best case – listing</option>
        <option value="INSTANT">Worst case – instant</option>
      </select>
    </label>
  </div>
</template>

<style scoped>
.price-setting { display: flex; align-items: center; gap: var(--space-2); white-space: nowrap; }
.price-setting select { min-width: 12rem; }
</style>
