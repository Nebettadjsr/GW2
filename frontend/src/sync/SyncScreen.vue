<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { systemApi, type SavedSourceOverview, type GlobalSystemStatus, type OwnerSystemDetails } from '@/api/systemApi'
import { connection } from '@/api/accountSession'
import { ACCOUNT_CHANGED_CODE, ApiRequestError } from '@/api/http'
import ConnectionPanel from '@/account/ConnectionPanel.vue'
import FeedbackBox from '@/feedback/FeedbackBox.vue'
import OwnerFeedbackBox from '@/feedback/OwnerFeedbackBox.vue'
import { ownerFeedback, refreshUnread } from '@/feedback/feedbackUnread'
import PageHeader from '@/shell/PageHeader.vue'
import ProfitColourSwitch from './ProfitColourSwitch.vue'
import OwnerCatalogControl from './OwnerCatalogControl.vue'
import OwnerApiCompatibility from './OwnerApiCompatibility.vue'
import type { OwnerOperationKey, SyncOperationKey } from './operations'
import { useSharedSyncOperations } from './provideSyncOperations'
import { describeOperationStatus } from './statusPresentation'
import { formatInstant } from './formatInstant'
import type { SyncOperationView } from './useSyncOperations'

/**
 * Owner capability is decided only by the backend's answer to the owner-details request, held in
 * memory for the current account generation. `checking` and `unavailable` show nothing privileged.
 */
type OwnerState = 'checking' | 'owner' | 'not-owner' | 'unavailable'

const sync = useSharedSyncOperations()
const systemStatus = ref<GlobalSystemStatus | null>(null)
const systemStatusError = ref<string | null>(null)
const systemStatusLoaded = ref(false)
const ownerState = ref<OwnerState>('checking')
const ownerDetails = ref<OwnerSystemDetails | null>(null)

const isConnected = computed(() => connection.phase === 'connected')

/**
 * Layout hint only (never owner content): the last settled check of this browser found an owner. It lets the
 * page take its final layout while the key is still connecting, so nothing moves when the check answers.
 */
const OWNER_LAYOUT_HINT_KEY = 'gw2.ownerLayout'
function readOwnerLayoutHint(): boolean {
  try { return localStorage.getItem(OWNER_LAYOUT_HINT_KEY) === 'true' } catch { return false }
}
function writeOwnerLayoutHint(owner: boolean): void {
  try {
    if (owner) localStorage.setItem(OWNER_LAYOUT_HINT_KEY, 'true')
    else localStorage.removeItem(OWNER_LAYOUT_HINT_KEY)
  } catch { /* storage unavailable: the page then simply waits for the check */ }
}
const ownerLayoutHint = ref(readOwnerLayoutHint())

type DatasetField = 'items' | 'recipes' | 'tradingPostPrices'
const OWNER_CONTROLS: readonly {
  key: OwnerOperationKey; title: string; description: string
  field: DatasetField; noun: string; unknownMeaning: string
}[] = [
  { key: 'FULL_ITEM_CATALOG', title: 'Items', description: 'Update all item information.',
    field: 'items', noun: 'items', unknownMeaning: 'Not yet fetched' },
  { key: 'FULL_RECIPE_CATALOG', title: 'Recipes', description: 'Update all recipe information.',
    field: 'recipes', noun: 'recipes', unknownMeaning: 'Refresh time unknown' },
  { key: 'FULL_TP_CATALOG', title: 'Trading Post prices', description: 'Update all tradable items, including those without current offers.',
    field: 'tradingPostPrices', noun: 'price entries', unknownMeaning: 'Refresh time unknown' }
]

let statusInflight: number | null = null
/**
 * Identifies the current proof (account generation plus lease). Bumped on every connect, disconnect,
 * account replacement, lease renewal/permission change and on disposal, so a generic-status answer
 * requested under an earlier proof can neither apply its grant-scoped counts nor block a fresh request.
 */
let statusEpoch = 0
let ownerInflight: number | null = null
/** Bumped whenever owner presentation is withdrawn; any discovery answer from before is discarded. */
let ownerEpoch = 0
let isUnmounted = false

/** True while the answer being applied still belongs to the account it was requested for. */
function isCurrent(generation: number): boolean {
  return connection.phase === 'connected' && connection.generation === generation
}

