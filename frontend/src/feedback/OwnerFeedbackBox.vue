<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ACCOUNT_CHANGED_CODE, ApiRequestError } from '@/api/http'
import { formatInstant } from '@/sync/formatInstant'
import { ownerFeedbackApi, type FeedbackDetail, type FeedbackSummary } from './feedbackApi'
import FeedbackAttachments from './FeedbackAttachments.vue'
import FeedbackThread from './FeedbackThread.vue'
import { feedbackUnread, refreshUnread } from './feedbackUnread'
import { kindLabel, operatorDeletedByLabel, statusLabel } from './feedbackLabels'

/**
 * The operator side of the feedback tickets (Account & settings, owner layout): every ticket on the right,
 * filtered in the browser, the selected ticket's facts, thread and reply on the left. Server state is read
 * on demand, never polled. A ticket the player (or Delete cached data) removed stays listed as a tombstone.
 */
type Filter = 'OPEN' | 'CLOSED' | 'DELETED' | 'ALL'
const FILTERS: ReadonlyArray<{ key: Filter; label: string }> = [
  { key: 'OPEN', label: 'Open' }, { key: 'CLOSED', label: 'Closed' }, { key: 'DELETED', label: 'Deleted' }, { key: 'ALL', label: 'All' }
]

const emit = defineEmits<{ denied: [] }>()

const tickets = ref<FeedbackSummary[]>([])
const loaded = ref(false)
const filter = ref<Filter>('OPEN')
const selected = ref<FeedbackDetail | null>(null)
const notice = ref<string | null>(null)
const busy = ref(false)
const replyText = ref('')
const replyFiles = ref<File[]>([])
const copyStatus = ref('')
const confirmingImage = ref<string | null>(null)
const confirmingDelete = ref(false)
const deleteDialog = ref<HTMLDialogElement | null>(null)
const replyAttachments = ref<InstanceType<typeof FeedbackAttachments> | null>(null)
let selection = 0
let copyTimer: ReturnType<typeof setTimeout> | undefined

const inFilter = (ticket: FeedbackSummary, key: Filter) => key === 'ALL' || ticket.status === key
const visible = computed(() => tickets.value.filter((ticket) => inFilter(ticket, filter.value)))
const hasDot = (key: Filter) => tickets.value.some((ticket) => ticket.unread === true && inFilter(ticket, key))
const isOpen = computed(() => selected.value?.status === 'OPEN')
const isTombstone = computed(() => selected.value?.status === 'DELETED')
const canSend = computed(() => replyText.value.trim() !== '' && !busy.value)
const hasImages = computed(() => (selected.value?.messages ?? []).some((message) => message.images.length > 0))
const title = computed(() => feedbackUnread.value > 0 ? `Feedback · ${feedbackUnread.value} new` : 'Feedback')

/** Every failure becomes the notice, except a replaced account (ignored) and a lost owner role (denied). */
function fail(cause: unknown): void {
  if (cause instanceof ApiRequestError) {
    if (cause.code === ACCOUNT_CHANGED_CODE) return
    if (cause.status === 403) { emit('denied'); return }
  }
  notice.value = cause instanceof Error ? cause.message : String(cause)
}

async function loadList(): Promise<void> {
  try {
    tickets.value = await ownerFeedbackApi.list()
  } catch (cause) {
    fail(cause)
  } finally {
    loaded.value = true
  }
}

onMounted(() => { void loadList() })
onBeforeUnmount(() => {
  selection += 1
  clearTimeout(copyTimer)
})

/** Reading a ticket marks it read (a tombstone: seen) on the server, so its dot and the count go. */
async function select(ticket: FeedbackSummary): Promise<void> {
  const mine = ++selection
  notice.value = null
  confirmingImage.value = null
  replyText.value = ''
  replyFiles.value = []
  try {
    const detail = await ownerFeedbackApi.read(ticket.id)
    if (mine !== selection) return
    selected.value = detail
    ticket.unread = false
    void refreshUnread()
  } catch (cause) {
    if (mine !== selection) return
    fail(cause)
    if (cause instanceof ApiRequestError && cause.status === 404) void loadList()
  }
}

