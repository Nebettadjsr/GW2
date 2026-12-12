<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ACCOUNT_CHANGED_CODE, ApiRequestError } from '@/api/http'
import { OPERATOR_GAME_NAME } from '@/shell/operatorFacts'
import { describeClient } from './clientInfo'
import { feedbackApi, type FeedbackDetail, type FeedbackSummary } from './feedbackApi'
import FeedbackAttachments from './FeedbackAttachments.vue'
import FeedbackThread from './FeedbackThread.vue'
import { refreshUnread } from './feedbackUnread'
import { deletedByLabel, KIND_LABELS, KINDS, kindLabel, statusLabel, type FeedbackKind } from './feedbackLabels'

/**
 * The player side of the feedback tickets (Account & settings): the player's tickets on the right, a new
 * message or the selected ticket's thread on the left. Server state is read on demand, never polled.
 */
const CONSENT_TEXT = 'We keep this message on our server for 90 days with your account ID, to look into it and refer back to it. ' +
  'If you ask for a reply in game, I also see your account name. Delete cached data removes your messages too. ' +
  'Screenshots are kept as they are, including their metadata (for example device and time), which helps us find the bug. ' +
  'Make sure we may see everything in them, or black it out first. We also save your browser and system name.'
const COOLDOWN_LIMIT_SECONDS = 30

const tickets = ref<FeedbackSummary[]>([])
const loaded = ref(false)
const selected = ref<FeedbackDetail | null>(null)
const notice = ref<string | null>(null)
const sending = ref(false)

const kind = ref<FeedbackKind>('BUG')
const title = ref('')
const text = ref('')
const replyInGame = ref(false)
const consent = ref(false)
const files = ref<File[]>([])
const replyText = ref('')
const replyFiles = ref<File[]>([])

const wait = ref(0)
const dailyUntil = ref<Date | null>(null)
let countdown: number | null = null
let dailyTimer: number | null = null
let selection = 0
const attachments = ref<InstanceType<typeof FeedbackAttachments> | null>(null)
const replyAttachments = ref<InstanceType<typeof FeedbackAttachments> | null>(null)

const filled = (value: string) => value.trim() !== ''
const blocked = computed(() => wait.value > 0 || dailyUntil.value !== null)
const canSendNew = computed(() => consent.value && filled(title.value) && filled(text.value) && !sending.value && !blocked.value)
const canSendReply = computed(() => filled(replyText.value) && !sending.value && !blocked.value)
const isOpen = computed(() => selected.value?.status === 'OPEN')
const sendLabel = computed(() => (wait.value > 0 ? `Wait ${wait.value} s` : 'Send'))

function isAccountChange(cause: unknown): boolean {
  return cause instanceof ApiRequestError && cause.code === ACCOUNT_CHANGED_CODE
}

function messageOf(cause: unknown): string {
  return cause instanceof Error ? cause.message : String(cause)
}

async function loadList(): Promise<void> {
  try {
    tickets.value = await feedbackApi.list()
  } catch (cause) {
    if (!isAccountChange(cause)) notice.value = messageOf(cause)
  } finally {
    loaded.value = true
  }
}

onMounted(() => { void loadList() })
onBeforeUnmount(() => {
  selection += 1
  if (countdown !== null) clearInterval(countdown)
  if (dailyTimer !== null) clearTimeout(dailyTimer)
})

function startNew(): void {
  if (sending.value) return
  selection += 1
  selected.value = null
  notice.value = null
}

async function open(ticket: FeedbackSummary): Promise<void> {
  if (ticket.status === 'DELETED' || sending.value) return
  const mine = ++selection
  notice.value = null
  replyText.value = ''
  replyFiles.value = []
  try {
    const detail = await feedbackApi.read(ticket.id)
    if (mine !== selection) return
    selected.value = detail
    ticket.unread = false
    void refreshUnread()
  } catch (cause) {
    if (isAccountChange(cause) || mine !== selection) return
    notice.value = messageOf(cause)
    if (cause instanceof ApiRequestError && cause.status === 404) void loadList()
  }
}

async function reload(id: string): Promise<void> {
  try {
    const detail = await feedbackApi.read(id)
    if (selected.value?.id === id) selected.value = detail
  } catch (cause) {
    if (!isAccountChange(cause) && notice.value === null) notice.value = messageOf(cause)
  }
  await loadList()
}

