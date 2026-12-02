<script setup lang="ts">
import { computed } from 'vue'
import ScreenshotLightbox from './ScreenshotLightbox.vue'
import { guideScreenshots, type GuideScreenshotId } from './guideScreenshots'

const props = defineProps<{ name: GuideScreenshotId; hideCaption?: boolean; sizes?: string }>()
const screenshot = computed(() => guideScreenshots[props.name])
</script>

<template>
  <figure v-if="screenshot" class="guide-screenshot" :style="{ maxWidth: `${screenshot.width}px` }">
    <ScreenshotLightbox :src="screenshot.src" :srcset="screenshot.srcset"
      :sizes="sizes ?? '(max-width: 48rem) calc(100vw - 96px), (max-width: 75rem) 75vw, 900px'"
      :width="screenshot.width" :height="screenshot.height" :alt="screenshot.alt" />
    <figcaption v-if="!hideCaption">{{ screenshot.caption }}</figcaption>
  </figure>
</template>

<style scoped>
.guide-screenshot { margin: var(--space-4) 0 0; max-width: 100%; }
.guide-screenshot figcaption { margin-top: var(--space-2); color: var(--color-muted); font-size: var(--text-sm); line-height: 1.5; }
</style>