async function reload(id: string): Promise<void> {
  try {
    const detail = await ownerFeedbackApi.read(id)
    if (selected.value?.id === id) selected.value = detail
  } catch (cause) {
    fail(cause)
  }
  await loadList()
  void refreshUnread()
}

/** Runs one change on the selected ticket, then re-reads it. */
async function change(action: (ticket: FeedbackDetail) => Promise<void>): Promise<void> {
  const ticket = selected.value
  if (ticket === null || busy.value) return
  busy.value = true
  notice.value = null
  try {
    await action(ticket)
    await reload(ticket.id)
  } catch (cause) {
    fail(cause)
  } finally {
    busy.value = false
  }
}

const close = () => change((ticket) => ownerFeedbackApi.close(ticket.id))
const reopen = () => change((ticket) => ownerFeedbackApi.reopen(ticket.id))
const removeAllImages = () => change((ticket) => ownerFeedbackApi.removeAllImages(ticket.id))
const removeImage = (id: string) => {
  confirmingImage.value = null
  return change(() => ownerFeedbackApi.removeImage(id))
}

/** Posts the images one by one after the text; the text is never resent. One notice for the first failure. */
async function sendReply(): Promise<void> {
  const pending = [...replyFiles.value]
  const text = replyText.value.trim()
  if (!canSend.value) return
  await change(async (ticket) => {
    const message = await ownerFeedbackApi.reply(ticket.id, text)
    replyText.value = ''
    replyFiles.value = []
    for (const [index, file] of pending.entries()) {
      try {
        await ownerFeedbackApi.attach(ticket.id, message.id, file)
      } catch (cause) {
        if (cause instanceof ApiRequestError && (cause.status === 403 || cause.code === ACCOUNT_CHANGED_CODE)) throw cause
        notice.value = `Screenshot ${index + 1} not added: ${cause instanceof Error ? cause.message : String(cause)}`
        return
      }
    }
  })
}

async function askDelete(): Promise<void> {
  confirmingDelete.value = true
  await nextTick()
  const dialog = deleteDialog.value
  if (dialog !== null && !dialog.open) {
    if (typeof dialog.showModal === 'function') dialog.showModal()
    else dialog.setAttribute('open', '')
  }
}

function closeDelete(): void {
  const dialog = deleteDialog.value
  if (dialog?.open && typeof dialog.close === 'function') dialog.close()
  confirmingDelete.value = false
}

async function confirmDelete(): Promise<void> {
  const ticket = selected.value
  if (ticket === null) return
  closeDelete()
  try {
    await ownerFeedbackApi.remove(ticket.id)
    selection += 1
    selected.value = null
    await loadList()
    void refreshUnread()
  } catch (cause) {
    fail(cause)
  }
}

async function copyName(name: string): Promise<void> {
  clearTimeout(copyTimer)
  try {
    await navigator.clipboard.writeText(name)
    copyStatus.value = 'Copied'
  } catch {
    copyStatus.value = 'Could not copy'
  }
  copyTimer = setTimeout(() => { copyStatus.value = '' }, 2000)
}

function onPaste(event: ClipboardEvent): void {
  if (!busy.value && isOpen.value) replyAttachments.value?.onPaste(event)
}

const facts = computed(() => {
  const ticket = selected.value
  if (ticket === null) return ''
  if (ticket.status === 'DELETED') return `#${ticket.number} · ${operatorDeletedByLabel(ticket.deletedBy)} · ${formatInstant(ticket.lastMessageAt)}`
  return `#${ticket.number} · ${kindLabel(ticket.kind ?? '')} · ${statusLabel(ticket.status)} · `
})
</script>