/** A cooldown (30 s or less) counts down on the Send button; a longer wait is the daily limit. */
function applyRateLimit(seconds: number): void {
  if (seconds <= COOLDOWN_LIMIT_SECONDS) {
    wait.value = Math.max(1, Math.ceil(seconds))
    if (countdown !== null) clearInterval(countdown)
    countdown = window.setInterval(() => {
      wait.value -= 1
      if (wait.value <= 0 && countdown !== null) { clearInterval(countdown); countdown = null }
    }, 1000)
    return
  }
  const until = new Date(Date.now() + seconds * 1000)
  dailyUntil.value = until
  if (dailyTimer !== null) clearTimeout(dailyTimer)
  dailyTimer = window.setTimeout(() => { dailyUntil.value = null }, seconds * 1000)
  notice.value = `Daily limit reached. Try again after ${until.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
}

function handleSendError(cause: unknown, ticketId: string | null): void {
  if (isAccountChange(cause)) return
  if (cause instanceof ApiRequestError) {
    if (cause.status === 429 && cause.retryAfterSeconds !== null) { applyRateLimit(cause.retryAfterSeconds); return }
    if (cause.status === 409 && cause.code === 'TICKET_CLOSED' && ticketId !== null) {
      notice.value = cause.message
      void reload(ticketId)
      return
    }
  }
  notice.value = messageOf(cause)
}

/** Posts the images one by one after the text; the text is never resent. One notice for the first failure. */
async function uploadImages(ticketId: string, messageId: string, pending: File[]): Promise<void> {
  for (const [index, file] of pending.entries()) {
    try {
      await feedbackApi.attach(ticketId, messageId, file)
    } catch (cause) {
      if (!isAccountChange(cause)) notice.value = `Screenshot ${index + 1} not added: ${messageOf(cause)}`
      return
    }
  }
}

async function sendNew(): Promise<void> {
  if (!canSendNew.value) return
  sending.value = true
  notice.value = null
  const pending = [...files.value]
  try {
    const created = await feedbackApi.create({
      kind: kind.value, title: title.value.trim(), text: text.value.trim(),
      replyInGame: replyInGame.value, consent: consent.value, clientInfo: describeClient()
    })
    title.value = ''
    text.value = ''
    consent.value = false
    replyInGame.value = false
    files.value = []
    selection += 1
    selected.value = created
    const firstMessage = created.messages?.[0]
    if (firstMessage !== undefined) await uploadImages(created.id, firstMessage.id, pending)
    await reload(created.id)
  } catch (cause) {
    handleSendError(cause, null)
  } finally {
    sending.value = false
  }
}

async function sendReply(): Promise<void> {
  const ticket = selected.value
  if (ticket === null || !canSendReply.value) return
  sending.value = true
  notice.value = null
  const pending = [...replyFiles.value]
  try {
    const message = await feedbackApi.reply(ticket.id, replyText.value.trim())
    replyText.value = ''
    replyFiles.value = []
    await uploadImages(ticket.id, message.id, pending)
    await reload(ticket.id)
  } catch (cause) {
    handleSendError(cause, ticket.id)
  } finally {
    sending.value = false
  }
}

const confirmingDelete = ref(false)
const deleteDialog = ref<HTMLDialogElement | null>(null)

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
    await feedbackApi.remove(ticket.id)
    selection += 1
    selected.value = null
    await loadList()
    void refreshUnread()
  } catch (cause) {
    if (!isAccountChange(cause)) notice.value = messageOf(cause)
  }
}

function onPaste(event: ClipboardEvent): void {
  if (sending.value) return
  (isOpen.value ? replyAttachments.value : attachments.value)?.onPaste(event)
}

const facts = computed(() => selected.value === null ? '' :
  `#${selected.value.number} · ${kindLabel(selected.value.kind ?? '')} · ${statusLabel(selected.value.status)}`)
</script>

<template>
  <section class="panel feedback" aria-labelledby="feedback-title" data-test="feedback-box" @paste="onPaste">
    <h2 id="feedback-title" class="box-title">Feedback</h2>
    <div class="feedback__body">
      <div class="feedback__main">
        <p v-if="notice" class="notice notice--warning" role="alert" data-test="feedback-notice">{{ notice }}</p>

        <form v-if="selected === null" class="feedback__form" data-test="feedback-form" @submit.prevent="sendNew">
          <label>Type
            <select v-model="kind" :disabled="sending" data-test="feedback-kind">
              <option v-for="option in KINDS" :key="option" :value="option">{{ KIND_LABELS[option] }}</option>
            </select>
          </label>
          <label>Title
            <input v-model="title" type="text" maxlength="80" :disabled="sending" data-test="feedback-title" />
          </label>
          <label>Message
            <textarea v-model="text" rows="10" maxlength="4000" :disabled="sending" data-test="feedback-text"
              placeholder="What did you do, what did you expect, what happened? Paste screenshots here." />
          </label>
          <label class="feedback__check">
            <input v-model="replyInGame" type="checkbox" :disabled="sending" data-test="feedback-reply-in-game" />
            I'd like a reply in game
          </label>
          <FeedbackAttachments ref="attachments" v-model="files" :disabled="sending">
            <template #before>
              <label class="feedback__consent">
                <input v-model="consent" type="checkbox" :disabled="sending" data-test="feedback-consent" />
                <small data-test="feedback-consent-text">{{ CONSENT_TEXT }}</small>
              </label>
            </template>
            <button type="submit" class="button--primary" :disabled="!canSendNew" data-test="feedback-send">{{ sendLabel }}</button>
          </FeedbackAttachments>
        </form>

        <div v-else class="feedback__ticket" data-test="feedback-ticket">
          <p class="meta" data-test="feedback-facts">{{ facts }}</p>
          <h3 class="feedback__ticket-title">{{ selected.title }}</h3>
          <FeedbackThread :messages="selected.messages ?? []" self-author="USER" self-label="You"
            :ticket-number="selected.number" />
          <form v-if="isOpen" class="feedback__form" data-test="feedback-reply-form" @submit.prevent="sendReply">
            <label>Reply
              <textarea v-model="replyText" rows="4" maxlength="4000" :disabled="sending" data-test="feedback-reply-text" />
            </label>
            <FeedbackAttachments ref="replyAttachments" v-model="replyFiles" :disabled="sending">
              <button type="submit" class="button--primary" :disabled="!canSendReply" data-test="feedback-send">{{ sendLabel }}</button>
            </FeedbackAttachments>
          </form>
          <p v-else class="meta" data-test="feedback-closed">This ticket is closed.</p>
          <div class="feedback__actions">
            <button type="button" class="button--secondary" data-test="feedback-delete" @click="askDelete">Delete ticket</button>
          </div>
        </div>
      </div>

      <aside class="feedback__side" aria-label="Your messages">
        <button type="button" class="button--secondary" data-test="feedback-new" :disabled="sending" @click="startNew">New message</button>
        <p v-if="loaded && tickets.length === 0" class="meta" data-test="feedback-empty">No messages yet.</p>
        <ul v-else class="feedback__list">
          <li v-for="ticket in tickets" :key="ticket.id">
            <p v-if="ticket.status === 'DELETED'" class="feedback__tombstone" :data-test="`feedback-ticket-${ticket.number}`">
              #{{ ticket.number }} · {{ deletedByLabel(ticket.deletedBy) }}
            </p>
            <button v-else type="button" class="feedback__entry" :data-test="`feedback-ticket-${ticket.number}`"
              :disabled="sending" :aria-current="selected?.id === ticket.id ? 'true' : undefined" @click="open(ticket)">
              <span class="feedback__entry-title">
                <span v-if="ticket.unread" class="feedback__dot" role="img" aria-label="New reply" data-test="feedback-unread-dot" />
                <strong>{{ ticket.title }}</strong>
              </span>
              <span class="meta">{{ kindLabel(ticket.kind ?? '') }} · {{ statusLabel(ticket.status) }}</span>
            </button>
          </li>
        </ul>
      </aside>
    </div>

    <div class="feedback__ingame" data-test="feedback-ingame">
      <p>You can also find me in game: <strong>{{ OPERATOR_GAME_NAME }}</strong></p>
      <p>I'm mostly online at weekends. New to the game or stuck somewhere? Just whisper me, I'm happy to help.</p>
    </div>

    <dialog v-if="confirmingDelete" ref="deleteDialog" class="feedback__dialog" aria-labelledby="feedback-delete-title"
      data-test="feedback-delete-dialog" @close="confirmingDelete = false">
      <h3 id="feedback-delete-title">Delete this ticket?</h3>
      <p>The ticket, its messages and screenshots are removed from our server.</p>
      <footer class="feedback__dialog-actions">
        <button type="button" data-test="feedback-delete-cancel" @click="closeDelete">Cancel</button>
        <button type="button" data-test="feedback-delete-confirm" @click="confirmDelete">Delete ticket</button>
      </footer>
    </dialog>
  </section>
</template>

<style scoped>
.feedback { display: grid; gap: var(--space-3); }
.feedback__body { display: grid; grid-template-columns: minmax(0, 3fr) minmax(0, 1fr); gap: var(--space-4); align-items: start; }
.feedback__main, .feedback__form, .feedback__ticket { display: grid; gap: var(--space-3); min-width: 0; }
.feedback__form label { display: grid; gap: var(--space-1); }
.feedback__check, .feedback__consent { display: flex !important; align-items: flex-start; gap: var(--space-2); }
.feedback__consent { max-width: 48rem; }
.feedback__consent small { color: var(--color-muted); }
.feedback__side { min-width: 0; box-sizing: border-box; display: grid; gap: var(--space-2); justify-items: start; text-align: left; }
.feedback__list { display: grid; gap: var(--space-2); width: 100%; margin: 0; padding: 0; list-style: none; }
.feedback__entry { display: grid; box-sizing: border-box; min-width: 0; max-width: 100%; width: 100%; gap: 0; text-align: left; justify-items: start; }
.feedback__entry-title { display: flex; min-width: 0; align-items: center; gap: var(--space-1); max-width: 100%; }
.feedback__entry .meta { max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.feedback__entry-title strong { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.feedback__dot { flex: none; width: 0.6rem; height: 0.6rem; border-radius: 50%; background: var(--color-highlight); }
.feedback__actions { display: flex; justify-content: flex-end; }
.feedback__tombstone { margin: 0; color: var(--color-muted); }
.feedback__ticket-title { margin: 0; font-size: var(--text-lg, 1.25rem); font-weight: 700; overflow-wrap: anywhere; }
.feedback__ingame { padding-left: var(--space-3); border-left: 3px solid var(--color-highlight); }
.feedback__ingame p { margin: 0; }
.feedback__dialog-actions { display: flex; justify-content: flex-end; gap: var(--space-2); }
@media (max-width: 56rem) { .feedback__body { grid-template-columns: minmax(0, 1fr); } }
</style>
