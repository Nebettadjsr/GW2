<script setup lang="ts">
import { ref, watch } from 'vue'

// A wiki image: lazy, fixed box (no layout shift); a null or failed icon leaves the empty box.
const props = defineProps<{ src: string | null }>()
const failed = ref(false)
watch(() => props.src, () => { failed.value = false })
</script>

<template>
  <span class="acquisition-icon" data-test="acquisition-icon">
    <img v-if="src && !failed" :src="src" width="20" height="20" loading="lazy" decoding="async" alt="" aria-hidden="true"
      referrerpolicy="no-referrer" @error="failed = true" />
  </span>
</template>

<style scoped>
.acquisition-icon { display: inline-block; flex: none; width: 20px; height: 20px; vertical-align: middle; }
.acquisition-icon img { display: block; width: 20px; height: 20px; object-fit: contain; }
</style>
