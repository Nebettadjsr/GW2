<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import ItemIcon from '@/items/ItemIcon.vue'
import InventoryTile from '@/account/InventoryTile.vue'
import MaterialItemActions, { type ItemActionTarget } from '@/account/MaterialItemActions.vue'
import ReservationNotes, { type ReservationNote } from '@/account/ReservationNotes.vue'
import { useMaterialProtection, type BankRowGuard } from '@/materials/materialProtectionState'
import type { InventoryBag, InventoryItemRef, InventorySlot } from '@/api/types'

/**
 * Read-only character bags as compact square icon slots (like Bank/Materials), in the backend's
 * actual bag order and slot order. Only supplied bags and cells are drawn: an uninstalled position
 * has no capacity and no cells, true empties stay as empty squares, and no locked/unlock status is
 * invented. Item identity, quantity and binding live in the accessible label/title of each slot.
 */
const props = defineProps<{ bags: InventoryBag[]; character?: string | null }>()
const protection = useMaterialProtection()
const selectable = computed(() => protection.state.status === 'ready' && (props.character ?? null) !== null)

/** In-game position of a stack: capacities of the bags before it plus its slot in the bag (the backend's reservation slot). */
const positions = computed(() => {
  const out = new Map<string, number>()
  let offset = 0
  for (const bag of props.bags) {
    for (const slot of bag.slots) out.set(`${bag.bag}:${slot.slot}`, offset + slot.slot)
    offset += bag.installed ? (bag.capacity ?? bag.slots.length) : 0
  }
  return out
})
function position(bag: number, slot: InventorySlot): number { return positions.value.get(`${bag}:${slot.slot}`) ?? slot.slot }
/** Every current stack of this character with its raw guards (empty/zero stacks do not count). */
const rowGuards = computed<BankRowGuard[]>(() => props.bags.filter((b) => b.installed).flatMap((b) => b.slots.flatMap((slot) =>
  slot.item && slot.quantity !== undefined && slot.quantity > 0
    ? [{ slot: position(b.bag, slot), itemId: slot.item.itemId, count: slot.quantity, binding: slot.binding ?? null, boundTo: slot.boundTo ?? null }] : [])))
const unitsBySlot = computed(() => {
  const out = new Map<number, number>()
  if (props.character == null) return out
  for (const itemId of new Set(rowGuards.value.map((row) => row.itemId))) {
    for (const [slot, units] of protection.characterUnits(props.character, itemId, rowGuards.value)) out.set(slot, units)
  }
  return out
})
function stackState(bag: number, slot: InventorySlot): { selected: boolean; mixed: boolean; finite: boolean; reserved: number } {
  const units = unitsBySlot.value.get(position(bag, slot)) ?? 0
  const count = slot.quantity ?? 0
  return { selected: units > 0 && units >= count, mixed: units > 0 && units < count, finite: units > 0, reserved: units }
}
function toggle(bag: number, slot: InventorySlot): void {
  if (props.character != null && slot.item) protection.toggleCharacterStack(props.character, slot.item.itemId, position(bag, slot), rowGuards.value)
}
// A new snapshot may invalidate manual hints: clean them up with at most one preference write.
watch(rowGuards, (rows) => { if (props.character != null) protection.pruneStaleCharacterHints(props.character, rows) })
/** One note per distinct reserved item of this character; the target is never clamped. */
const notes = computed<ReservationNote[]>(() => {
  const out = new Map<number, ReservationNote>()
  if (props.character == null) return []
  for (const b of props.bags) for (const slot of b.slots) {
    if (!slot.item || slot.quantity === undefined || out.has(slot.item.itemId)) continue
    const target = protection.characterQuantityFor(props.character, slot.item.itemId)
    if (target > 0) out.set(slot.item.itemId, { itemId: slot.item.itemId, name: slot.item.resolved && slot.item.name ? slot.item.name : null, target })
  }
  return [...out.values()]
})
/** Current total across every same-item stack of this character. */
function totalFor(itemId: number): number {
  return rowGuards.value.reduce((sum, row) => row.itemId === itemId ? sum + row.count : sum, 0)
}

/** Presentation-only: installed bags' supplied slots concatenated in supplied bag/slot order; original coordinates kept. */
const cells = computed(() => props.bags.filter((b) => b.installed).flatMap((b) => b.slots.map((slot) => ({ bag: b.bag, slot }))))
function railText(bag: InventoryBag): string {
  if (!bag.installed) return `Bag ${bag.bag + 1}: no bag installed in this position`
  const name = bag.container ? `: ${label(bag.container)}` : ''
  return `Bag ${bag.bag + 1}${name}${bag.capacity !== undefined ? `, ${bag.capacity} slots` : ''}`
}

const actionTarget = ref<ItemActionTarget | null>(null)
function openActions(slot: InventorySlot, x: number, y: number): void {
  if (slot.item) actionTarget.value = { itemId: slot.item.itemId, name: slot.item.resolved && slot.item.name ? slot.item.name : null, count: totalFor(slot.item.itemId), x, y }
}
/** ContextMenu / Shift+F10 on the focused slot opens the same menu below the slot. */
function onSlotKey(event: KeyboardEvent, slot: InventorySlot): void {
  if (event.target !== event.currentTarget) return
  if (event.key !== 'ContextMenu' && !(event.key === 'F10' && event.shiftKey)) return
  if (slot.empty || !slot.item) return
  event.preventDefault()
  const rect = (event.currentTarget as HTMLElement).getBoundingClientRect()
  openActions(slot, rect.left, rect.bottom)
}

