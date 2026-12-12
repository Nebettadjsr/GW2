<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { accountApi, type AccountApi } from '@/api/accountApi'
import type { MaterialCategory, MaterialStorage } from '@/api/types'
import PageHeader from '@/shell/PageHeader.vue'
import SetAsideAbout from './SetAsideAbout.vue'
import InventoryTile from './InventoryTile.vue'
import { useAccountRead } from './useAccountRead'
import StaleDataStatus from '@/shell/StaleDataStatus.vue'
import { automaticRefreshState } from '@/shell/automaticRefreshState'
import { useAutomaticAccountRefresh } from './useAutomaticAccountRefresh'
import MaterialItemActions, { type ItemActionTarget } from './MaterialItemActions.vue'
import ReservationNotes, { type ReservationNote } from './ReservationNotes.vue'
import MaterialSelectionBar from './MaterialSelectionBar.vue'
import { useMaterialProtection } from '@/materials/materialProtectionState'
import { MATERIAL_PRESETS, type MaterialPreset } from '@/materials/materialPresets'

const props = withDefaults(defineProps<{ api?: AccountApi }>(), { api: () => accountApi })
const materials = useAccountRead<MaterialStorage>(() => props.api.loadMaterials())
const automatic = useAutomaticAccountRefresh({
  operation: 'MATERIALS_SYNC',
  load: materials.load,
  stale: () => ['STALE', 'PENDING'].includes(materials.data.value?.freshness?.status ?? ''),
  timestamps: () => [materials.data.value?.freshness?.completedAt],
  readFailed: () => materials.failure.value !== null
})
onMounted(() => { void materials.load() })
const protection = useMaterialProtection()
const actionTarget = ref<ItemActionTarget | null>(null)
const selectedIds = computed(() => new Set(protection.committedFor('materials')))
const selectable = computed(() => protection.state.status === 'ready')
const hasNoCategories = computed(() => materials.data.value?.categories?.length === 0)
const pageItemIds = computed(() => (materials.data.value?.categories ?? [])
  .flatMap(category => category.materials.map(material => material.itemId)))
function categorySelected(category: MaterialCategory): boolean {
  return category.materials.length > 0 && category.materials.every(material => selectedIds.value.has(material.itemId))
}
function toggleCategory(category: MaterialCategory): void {
  protection.togglePendingGroup(category.materials.map(material => material.itemId), 'materials')
}
function notesFor(category: MaterialCategory): ReservationNote[] {
  const notes = new Map<number, ReservationNote>()
  for (const material of category.materials) {
    if (notes.has(material.itemId)) continue
    const all = selectedIds.value.has(material.itemId)
    const target = all ? 0 : protection.quantityFor('materials', material.itemId)
    if (!all && target <= 0) continue
    notes.set(material.itemId, { itemId: material.itemId, name: material.itemName ?? null, target, all })
  }
  return [...notes.values()]
}
function presetsFor(category: MaterialCategory): readonly MaterialPreset[] {
  return MATERIAL_PRESETS.filter(preset => preset.categoryId === category.category)
}
function presetSelected(preset: MaterialPreset): boolean {
  return preset.itemIds.every(id => selectedIds.value.has(id))
}
</script>

