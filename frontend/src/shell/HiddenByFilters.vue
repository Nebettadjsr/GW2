<script setup lang="ts">
/**
 * The shared end-of-list line (`docs/UI_SPEC.md` section 10): shown only while the display filters hide at
 * least one result the search would list. The page decides what "Show them" switches off.
 */
defineProps<{ count: number }>()
defineEmits<{ show: [] }>()
</script>

<template>
  <p v-if="count > 0" class="hidden-by-filters" data-test="hidden-by-filters">
    <span data-test="hidden-by-filters-count">{{ count }} hidden by filters</span>
    <button type="button" data-test="hidden-by-filters-show" @click="$emit('show')">Show them</button>
  </p>
</template>

<style scoped>
.hidden-by-filters {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin: 0;
  color: var(--color-muted);
}
</style>
