<script setup lang="ts">
/**
 * The heading block every page starts with: the page's own name, one optional introductory sentence
 * and the page's actions grouped together (`FRONTEND_UX_GUIDELINES.md` 2, 3).
 *
 * The title row (UI_SPEC section 11): the page's buttons stand in the same row as the title, at fixed
 * places from the right: the info place (fixed width, reserved even when a page has no info button), a
 * small gap, then the `buttons` slot (the page's `StaleDataStatus`: status label, Back, Refresh). Pages
 * never position these buttons themselves.
 *
 * The heading is the page's only `h1` and is focusable programmatically (`tabindex="-1"`), which is
 * how the shell points assistive technology and the keyboard at the newly opened page.
 */
import { ref } from 'vue'

defineProps<{
  heading: string
  intro?: string
}>()

const headingEl = ref<HTMLElement | null>(null)
/** Lets a page move keyboard focus to its own heading without querying the DOM. */
defineExpose({ focusHeading: (options?: FocusOptions) => headingEl.value?.focus(options) })
</script>

<template>
  <div class="page-head">
    <div class="page-head__text">
      <div class="page-head__title">
        <slot name="icon" />
        <h1 ref="headingEl" tabindex="-1" data-page-heading data-test="page-heading" :title="heading">{{ heading }}</h1>
      </div>
      <p v-if="$slots.subtitle !== undefined" class="page-head__intro" data-test="page-subtitle"><slot name="subtitle" /></p>
      <p v-if="intro !== undefined" class="page-head__intro" data-test="page-intro">{{ intro }}</p>
    </div>

    <div v-if="$slots.actions !== undefined" class="page-actions" data-test="page-actions">
      <slot name="actions" />
    </div>

    <div v-if="$slots.buttons !== undefined || $slots.info !== undefined" class="page-head__buttons" data-test="page-buttons">
      <slot name="buttons" />
      <div class="page-head__info" data-test="page-info"><slot name="info" /></div>
    </div>
  </div>
</template>


<style scoped>
.page-head__title { display: flex; align-items: center; gap: 8px; }
.page-head__title h1 { margin: 0; }
@media (min-width: 700px) {
  /* One row: the title takes what is left and truncates (full name in the tooltip); sort and buttons never wrap below it. */
  .page-head { flex-wrap: nowrap; }
  .page-head__text { flex: 1 1 0; min-width: 0; }
  .page-head__title { min-width: 0; }
  .page-head__title h1 { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .page-head .page-actions, .page-head__buttons { flex: 0 0 auto; flex-wrap: nowrap; }
}
.page-head__buttons { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: var(--space-3); margin-left: auto; }
/* The fixed info place: Refresh stands at the same position on every page, whatever info buttons follow it. */
.page-head__info { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: var(--space-2); }
.page-head__info :deep(.button--info) { white-space: nowrap; }
/* Below 700px (the tool canvas then scrolls sideways): two labelled buttons stack, so Refresh stays near the right edge. */
@media (max-width: 699.98px) {
  .page-head__info { flex-direction: column; align-items: flex-end; width: 11rem; }
}
/* 700px and up: a fixed place; two labelled buttons stack inside it, labels never wrap. */
@media (min-width: 700px) {
  .page-head__info { width: 11rem; flex-wrap: wrap; }
}
/* 1024px and up: wide enough for two labelled buttons ("About TP prices" and "Details for nerds") side by side. */
@media (min-width: 1024px) {
  .page-head__info { width: 22rem; flex-wrap: nowrap; }
}
</style>
