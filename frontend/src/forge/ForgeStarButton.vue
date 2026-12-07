<script setup lang="ts">
defineProps<{ favorite: boolean }>()
defineEmits<{ toggle: [] }>()
</script>

<template>
  <button type="button" class="forge-star" :class="{ 'forge-star--on': favorite }" :aria-pressed="favorite"
    :aria-label="favorite ? 'Remove from favorites' : 'Add to favorites'" @click="$emit('toggle')">{{ favorite ? '★' : '☆' }}</button>
</template>

<style scoped>
.forge-star { width: 28px; height: 28px; flex: none; padding: 0; display: flex; align-items: center; justify-content: center; font-size: 1.2rem; line-height: 1; background: transparent; border: 0; color: var(--color-muted); cursor: pointer; }
.forge-star--on { color: var(--color-highlight); }
</style>
