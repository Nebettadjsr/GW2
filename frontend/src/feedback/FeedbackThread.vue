<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import ScreenshotLightbox from '@/home/ScreenshotLightbox.vue'
import { feedbackApi, type FeedbackMessage } from './feedbackApi'

/**
 * A ticket's messages. Every text is rendered as plain text only (never as HTML or Markdown) and keeps
 * its line breaks. Screenshots are fetched through the account transport, because the image routes need
 * the account header, and shown from object URLs that are revoked when the thread changes or goes away.
 */
const props = defineProps<{
  messages: readonly FeedbackMessage[]
  selfAuthor: 'USER' | 'OPERATOR'
  selfLabel: string
  ticketNumber: number
  /** Where the screenshots come from; the player routes by default. */
  loadImage?: (id: string, signal: AbortSignal) => Promise<Blob>
}>()

const urls = ref<Record<string, string>>({})
let controller: AbortController | null = null

function release(): void {
  controller?.abort()
  controller = null
  for (const url of Object.values(urls.value)) URL.revokeObjectURL(url)
  urls.value = {}
}

async function load(messages: readonly FeedbackMessage[]): Promise<void> {
  release()
  const own = new AbortController()
  controller = own
  const fetched: Record<string, string> = {}
  for (const image of messages.flatMap((message) => message.images)) {
    try {
      const url = URL.createObjectURL(await (props.loadImage ?? feedbackApi.image)(image.id, own.signal))
      if (own.signal.aborted) { URL.revokeObjectURL(url); return }
      fetched[image.id] = url
      urls.value = { ...fetched }
    } catch {
      if (own.signal.aborted) return
    }
  }
}

watch(() => props.messages.flatMap((message) => message.images.map((image) => image.id)).join(','),
  () => { void load(props.messages) }, { immediate: true })
onBeforeUnmount(release)

interface Line { message: FeedbackMessage; own: boolean; system: string | null }

/** Only IMAGES_REMOVED is known; its text is the count. Any other system line renders nothing. */
function systemText(message: FeedbackMessage): string | null {
  if (message.systemEvent !== 'IMAGES_REMOVED') return null
  const count = Number(message.text)
  if (!Number.isInteger(count) || count < 1) return null
  return `${count} ${count === 1 ? 'screenshot' : 'screenshots'} removed by ${props.selfAuthor === 'OPERATOR' ? 'you' : 'the operator'}`
}

const lines = computed<Line[]>(() => props.messages
  .map((message) => ({ message, own: message.author === props.selfAuthor, system: systemText(message) }))
  .filter((line) => line.message.author !== 'SYSTEM' || line.system !== null))

function counterpart(): string {
  return props.selfAuthor === 'USER' ? 'Operator' : 'Player'
}
</script>

<template>
  <ol class="thread" data-test="feedback-thread">
    <template v-for="line in lines" :key="line.message.id">
      <li v-if="line.system !== null" class="thread__system" data-test="feedback-system-line">{{ line.system }}</li>
      <li v-else class="thread__message"
        :class="line.message.author === 'OPERATOR' ? 'thread__message--operator' : 'thread__message--user'" data-test="feedback-message">
        <p class="thread__author">{{ line.own ? selfLabel : counterpart() }}</p>
        <p class="thread__text">{{ line.message.text }}</p>
        <ul v-if="line.message.images.length" class="thread__images">
          <li v-for="(image, index) in line.message.images" :key="image.id" class="thread__image">
            <ScreenshotLightbox v-if="urls[image.id]" :src="urls[image.id] as string" sizes="160px"
              :width="image.width" :height="image.height" :alt="`Screenshot ${index + 1} of #${ticketNumber}`" />
            <slot name="image-actions" :image="image" :index="index" />
          </li>
        </ul>
      </li>
    </template>
  </ol>
</template>

<style scoped>
.thread { display: grid; gap: var(--space-3); margin: 0; padding: 0; list-style: none; }
.thread__message { max-width: 85%; padding: var(--space-2) var(--space-3); border: 1px solid var(--color-border); border-radius: var(--radius-control); }
.thread__message--user { justify-self: start; }
.thread__message--operator { justify-self: end; background: color-mix(in srgb, #5fb0ff 18%, var(--color-surface)); }
.thread__author { margin: 0; color: var(--color-muted); font-size: var(--text-sm); }
.thread__text { margin: var(--space-1) 0 0; white-space: pre-line; overflow-wrap: anywhere; }
.thread__images { display: flex; flex-wrap: wrap; gap: var(--space-2); margin: var(--space-2) 0 0; padding: 0; list-style: none; }
.thread__images li { width: 160px; }
.thread__image { position: relative; }
.thread__system { justify-self: center; color: var(--color-muted); font-size: var(--text-sm); }
</style>
