<script setup lang="ts">
import { useId } from 'vue'
import InfoDialog from '@/shell/InfoDialog.vue'

const messageId = `${useId()}-message`
</script>

<template>
  <InfoDialog
    test-id="tp-price-disclaimer"
    trigger-label="TP price warning"
    trigger-aria-label="Trading Post price warning"
    heading="Trading Post price warning"
    tone="danger"
    :described-by="messageId"
  >
    <p :id="messageId" class="tp-price-disclaimer__warning">
      CHECK IN-GAME PRICE &amp; QUANTITY
    </p>

    <p>
      This tool uses only the current best buy/sell unit quote and does not model quantities
      across price levels (order-book depth). It does not know how many items are actually
      available at that price.
    </p>

    <p>
      <strong>Before buying or selling large quantities, check the Trading Post in-game.</strong>
    </p>
  </InfoDialog>
</template>

<style scoped>
.tp-price-disclaimer__warning {
  margin: var(--space-4) 0 var(--space-3);
  color: var(--color-danger, #ff6b6b);
  font-size: 1.35rem;
  font-weight: 700;
  line-height: 1.2;
}
</style>
