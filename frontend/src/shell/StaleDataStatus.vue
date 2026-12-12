<script setup lang="ts">
import InfoDialog from './InfoDialog.vue'

/**
 * The one stale-data convention: a status label ("Stale data – refreshing…" / failure) and one uniform
 * manual refresh button, placed in the page header's `buttons` slot (top right, in the heading row), so no row of
 * its own is needed on any page.
 *
 * The label has a reserved place next to the button and the button never moves, so appearing,
 * disappearing and the text change between idle, refreshing and failed shift nothing. The button is
 * disabled while a refresh runs. A page without a page-scoped refresh passes `:can-refresh="false"`.
 * The default slot holds a Back button, which stands between the label and Refresh.
 * Longer, page-specific explanations go into the `details` slot: they show in the ⓘ details next to the status,
 * never in the page flow. The ⓘ box is always rendered with a fixed size (empty without the slot), so
 * the status place is identical on every page and nothing moves when the ⓘ appears.
 */
withDefaults(defineProps<{
  state: 'idle' | 'refreshing' | 'loading' | 'failed'
  /** Saved data is on screen (failure wording). */
  hasData: boolean
  canRefresh?: boolean
  /** The page is busy with its own load; the button waits, too. */
  disabled?: boolean
}>(), { canRefresh: true, disabled: false })

defineEmits<{ refresh: [] }>()
</script>

<template>
  <div class="stale-status" data-test="stale-status">
    <div class="stale-status__line">
      <p v-if="state === 'refreshing'" class="stale-status__chip" role="status" data-test="stale-data-indicator">
        <span data-test="stale-data-chip"><span aria-hidden="true">↻</span> Stale data – refreshing…</span>
      </p>
      <p v-else-if="state === 'loading'" class="stale-status__loading" role="status" data-test="stale-loading">
        Loading…
      </p>
      <p v-else-if="state === 'failed'" class="stale-status__failed" role="status" data-test="stale-status-failed">
        <template v-if="hasData">Update failed<span class="stale-status__long"> — showing saved data.</span></template>
        <template v-else>Could not load data.</template>
        <a href="#/synchronization">Account &amp; settings</a>
      </p>
      <span class="stale-status__details" data-test="stale-details-box">
        <InfoDialog v-if="$slots.details" test-id="stale-details" heading="Status details" trigger-label="Status details">
          <template #trigger="{ open, dialogId }">
            <button
              type="button"
              class="button--info-lone"
              aria-haspopup="dialog"
              aria-label="Status details"
              :aria-controls="dialogId"
              data-test="stale-details-trigger"
              @click="open"
            >
              <span aria-hidden="true">ⓘ</span>
            </button>
          </template>
          <slot name="details" />
        </InfoDialog>
      </span>
    </div>
    <slot />
    <button
      v-if="canRefresh"
      type="button"
      class="button--refresh"
      data-test="stale-refresh"
      :disabled="state === 'refreshing' || state === 'loading' || disabled"
      @click="$emit('refresh')"
    >Refresh</button>
  </div>
</template>

<style scoped>
.stale-status { display: flex; flex-direction: column; align-items: flex-end; gap: var(--space-2); }
.stale-status { flex-wrap: wrap; }
/* Reserved: the label's place never changes with the state (one line on desktop, up to two on a phone). */
.stale-status__line { display: flex; justify-content: flex-end; align-items: center; min-height: 2.25rem; width: 100%; }
/* The box of one lone ⓘ button; it keeps its size with or without the details. */
.stale-status__details { flex: none; display: inline-flex; align-items: center; justify-content: center; width: 1.75rem; }
.stale-status__chip, .stale-status__loading, .stale-status__failed { margin: 0; font-size: var(--text-sm); text-align: right; }
.stale-status__chip { display: inline-flex; padding: var(--space-1) var(--space-2); color: var(--color-success); border: 2px solid currentColor; border-radius: var(--radius-control); animation: stale-pulse 1.5s ease-in-out infinite; }
.stale-status__loading { display: inline-flex; padding: var(--space-1) var(--space-2); color: var(--color-stale); border: 2px solid currentColor; border-radius: var(--radius-control); font-weight: 600; animation: stale-pulse 1.5s ease-in-out infinite; }
.stale-status__failed { color: var(--color-warning); }
.stale-status__failed a { color: var(--color-warning); }
@keyframes stale-pulse { 50% { opacity: .55; } }
@media (prefers-reduced-motion: reduce) { .stale-status__chip, .stale-status__loading { animation: none; } }
@media (min-width: 700px) {
  /* The label stays on one line at every desktop width: the 14rem label place (16rem with the ⓘ box) holds the refreshing chip at the system font; the failure wording is shortened below 1280px. */
  .stale-status__chip, .stale-status__loading, .stale-status__failed { white-space: nowrap; }
  .stale-status__long { display: none; }
  /* Label left of the button in the same row; the label's slot keeps its width in every state. */
  .stale-status { flex-direction: row; align-items: center; }
  .stale-status__line { width: 16rem; min-height: 2.25rem; }
}
@media (min-width: 1280px) {
  .stale-status__line { width: 19rem; }
  .stale-status__long { display: inline; }
}
</style>
