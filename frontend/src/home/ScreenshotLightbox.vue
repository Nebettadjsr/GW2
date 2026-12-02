<script setup lang="ts">
import { ref } from 'vue'
import InfoDialog from '@/shell/InfoDialog.vue'

/**
 * A guide screenshot that opens enlarged in the shared dialog over the dimmed backdrop, never in a new tab
 * (UI_SPEC section 5). The alt text is the dialog's accessible name; the picture fits the window.
 */
defineProps<{
  src: string
  srcset?: string
  sizes: string
  alt: string
  width: number
  height: number
}>()

/** The full-size picture is only requested once the lightbox is first opened; a closed one downloads nothing. */
const opened = ref(false)
</script>

<template>
  <InfoDialog class="lightbox" test-id="screenshot" :trigger-label="alt" :heading="alt" width="75rem">
    <template #trigger="{ open, dialogId }">
      <button
        type="button"
        class="lightbox__trigger"
        aria-haspopup="dialog"
        :aria-controls="dialogId"
        :aria-label="`Enlarge image: ${alt}`"
        data-test="screenshot-trigger"
        @click="opened = true; open($event)"
      >
        <img :src="src" :srcset="srcset" :sizes="sizes" :width="width" :height="height" :alt="alt"
          loading="lazy" decoding="async" />
      </button>
    </template>
    <img v-if="opened" class="lightbox__image" :src="src" :alt="alt" :width="width" :height="height" data-test="screenshot-large" />
  </InfoDialog>
</template>

<style scoped>
.lightbox {
  display: flex;
  width: 100%;
}

.lightbox__trigger {
  display: block;
  width: 100%;
  min-height: 0;
  padding: 0;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-control);
  overflow: hidden;
  cursor: zoom-in;
}

.lightbox__trigger img {
  display: block;
  width: 100%;
  height: auto;
}

/* The enlarged picture never exceeds the window: it shrinks, keeping its proportions. */
.lightbox__image {
  display: block;
  max-width: 100%;
  max-height: 70vh;
  width: auto;
  height: auto;
  margin: var(--space-3) auto;
  object-fit: contain;
}
</style>