<template>
  <div class="screen" data-test="materials-screen">
    <!-- The shared heading block, which carries the hooks `App.vue` moves focus to after a
         navigation and groups this page's own actions. -->
    <PageHeader heading="Materials">
      <template #buttons>
        <StaleDataStatus :state="automaticRefreshState(automatic.updating.value, automatic.failed.value)" :has-data="!!materials.data.value?.categories" @refresh="automatic.run(true)" />
      </template>
      <template #info><SetAsideAbout /></template>
    </PageHeader>
    <MaterialItemActions view="materials" :target="actionTarget" @close="actionTarget = null" />
    <!-- The grids stay centred at natural width; the selection bar stands left of the first grid and the
         set-aside list right of each grid (UI_SPEC section 1). -->
    <div class="aside-layout" data-test="materials-layout">
      <MaterialSelectionBar v-if="materials.data.value !== null" class="aside-layout__bar" view="materials" :item-ids="pageItemIds" />
      <p v-if="materials.phase.value === 'loading' && !materials.data.value" class="notice notice--info aside-layout__main" role="status" data-test="materials-loading">Loading material storage…</p>
      <div v-else-if="materials.failure.value !== null && !automatic.failed.value && !automatic.updating.value" class="notice notice--error aside-layout__main" role="alert" data-test="materials-error">
        {{ materials.data.value ? 'Could not update material storage. Showing the previous saved snapshot below; it may be out of date.' : 'Could not load material storage. This does not mean your material storage is empty.' }}
        <details><summary>Error details</summary>{{ materials.failure.value.code }} — {{ materials.failure.value.message }}</details>
      </div>
      <p v-if="hasNoCategories" class="notice aside-layout__main" data-test="materials-empty">No material categories are available.</p>
      <template v-else-if="materials.data.value !== null">
        <section v-for="category in materials.data.value.categories" :key="category.category" class="material-category aside-layout__section" data-test="material-category">
          <h2 class="box-title aside-layout__main" data-test="material-category-name">{{ category.name }}</h2>
          <div v-if="selectable" class="material-category__actions aside-layout__main">
            <span v-if="presetsFor(category).length" class="material-category__presets" role="group"
              :aria-label="`${category.name} presets`" data-test="selection-presets">
              <button v-for="preset in presetsFor(category)" :key="preset.id" type="button" class="button--secondary"
                :aria-pressed="presetSelected(preset)" :title="preset.tooltip" :data-test="`preset-${preset.id}`"
                @click="protection.togglePendingGroup(preset.itemIds, 'materials')">{{ preset.label }}</button>
            </span>
            <button type="button" class="button--secondary material-category__toggle" data-test="category-toggle"
              :disabled="category.materials.length === 0"
              :aria-label="`${categorySelected(category) ? 'Deselect' : 'Select'} all ${category.name}`"
              @click="toggleCategory(category)">{{ categorySelected(category) ? 'Deselect all' : 'Select all' }}</button>
          </div>
          <div class="material-scroll aside-layout__main">
            <ol class="material-grid" data-test="material-grid">
              <li v-for="material in category.materials" :key="material.position" data-test="material-stack">
                <InventoryTile :item-id="material.itemId" :count="material.count" :icon-url="material.iconUrl"
                  :show-one="true" :title="material.itemName ?? `Item #${material.itemId}`" :item-name="material.itemName ?? null"
                  :reserved="protection.quantityFor('materials', material.itemId)"
                  @menu="(_id: number, x: number, y: number) => actionTarget = { itemId: material.itemId, name: material.itemName ?? null, count: material.count, x, y }"
                  :selected="selectable ? selectedIds.has(material.itemId) : undefined"
                  @toggle="(id: number) => protection.togglePending(id, 'materials')" />
              </li>
            </ol>
          </div>
          <ReservationNotes class="aside-layout__notes" :notes="notesFor(category)" :heading="category.name" />
        </section>
      </template>
    </div>
  </div>
</template>

<style scoped>
.material-category h2 { margin: var(--space-4) 0 var(--space-2); }
.material-category__actions { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--space-2); margin-bottom: var(--space-2); }
.material-category__presets { display: flex; flex-wrap: wrap; gap: var(--space-2); min-width: 0; max-width: 100%; }
.material-category__actions button { padding: 4px 10px; font-size: var(--text-sm); }
.material-category__toggle { margin-inline-start: auto; }
.material-category__presets button[aria-pressed='true'] { border-color: var(--color-accent); box-shadow: inset 0 0 0 1px var(--color-accent); }
.material-scroll { max-width: 100%; overflow-x: auto; }
.material-grid { display: grid; grid-template-columns: repeat(10, 60px); grid-auto-rows: 60px; gap: 4px; width: max-content; list-style: none; margin: 0; padding: 0 0 var(--space-2); }
</style>
