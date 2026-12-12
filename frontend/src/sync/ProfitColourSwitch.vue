<script setup lang="ts">
import { ref } from 'vue'
import { readProfitColours, setProfitColours, type ProfitColours } from '@/profitColours'

const choice = ref<ProfitColours>(readProfitColours())

function choose(next: ProfitColours): void {
  choice.value = next
  setProfitColours(next)
}
</script>

<template>
  <div class="profit-colours" role="radiogroup" aria-labelledby="profit-colours-label" data-test="profit-colours">
    <span id="profit-colours-label" class="profit-colours__label">Profit colors</span>
    <label class="profit-colours__option">
      <input type="radio" name="profit-colours" value="red-green" :checked="choice === 'red-green'" data-test="profit-colours-red-green" @change="choose('red-green')" />
      <span class="profit-colours__words"><span class="profit-colours__red">Red</span> | <span class="profit-colours__green">Green</span></span>
    </label>
    <label class="profit-colours__option">
      <input type="radio" name="profit-colours" value="red-blue" :checked="choice === 'red-blue'" data-test="profit-colours-red-blue" @change="choose('red-blue')" />
      <span class="profit-colours__words"><span class="profit-colours__red">Red</span> | <span class="profit-colours__blue">Blue</span></span>
    </label>
  </div>
</template>

<style scoped>
.profit-colours { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: var(--space-2) var(--space-3); }
.profit-colours__label { color: var(--color-muted); }
.profit-colours__option { display: inline-flex; align-items: center; gap: var(--space-1); white-space: nowrap; }
/* Fixed colours on purpose: each word keeps its own colour whichever choice is active. */
.profit-colours__red { color: #ff9990; }
.profit-colours__green { color: #88d4a1; }
.profit-colours__blue { color: #5fb0ff; }
</style>
