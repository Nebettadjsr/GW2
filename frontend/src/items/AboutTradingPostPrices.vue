<script setup lang="ts">
import { ref, useId } from 'vue'

/** Crafting Profit's "About TP prices" button and dialog (UI_SPEC section 9, AC-OB-UI-2). */
const dialogId = useId()
const headingId = `${dialogId}-heading`
const messageId = `${dialogId}-message`
const trigger = ref<HTMLButtonElement | null>(null)
const dialog = ref<HTMLDialogElement | null>(null)


/** Whole-silver amounts for this example only, without a zero copper part ("1s", not "1s 0c"). */
function silver(amount: number): string {
  return `${amount}s`
}

const bestPrice = silver(10)
const realCost = silver(17)
const unit1 = silver(1)
const unit2 = silver(2)

function open(): void {
  dialog.value?.showModal()
}

function close(): void {
  dialog.value?.close()
}

function restoreFocus(): void {
  trigger.value?.focus()
}
</script>

<template>
  <div class="tp-about">
    <button
      ref="trigger"
      type="button"
      class="tp-about__trigger"
      aria-haspopup="dialog"
      :aria-controls="dialogId"
      data-test="tp-about-trigger"
      @click="open"
    >
      <span aria-hidden="true">ⓘ</span> About TP prices
    </button>

    <dialog
      :id="dialogId"
      ref="dialog"
      class="tp-about__dialog"
      :aria-labelledby="headingId"
      :aria-describedby="messageId"
      data-test="tp-about-dialog"
      @close="restoreFocus"
    >
      <h2 :id="headingId" class="tp-about__heading">About TP prices</h2>

      <p :id="messageId">
        Our calculations use the Trading Post order book: every price and how many items are offered at it.
      </p>

      <div class="tp-about__example" data-test="tp-about-example">
        <p class="tp-about__line">Example: you need 10 Silk Scraps</p>
        <p class="tp-about__line tp-about__row">
          <span>Best price&nbsp; 10 × {{ unit1 }}&nbsp; =</span>
          <span class="tp-about__muted">{{ bestPrice }}</span>
        </p>
        <p class="tp-about__line tp-about__bridge">
          But only 3 are offered at {{ unit1 }}, the rest costs {{ unit2 }}:
        </p>
        <p class="tp-about__line tp-about__row tp-about__real">
          <span>Real cost&nbsp; 3 × {{ unit1 }} + 7 × {{ unit2 }}&nbsp; =</span>
          <span class="tp-about__gold">{{ realCost }}</span>
        </p>
      </div>

      <p>So Crafting Profit only plans as many crafts as stay profitable at real prices.</p>
      <button type="button" data-test="tp-about-close" @click="close">Close</button>
    </dialog>
  </div>
</template>

<style scoped>
.tp-about {
  display: inline-flex;
  align-self: flex-start;
}

.tp-about__trigger {
  min-height: 0;
  padding: var(--space-1) var(--space-2);
  color: var(--color-highlight);
  border-color: var(--color-highlight);
  font-size: var(--text-sm);
}

.tp-about__dialog {
  width: min(32rem, calc(100% - 2 * var(--space-4)));
  max-height: calc(100% - 2 * var(--space-4));
  overflow-y: auto;
  padding: var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-panel);
  background: var(--color-surface);
  color: var(--color-text);
}

.tp-about__dialog::backdrop {
  background: rgb(0 0 0 / 65%);
}

.tp-about__heading {
  color: var(--color-highlight);
}

.tp-about__dialog p {
  margin: var(--space-3) 0;
  max-width: var(--prose-max);
}

.tp-about__example {
  margin: var(--space-3) 0;
  padding: var(--space-2) var(--space-3);
  background: var(--color-bg);
  border-left: 3px solid var(--color-highlight);
}

.tp-about__example .tp-about__line {
  margin: var(--space-1) 0;
}

.tp-about__row {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
}

.tp-about__row > span:last-child {
  text-align: right;
  white-space: nowrap;
}

.tp-about__muted {
  color: var(--color-muted);
}

.tp-about__bridge {
  font-style: italic;
}

.tp-about__real {
  font-weight: 700;
}

.tp-about__gold {
  color: var(--color-highlight);
}
</style>
