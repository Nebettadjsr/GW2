<script setup lang="ts">
import { useId } from 'vue'
import InfoDialog from '@/shell/InfoDialog.vue'

/**
 * The "About TP prices" button and dialog (UI_SPEC section 9, AC-OB-UI-2). Crafting Profit shows the Silk
 * Scraps example; Ecto Salvage the Ecto example of UI_SPEC section 12 plus an optional note when it had to
 * use the unit quote.
 */
const props = withDefaults(defineProps<{ example?: 'crafting' | 'ecto'; notes?: string[]; lone?: boolean; testId?: string }>(), {
  example: 'crafting', notes: () => [], lone: false, testId: 'tp-about'
})
const messageId = `${useId()}-message`

/** Whole-silver amounts for this example only, without a zero copper part ("1s", not "1s 0c"). */
function silver(amount: number): string {
  return `${amount}s`
}

const bestPrice = silver(10)
const realCost = silver(17)
const unit1 = silver(1)
const unit2 = silver(2)
const ecto = props.example === 'ecto'
</script>

<template>
  <InfoDialog :test-id="props.testId" trigger-label="About TP prices" heading="About TP prices" :described-by="messageId">
    <template v-if="props.lone" #trigger="{ open, dialogId }">
      <button
        type="button"
        class="button--info-lone"
        aria-haspopup="dialog"
        aria-label="About TP prices"
        :aria-controls="dialogId"
        :data-test="`${props.testId}-trigger`"
        @click="open"
      >
        <span aria-hidden="true">ⓘ</span>
      </button>
    </template>
    <p :id="messageId">
      Our calculations use the Trading Post order book: every price and how many items are offered at it.
    </p>

    <div class="tp-about__example" data-test="tp-about-example">
      <template v-if="ecto">
        <p class="tp-about__line">Example: you buy 500 Ectos</p>
        <p class="tp-about__line tp-about__row">
          <span>Best price&nbsp; 500 × 30s&nbsp; =</span>
          <span class="tp-about__muted">150g</span>
        </p>
        <p class="tp-about__line tp-about__bridge">But only 200 are offered at 30s, the rest costs 32s:</p>
        <p class="tp-about__line tp-about__row tp-about__real">
          <span>Real cost&nbsp; 200 × 30s + 300 × 32s&nbsp; =</span>
          <span class="tp-about__gold">156g</span>
        </p>
      </template>
      <template v-else>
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
      </template>
    </div>

    <p v-if="ecto">
      So the average price per Ecto is higher than the best price. Instant buy and Instant sell use it;
      Buy order and Listing sell keep the single price you set.
    </p>
    <p v-else>So Crafting Profit only plans as many crafts as stay profitable at real prices.</p>
    <p v-for="note in notes" :key="note" class="tp-about__note" data-test="tp-about-note">{{ note }}</p>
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
