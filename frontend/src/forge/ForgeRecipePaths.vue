<script setup lang="ts">
import { computed } from 'vue'
import type { ForgeRecipeRow } from '@/api/types'
import { forgeAmountText } from './forgeAmount'

const props = defineProps<{ paths: ForgeRecipeRow[]; selected: number; margins?: Map<number, boolean | null> | null }>()
const emit = defineEmits<{ select: [recipeId: number] }>()
const differentRarities = computed(() => new Set(props.paths.map(path => path.rarity)).size > 1)
const partsOf = (path: ForgeRecipeRow): string[] => (path.pathLabel ?? '').split(' + ').filter(Boolean)
const commonParts = computed(() => {
  const [first, ...rest] = props.paths.map(partsOf)
  return new Set((first ?? []).filter(part => rest.every(parts => parts.includes(part))))
})
function outputSuffix(path: ForgeRecipeRow): string {
  switch (path.outcome) {
    case 'FIXED': return `→ ${path.outputCount} each`
    case 'EXPECTED': return `→ ${forgeAmountText(path).path} each`
    case 'UNKNOWN_QUANTITY': return '→ ? (random)'
    default: return '→ random item'
  }
}
function pathLabel(path: ForgeRecipeRow, index: number): string {
  const differing = partsOf(path).filter(part => !commonParts.value.has(part)).join(' + ') || `Recipe ${index + 1}`
  const prefix = differentRarities.value && path.rarity ? `${path.rarity} · ` : ''
  return `${prefix}${differing} ${outputSuffix(path)}`
}
/** Profit is green, loss red; unknown or not yet answered keeps the normal text colour (options inherit the select's colour). */
function marginClass(recipeId: number): string {
  const profitable = props.margins?.get(recipeId)
  if (profitable === true) return 'money--gain'
  return profitable === false ? 'money--loss' : 'recipe-paths__neutral'
}
const selectedLabel = computed(() => {
  const index = props.paths.findIndex(path => path.recipeId === props.selected)
  return index < 0 ? '' : pathLabel(props.paths[index]!, index)
})
</script>

<template>
  <div class="recipe-paths" data-test="forge-recipe-paths">
    <span id="forge-path-label">Recipe path</span>
    <select :value="selected" :title="selectedLabel" :class="marginClass(selected)" aria-labelledby="forge-path-label" data-test="forge-recipe-path-select" @change="emit('select', Number(($event.target as HTMLSelectElement).value))">
      <option v-for="(path, index) in paths" :key="path.recipeId" :value="path.recipeId" :class="marginClass(path.recipeId)">{{ pathLabel(path, index) }}</option>
    </select>
  </div>
</template>

<style scoped>
.recipe-paths { display: flex; flex-direction: column; gap: var(--space-2); min-width: 0; }
.recipe-paths select { width: 100%; }
.recipe-paths__neutral { color: var(--color-text); }
</style>
