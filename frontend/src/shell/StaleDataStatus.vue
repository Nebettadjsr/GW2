<script setup lang="ts">
/**
 * The one stale-data convention: a status line ("Stale data – refreshing…" / failure) and one
 * uniform manual refresh button, top right directly under the page header on every page that
 * shows refreshable account data.
 *
 * The box is always rendered with a fixed minimum height, so appearing, disappearing and the text
 * change between idle, refreshing and failed move nothing. The button stays in place in every
 * state (disabled while a refresh runs); a page without a page-scoped refresh passes
 * `:can-refresh="false"` and the space stays reserved. Longer, page-specific information goes
 * into the default slot (shown only when the page supplies it).
 */
withDefaults(defineProps<{
  state: 'idle' | 'refreshing' | 'failed'
  /** Saved data is on screen (failure wording). */
  hasData: boolean
  canRefresh?: boolean
}>(), { canRefresh: true })

defineEmits<{ refresh: [] }>()
</script>

<template>
  <div class="stale-status" data-test="stale-status">
    <div class="stale-status__bar">
      <p v-if="state === 'refreshing'" class="stale-status__chip" role="status" data-test="stale-data-indicator">
        <span data-test="stale-data-chip"><span aria-hidden="true">↻</span> Stale data – refreshing…</span>
      </p>
      <p v-else-if="state === 'failed'" class="stale-status__failed" role="status" data-test="stale-status-failed">
        {{ hasData ? 'Update failed — showing saved data.' : 'Could not load data.' }}
        <a href="#/synchronization">System Status</a>
      </p>
      <button
        v-if="canRefresh"
        type="button"
        class="stale-status__button"
        data-test="stale-refresh"
        :disabled="state === 'refreshing'"
        @click="$emit('refresh')"
      >Refresh</button>
    </div>
    <slot />
  </div>
</template>

<style scoped>
.stale-status { display: flex; flex-direction: column; align-items: flex-end; gap: var(--space-2); }
/* Reserved: two text lines at phone width, one on desktop; never changes with the state. */
.stale-status__bar { display: flex; flex-wrap: wrap; justify-content: flex-end; align-items: center; gap: var(--space-2); min-height: 4.5rem; width: 100%; }
.stale-status__chip, .stale-status__failed { margin: 0; color: var(--color-stale); font-size: var(--text-sm); }
.stale-status__chip { display: inline-flex; padding: var(--space-1) var(--space-2); border: 2px solid var(--color-stale); border-radius: var(--radius-control); animation: stale-pulse 1.5s ease-in-out infinite; }
.stale-status__failed a { color: var(--color-stale); }
@keyframes stale-pulse { 50% { opacity: .55; } }
@media (prefers-reduced-motion: reduce) { .stale-status__chip { animation: none; } }
@media (min-width: 700px) { .stale-status__bar { min-height: 3rem; } }
</style>
