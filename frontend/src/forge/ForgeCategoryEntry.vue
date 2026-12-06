<script setup lang="ts">
import { computed } from 'vue'
import type { ForgeCategoryLine } from '@/api/types'

const props = defineProps<{ line: ForgeCategoryLine; showProgress: boolean; quantity?: number | null }>()
const shownQuantity = computed(() => props.quantity === undefined ? props.line.needed : props.quantity)
const percent = computed(() => Math.min(100, Math.floor(props.line.owned * 100 / props.line.needed)))
const progressLabel = computed(() => `${props.line.owned} of ${props.line.needed} owned`)
</script>

<template>
  <div class="category-entry" :style="showProgress ? { '--progress': `${percent}%` } : undefined" data-test="forge-category-line">
    <span class="numeric category-quantity">{{ shownQuantity?.toLocaleString() }}</span>
    <span class="category-name"><a :href="line.wikiUrl" target="_blank" rel="noopener noreferrer">{{ line.name }}</a> (any)</span>
    <small class="muted" data-test="forge-category-price">?</small>
    <small v-if="showProgress" class="category-progress" role="progressbar" :aria-label="`${line.name} owned`" :aria-valuenow="percent"
      :aria-valuetext="progressLabel" :aria-valuemin="0" :aria-valuemax="100" data-test="forge-recipe-progress">{{ line.owned }} / {{ line.needed }} · {{ percent }}%</small>
  </div>
</template>

<style scoped>
.category-entry { display: grid; grid-template-columns: minmax(2ch, max-content) minmax(0, 1fr) max-content; column-gap: var(--space-1); align-items: center; padding: 2px 0; line-height: 1.35; }
.category-quantity { text-align: right; white-space: nowrap; }
.category-name { min-width: 0; overflow-wrap: anywhere; }
.category-progress { grid-column: 2 / -1; font-size: 0.75rem; color: var(--color-muted); font-variant-numeric: tabular-nums; }
</style>
