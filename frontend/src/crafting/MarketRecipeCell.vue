<script setup lang="ts">
import ItemIcon from '@/items/ItemIcon.vue'

/**
 * The row header both lists share: the recipe's name as the one button that selects the row (the
 * row click is an additional pointer affordance, see the tables), with its icon and hints.
 * `testPrefix` keeps each page's `select-row` / hint hooks.
 */
defineProps<{
  recipeId: number
  outputItemId: number
  iconUrl: string | null
  name: string
  selected: boolean
  testPrefix: string
  /** Shows "recipe <id>" for rows whose name another row shares. */
  showRecipeId: boolean
  forge?: boolean
  estimated: boolean
  estimatedTitle: string
  incomplete: boolean
  incompleteTitle: string
}>()

defineEmits<{ select: [recipeId: number] }>()
</script>

<template>
  <th scope="row" class="recipe">
    <div class="recipe-line">
    <button
      type="button"
      class="recipe-select"
      :data-test="testPrefix === '' ? 'select-row' : 'discovery-select-row'"
      :aria-current="selected ? 'true' : undefined"
      @click="$emit('select', recipeId)"
    >
      <span class="recipe-marker" aria-hidden="true">{{ selected ? '▸' : '' }}</span>
      <!--
        Inside the button so it sits with the name it belongs to, and decorative, so the control's
        accessible name stays the recipe alone. The list can be thousands of rows long, so rows load
        their image lazily.
      -->
      <ItemIcon :icon-url="iconUrl" :item-id="outputItemId" loading="lazy" />
      <span class="recipe-text">
        <span class="recipe-name">{{ name }}</span>
        <span v-if="forge" class="recipe-ids" data-test="forge-source">Mystic Forge</span>
        <span v-else-if="showRecipeId" class="recipe-ids" data-test="recipe-id">recipe {{ recipeId }}</span>
        <span
          v-if="estimated"
          class="estimated-hint"
          :data-test="testPrefix === '' ? 'estimated-hint' : 'discovery-estimated-hint'"
          :title="estimatedTitle"
        >≈ est.</span>
        <span
          v-if="incomplete"
          class="estimated-hint"
          :data-test="testPrefix === '' ? 'incomplete-hint' : 'discovery-incomplete-hint'"
          :title="incompleteTitle"
        >Incomplete</span>
      </span>
      <span v-if="selected" class="visually-hidden">Selected</span>
    </button>
    <!-- Optional hint after the name button (a nested button is invalid); Discovery passes nothing. -->
    <slot name="after-name" />
    </div>
  </th>
</template>
