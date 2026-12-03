<script setup lang="ts">
import InfoDialog from '@/shell/InfoDialog.vue'
</script>

<template>
  <InfoDialog test-id="set-aside-about" trigger-label="About setting aside" heading="About setting aside">
    <p>Saving up for a legendary? Set aside the materials you need.</p>
    <p class="set-aside-about__how" data-test="set-aside-about-click"><strong>Click</strong> a stack: set aside all of it.</p>
    <p class="set-aside-about__how" data-test="set-aside-about-menu"><strong>Right-click → Set aside…</strong>: only part, e.g. 250 of 300 Ectos.</p>
    <p>In Crafting Profit, tick <strong>Exclude set-aside items</strong> and every recipe is calculated without them.</p>
  </InfoDialog>
</template>

<style scoped>
.set-aside-about__how { margin: var(--space-1) 0; }
</style>