async function loadSystemStatus(): Promise<void> {
  if (!isConnected.value || isUnmounted) return
  const generation = connection.generation
  const epoch = statusEpoch
  const lease = connection.leaseVersion
  if (statusInflight === epoch) return
  statusInflight = epoch
  const isLive = () => !isUnmounted && epoch === statusEpoch && lease === connection.leaseVersion && isCurrent(generation)
  try {
    const status = await systemApi.readStatus()
    if (!isLive()) return
    systemStatus.value = status
    systemStatusError.value = null
  } catch (cause) {
    if (!isLive() || isAccountChange(cause)) return
    systemStatusError.value = cause instanceof Error ? cause.message : String(cause)
  } finally {
    if (statusInflight === epoch) statusInflight = null
    if (isLive()) systemStatusLoaded.value = true
  }
}

/** Server-authoritative discovery; a 403 is ordinary non-owner discovery, not an error. */
async function loadOwnerDetails(): Promise<void> {
  if (!isConnected.value) return
  const generation = connection.generation
  const epoch = ownerEpoch
  if (ownerInflight === epoch) return
  ownerInflight = epoch
  try {
    const details = await systemApi.readOwnerDetails()
    if (isUnmounted || epoch !== ownerEpoch || !isCurrent(generation)) return
    ownerDetails.value = details
    ownerState.value = 'owner'
    // The status timer re-runs this; the unread count is read only on entering the owner layout.
    const enteringOwnerLayout = !ownerFeedback.value
    ownerFeedback.value = true
    if (enteringOwnerLayout) void refreshUnread()
  } catch (cause) {
    if (isUnmounted || epoch !== ownerEpoch || !isCurrent(generation) || isAccountChange(cause)) return
    // Only a confirmed denial forgets tracked tasks; an outage hides owner presentation but leaves
    // the shell-owned tracking untouched (it is neither a new task nor an authorization success).
    if (cause instanceof ApiRequestError && cause.status === 403) withdrawOwner('not-owner', true)
    else withdrawOwner('unavailable', false)
  } finally {
    if (ownerInflight === epoch) ownerInflight = null
  }
}

function isAccountChange(cause: unknown): boolean {
  return cause instanceof ApiRequestError && cause.code === ACCOUNT_CHANGED_CODE
}

/**
 * Removes every owner payload and control at once. Shell-owned owner task tracking is cleared only
 * when asked: account/lease changes are already handled by the tracker itself, so merely
 * re-discovering capability (for example on remount) must not drop an active task.
 */
function withdrawOwner(next: OwnerState, resetTasks: boolean): void {
  ownerEpoch += 1
  ownerState.value = next
  if (next === 'not-owner') {
    ownerLayoutHint.value = false
    writeOwnerLayoutHint(false)
  }
  ownerDetails.value = null
  if (ownerFeedback.value) {
    ownerFeedback.value = false
    if (next !== 'checking') void refreshUnread()
  }
  if (resetTasks) sync.resetOwnerOperations()
}

const feedbackSettled = ref(false)

// A new account generation (or no connection) forgets everything of the former account immediately.
watch(
  () => [isConnected.value, connection.generation, connection.leaseVersion] as [boolean, number, number],
  ([connected, generation], previous) => {
    const previousGeneration = previous?.[1] ?? -1
    // Any proof change invalidates in-flight generic answers and withdraws grant-scoped own counts at once.
    statusEpoch += 1
    if (systemStatus.value) systemStatus.value = { ...systemStatus.value, accountOverview: undefined }
    // A renewed lease for the same account only re-discovers owner capability; ordinary data stays.
    if (generation !== previousGeneration || !connected) {
      feedbackSettled.value = false
      systemStatus.value = null
      systemStatusError.value = null
      systemStatusLoaded.value = false
    }
    withdrawOwner('checking', false)
    if (connected) {
      void refreshUnread()
      void loadSystemStatus()
      void loadOwnerDetails()
    }
  },
  { immediate: true }
)

const statusTimer = setInterval(() => {
  void loadSystemStatus()
  // Non-owners are discovered once per generation; owner details keep refreshing while owner or unreachable.
  if (ownerState.value === 'owner' || ownerState.value === 'unavailable') void loadOwnerDetails()
}, 5000)
onUnmounted(() => {
  isUnmounted = true
  statusEpoch += 1
  clearInterval(statusTimer)
})

