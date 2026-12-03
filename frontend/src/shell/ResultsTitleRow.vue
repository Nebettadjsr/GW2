<script setup lang="ts">
/**
 * The title row of a results box (UI_SPEC section 11): the results' title on the left and an optional
 * default slot with the box's own controls. The page's Back, Refresh and info buttons are not here; they
 * stand in the page title row (`PageHeader`).
 */
</script>

<template>
  <div class="results-title-row" data-test="results-title-row">
    <slot name="title" />
    <slot />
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

</style>
