<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { connection } from './api/accountSession'
import { useAccountBootstrap } from './account/useAccountBootstrap'
import BankScreen from './account/BankScreen.vue'
import CharactersScreen from './characters/CharactersScreen.vue'
import MaterialsScreen from './account/MaterialsScreen.vue'
import CraftingDiscoveryScreen from './crafting/CraftingDiscoveryScreen.vue'
import CraftingProfitScreen from './crafting/CraftingProfitScreen.vue'
import MysticForgeScreen from './forge/MysticForgeScreen.vue'
import EctoSalvageScreen from './ecto/EctoSalvageScreen.vue'
import { DESTINATIONS, isInfoDestination, type DestinationId } from './shell/destinations'
import InfoPage from './shell/InfoPage.vue'
import HomeScreen from './home/HomeScreen.vue'
import SiteFooter from './shell/SiteFooter.vue'
import { useAccountStatus } from './shell/accountStatus'
import SiteHeader from './shell/SiteHeader.vue'
import PageHeader from './shell/PageHeader.vue'
import StaleDataStatus from './shell/StaleDataStatus.vue'
import { useHashRoute } from './shell/useHashRoute'
import DesktopWidthNotice from './shell/DesktopWidthNotice.vue'
import { useNarrowViewport } from './shell/useNarrowViewport'
import { feedbackUnread, refreshUnread } from './feedback/feedbackUnread'
import { provideSyncOperations } from './sync/provideSyncOperations'
import SyncScreen from './sync/SyncScreen.vue'

/**
 * The application shell: one site header with the navigation, and the open application area below it
 * (`FRONTEND_UX_GUIDELINES.md` 2, 3).
 *
 * Below 1024 CSS pixels every tool destination shows an informational notice above its screen. The
 * screen itself is unchanged: it keeps a desktop-width canvas that the page scrolls horizontally, and
 * the width never gates, defers, hides or restarts any account work, so a width-only change leaves
 * inputs, results and requests alone.
 *
 * Each destination is a real URL (`useHashRoute`), so Back, Forward, a bookmark and a reload all work
 * normally and each screen has its own document title. Bootstrap and screen lifecycle hooks own input
 * reads and refreshes: the shared crafting bootstrap runs on first use, and a newly mounted screen
 * loads its own inputs. KeepAlive preserves component state on return; each screen's activation hooks
 * may reread visible data, request a selected detail or recalculate a changed context.
 *
 * This workspace is created per connected account (the app keys it by the connection generation), so
 * replacing or disconnecting the key discards every screen, selection, result and tracked task of the
 * previous account at once. Each account screen loads its own inputs after connecting.
 *
 * The synchronization tracking state is created here, not on the page that renders it, so an
 * unfinished task stays tracked while the user works elsewhere — with no duplicated trigger and no
 * second polling loop. Nothing is persisted: a reload starts with no tracked task.
 */
const route = useHashRoute()
const narrow = useNarrowViewport()
const sync = provideSyncOperations()
const account = useAccountStatus(sync)
const bootstrap = useAccountBootstrap(undefined, sync)

/**
 * A refresh the session start began is followed like a pressed "Refresh account data": once per task
 * id, also when the id arrives later (a renewed lease) without the workspace being re-created.
 */
watch(
  () => connection.refreshTask,
  (task) => {
    if (task !== null && task.generation === connection.generation) sync.follow('ACCOUNT_SYNC', task.id)
  },
  { immediate: true }
)

const isConnected = computed(() => connection.phase === 'connected')

// The unread count is read when a session connects (and again on the account page and after reading a ticket).
watch(() => [isConnected.value, connection.generation] as const, ([connected]) => {
  if (connected) void refreshUnread()
  else feedbackUnread.value = 0
}, { immediate: true })
const isConnecting = computed(() => connection.phase === 'restoring' || connection.phase === 'connecting')
const onInfoPage = computed(() => isInfoDestination(route.current.value))
const onHome = computed(() => route.current.value.id === 'home')
const isTool = computed(() => !onHome.value && !onInfoPage.value)
const showNotice = computed(() => isTool.value && narrow.value)
const onSystemStatus = computed(() => route.current.value.id === 'synchronization')
const onCraftingPage = computed(() => ['crafting', 'discovery'].includes(route.current.value.id))
const craftingReady = computed(() => !['checking', 'syncing'].includes(bootstrap.phase.value))

// A successful "Try again" (failed -> checking -> ready) reloads the crafting screens once; navigation never does.
const reloadKey = ref(0)
let retriedAfterFailure = false
watch(() => bootstrap.phase.value, (phase, previous) => {
  if (previous === 'failed' && phase === 'checking') retriedAfterFailure = true
  else if (phase === 'ready' && retriedAfterFailure) {
    retriedAfterFailure = false
    reloadKey.value += 1
  }
})

// Only crafting needs these combined inputs on first use. Other pages recover their own sources.
watch(() => isConnected.value && onCraftingPage.value, needed => {
  if (needed) void bootstrap.run()
}, { immediate: true })

const main = ref<HTMLElement | null>(null)

