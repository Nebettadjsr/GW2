<script setup lang="ts">
/** One set-aside line: `all` marks a whole item or stack, otherwise `target` is the partial amount. */
export interface ReservationNote { itemId: number; name: string | null; target: number; all?: boolean }
/**
 * The set-aside list beside a grid (UI_SPEC section 1): a heading "<section> · Set aside" and one line per
 * item with two aligned columns, the item name and the right-aligned quantity ("all" or the number).
 * Bank, Materials and the character inventory share it. A section without lines shows nothing.
 */
defineProps<{ notes: readonly ReservationNote[]; heading: string }>()
</script>

<template>
  <section v-if="notes.length" class="reservation-notes" data-test="reservation-notes" aria-label="Saved set-aside quantities">
    <h3 class="reservation-notes__heading" data-test="reservation-notes-heading">{{ heading }} · Set aside</h3>
    <ul class="reservation-notes__list">
      <li v-for="note in notes" :key="note.itemId" class="reservation-notes__item" data-test="reservation-note">
        <span class="reservation-notes__name" data-test="reservation-note-name">{{ note.name ?? `Item #${note.itemId}` }}</span>
        <span class="reservation-notes__quantity" data-test="reservation-note-quantity">{{ note.all === true ? 'all' : note.target.toLocaleString('en-US') }}</span>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.reservation-notes {
  min-width: 0;
  box-sizing: border-box;
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}
.reservation-notes__heading { margin: 0 0 var(--space-1); font-size: inherit; font-weight: 600; }
.reservation-notes__list {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  column-gap: var(--space-3);
  row-gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}
.reservation-notes__item { display: contents; }
.reservation-notes__quantity { text-align: right; font-variant-numeric: tabular-nums; }
</style>
