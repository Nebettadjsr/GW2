<script setup lang="ts">
/**
 * The results title row (UI_SPEC section 11): the results' title on the left and, on the right, left to
 * right: Back, Refresh, a small gap, then the info buttons. A slot that a page does not fill leaves no
 * hole; the others move right. An optional default slot holds page controls between title and actions (the page lets it grow).
 */
</script>

<template>
  <div class="results-title-row" data-test="results-title-row">
    <slot name="title" />
    <slot />
    <div class="results-title-row__actions" data-test="results-title-actions">
      <slot name="back" />
      <slot name="refresh" />
      <div v-if="$slots.info !== undefined" class="results-title-row__info" data-test="results-title-info"><slot name="info" /></div>
    </div>
  </div>
</template>

<style scoped>
.results-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-4);
}

.results-title-row :deep(h2) { margin: 0; }

.results-title-row__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-left: auto;
  min-width: 0;
}

/* The small gap between the action buttons and the info buttons. */
.results-title-row__info { display: flex; gap: var(--space-2); margin-left: var(--space-3); }
</style>
