<script setup lang="ts">
import { computed } from 'vue'
import ScreenshotLightbox from './ScreenshotLightbox.vue'
import { guideScreenshots, guideShotPlans, type GuideScreenshotId } from './guideScreenshots'

const props = defineProps<{ name: GuideScreenshotId; hideCaption?: boolean; sizes?: string }>()
const screenshot = computed(() => guideScreenshots[props.name])
const plan = computed(() => guideShotPlans[props.name])
</script>

<template>
  <figure v-if="screenshot" class="guide-screenshot" :style="{ maxWidth: `${screenshot.width}px` }">
    <ScreenshotLightbox :src="screenshot.src" :srcset="screenshot.srcset"
      :sizes="sizes ?? '(max-width: 48rem) calc(100vw - 96px), (max-width: 75rem) 75vw, 900px'"
      :width="screenshot.width" :height="screenshot.height" :alt="screenshot.alt" />
    <figcaption v-if="!hideCaption">{{ screenshot.caption }}</figcaption>
  </figure>
  <!-- Draft only: a reserved frame of the final picture's proportions, so nothing moves when it arrives. -->
  <figure v-else-if="plan" class="guide-screenshot guide-screenshot--planned" data-test="guide-shot-planned"
    :style="{ maxWidth: `${plan.width}px`, aspectRatio: `${plan.width} / ${plan.height}` }">
    <figcaption><span>Screenshot</span>{{ plan.what }}</figcaption>
  </figure>
</template>

<style scoped>
.guide-screenshot { margin: var(--space-4) 0 0; max-width: 100%; }
.guide-screenshot figcaption { margin-top: var(--space-2); color: var(--color-muted); font-size: var(--text-sm); line-height: 1.5; }
.guide-screenshot--planned { display: grid; place-items: center; padding: var(--space-5); border: 1px dashed var(--color-border); border-radius: var(--radius-control); background: color-mix(in srgb, var(--color-bg) 60%, var(--color-surface)); }
.guide-screenshot--planned figcaption { display: grid; gap: var(--space-2); max-width: 36ch; margin-top: 0; text-align: center; }
.guide-screenshot--planned span { color: var(--color-highlight); font-weight: 600; text-transform: uppercase; letter-spacing: 0.08em; }
</style>