// An owner action or owner task read denied by the backend removes owner presentation without a
// retry. Only owner-only operations count: an ordinary account-refresh 403 says nothing about owners.
const ownerDenied = computed(() => OWNER_CONTROLS.some(({ key }) => {
  const op = operation(key)
  return op.submissionStatus === 403 || op.lookupStatus === 403
}))
watch(ownerDenied, (denied) => { if (denied) withdrawOwner('not-owner', true) }, { flush: 'sync' })

function onTrigger(key: SyncOperationKey): void {
  void sync.trigger(key)
}

function onRetryStatus(key: SyncOperationKey): void {
  void sync.retryStatus(key)
}

function formatDate(value: string | null | undefined): string {
  return formatInstant(value, { timeStyle: 'short' })
}

interface Label { text: string; tone: string }

function accountStatus(): Label {
  if (systemStatusError.value !== null) return { text: 'Problem', tone: 'failure' }
  if (systemStatus.value?.accountLastRefreshedAt) return { text: 'OK', tone: 'success' }
  return { text: 'Not run yet', tone: 'idle' }
}

interface SavedRow { key: string; label: string; value: string; note: string }

/** A count is shown only for a published source; every other state says why, never "0". */
function savedValue(source: SavedSourceOverview | undefined, pick: 'count' | 'total'): { value: string; note: string } | null {
  if (source === undefined) return null
  const n = pick === 'count' ? source.count : (source.total ?? null)
  switch (source.state) {
    case 'CURRENT':
    case 'STALE':
      if (n === null) return { value: 'Unknown', note: '' }
      return { value: n.toLocaleString(), note: source.state === 'STALE' ? 'may be out of date' : '' }
    case 'NOT_LOADED': return { value: 'Not loaded yet', note: '' }
    default: return { value: 'Unknown', note: 'could not be read' }
  }
}

const savedRows = computed<SavedRow[]>(() => {
  const o = systemStatus.value?.accountOverview
  if (!o || systemStatusError.value !== null) return []
  const defs: [string, string, SavedSourceOverview | undefined, 'count' | 'total'][] = [
    ['characters', 'Characters', o.characters, 'count'],
    ['recipes', 'Unlocked recipes', o.recipes, 'count'],
    ['material-types', 'Material types', o.materials, 'count'],
    ['material-total', 'Total materials stored', o.materials, 'total']
  ]
  const rows: SavedRow[] = []
  for (const [key, label, src, pick] of defs) {
    const v = savedValue(src, pick)
    if (v) rows.push({ key, label, ...v })
  }
  return rows
})

const ownerLayout = computed(() => ownerState.value === 'owner' && !!ownerDetails.value?.accounts)
watch(ownerLayout, (owner) => {
  if (!owner) return
  ownerLayoutHint.value = true
  writeOwnerLayoutHint(true)
}, { immediate: true })

/** A stored key is connecting/restoring, or connected and the owner check has not answered yet. */
const layoutPending = computed(() =>
  connection.phase === 'connecting' || connection.phase === 'restoring' || (isConnected.value && ownerState.value === 'checking'))
const ownerRowLayout = computed(() => (layoutPending.value ? ownerLayoutHint.value : isConnected.value && ownerLayout.value))
const splitLayout = computed(() => (layoutPending.value ? !ownerLayoutHint.value : isConnected.value && !ownerLayout.value))
/** With the hint the content below the header stays invisible (but keeps its place) until the check settles. */
const waitingForOwnerCheck = computed(() => layoutPending.value && ownerLayoutHint.value)

// The Feedback box follows the settled owner check of this account, so a lease renewal (which briefly
// shows 'checking') keeps the box and its draft; a new account generation starts unsettled.
watch([ownerState, ownerLayout], ([state, layout]) => {
  if (state !== 'checking') feedbackSettled.value = !layout
}, { immediate: true })
const showFeedback = computed(() =>
  isConnected.value && (ownerState.value === 'checking' ? feedbackSettled.value : !ownerLayout.value))
const account = computed(accountStatus)
/** Live five-minute count: the number when complete, "≥ n" for a lower bound, "—" when unknown. */
const activeNowText = computed(() => {
  const now = ownerDetails.value?.accounts?.activeNow
  if (now?.state === 'COMPLETE' && now.exactCount !== null) return now.exactCount.toLocaleString()
  if ((now?.state === 'PARTIAL_STARTUP' || now?.state === 'TRUNCATED') && now.lowerBound !== null) return `≥ ${now.lowerBound.toLocaleString()}`
  return '—'
})

