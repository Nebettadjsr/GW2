<script setup lang="ts">
import type { MoneyDisplay } from './marketTable'

/**
 * The four money cells both lists share: Materials | Sell value | Profit | ROI. `ids` carries each
 * page's `data-test` hooks; the slots hold the page's own notes inside a cell.
 */
defineProps<{
  money: MoneyDisplay
  ids: { materials: string; sellValue: string; profit: string; roi: string }
}>()
</script>

<template>
  <td class="numeric" :data-test="ids.materials">
    <span class="money-line">
      <span class="money money--cost">{{ money.materials }}</span>
      <slot name="materials" />
    </span>
  </td>
  <td class="numeric" :data-test="ids.sellValue">
    <span class="money">{{ money.sellValue }}</span>
  </td>
  <td class="numeric" :data-test="ids.profit">
    <span class="money-line">
      <span :class="`money money--${money.profitTone}`">{{ money.profit }}</span>
      <slot name="profit" />
    </span>
  </td>
  <td class="numeric" :data-test="ids.roi">
    <span :class="`money money--${money.roiTone}`">{{ money.roi }}</span>
  </td>
</template>
