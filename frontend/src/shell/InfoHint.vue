<script setup lang="ts">
import { computed, ref, useId } from 'vue'
import { useDismissOnOutside } from './useDismissOnOutside'

/**
 * A small (i) button whose text opens on hover or keyboard focus and closes on blur, leave or Escape.
 * The text lives in the DOM (hidden), so assistive technology reads it through `aria-describedby`.
 */
const props = defineProps<{ label: string; text: string; dataTest: string }>()

const panelId = useId()
const hovered = ref(false)
const focused = ref(false)
const dismissed = ref(false)
const open = computed(() => (hovered.value || focused.value) && !dismissed.value)

const root = ref<HTMLElement | null>(null)
const button = ref<HTMLButtonElement | null>(null)

// Escape goes to the focused element, so a hint opened by hover listens on the document while open.
// Escape and a press outside both close it; Escape returns focus to the (i) button.
useDismissOnOutside(open, root, (reason) => {
  dismissed.value = true
  if (reason === 'escape') returnFocus()
})

/** Focus returns to the (i) button without that focus reopening the panel that was just closed. */
function returnFocus(): void {
  if (document.activeElement === button.value) return
  returning = true
  button.value?.focus()
  returning = false
}
let returning = false

function onEnter(): void {
  hovered.value = true
  dismissed.value = false
}

function onFocusIn(): void {
  focused.value = true
  if (!returning) dismissed.value = false
}
</script>

<template>
  <span
    ref="root"
    class="info-hint"
    :data-test="props.dataTest"
    @mouseenter="onEnter"
    @mouseleave="hovered = false"
    @focusin="onFocusIn"
    @focusout="focused = false"
  >
    <button
      ref="button"
      type="button"
      class="info-hint__button"
      :aria-label="props.label"
      :aria-expanded="open"
      :aria-controls="panelId"
      :aria-describedby="panelId"
      :data-test="`${props.dataTest}-button`"
    >
      i
    </button>
    <span
      v-show="open"
      :id="panelId"
      class="info-hint__panel"
      role="group"
      :aria-label="props.label"
      :data-test="`${props.dataTest}-panel`"
    >{{ props.text }}</span>
  </span>
</template>

<style scoped>
.info-hint { position: relative; display: inline-flex; vertical-align: middle; }
.info-hint__button {
  box-sizing: border-box;
  width: 1.25rem;
  height: 1.25rem;
  min-width: 1.25rem;
  min-height: 0;
  flex: 0 0 1.25rem;
  padding: 0;
  border-radius: 50%;
  font-size: 0.75rem;
  line-height: 1;
  font-style: italic;
}
/* The panel touches the icon so the pointer can travel into it without closing it. */
.info-hint__panel {
  position: absolute;
  top: 100%;
  left: 0;
  z-index: 20;
  width: max-content;
  max-width: min(22rem, 90vw);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--border, #52616e);
  border-radius: 4px;
  background: var(--surface, #1b242c);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.25);
  font-weight: 400;
  font-style: normal;
}
</style>