/** The scope reads "A, B, C" whatever spacing the backend used between the entries. */
const refreshScope = computed(() => (systemStatus.value?.accountRefreshScope ?? '').split(',').map((entry) => entry.trim()).join(', '))

function operation(key: SyncOperationKey): SyncOperationView {
  const found = sync.operations.find((candidate) => candidate.key === key)
  if (found === undefined) throw new Error(`Missing Account & settings operation: ${key}`)
  return found
}
</script>

<template>
  <div
    :class="{ 'page--split': splitLayout, 'page--owner-row': ownerRowLayout, 'system-status-page--waiting': waitingForOwnerCheck }"
    class="screen system-status-page"
  >
    <PageHeader heading="Account & settings">
      <template #info><ProfitColourSwitch /></template>
    </PageHeader>

    <div class="top-boxes">
    <ConnectionPanel />

    <section v-if="isConnected" class="status-grid health-grid" aria-label="System health">
      <article class="panel status-card" data-test="account-status">
        <div class="status-card__heading">
          <h2 class="box-title">Account data</h2>
          <span class="status" :class="`status--${account.tone}`" data-test="account-health">{{ account.text }}</span>
        </div>
        <dl class="status-facts">
          <dt>Last refreshed</dt>
          <dd>{{ formatDate(systemStatus?.accountLastRefreshedAt ?? null) }}</dd>
          <template v-if="systemStatus?.accountRefreshScope">
            <dt>Data refreshed</dt>
            <dd>{{ refreshScope }}</dd>
          </template>
        </dl>
        <dl v-if="savedRows.length" class="account-overview" aria-label="Saved account overview">
          <div v-for="row in savedRows" :key="row.key">
            <dt>{{ row.label }}</dt>
            <dd :data-test="`saved-${row.key}`">{{ row.value }}<span v-if="row.note" class="meta">{{ row.note }}</span></dd>
          </div>
        </dl>
        <div class="status-card__action">
          <button
            type="button"
            class="button--secondary"
            data-test="sync-trigger-ACCOUNT_SYNC"
            :disabled="operation('ACCOUNT_SYNC').isBusy"
            @click="onTrigger('ACCOUNT_SYNC')"
          >Refresh account data</button>
          <span
            class="status"
            :class="`status--${describeOperationStatus(operation('ACCOUNT_SYNC')).tone}`"
            role="status"
            v-if="describeOperationStatus(operation('ACCOUNT_SYNC')).tone !== 'idle'"
            data-test="sync-state-ACCOUNT_SYNC"
          >{{ describeOperationStatus(operation('ACCOUNT_SYNC')).text }}</span>
          <button
            v-if="operation('ACCOUNT_SYNC').canRetryStatus"
            type="button"
            class="button--secondary"
            data-test="sync-status-retry-ACCOUNT_SYNC"
            @click="onRetryStatus('ACCOUNT_SYNC')"
          >Retry status check</button>
        </div>
        <p
          v-if="operation('ACCOUNT_SYNC').isBusy"
          class="meta status-card__message"
          data-test="sync-busy-reason-ACCOUNT_SYNC"
        >Refresh in progress.</p>
        <p
          v-if="operation('ACCOUNT_SYNC').status?.failure"
          class="status-card__error notice notice--error"
          data-test="sync-task-failure-ACCOUNT_SYNC"
        >{{ operation('ACCOUNT_SYNC').status?.failure?.message }} <code>{{ operation('ACCOUNT_SYNC').status?.failure?.error }}</code></p>
        <p v-if="operation('ACCOUNT_SYNC').submissionError" class="status-card__error notice notice--error" data-test="sync-submission-error-ACCOUNT_SYNC">
          {{ operation('ACCOUNT_SYNC').submissionError }}
        </p>
        <p v-if="operation('ACCOUNT_SYNC').lookupError" class="status-card__error notice notice--warning" data-test="sync-lookup-error-ACCOUNT_SYNC">
          {{ operation('ACCOUNT_SYNC').lookupError }}
        </p>
        <details v-if="operation('ACCOUNT_SYNC').taskId" class="diagnostics" data-test="sync-diagnostics-ACCOUNT_SYNC">
          <summary>Task details</summary>
          <dl class="diagnostics__body">
            <dt>Task</dt><dd data-test="sync-task-ACCOUNT_SYNC">{{ operation('ACCOUNT_SYNC').taskId }}</dd>
            <template v-if="operation('ACCOUNT_SYNC').status">
              <dt>State</dt><dd data-test="sync-reported-state-ACCOUNT_SYNC">{{ operation('ACCOUNT_SYNC').status?.state }}</dd>
              <dt>Submitted</dt><dd data-test="sync-submitted-ACCOUNT_SYNC"><time :datetime="operation('ACCOUNT_SYNC').status?.submittedAt" :title="operation('ACCOUNT_SYNC').status?.submittedAt">{{ formatInstant(operation('ACCOUNT_SYNC').status?.submittedAt) }}</time></dd>
              <template v-if="operation('ACCOUNT_SYNC').status?.startedAt"><dt>Started</dt><dd data-test="sync-started-ACCOUNT_SYNC"><time :datetime="operation('ACCOUNT_SYNC').status?.startedAt ?? undefined" :title="operation('ACCOUNT_SYNC').status?.startedAt ?? undefined">{{ formatInstant(operation('ACCOUNT_SYNC').status?.startedAt) }}</time></dd></template>
              <template v-if="operation('ACCOUNT_SYNC').status?.finishedAt"><dt>Finished</dt><dd data-test="sync-finished-ACCOUNT_SYNC"><time :datetime="operation('ACCOUNT_SYNC').status?.finishedAt ?? undefined" :title="operation('ACCOUNT_SYNC').status?.finishedAt ?? undefined">{{ formatInstant(operation('ACCOUNT_SYNC').status?.finishedAt) }}</time></dd></template>
            </template>
          </dl>
        </details>
      </article>

      <div v-if="ownerState === 'owner' && ownerDetails?.accounts" class="shared-health">
      <article class="panel status-card" data-test="owner-accounts">
        <div class="status-card__heading"><h2 class="box-title">Accounts</h2></div>
        <p v-if="ownerDetails.accounts.state !== 'AVAILABLE' || ownerDetails.accounts.totalAccounts === null" class="meta" data-test="owner-accounts-unavailable">
          Account counts are temporarily unavailable.
        </p>
        <dl class="status-facts">
          <template v-if="ownerDetails.accounts.state === 'AVAILABLE' && ownerDetails.accounts.totalAccounts !== null">
            <dt>Stored accounts</dt><dd data-test="owner-accounts-total">{{ ownerDetails.accounts.totalAccounts.toLocaleString() }}</dd>
          </template>
          <dt>Active now (5 min)</dt><dd data-test="owner-accounts-now">{{ activeNowText }}</dd>
          <template v-if="ownerDetails.accounts.state === 'AVAILABLE' && ownerDetails.accounts.totalAccounts !== null">
            <dt>Active in last 60 min</dt><dd data-test="owner-accounts-active">{{ ownerDetails.accounts.activeLast60Minutes?.toLocaleString() ?? '—' }}</dd>
          </template>
        </dl>
      </article>
      </div>
    </section>
    </div>

    <template v-if="isConnected">
    <FeedbackBox v-if="showFeedback" />
    <p v-if="!systemStatusLoaded" class="meta" role="status">Loading status…</p>
    <p v-else-if="systemStatusError" class="notice notice--error" role="alert">
      Status unavailable: {{ systemStatusError }}
    </p>

    <p v-if="ownerState === 'unavailable'" class="notice notice--warning" role="status" data-test="owner-status-unavailable">
      Owner tools are temporarily unavailable. Retrying automatically.
    </p>

    <section v-if="ownerState === 'owner' && ownerDetails" class="owner-admin" aria-label="Owner administration" data-test="owner-admin">
      <h2 class="box-title">Shared game data</h2>
      <div class="status-grid">
        <OwnerCatalogControl
          v-for="control in OWNER_CONTROLS"
          :key="control.key"
          :operation="operation(control.key)"
          :title="control.title"
          :description="control.description"
          :dataset="ownerDetails[control.field]"
          :noun="control.noun"
          :unknown-meaning="control.unknownMeaning"
          :stale-prices="control.key === 'FULL_TP_CATALOG' ? ownerDetails.stalePriceItems : undefined"
          @trigger="onTrigger(control.key)"
          @retry-status="onRetryStatus(control.key)"
        />
        <OwnerApiCompatibility @denied="withdrawOwner('not-owner', true)" />
      </div>
      <article class="status-card" data-test="owner-diagnostics">
        <p v-if="ownerDetails.lastFailure" class="status-card__error notice notice--error" data-test="global-last-failure">{{ ownerDetails.lastFailure }}</p>
        <p v-if="ownerDetails.priceCacheError" class="status-card__error notice notice--error">{{ ownerDetails.priceCacheError }}</p>
        <details class="panel background-checks">
        <summary>Automatic reference checks</summary>
        <dl class="status-facts">
          <dt>Last checked</dt><dd>{{ formatDate(ownerDetails.lastCheckedAt) }}</dd>
          <dt>Last changed</dt><dd>{{ formatDate(ownerDetails.lastChangedAt) }}</dd>
          <dt>Recipe refresh</dt><dd>{{ formatDate(ownerDetails.lastRecipeSyncAt) }}</dd>
          <dt>Crafting graph rebuilt</dt><dd>{{ formatDate(ownerDetails.lastGraphRebuildAt) }}</dd>
        </dl>
        </details>
      </article>
    </section>
    <OwnerFeedbackBox v-if="ownerLayout" @denied="withdrawOwner('not-owner', true)" />
    </template>
  </div>