/**
 * The compact activity indication next to the synchronization destination. It reports what this page
 * is tracking and nothing else — no progress, and no claim about work the backend may be doing that
 * this page is not following.
 */
const syncActivity = computed(() => {
  const tracked = sync.trackedTaskCount.value
  if (tracked === 0) return null
  return tracked === 1 ? '1 task running' : `${tracked} tasks running`
})

function onNavigate(id: DestinationId): void {
  route.navigate(id)
}

/**
 * A page change moves focus to the new page's heading. That is what tells assistive technology and
 * the keyboard which destination is now open — the `aria-current` link and the document title say so
 * statically, but neither is announced on its own. The initial page load is deliberately left alone:
 * focus belongs at the start of the document there.
 */
watch(
  () => route.current.value.id,
  async () => {
    await nextTick()
    main.value?.querySelector<HTMLElement>('[data-page-heading]')?.focus()
  }
)
</script>

<template>
  <a class="skip-link" href="#main-content" @click.prevent="main?.focus()">Skip to page content</a>

  <SiteHeader
    :destinations="DESTINATIONS"
    :current-id="route.current.value.id"
    :sync-activity="syncActivity"
    :account-status="account.status.value"
    :account-name="account.name.value"
    :feedback-unread="feedbackUnread"
    @navigate="onNavigate"
  />

  <main id="main-content" ref="main" class="page" :class="{ 'page--tool': isTool }" tabindex="-1">
    <!--
      The API-key controls live only on System Status (STORY-FIX-004), which therefore renders whether
      or not an account is connected — a direct URL or reload while disconnected must still reach it.
      Every other destination needs the account and points to System Status instead of repeating the form.
    -->
    <DesktopWidthNotice v-if="showNotice" />

    <SyncScreen v-if="onSystemStatus" />

    <HomeScreen v-if="onHome" @navigate="onNavigate" />

    <InfoPage v-if="onInfoPage" :page="route.current.value.id" />

    <section v-if="isTool && !onSystemStatus && !isConnected" class="account-needed">
    <PageHeader :heading="route.current.value.label">
      <template v-if="isConnecting" #buttons><StaleDataStatus state="idle" :has-data="false" :disabled="true" /></template>
    </PageHeader>
    <p role="status" data-test="connection-needed">
      <template v-if="isConnecting">Checking your GW2 API key…</template>
      <template v-else>
        This page needs your Guild Wars 2 account.
        <a href="#/synchronization" data-test="connection-needed-link">Connect an API key in Account &amp; settings</a>.
      </template>
    </p>
    </section>

    <template v-if="isConnected">
    <p v-if="onCraftingPage && bootstrap.phase.value === 'failed'" class="account-bootstrap account-bootstrap--failed" role="alert" data-test="bootstrap-failed">
      {{ bootstrap.error.value }}
      <button type="button" @click="bootstrap.run()">Try again</button>
    </p>
    <!--
      Only the open screen is mounted. The two crafting screens are kept alive across navigation
      because their results belong to a scope and settings the user chose: re-mounting one would both
      discard that selection and post the calculation again, which navigation must never do. They are
      two independent `KeepAlive` boundaries, so each keeps its own scope, settings, search, sort and
      selection and neither is re-created by opening the other. Opening a public information page only
      deactivates the open screen (its route id no longer matches); the boundaries stay mounted so
      returning preserves the selection. Feature activation hooks still own any data/detail rereads
      and recalculation of changed inputs. Bank and Materials read their own route when opened
      (STORY-WEB-003).
    -->
    <KeepAlive>
      <CraftingProfitScreen v-if="route.current.value.id === 'crafting'" :waiting="!craftingReady" :reload-key="reloadKey" />
    </KeepAlive>

    <KeepAlive>
      <CraftingDiscoveryScreen v-if="route.current.value.id === 'discovery'" :waiting="!craftingReady" :reload-key="reloadKey" />
    </KeepAlive>

    <!-- Mystic Forge keeps its list state, scroll and open project while the user visits another page. -->
    <KeepAlive>
      <MysticForgeScreen v-if="route.current.value.id === 'forge'" />
    </KeepAlive>

    <!-- Characters keeps its selection and tab while the user visits another page of this account. -->
    <KeepAlive>
      <CharactersScreen v-if="route.current.value.id === 'characters'" />
    </KeepAlive>

    <!--
      Ectoplasm Salvage is deliberately not kept alive. Its quantity, salvage method, tool and
      price-mode inputs survive a width-only change (the screen stays mounted, with no refetch or
      reset), but navigating away unmounts it, so opening it again resets those inputs and
      refetches the live Trading Post price snapshot rather than re-presenting an older one as
      current.
    -->
    <EctoSalvageScreen v-if="route.current.value.id === 'ecto'" />

    <BankScreen v-else-if="route.current.value.id === 'bank'" />
    <MaterialsScreen v-else-if="route.current.value.id === 'materials'" />
    </template>
  </main>

  <SiteFooter :current-id="route.current.value.id" @navigate="onNavigate" />
</template>