function label(item: InventoryItemRef): string {
  return item.resolved && item.name ? item.name : `Item #${item.itemId} (details unavailable)`
}
function describe(slot: InventorySlot, bag: number): string {
  if (slot.empty) return `Bag ${bag + 1} empty slot ${slot.slot}`
  const parts = [slot.item ? label(slot.item) : 'Item details not supplied']
  if (slot.quantity !== undefined) parts.push(`quantity ${slot.quantity}`)
  if (slot.binding) parts.push(`binding ${slot.binding}${slot.boundTo ? ` (${slot.boundTo})` : ''}`)
  return `Bag ${bag + 1} slot ${slot.slot}: ${parts.join(', ')}`
}
</script>

<template>
  <div class="inventory" data-test="inventory-panel">
    <div class="inventory__center">
      <p v-if="bags.length === 0" class="notice" data-test="inventory-no-bags">The saved data lists no bags for this character.</p>
      <ul v-else class="inventory__slots" aria-label="Inventory slots" data-test="inventory-grid">
        <li v-for="cell in cells" :key="`${cell.bag}:${cell.slot.slot}`" class="inventory__slot" :class="{ 'inventory__slot--empty': cell.slot.empty }"
          :data-bag="cell.bag" :data-slot="cell.slot.slot" :title="describe(cell.slot, cell.bag)" :aria-label="describe(cell.slot, cell.bag)" tabindex="0" data-test="inventory-slot" @keydown="onSlotKey($event, cell.slot)">
          <span v-if="cell.slot.empty" class="sr-only" data-test="inventory-slot-empty">Empty</span>
          <template v-else>
            <InventoryTile v-if="cell.slot.item && cell.slot.quantity !== undefined" :item-id="cell.slot.item.itemId" :count="cell.slot.quantity"
              :icon-url="cell.slot.item.icon ?? null" :title="describe(cell.slot, cell.bag)" show-one :menu-only="!selectable || cell.slot.protectionSelectable === false"
              :selected="selectable && cell.slot.protectionSelectable !== false ? stackState(cell.bag, cell.slot).selected : undefined" :mixed="stackState(cell.bag, cell.slot).mixed"
              :finite="stackState(cell.bag, cell.slot).finite" :reserved="stackState(cell.bag, cell.slot).reserved" :item-name="cell.slot.item.resolved ? (cell.slot.item.name ?? null) : null"
              @toggle="toggle(cell.bag, cell.slot)"
              @menu="(_id: number, x: number, y: number) => openActions(cell.slot, x, y)" />
            <span v-else class="inventory__unknown" data-test="inventory-slot-unknown">?</span>
            <span class="sr-only" data-test="inventory-slot-item">{{ cell.slot.item ? label(cell.slot.item) : 'Item details not supplied' }}</span>
            <span v-if="cell.slot.quantity !== undefined" class="sr-only" data-test="inventory-slot-quantity">×{{ cell.slot.quantity }}</span>
          </template>
        </li>
      </ul>
    </div>
    <ReservationNotes class="inventory__notes" :notes="notes" source="this character" />
    <ol class="inventory__rail" aria-label="Bag positions" data-test="inventory-rail">
      <li v-for="bag in bags" :key="bag.bag" class="inventory__rail-item" :class="{ 'inventory__rail-item--empty': !bag.installed }"
        :data-bag="bag.bag" :title="railText(bag)" :aria-label="railText(bag)" tabindex="0" data-test="inventory-bag">
        <ItemIcon v-if="bag.installed && bag.container" :icon-url="bag.container.icon ?? null" :item-id="bag.container.itemId" :size="32" />
        <span v-else-if="bag.installed" class="inventory__unknown" data-test="inventory-bag-unknown">?</span>
        <span v-else class="sr-only" data-test="inventory-bag-uninstalled">No bag installed in this position.</span>
        <span class="inventory__rail-label" aria-hidden="true">{{ bag.installed ? (bag.capacity ?? '?') : '–' }}</span>
      </li>
    </ol>
    <MaterialItemActions :view="null" :character="selectable ? character : null" :target="actionTarget" @close="actionTarget = null" />
  </div>
</template>

<style scoped>
.inventory { display: grid; grid-template-columns: minmax(72px, 1fr) minmax(0, 636px) minmax(72px, 1fr); align-items: start; }
.inventory__center { grid-column: 2; grid-row: 1; min-width: 0; max-width: 100%; overflow-x: auto; }
.inventory__slots { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(10, 60px); gap: 4px; }
.inventory__slot { position: relative; box-sizing: border-box; width: 60px; height: 60px; display: flex; align-items: center; justify-content: center; overflow: hidden; }
.inventory__slot--empty { border: 1px solid var(--color-border); border-radius: 2px; background: rgba(0, 0, 0, 0.18); }
.inventory__slot:focus-visible, .inventory__rail-item:focus-visible { outline: 2px solid var(--color-accent, #2f6fdb); outline-offset: 1px; }
.inventory__notes { grid-column: 1; grid-row: 1; align-self: start; padding-right: 12px; }
.inventory__rail { grid-column: 3; grid-row: 1; list-style: none; margin: 0 0 0 16px; padding: 0; display: flex; flex-direction: column; gap: 4px; }
.inventory__rail-item { position: relative; box-sizing: border-box; width: 56px; height: 44px; display: flex; align-items: center; justify-content: center; gap: 2px; border: 1px solid var(--color-border); border-radius: 2px; }
.inventory__rail-item--empty { border-style: dashed; opacity: 0.6; }
.inventory__rail-label { font-size: 0.75rem; }
.inventory__unknown { border: 1px dashed var(--color-border); width: 100%; height: 100%; display: flex; align-items: center; justify-content: center; }
.sr-only { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; border: 0; }
</style>
