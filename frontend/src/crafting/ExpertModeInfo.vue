<script setup lang="ts">
import { useId } from 'vue'
import InfoDialog from '@/shell/InfoDialog.vue'

/** The (i) behind "Expert mode" and its popup, built like "About TP prices" (UI_SPEC "Expert mode"). */
const messageId = `${useId()}-message`
</script>

<template>
  <InfoDialog
    test-id="expert-mode"
    trigger-label="About Expert mode"
    heading="Expert mode"
    :described-by="messageId"
  >
    <template #trigger="{ open, dialogId }">
      <button
        type="button"
        class="button--info-lone expert-info__trigger"
        aria-haspopup="dialog"
        aria-label="About Expert mode"
        :aria-controls="dialogId"
        data-test="expert-mode-trigger"
        @click="open"
      >
        <span aria-hidden="true">ⓘ</span>
      </button>
    </template>

    <p :id="messageId">
      Sometimes your materials are worth more on the Trading Post than the part you would craft from them.
    </p>

    <div class="expert-info__example" data-test="expert-mode-example">
      <p class="expert-info__line">Example: you need 10 Elder Wood Planks</p>

      <p class="expert-info__line">Craft from your logs</p>
      <p class="expert-info__row expert-info__muted" data-test="expert-mode-craft">
        <span>30 logs sell for</span>
        <span>30 × 40c − 15% fee</span>
        <span>=</span>
        <span>10s 20c</span>
      </p>
      <p class="expert-info__line">Planks on the Trading Post</p>
      <p class="expert-info__row expert-info__muted" data-test="expert-mode-buy-only">
        <span>10 planks cost</span>
        <span>10 × 80c</span>
        <span>=</span>
        <span>8s 0c</span>
      </p>

      <p class="expert-info__line">Sell your logs, buy the planks</p>
      <p class="expert-info__row expert-info__gain" data-test="expert-mode-sell">
        <span>sell logs</span>
        <span>30 × 40c − 15% fee</span>
        <span>=</span>
        <span>+10s 20c</span>
      </p>
      <p class="expert-info__row expert-info__loss" data-test="expert-mode-buy">
        <span>buy planks</span>
        <span>−10 × 80c</span>
        <span>=</span>
        <span>−8s 0c</span>
      </p>
      <p class="expert-info__row expert-info__gain expert-info__total" data-test="expert-mode-total">
        <span></span>
        <span></span>
        <span></span>
        <span>+2s 20c</span>
      </p>
    </div>

    <p>The detail lists which materials to sell. The calculation takes a few seconds longer.</p>
  </InfoDialog>
</template>

<style scoped>
.expert-info__trigger {
  margin-left: var(--space-2);
}

.expert-info__example {
  display: grid;
  grid-template-columns: auto 1fr auto auto;
  column-gap: var(--space-3);
  row-gap: var(--space-1);
  margin: var(--space-3) 0;
  padding: var(--space-2) var(--space-3);
  background: var(--color-bg);
  border-left: 3px solid var(--color-highlight);
}

.expert-info__example .expert-info__line {
  grid-column: 1 / -1;
  margin: var(--space-1) 0;
}

/* Rows have no box of their own: their four cells join the one shared grid so all columns line up. */
.expert-info__row {
  display: contents;
}

.expert-info__row > span:nth-child(1) {
  padding-left: var(--space-3);
}

.expert-info__row > span:nth-child(2),
.expert-info__row > span:nth-child(4) {
  text-align: right;
  white-space: nowrap;
}

.expert-info__muted {
  color: var(--color-muted);
}

.expert-info__gain {
  color: var(--color-success);
}

.expert-info__loss {
  color: var(--color-danger);
}

.expert-info__total {
  font-weight: 700;
}
</style>
