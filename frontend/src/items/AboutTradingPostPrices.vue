<script setup lang="ts">
import { useId } from 'vue'
import InfoDialog from '@/shell/InfoDialog.vue'

/** Crafting Profit's "About TP prices" button and dialog (UI_SPEC section 9, AC-OB-UI-2). */
const messageId = `${useId()}-message`

/** Whole-silver amounts for this example only, without a zero copper part ("1s", not "1s 0c"). */
function silver(amount: number): string {
  return `${amount}s`
}

const bestPrice = silver(10)
const realCost = silver(17)
const unit1 = silver(1)
const unit2 = silver(2)
</script>

<template>
  <InfoDialog test-id="tp-about" trigger-label="About TP prices" heading="About TP prices" :described-by="messageId">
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
  </InfoDialog>
</template>

<style scoped>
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
