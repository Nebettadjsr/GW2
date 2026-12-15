<script setup lang="ts">
import { ref } from 'vue'
/**
 * The list controls of a "Displayed results" box (UI_SPEC section 11): line 1 `Show [n] ☐ Show all`,
 * line 2 "N of M recipes match the filters". Line 2 keeps its height whether or not it has text, so
 * nothing below the box moves. While the shown list is recalculated or refreshed the last counts pulse.
 */
const props = defineProps<{
  maxDisplayed: number
  showAll: boolean
  maximumRejected: boolean
  matchingCount: number
  calculatedCount: number
  /** False while the counts are not known (loading, error, no result): the text is hidden, the space kept. */
  summaryVisible: boolean
  /** True while the shown list is recalculated or refreshed: the last counts stay and pulse like the refresh status. */
  summaryUpdating?: boolean
  testIds: { limit: string; max: string; showAll: string; rejected: string; summary: string }
}>()

const emit = defineEmits<{
  'max-change': [event: Event]
  'update:showAll': [value: boolean]
}>()

/** Typed text of the "Show" box before it is committed: a re-render with new props must not overwrite it. */
const draft = ref<string | null>(null)

/** Ending the draft re-renders the box with the prop value (a clamped or rejected entry is replaced). */
function endDraft(): void {
  draft.value = null
}

function onChange(event: Event): void {
  emit('max-change', event)
  endDraft()
}

const count = (value: number): string => value.toLocaleString('en-US')

function onShowAll(event: Event): void {
  if (event.target instanceof HTMLInputElement) emit('update:showAll', event.target.checked)
}
</script>

<template>
  <div class="list-limit" :data-test="props.testIds.limit">
    <div class="list-limit__line">
      <label class="list-limit__show">
        <span>Show</span>
        <input
          type="number"
          min="1"
          step="1"
          :data-test="props.testIds.max"
          :value="draft ?? props.maxDisplayed"
          :disabled="props.showAll"
          @input="draft = ($event.target as HTMLInputElement).value"
          @change="onChange"
          @blur="endDraft"
        />
      </label>
      <label class="list-limit__all">
        <input
          type="checkbox"
          :data-test="props.testIds.showAll"
          :checked="props.showAll"
          @change="onShowAll"
        />
        <span>Show all</span>
      </label>
    </div>
    <p
      v-if="props.maximumRejected"
      class="notice notice--warning list-limit__error"
      role="alert"
      :data-test="props.testIds.rejected"
    >
      Enter a maximum of at least 1.
    </p>
    <p class="meta list-limit__summary">
      <span
        v-if="props.summaryVisible"
        :class="{ 'list-limit__summary--updating': props.summaryUpdating === true }"
        :data-test="props.testIds.summary"
      >
        {{ count(props.matchingCount) }} of {{ count(props.calculatedCount) }}
        {{ props.matchingCount === 1 ? 'recipe matches' : 'recipes match' }} the filters
      </span>
      <span v-else aria-hidden="true">&nbsp;</span>
    </p>
  </div>
</template>

<style scoped>
.list-limit {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.list-limit__line {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.list-limit__show,
.list-limit__all {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  white-space: nowrap;
}

.list-limit__show input {
  width: 5rem;
}

.list-limit__error {
  margin: 0;
}

/* One line reserved from the first render. */
.list-limit__summary {
  margin: 0;
  min-height: 1.25em;
  line-height: 1.25;
}

/* The same animation as the refresh status chip (StaleDataStatus `stale-pulse`). */
.list-limit__summary--updating {
  animation: list-limit-pulse 1.5s ease-in-out infinite;
}

@keyframes list-limit-pulse {
  50% {
    opacity: 0.55;
  }
}

@media (prefers-reduced-motion: reduce) {
  .list-limit__summary--updating {
    animation: none;
  }
}
</style>
