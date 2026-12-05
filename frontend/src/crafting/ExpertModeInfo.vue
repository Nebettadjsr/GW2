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
        class="button--info expert-info__trigger"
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
      <p class="expert-info__line expert-info__row expert-info__muted" data-test="expert-mode-craft">
        <span>&nbsp;&nbsp;30 logs sell for&nbsp; 30 × 40c − 15% fee&nbsp; =</span>
        <span>10s 20c</span>
      </p>
      <p class="expert-info__line">Planks on the Trading Post</p>
      <p class="expert-info__line expert-info__row expert-info__muted" data-test="expert-mode-buy-only">
        <span>&nbsp;&nbsp;10 planks cost&nbsp; 10 × 80c&nbsp; =</span>
        <span>8s 0c</span>
      </p>

      <p class="expert-info__line expert-info__bridge">Sell your logs, buy the planks</p>
      <p class="expert-info__line expert-info__row expert-info__gain" data-test="expert-mode-sell">
        <span>&nbsp;&nbsp;sell logs&nbsp; 30 × 40c − 15% fee&nbsp; =</span>
        <span>+10s 20c</span>
      </p>
      <p class="expert-info__line expert-info__row expert-info__loss" data-test="expert-mode-buy">
        <span>&nbsp;&nbsp;buy planks&nbsp; −10 × 80c&nbsp; =</span>
        <span>−8s 0c</span>
      </p>
      <p class="expert-info__line expert-info__row expert-info__gain expert-info__total" data-test="expert-mode-total">
        <span>&nbsp;</span>
        <span>+2s 20c</span>
      </p>
    </div>

    <p>The detail lists which materials to sell. The calculation takes a few seconds longer.</p>
  </InfoDialog>
</template>

<style scoped>
.expert-info__trigger {
  min-height: 0;
  margin-left: var(--space-2);
  padding: 0 var(--space-1);
}

.expert-info__example {
  margin: var(--space-3) 0;
  padding: var(--space-2) var(--space-3);
  background: var(--color-bg);
  border-left: 3px solid var(--color-highlight);
}

.expert-info__example .expert-info__line {
  margin: var(--space-1) 0;
}

.expert-info__row {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
}

.expert-info__row > span:last-child {
  text-align: right;
  white-space: nowrap;
}

.expert-info__muted {
  color: var(--color-muted);
}

.expert-info__bridge {
  font-style: italic;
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
