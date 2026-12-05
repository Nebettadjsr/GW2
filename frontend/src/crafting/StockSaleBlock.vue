<script setup lang="ts">
import { useId } from 'vue'
import type { SellFromStock } from '@/api/types'
import InfoDialog from '@/shell/InfoDialog.vue'
import { formatCopper } from './formatCopper'
import { formatStackQuantity } from './formatStackQuantity'

/** "includes selling from your stock" under the profit line (Expert mode); rendered only for a non-empty list. */
defineProps<{ stock: SellFromStock }>()
const messageId = `${useId()}-message`
</script>

<template>
  <div class="stock-sale" data-test="stock-sale">
    <div class="stock-sale__head">
      <span class="stock-sale__label">
        includes selling from your stock
        <InfoDialog
          test-id="stock-sale-info"
          trigger-label="About selling from your stock"
          heading="Selling from your stock"
          :described-by="messageId"
        >
          <template #trigger="{ open, dialogId }">
            <button
              type="button"
              class="button--info stock-sale__trigger"
              aria-haspopup="dialog"
              aria-label="About selling from your stock"
              :aria-controls="dialogId"
              data-test="stock-sale-info-trigger"
              @click="open"
            >
              <span aria-hidden="true">ⓘ</span>
            </button>
          </template>
          <p :id="messageId">
            This amount is already included in the profit above. The values are after the 15% TP fee.
          </p>
        </InfoDialog>
      </span>
      <span class="numeric stock-sale__total" data-test="stock-sale-total">{{ formatCopper(stock.totalCopper) }}</span>
    </div>

    <ul class="stock-sale__list" data-test="stock-sale-list">
      <li v-for="item in stock.items" :key="item.itemId" data-test="stock-sale-item">
        <span>{{ item.name ?? `Item ${item.itemId}` }}</span>
        <span class="numeric">{{ formatStackQuantity(item.quantity) }}</span>
        <span class="numeric">{{ formatCopper(item.valueCopper) }}</span>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.stock-sale {
  margin-top: var(--space-2);
  font-size: var(--text-sm);
}

.stock-sale__head {
  display: flex;
  justify-content: space-between;
  gap: var(--space-4);
}

.stock-sale__label,
.stock-sale__total {
  color: var(--color-highlight);
}

.stock-sale__trigger {
  min-height: 0;
  margin-left: var(--space-2);
  padding: 0 var(--space-1);
}

.stock-sale__list {
  margin: var(--space-1) 0 0;
  padding: 0 0 0 var(--space-4);
  list-style: none;
  color: var(--color-muted);
}

.stock-sale__list li {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto 7rem;
  gap: var(--space-3);
}

.stock-sale__list .numeric {
  text-align: right;
  white-space: nowrap;
}
</style>
