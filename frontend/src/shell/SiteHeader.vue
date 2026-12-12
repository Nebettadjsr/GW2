<script setup lang="ts">
import { computed } from 'vue'
import { ACCOUNT_STATUS_TEXT, type AccountStatus } from './accountStatus'
import { destinationOf, type Destination, type DestinationId } from './destinations'

/**
 * The site header: the identity of the application and its navigation
 * (`FRONTEND_UX_GUIDELINES.md` 2).
 *
 * Destinations are real links carrying the `href` they navigate to, so a modified click, a bookmark
 * and the browser's Back/Forward all behave normally; an ordinary left click is handled in the page
 * instead of reloading it. Bootstrap and screen lifecycle hooks own input loading and refreshes.
 * KeepAlive preserves component state on return while activation hooks may read or refresh data.
 *
 * `syncActivity` is the compact activity indication section 2 allows next to the synchronization
 * destination. It only reports how many tasks this client is tracking; it is part of the link and
 * never a control of its own.
 */
const props = defineProps<{
  destinations: readonly Destination[]
  currentId: DestinationId
  syncActivity: string | null
  accountStatus: AccountStatus
  accountName: string | null
  /** Number of tickets with a new operator answer; the envelope shows above 0. */
  feedbackUnread: number
}>()

const emit = defineEmits<{ navigate: [id: DestinationId] }>()

/** A plain left click is handled here; anything the browser should own is left to the browser. */
function onLinkClick(event: MouseEvent, id: DestinationId): void {
  if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  event.preventDefault()
  emit('navigate', id)
}

/** System Status is the account page: it is reached through the account icon, not a tab. */
const tabs = computed(() => props.destinations.filter((destination) => destination.id !== 'synchronization'))
const account = destinationOf('synchronization')
const accountLabel = computed(() => {
  if (props.accountStatus === 'none') return 'Connect'
  const base = props.accountName === null ? 'Account' : `Account: ${props.accountName}`
  const label = props.syncActivity === null ? base : `${base} (${props.syncActivity})`
  return props.feedbackUnread > 0 ? `${label} · New reply` : label
})

function hrefOf(destination: Destination): string {
  return props.currentId === 'home' && destination.id !== 'home'
    ? `/${destination.path}` : destination.path
}
</script>

<template>
  <header class="site-header">
    <div class="site-header__inner">
      <p class="site-wordmark">
        <span class="site-wordmark__accent">GW2</span>
        <span>Crafting Tool</span>
        <span class="site-wordmark__scope">Unofficial fan project</span>
      </p>

      <nav class="site-nav" aria-label="Application areas" data-test="screen-nav">
        <ul class="site-nav__list">
          <li v-for="destination in tabs" :key="destination.id">
            <a
              class="site-nav__link"
              :href="hrefOf(destination)"
              :data-test="`nav-${destination.id}`"
              :aria-current="destination.id === currentId ? 'page' : undefined"
              @click="onLinkClick($event, destination.id)"
            >
              {{ destination.label }}
            </a>
          </li>
        </ul>
        <a
          class="site-nav__link account-link"
          :href="hrefOf(account)"
          data-test="nav-synchronization"
          :aria-current="currentId === 'synchronization' ? 'page' : undefined"
          :aria-label="accountLabel"
          :title="accountLabel"
          :aria-describedby="accountStatus !== 'none' ? 'account-status-text' : undefined"
          @click="onLinkClick($event, 'synchronization')"
        >
          <span class="account-link__icon" aria-hidden="true">
            <svg viewBox="0 0 24 24" width="28" height="28" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round">
              <circle cx="12" cy="8" r="4" />
              <path d="M4 21c0-4.4 3.6-7 8-7s8 2.6 8 7" />
            </svg>
            <span
              v-if="accountStatus !== 'none'"
              class="account-dot"
              :class="`account-dot--${accountStatus}`"
              data-test="account-status-dot"
            />
            <svg v-if="feedbackUnread > 0" class="account-mail" viewBox="0 0 24 24" width="14" height="14" fill="none"
              stroke="currentColor" stroke-width="2.2" stroke-linejoin="round" data-test="account-mail-overlay">
              <title>New reply</title>
              <rect x="3" y="5" width="18" height="14" rx="2" />
              <path d="m3 7 9 6 9-6" />
            </svg>
          </span>
          <span v-if="accountStatus === 'none'" data-test="account-connect-label">Connect</span>
          <span v-if="accountStatus !== 'none'" id="account-status-text" class="sr-only" data-test="account-status-text">Status: {{ ACCOUNT_STATUS_TEXT[accountStatus] }}</span>
          <span v-if="syncActivity !== null" class="activity" data-test="nav-sync-activity">{{ syncActivity }}</span>
        </a>
      </nav>
    </div>
  </header>
</template>

<style scoped>
.site-wordmark {
  margin-right: auto;
}

.site-nav { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); }
.account-link__icon { position: relative; display: inline-flex; }
.account-dot {
  position: absolute; top: -2px; right: -3px; width: 0.6rem; height: 0.6rem;
  border-radius: 50%; border: 1px solid var(--color-bg, #000);
}
.account-mail { position: absolute; bottom: -2px; left: -3px; color: var(--color-highlight); background: var(--color-bg, #000); border-radius: 2px; }
.account-dot--current { background: var(--color-success); }
.account-dot--running { background: var(--color-warning); animation: account-pulse 1.5s ease-in-out infinite; }
.account-dot--problem { background: var(--color-danger); }
@keyframes account-pulse { 50% { opacity: .35; } }
@media (prefers-reduced-motion: reduce) { .account-dot--running { animation: none; } }
.sr-only {
  position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap;
}

/* The running-task count is part of the icon's tooltip and accessible name and shown by the pulsing
   status dot; as a visible pill it made the navigation wrap and the page jump. Kept as text for
   assistive technology. */
.activity {
  position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap;
}
</style>