<template>
  <section class="panel owner-feedback" aria-labelledby="owner-feedback-title" data-test="owner-feedback-box" @paste="onPaste">
    <h2 id="owner-feedback-title" class="box-title" data-test="owner-feedback-title">{{ title }}</h2>
    <div class="owner-feedback__body">
      <div class="owner-feedback__main">
        <p v-if="notice" class="notice notice--warning" role="alert" data-test="owner-feedback-notice">{{ notice }}</p>
        <p v-if="selected === null" class="meta" data-test="owner-feedback-hint">Select a ticket.</p>

        <p v-else-if="isTombstone" class="meta" data-test="owner-feedback-facts">{{ facts }}</p>

        <div v-else class="owner-feedback__ticket" data-test="owner-feedback-ticket">
          <p class="meta owner-feedback__facts" data-test="owner-feedback-facts">
            <span>{{ facts }}</span>
            <template v-if="selected.replyInGame && selected.accountName">
              <span>Reply in game: </span>
              <button type="button" class="owner-feedback__name" title="Copy account name"
                data-test="owner-feedback-copy" @click="copyName(selected.accountName)">
                <strong>{{ selected.accountName }}</strong> ⧉
              </button>
              <span v-if="copyStatus" role="status" data-test="owner-feedback-copy-status">{{ copyStatus }}</span>
            </template>
            <span v-else>No in-game reply</span>
            <span v-if="selected.clientInfo" data-test="owner-feedback-client"> · {{ selected.clientInfo }}</span>
          </p>
          <h3 class="owner-feedback__title" data-test="owner-feedback-ticket-title">{{ selected.title }}</h3>
          <FeedbackThread :messages="selected.messages ?? []" self-author="OPERATOR" self-label="You"
            :ticket-number="selected.number" :load-image="ownerFeedbackApi.image">
            <template #image-actions="{ image, index }">
              <span v-if="confirmingImage === image.id" class="owner-feedback__confirm" data-test="owner-feedback-image-confirm">
                Remove?
                <button type="button" :disabled="busy" data-test="owner-feedback-image-yes" @click="removeImage(image.id)">Yes</button>
                <button type="button" data-test="owner-feedback-image-no" @click="confirmingImage = null">No</button>
              </span>
              <button v-else type="button" class="owner-feedback__x" :aria-label="`Remove screenshot ${index + 1}`"
                :disabled="busy" data-test="owner-feedback-image-remove" @click="confirmingImage = image.id">×</button>
            </template>
          </FeedbackThread>
          <div v-if="hasImages" class="owner-feedback__actions">
            <button type="button" class="button--secondary" :disabled="busy" data-test="owner-feedback-remove-all"
              @click="removeAllImages">Remove all screenshots</button>
          </div>

          <form v-if="isOpen" class="owner-feedback__reply" data-test="owner-feedback-reply-form" @submit.prevent="sendReply">
            <textarea v-model="replyText" rows="4" maxlength="4000" :disabled="busy" aria-label="Reply"
              placeholder="Reply (paste screenshots here)" data-test="owner-feedback-reply-text" />
            <FeedbackAttachments ref="replyAttachments" v-model="replyFiles" :disabled="busy">
              <button type="button" class="button--secondary" :disabled="busy" data-test="owner-feedback-close" @click="close">Close ticket</button>
              <button type="submit" class="button--primary" :disabled="!canSend" data-test="owner-feedback-send">Send</button>
            </FeedbackAttachments>
          </form>
          <div class="owner-feedback__actions">
            <button v-if="!isOpen" type="button" class="button--secondary" :disabled="busy" data-test="owner-feedback-reopen" @click="reopen">Reopen</button>
            <button type="button" class="button--secondary" :disabled="busy" data-test="owner-feedback-delete" @click="askDelete">Delete ticket</button>
          </div>
        </div>
      </div>

      <aside class="owner-feedback__side" aria-label="Tickets">
        <div class="owner-feedback__filters" role="group" aria-label="Filter tickets">
          <button v-for="option in FILTERS" :key="option.key" type="button" class="owner-feedback__filter"
            :aria-pressed="filter === option.key" :data-test="`owner-feedback-filter-${option.key.toLowerCase()}`"
            @click="filter = option.key">
            {{ option.label }}
            <span v-if="hasDot(option.key)" class="owner-feedback__dot" role="img" aria-label="New"
              :data-test="`owner-feedback-filter-dot-${option.key.toLowerCase()}`" />
          </button>
        </div>
        <p v-if="loaded && visible.length === 0" class="meta" data-test="owner-feedback-empty">No tickets here.</p>
        <ul v-else class="owner-feedback__list">
          <li v-for="ticket in visible" :key="ticket.id">
            <button type="button" class="owner-feedback__entry" :data-test="`owner-feedback-entry-${ticket.number}`"
              :aria-current="selected?.id === ticket.id ? 'true' : undefined" @click="select(ticket)">
              <span class="owner-feedback__entry-title">
                <span v-if="ticket.unread" class="owner-feedback__dot" role="img" aria-label="New" data-test="owner-feedback-unread-dot" />
                <strong v-if="ticket.status === 'DELETED'">#{{ ticket.number }} · {{ operatorDeletedByLabel(ticket.deletedBy) }}</strong>
                <strong v-else>{{ ticket.title }}</strong>
              </span>
              <span class="meta">
                <template v-if="ticket.status !== 'DELETED'">{{ kindLabel(ticket.kind ?? '') }} · </template>{{ formatInstant(ticket.lastMessageAt) }}
              </span>
            </button>
          </li>
        </ul>
      </aside>
    </div>

    <dialog v-if="confirmingDelete" ref="deleteDialog" class="owner-feedback__dialog" aria-labelledby="owner-feedback-delete-title"
      data-test="owner-feedback-delete-dialog" @close="confirmingDelete = false">
      <h3 id="owner-feedback-delete-title">Delete this ticket?</h3>
      <p>The ticket, its messages and screenshots are removed. The player still sees it as deleted by you.</p>
      <footer class="owner-feedback__dialog-actions">
        <button type="button" data-test="owner-feedback-delete-cancel" @click="closeDelete">Cancel</button>
        <button type="button" data-test="owner-feedback-delete-confirm" @click="confirmDelete">Delete ticket</button>
      </footer>
    </dialog>
  </section>
