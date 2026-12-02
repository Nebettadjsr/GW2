<script setup lang="ts">
import { computed } from 'vue'
import InfoDialog from '@/shell/InfoDialog.vue'
import { useMaterialProtection, type SelectionView } from '@/materials/materialProtectionState'

const props = defineProps<{ view: SelectionView; itemIds: readonly number[] }>()
const protection = useMaterialProtection()
const ready = computed(() => protection.state.status === 'ready')
const committedCount = computed(() => new Set([...protection.committedFor(props.view), ...Object.keys(protection.quantitiesFor(props.view)).map(Number)]).size)
const selectedIds = computed(() => new Set(protection.committedFor(props.view)))
const pageFullySelected = computed(() => props.itemIds.length > 0 && props.itemIds.every(id => selectedIds.value.has(id)))
const storageNotice = computed(() => {
  switch (protection.state.diagnostic) {
    case null: return null
    case 'quota-exceeded': return 'Browser storage is full, so this selection could not be saved. It stays usable in this tab only and will not be kept after you restart or reload.'
    case 'corrupt':
    case 'unsupported-version': return 'The previously saved selection could not be read, so it was ignored. Selections you make now are kept in this tab and may not be kept after you restart.'
    default: return 'Your browser cannot save or restore this selection. It stays usable in this tab only and will not be kept after you restart or reload.'
  }
})
function togglePage(): void {
  protection.togglePendingGroup(props.itemIds, props.view)
}
function items(n: number): string { return `${n} ${n === 1 ? 'item' : 'items'}` }
</script>

<template>
  <section v-if="ready" class="selection-bar" aria-label="Set-aside items selection" data-test="selection-bar">
    <div class="selection-bar__line">
      <p class="selection-bar__committed" data-test="selection-committed">
        Set aside: {{ items(committedCount) }}.
      </p>
      <InfoDialog test-id="set-aside-about" trigger-label="About setting aside" heading="About setting aside">
        <p>Saving up for a legendary? Set aside the materials you need.</p>
        <p class="selection-bar__how" data-test="set-aside-about-click"><strong>Click</strong> a stack: set aside all of it.</p>
        <p class="selection-bar__how" data-test="set-aside-about-menu"><strong>Right-click → Set aside…</strong>: only part, e.g. 250 of 300 Ectos.</p>
        <p>In Crafting Profit, tick <strong>Exclude set-aside items</strong> and every recipe is calculated without them.</p>
      </InfoDialog>
    </div>
    <p v-if="storageNotice" class="notice notice--warning" role="status" data-test="selection-storage-notice">{{ storageNotice }}</p>
    <span class="selection-bar__actions">
      <button type="button" class="button--secondary" :disabled="itemIds.length === 0" data-test="selection-toggle" @click="togglePage()">{{ pageFullySelected ? 'Deselect all' : 'Select all' }}</button>
    </span>
  </section>
</template>

<style scoped>
.selection-bar { margin-block: var(--space-3); display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--space-2); }
.selection-bar p { margin: 0; }
.selection-bar__line { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); }
.selection-bar__how { margin: var(--space-1) 0; }
.selection-bar__actions { display: flex; flex-wrap: wrap; gap: var(--space-2); min-width: 0; max-width: 100%; }
.selection-bar__actions [data-test='selection-toggle'] { min-inline-size: 8.5em; }
</style>
