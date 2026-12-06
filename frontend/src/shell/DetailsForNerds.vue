<script setup lang="ts">
import InfoDialog from './InfoDialog.vue'
import { nerdsTexts, type NerdsPage } from './nerdsTexts'

/**
 * The "Details for nerds" button and dialog of a calculation page: every rule the page applies, as short
 * facts (UI_SPEC section 11). The width is 10 Bank tiles of 60px with 4px gaps plus the dialog padding.
 */
const props = defineProps<{ page: NerdsPage }>()

const PAGE_NAMES: Record<NerdsPage, string> = {
  profit: 'Crafting Profit',
  discovery: 'Crafting Discovery',
  forge: 'Mystic Forge',
  ecto: 'Ecto Salvage',
}
</script>

<template>
  <InfoDialog
    test-id="nerds"
    trigger-label="Details for nerds"
    :heading="`Details for nerds · ${PAGE_NAMES[props.page]}`"
    width="686px"
    focus-heading
  >
    <section v-for="entry in nerdsTexts[props.page]" :key="entry.keyword" class="nerds__entry">
      <p class="nerds__keyword">{{ entry.keyword }}</p>
      <ul class="nerds__bullets">
        <li v-for="bullet in entry.bullets" :key="bullet">{{ bullet }}</li>
      </ul>
    </section>
  </InfoDialog>
</template>

<style scoped>
.nerds__entry { margin: var(--space-3) 0; }
.nerds__keyword { margin: 0; font-weight: 700; }
.nerds__bullets { margin: var(--space-1) 0 0; padding-left: var(--space-5); }
</style>