</template>

<style scoped>
.system-status-page--waiting > :not(.page-head) { visibility: hidden; }
.system-status-page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

.status-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 20rem), 1fr));
  gap: var(--space-4);
}

.top-boxes { display: grid; gap: var(--space-4); }
/* The health boxes join the row of the key box: their children become the row's items. */
.health-grid { display: contents; }
.shared-health { display: grid; min-width: 0; }

.page--split .top-boxes { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.page--owner-row .top-boxes { grid-template-columns: repeat(2, minmax(0, 1fr)) max-content; }

/* Equal heights come from the row; the key box keeps its order and pushes its buttons to the bottom. */
.page--split .top-boxes :deep(.connection-panel),
.page--owner-row .top-boxes :deep(.connection-panel) { display: flex; flex-direction: column; margin-bottom: 0; }
.page--split .top-boxes :deep(.connection-panel__form),
.page--owner-row .top-boxes :deep(.connection-panel__form) { flex: 1 1 auto; grid-template-rows: auto auto 1fr; }
.page--split .top-boxes :deep(.connection-panel__actions),
.page--owner-row .top-boxes :deep(.connection-panel__actions) { align-self: end; }

.status-card { min-width: 0; }

.status-card__heading,
.status-card__action {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.status-card__heading h2 {
  margin: 0;
}

.status-facts {
  display: grid;
  grid-template-columns: max-content minmax(0, 1fr);
  column-gap: var(--space-3);
  row-gap: var(--space-2);
  margin: var(--space-4) 0;
}

.status-facts dt { color: var(--color-muted); }
.status-facts dd { min-width: 0; margin: 0; overflow-wrap: anywhere; }

.account-overview {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 8rem), 1fr));
  gap: var(--space-4);
  margin: 0 0 var(--space-4);
  padding-top: var(--space-4);
  border-top: 1px solid var(--color-border);
}
.account-overview > div { min-width: 0; }
.account-overview dt { color: var(--color-muted); }
.account-overview dd {
  margin: var(--space-2) 0 0;
  font-size: var(--text-xl, 1.5rem);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}
.account-overview .meta {
  display: block;
  margin-top: var(--space-1);
  font-size: var(--text-sm, 0.875rem);
  font-weight: 400;
}

.status-card__action {
  justify-content: flex-start;
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.status-card__error { margin: var(--space-3) 0 0; }

.status-card__message { margin: var(--space-2) 0 0; }
.owner-admin { display: flex; flex-direction: column; gap: var(--space-4); }
.owner-admin h2, .owner-admin h3 { margin: 0; }
.owner-admin .status-facts {
  grid-template-columns: max-content minmax(0, 1fr) max-content minmax(0, 1fr);
  column-gap: var(--space-5);
}

@media (max-width: 64rem) {
  .owner-admin .status-facts { grid-template-columns: max-content minmax(0, 1fr); }
}

@media (max-width: 900px) {
  .page--split .top-boxes { grid-template-columns: minmax(0, 1fr); }
}

@media (max-width: 1100px) {
  .page--owner-row .top-boxes { grid-template-columns: minmax(0, 1fr); }
}
</style>