</template>

<style scoped>
.owner-feedback { display: grid; gap: var(--space-3); }
.owner-feedback__body { display: grid; grid-template-columns: minmax(0, 3fr) minmax(0, 1fr); gap: var(--space-4); align-items: start; }
.owner-feedback__main, .owner-feedback__ticket, .owner-feedback__reply { display: grid; gap: var(--space-3); min-width: 0; }
.owner-feedback__facts { margin: 0; display: flex; flex-wrap: wrap; align-items: baseline; gap: 0 var(--space-1); }
.owner-feedback__name { min-height: 0; padding: 0 var(--space-1); }
.owner-feedback__title { margin: 0; font-size: var(--text-lg, 1.25rem); font-weight: 700; overflow-wrap: anywhere; }
.owner-feedback__actions { display: flex; justify-content: flex-end; gap: var(--space-2); }
.owner-feedback__side { min-width: 0; display: grid; gap: var(--space-2); justify-items: start; text-align: left; }
.owner-feedback__filters { display: flex; flex-wrap: wrap; gap: var(--space-1); }
.owner-feedback__filter { display: inline-flex; align-items: center; gap: var(--space-1); }
.owner-feedback__filter[aria-pressed='true'] { border-color: var(--color-highlight); }
.owner-feedback__list { display: grid; gap: var(--space-2); width: 100%; margin: 0; padding: 0; list-style: none; }
.owner-feedback__entry { display: grid; box-sizing: border-box; min-width: 0; max-width: 100%; width: 100%; gap: 0; text-align: left; justify-items: start; }
.owner-feedback__entry-title { display: flex; min-width: 0; align-items: center; gap: var(--space-1); max-width: 100%; }
.owner-feedback__entry-title strong { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.owner-feedback__entry .meta { max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.owner-feedback__dot { flex: none; width: 0.6rem; height: 0.6rem; border-radius: 50%; background: var(--color-highlight); }
.owner-feedback__x, .owner-feedback__confirm { position: absolute; top: 2px; right: 2px; }
.owner-feedback__x { min-height: 0; width: 1.5rem; height: 1.5rem; padding: 0; line-height: 1; opacity: 0; }
:deep(.thread__image:hover) .owner-feedback__x, :deep(.thread__image:focus-within) .owner-feedback__x { opacity: 1; }
@media (hover: none) { .owner-feedback__x { opacity: 1; } }
.owner-feedback__confirm { display: flex; align-items: center; gap: var(--space-1); padding: 2px var(--space-1); background: var(--color-surface); border-radius: var(--radius-control); font-size: var(--text-sm); }
.owner-feedback__confirm button { min-height: 0; padding: 0 var(--space-1); }
.owner-feedback__dialog-actions { display: flex; justify-content: flex-end; gap: var(--space-2); }
@media (max-width: 56rem) { .owner-feedback__body { grid-template-columns: minmax(0, 1fr); } }
</style>
