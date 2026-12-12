<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'

/**
 * Screenshots for one feedback message: paperclip, paste and up to three removable previews. Type and
 * size are checked here on the spot; the server checks again. The previews' object URLs are revoked as
 * soon as a file leaves the list and when the component goes away.
 */
const MAX_FILES = 3
const MAX_BYTES = 5 * 1024 * 1024
const ACCEPTED = ['image/png', 'image/jpeg', 'image/webp']

const files = defineModel<File[]>({ required: true })
defineProps<{ disabled?: boolean }>()

const input = ref<HTMLInputElement | null>(null)
const refused = ref<string | null>(null)
const urls = new Map<File, string>()
const previews = ref<{ file: File; url: string }[]>([])

watch(files, (list) => {
  for (const [file, url] of urls) {
    if (!list.includes(file)) { URL.revokeObjectURL(url); urls.delete(file) }
  }
  for (const file of list) {
    if (!urls.has(file)) urls.set(file, URL.createObjectURL(file))
  }
  previews.value = list.map((file) => ({ file, url: urls.get(file) as string }))
}, { immediate: true })

onBeforeUnmount(() => {
  for (const url of urls.values()) URL.revokeObjectURL(url)
  urls.clear()
})

function addFiles(incoming: File[]): void {
  refused.value = null
  const next = [...files.value]
  for (const file of incoming) {
    if (!ACCEPTED.includes(file.type)) { refused.value = `${file.name || 'This file'} is not a PNG, JPEG or WebP image.`; continue }
    if (file.size > MAX_BYTES) { refused.value = `${file.name || 'This image'} is larger than 5 MB.`; continue }
    if (next.length >= MAX_FILES) { refused.value = 'At most 3 screenshots per message.'; continue }
    next.push(file)
  }
  if (next.length !== files.value.length) files.value = next
}

/** Takes only image files from a paste; a text paste is never touched or blocked. */
function onPaste(event: ClipboardEvent): void {
  const images = Array.from(event.clipboardData?.files ?? []).filter((file) => file.type.startsWith('image/'))
  if (images.length > 0) addFiles(images)
}

function onPicked(): void {
  const picker = input.value
  if (picker === null) return
  addFiles(Array.from(picker.files ?? []))
  picker.value = ''
}

function remove(file: File): void {
  refused.value = null
  files.value = files.value.filter((candidate) => candidate !== file)
}

defineExpose({ addFiles, onPaste })
</script>

<template>
  <div class="attachments">
    <ul v-if="previews.length" class="attachments__previews" aria-label="Screenshots to send">
      <li v-for="(preview, index) in previews" :key="preview.url" class="attachments__preview">
        <img :src="preview.url" :alt="`Screenshot ${index + 1} to send`" width="160" height="90" />
        <button type="button" class="attachments__remove" :aria-label="`Remove screenshot ${index + 1}`"
          data-test="feedback-attachment-remove" @click="remove(preview.file)">×</button>
      </li>
    </ul>
    <p v-if="refused" class="attachments__refused notice notice--warning" role="alert" data-test="feedback-attach-refused">{{ refused }}</p>
    <div class="attachments__row">
      <slot name="before" />
      <input ref="input" type="file" accept="image/png,image/jpeg,image/webp" multiple hidden
        data-test="feedback-attach-input" @change="onPicked" />
      <button type="button" class="attachments__clip" title="Add screenshot (or paste)" aria-label="Add screenshot (or paste)"
        :disabled="disabled" data-test="feedback-attach" @click="input?.click()">
        <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2"
          stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M21 11.5 12.5 20a5.5 5.5 0 0 1-7.8-7.8l9-9a3.7 3.7 0 0 1 5.2 5.2l-9 9a1.8 1.8 0 0 1-2.6-2.6l8.3-8.3" />
        </svg>
      </button>
      <slot />
    </div>
  </div>
</template>

<style scoped>
.attachments { display: grid; gap: var(--space-2); }
.attachments__previews { display: flex; flex-wrap: wrap; gap: var(--space-2); margin: 0; padding: 0; list-style: none; }
.attachments__preview { position: relative; width: 160px; height: 90px; }
.attachments__preview img {
  display: block; width: 160px; height: 90px; object-fit: cover;
  border: 1px solid var(--color-border); border-radius: var(--radius-control);
}
.attachments__remove {
  position: absolute; top: 2px; right: 2px; min-height: 0; width: 1.5rem; height: 1.5rem; padding: 0; line-height: 1;
}
.attachments__row { display: flex; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.attachments__row > :first-child:not(button):not(input) { margin-right: auto; }
.attachments__refused { margin: 0; }
</style>
