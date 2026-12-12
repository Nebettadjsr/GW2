<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { closeDialog, connectFlow, dismissToast, maxAgeMinutes } from './connectFlow'
import { isBackdropClick } from '@/shell/useDismissOnOutside'

/**
 * The modal shown after an explicit Connect press and the welcome-back toast (`connectFlow.ts`).
 * Rendered by the app root, outside the keyed account workspace the connect attempt re-creates.
 * Closing moves focus to the page heading (the Connect button was re-created with the workspace) or,
 * for a refused key, to the key input.
 */
const dialog = ref<HTMLDialogElement | null>(null)
const heading = ref<HTMLHeadingElement | null>(null)
const checking = computed(() => connectFlow.stage === 'checking')
const lead = computed(() =>
  connectFlow.refreshing
    ? "We're fetching your account data from the GW2 API now. This takes a few minutes the first time – the GW2 API sets the pace."
    : 'Your data loads when you open a page.'
)
const refetchText = computed(() => {
  const minutes = maxAgeMinutes()
  return minutes === null
    ? 'Old data is fetched again automatically when you come back.'
    : `Data older than ${minutes} ${minutes === 1 ? 'minute' : 'minutes'} is fetched again automatically when you come back.`
})

watch(
  () => connectFlow.stage,
  async (stage, previous) => {
    await nextTick()
    if (stage === 'closed') {
      const target = connectFlow.focusInput ? '#gw2-api-key' : '[data-page-heading]'
      document.querySelector<HTMLElement>(target)?.focus()
      return
    }
    // Without modal support (very old browsers) the dialog still opens, only without the dimmed backdrop.
    if (dialog.value && !dialog.value.open) {
      if (typeof dialog.value.showModal === 'function') dialog.value.showModal()
      else dialog.value.setAttribute('open', '')
    }
    if (stage === 'welcome' && previous === 'checking') heading.value?.focus()
  },
  { flush: 'post' }
)

/** A click outside the dialog's rectangle closes the welcome; the checking stage stays put. */
function onBackdrop(event: MouseEvent): void {
  if (!checking.value && isBackdropClick(event, dialog.value)) closeDialog()
}

/** The toast sits just below the site header, wherever the page is scrolled to. */
const toastTop = ref('0px')
watch(
  () => connectFlow.toast,
  (toast) => {
    if (!toast) return
    const header = document.querySelector('.site-header')
    toastTop.value = `${Math.max(header?.getBoundingClientRect().bottom ?? 0, 0) + 8}px`
  },
  { flush: 'sync' }
)

/** Escape is the native `cancel` event: ignored while the key is checked, closes the welcome. */
function onCancel(event: Event): void {
  event.preventDefault()
  if (!checking.value) closeDialog()
}
</script>

<template>
  <dialog
    v-if="connectFlow.stage !== 'closed'"
    ref="dialog"
    class="connection-panel__help connect-flow"
    :aria-labelledby="checking ? undefined : 'welcome-title'"
    :aria-label="checking ? 'Checking your key' : undefined"
    :data-test="checking ? 'connect-dialog' : 'welcome-dialog'"
    @cancel="onCancel"
    @click="onBackdrop"
  >
    <p v-if="checking" class="connect-flow__checking" role="status">
      <span class="connect-flow__spinner" aria-hidden="true"></span>
      Checking your key…
    </p>
    <div v-else class="connect-flow__welcome">
      <h2 id="welcome-title" ref="heading" tabindex="-1">
        {{ connectFlow.accountName ? `Welcome, ${connectFlow.accountName}!` : 'Welcome!' }}
      </h2>
      <p data-test="welcome-lead">{{ lead }}</p>
      <ul class="connect-flow__rows" data-test="welcome-rows">
        <li>
          <span class="connect-flow__dot account-dot--current" aria-hidden="true"></span>
          <span>This icon (top right) = all your data is here. Pages like Crafting Profit open much faster from then on.</span>
        </li>
        <li>
          <span class="connect-flow__icon" aria-hidden="true">↻</span>
          <span data-test="welcome-refetch">{{ refetchText }}</span>
        </li>
        <li>
          <span class="connect-flow__icon" aria-hidden="true">⏱</span>
          <span>The GW2 API updates bank and material storage quickly, character bags can take longer.</span>
        </li>
      </ul>
      <footer class="help-footer">
        <button type="button" data-test="welcome-close" @click="closeDialog">Got it</button>
      </footer>
    </div>
  </dialog>

  <!-- Fixed (inline, so it can never take layout space) and placed just below the site header. -->
  <div v-if="connectFlow.toast" class="welcome-toast" 
    :style="{ position: 'fixed', zIndex: 1000, top: toastTop }" role="status" data-test="welcome-toast">
    <span>{{ connectFlow.toast }}</span>
    <button type="button" aria-label="Dismiss" data-test="welcome-toast-dismiss" @click="dismissToast">✕</button>
  </div>
</template>

<style scoped>
.connect-flow__checking { display: flex; align-items: center; gap: var(--space-2); margin: 0; }
.connect-flow__spinner {
  width: 1rem; height: 1rem; border-radius: 50%;
  border: 2px solid currentColor; border-right-color: transparent;
  animation: connect-spin 0.8s linear infinite;
}
@keyframes connect-spin { to { transform: rotate(360deg); } }
@media (prefers-reduced-motion: reduce) { .connect-flow__spinner { animation: none; } }
.connect-flow__rows { list-style: none; margin: var(--space-3) 0; padding: 0; display: grid; gap: var(--space-2); }
.connect-flow__rows li { display: grid; grid-template-columns: 1.5rem 1fr; gap: var(--space-2); align-items: start; }
.connect-flow__dot {
  width: 0.7rem; height: 0.7rem; margin-top: 0.3rem; border-radius: 50%;
  background: var(--color-success);
}
.connect-flow__icon { text-align: center; }
.welcome-toast {
  left: 50%; transform: translateX(-50%);
  display: flex; align-items: center; gap: var(--space-2);
  padding: var(--space-2) var(--space-3); border-radius: 0.5rem;
  border: 1px solid var(--color-border, #3a4855); background: var(--color-surface-raised, #26323d);
}
</style>
