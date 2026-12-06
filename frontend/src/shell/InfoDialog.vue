<script setup lang="ts">
import { ref, useId } from 'vue'
import { isBackdropClick } from './useDismissOnOutside'

/**
 * The shared info dialog: an info button (`.button--info`) that opens a native modal `<dialog>`.
 * It closes on Escape (native), on the Close button and on a click on the dimmed backdrop; a click inside
 * never closes it. Focus returns to the trigger on close (UI_SPEC section 11 "Popups").
 */
const props = withDefaults(
  defineProps<{
    /** Visible text of the info button, after the (i) mark. */
    triggerLabel: string
    /** Accessible name of the button when it differs from the visible text. */
    triggerAriaLabel?: string
    /** Heading of the dialog; also its accessible name. */
    heading: string
    /** `data-test` prefix: `<prefix>-trigger`, `<prefix>-dialog`, `<prefix>-close`. */
    testId: string
    /** Id of the element that describes the dialog, when the content provides one. */
    describedBy?: string
    tone?: 'gold' | 'danger'
    width?: string
    /** Hides the Close button (a lightbox closes through the backdrop, Escape and its own button). */
    hideClose?: boolean
    /** Opens with keyboard focus on the heading, so a long dialog starts at its top instead of at the Close button. */
    focusHeading?: boolean
  }>(),
  { triggerAriaLabel: undefined, describedBy: undefined, tone: 'gold', width: '32rem', hideClose: false, focusHeading: false }
)

const dialogId = useId()
const headingId = `${dialogId}-heading`
const dialog = ref<HTMLDialogElement | null>(null)
const headingEl = ref<HTMLElement | null>(null)

/** The element that opened the dialog (the info button or a custom trigger); focus returns to it. */
let opener: HTMLElement | null = null

function open(event?: Event): void {
  const origin = event?.currentTarget ?? document.activeElement
  opener = origin instanceof HTMLElement ? origin : null
  dialog.value?.showModal()
  if (props.focusHeading) headingEl.value?.focus()
}

function close(): void {
  dialog.value?.close()
}

function restoreFocus(): void {
  opener?.focus()
}

/** Only a click outside the dialog's rectangle (the backdrop) closes it, not one on its padding. */
function onBackdrop(event: MouseEvent): void {
  if (isBackdropClick(event, dialog.value)) close()
}

defineExpose({ open, close })
</script>

<template>
  <div class="info-dialog">
    <slot name="trigger" :open="open" :dialog-id="dialogId">
      <button
        type="button"
        class="button--info"
        aria-haspopup="dialog"
        :aria-controls="dialogId"
        :aria-label="props.triggerAriaLabel"
        :data-test="`${props.testId}-trigger`"
        @click="open"
      >
        <span aria-hidden="true">ⓘ</span> {{ props.triggerLabel }}
      </button>
    </slot>

    <dialog
      :id="dialogId"
      ref="dialog"
      class="info-dialog__dialog"
      :class="`info-dialog__dialog--${props.tone}`"
      :style="{ width: `min(${props.width}, calc(100% - 2 * var(--space-4)))` }"
      :aria-labelledby="headingId"
      :aria-describedby="props.describedBy"
      :data-test="`${props.testId}-dialog`"
      @close="restoreFocus"
      @click="onBackdrop"
      @keydown.esc.prevent="close"
    >
      <h2 :id="headingId" ref="headingEl" tabindex="-1" class="info-dialog__heading">{{ props.heading }}</h2>
      <slot />
      <button v-if="!props.hideClose" type="button" :data-test="`${props.testId}-close`" @click="close">Close</button>
    </dialog>
  </div>
</template>

<style scoped>
.info-dialog {
  display: inline-flex;
  align-self: flex-start;
}

.info-dialog__dialog {
  max-height: calc(100% - 2 * var(--space-4));
  overflow-y: auto;
  padding: var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-panel);
  background: var(--color-surface);
  color: var(--color-text);
  font-size: 1rem;
  text-align: left;
  white-space: normal;
}

.info-dialog__dialog::backdrop {
  background: rgb(0 0 0 / 65%);
}

.info-dialog__heading {
  color: var(--color-highlight);
}

.info-dialog__dialog--danger .info-dialog__heading {
  color: var(--color-danger, #ff6b6b);
}

.info-dialog__dialog :slotted(p) {
  margin: var(--space-3) 0;
  max-width: var(--prose-max);
}
</style>
