<script setup lang="ts">
import { computed } from 'vue'
import ScreenshotLightbox from './ScreenshotLightbox.vue'
import { howToScreenshots, howToShotPlans, type HowToScreenshotId } from './howToScreenshots'

const props = defineProps<{ name: HowToScreenshotId }>()
const shot = computed(() => howToScreenshots[props.name])
const plan = computed(() => howToShotPlans[props.name])
</script>

<template>
  <figure v-if="shot" class="howto-shot" :style="{ maxWidth: `${shot.width}px` }">
    <ScreenshotLightbox :src="shot.src" :srcset="shot.srcset" sizes="(max-width: 75rem) 90vw, 1000px"
      :width="shot.width" :height="shot.height" :alt="shot.alt" />
    <!-- Optional marks over the picture (positioned by the caller; they never take clicks from the lightbox). -->
    <slot />
  </figure>
  <!-- Draft only: a reserved frame of the final picture's proportions, so nothing moves when it arrives. -->
  <figure v-else class="howto-shot howto-shot--planned" data-test="howto-shot-planned"
    :style="{ maxWidth: `${plan.width}px`, aspectRatio: `${plan.width} / ${plan.height}` }">
    <figcaption><span>Screenshot</span>{{ plan.what }}</figcaption>
  </figure>
</template>

<style scoped>
.howto-shot { position: relative; margin: var(--space-4) 0 0; width: 100%; }
.howto-shot--planned { display: grid; place-items: center; padding: var(--space-5); border: 1px dashed var(--color-border); border-radius: var(--radius-control); background: color-mix(in srgb, var(--color-bg) 60%, var(--color-surface)); }
.howto-shot--planned figcaption { display: grid; gap: var(--space-2); max-width: 36ch; color: var(--color-muted); font-size: var(--text-sm); line-height: 1.5; text-align: center; }
.howto-shot--planned span { color: var(--color-highlight); font-weight: 600; text-transform: uppercase; letter-spacing: 0.08em; }
</style>
