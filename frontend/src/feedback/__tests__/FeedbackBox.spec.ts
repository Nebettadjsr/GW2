import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiRequestError } from '@/api/http'
import { feedbackApi, type FeedbackDetail, type FeedbackMessage, type FeedbackSummary } from '../feedbackApi'
import { feedbackUnread } from '../feedbackUnread'
import FeedbackBox from '../FeedbackBox.vue'
import { OPERATOR_GAME_NAME } from '@/shell/operatorFacts'

const CONSENT = 'We keep this message on our server for 90 days with your account ID, to look into it and refer back to it. ' +
  'If you ask for a reply in game, I also see your account name. Delete cached data removes your messages too. ' +
  'Screenshots are kept as they are, including their metadata (for example device and time), which helps us find the bug. ' +
  'Make sure we may see everything in them, or black it out first. We also save your browser and system name.'

function message(over: Partial<FeedbackMessage> = {}): FeedbackMessage {
  return { id: 'm1', author: 'USER', text: 'Hello', systemEvent: null, createdAt: '2026-12-12T10:00:00Z', images: [], ...over }
}
function detail(over: Partial<FeedbackDetail> = {}): FeedbackDetail {
  return { id: 't1', number: 7, status: 'OPEN', deletedBy: null, lastMessageAt: '2026-12-12T10:00:00Z', kind: 'BUG',
    title: 'Broken', replyInGame: false, unread: false, messages: [message()], ...over }
}
const summary = (over: Partial<FeedbackSummary> = {}): FeedbackSummary => ({ ...detail(over), messages: undefined } as FeedbackSummary)

let wrapper: VueWrapper | null = null
let created = 0
let revoked: string[] = []

beforeEach(() => {
  created = 0
  revoked = []
  vi.stubGlobal('URL', Object.assign(URL, {
    createObjectURL: () => `blob:test-${created++}`,
    revokeObjectURL: (url: string) => { revoked.push(url) }
  }))
  vi.spyOn(feedbackApi, 'list').mockResolvedValue([])
  vi.spyOn(feedbackApi, 'unread').mockResolvedValue({ count: 0 })
  vi.spyOn(feedbackApi, 'image').mockResolvedValue(new Blob(['x'], { type: 'image/png' }))
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  vi.restoreAllMocks()
  vi.useRealTimers()
})

async function box(): Promise<VueWrapper> {
  wrapper = mount(FeedbackBox, { attachTo: document.body })
  await flushPromises()
  return wrapper
}
const find = (w: VueWrapper, id: string) => w.find(`[data-test="${id}"]`)
async function fill(w: VueWrapper, title = 'Broken', text = 'It broke'): Promise<void> {
  await find(w, 'feedback-title').setValue(title)
  await find(w, 'feedback-text').setValue(text)
}
const sendDisabled = (w: VueWrapper) => (find(w, 'feedback-send').element as HTMLButtonElement).disabled
const png = (name = 'a.png', size = 10) => new File([new Uint8Array(size)], name, { type: 'image/png' })

describe('list', () => {
  it('shows the empty state', async () => {
    const w = await box()
    expect(find(w, 'feedback-empty').text()).toBe('No messages yet.')
    expect(find(w, 'feedback-ingame').text()).toContain(OPERATOR_GAME_NAME)
  })

  it('lists tickets with the unread dot and tombstones without titles', async () => {
    vi.mocked(feedbackApi.list).mockResolvedValue([
      summary({ number: 7, unread: true, title: 'Broken' }),
      { id: 't2', number: 8, status: 'DELETED', deletedBy: 'USER', lastMessageAt: 'x' },
      { id: 't3', number: 9, status: 'DELETED', deletedBy: 'OPERATOR', lastMessageAt: 'x' },
      { id: 't4', number: 10, status: 'DELETED', deletedBy: 'ACCOUNT_DELETED', lastMessageAt: 'x' }
    ])
    const w = await box()
    expect(find(w, 'feedback-ticket-7').text()).toContain('Broken')
    expect(find(w, 'feedback-ticket-7').text()).toContain('Bug · Open')
    expect(find(w, 'feedback-ticket-7').find('[data-test="feedback-unread-dot"]').exists()).toBe(true)
    expect(find(w, 'feedback-ticket-8').text()).toBe('#8 · Deleted by you')
    expect(find(w, 'feedback-ticket-9').text()).toBe('#9 · Deleted by the operator')
    expect(find(w, 'feedback-ticket-10').text()).toBe('#10 · Deleted (account data removed)')
    expect(find(w, 'feedback-ticket-8').element.tagName).not.toBe('BUTTON')
  })
})

describe('new message', () => {
  it('needs consent, title and text, and shows the exact consent text', async () => {
    const w = await box()
    expect(find(w, 'feedback-consent-text').text()).toBe(CONSENT)
    expect(sendDisabled(w)).toBe(true)
    await fill(w)
    expect(sendDisabled(w)).toBe(true)
    await find(w, 'feedback-consent').setValue(true)
    expect(sendDisabled(w)).toBe(false)
    await find(w, 'feedback-title').setValue('   ')
    expect(sendDisabled(w)).toBe(true)
  })

  it('sends clientInfo, then resets both checkboxes and the attachments; replies need no consent', async () => {
    const create = vi.spyOn(feedbackApi, 'create').mockResolvedValue(detail())
    const w = await box()
    await fill(w)
    await find(w, 'feedback-consent').setValue(true)
    await find(w, 'feedback-reply-in-game').setValue(true)
    await w.find('form').trigger('submit')
    await flushPromises()
    expect(create).toHaveBeenCalledTimes(1)
    const sent = create.mock.calls[0]![0]
    expect(sent).toMatchObject({ kind: 'BUG', title: 'Broken', text: 'It broke', replyInGame: true, consent: true })
    expect(sent.clientInfo.length).toBeLessThanOrEqual(300)
    expect(sent.clientInfo).toMatch(/window \d+x\d+ px/)

    // The new ticket is selected: its reply form has no consent box.
    expect(find(w, 'feedback-reply-form').exists()).toBe(true)
    expect(find(w, 'feedback-consent').exists()).toBe(false)
    await find(w, 'feedback-new').trigger('click')
    expect((find(w, 'feedback-consent').element as HTMLInputElement).checked).toBe(false)
    expect((find(w, 'feedback-reply-in-game').element as HTMLInputElement).checked).toBe(false)
    expect(find(w, 'feedback-title').element).toHaveProperty('value', '')
  })
})

describe('thread rendering', () => {
  it('renders markup and URLs as literal text', async () => {
    const hostile = '<img src=x onerror=alert(1)> <script>alert(2)</script> https://example.test/x'
    vi.mocked(feedbackApi.list).mockResolvedValue([summary()])
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail({ messages: [message({ text: hostile })] }))
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    const thread = find(w, 'feedback-thread')
    expect(thread.find('img').exists()).toBe(false)
    expect(thread.find('script').exists()).toBe(false)
    expect(thread.find('a').exists()).toBe(false)
    expect(thread.text()).toContain(hostile)
    expect(thread.html()).toContain('&lt;img src=x onerror=alert(1)&gt;')
    expect(thread.html()).toContain('&lt;script&gt;')
  })

  it('labels the operator, shows system lines muted and hides unknown ones', async () => {
    vi.mocked(feedbackApi.list).mockResolvedValue([summary()])
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail({ messages: [
      message(), message({ id: 'm2', author: 'OPERATOR', text: 'Fixed' }),
      message({ id: 'm3', author: 'SYSTEM', text: '2', systemEvent: 'IMAGES_REMOVED' }),
      message({ id: 'm4', author: 'SYSTEM', text: '1', systemEvent: 'IMAGES_REMOVED' }),
      message({ id: 'm5', author: 'SYSTEM', text: '??', systemEvent: 'SOMETHING_NEW' })
    ] }))
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    expect(find(w, 'feedback-facts').text()).toBe('#7 · Bug · Open')
    const lines = w.findAll('[data-test="feedback-system-line"]').map((line) => line.text())
    expect(lines).toEqual(['2 screenshots removed by the operator', '1 screenshot removed by the operator'])
    expect(w.findAll('[data-test="feedback-message"]')[1]!.text()).toContain('Operator')
  })

  it('loads images with the transport and revokes the object URLs on unmount', async () => {
    vi.mocked(feedbackApi.list).mockResolvedValue([summary()])
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail({
      messages: [message({ images: [{ id: 'img-1', width: 800, height: 600 }] })] }))
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    expect(feedbackApi.image).toHaveBeenCalledWith('img-1', expect.any(AbortSignal))
    expect(w.find('img[src="blob:test-0"]').attributes('alt')).toBe('Screenshot 1 of #7')
    w.unmount()
    wrapper = null
    expect(revoked).toContain('blob:test-0')
  })

  it('locks ticket switching and the reply field while a reply is pending', async () => {
    vi.mocked(feedbackApi.list).mockResolvedValue([summary(), summary({ id: 't2', number: 8 })])
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail())
    let finish: (value: FeedbackMessage) => void = () => undefined
    vi.spyOn(feedbackApi, 'reply').mockReturnValue(new Promise((resolve) => { finish = resolve }))
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    await find(w, 'feedback-reply-text').setValue('Answer')
    await find(w, 'feedback-reply-form').trigger('submit')
    expect(find(w, 'feedback-ticket-8').attributes('disabled')).toBeDefined()
    expect(find(w, 'feedback-reply-text').attributes('disabled')).toBeDefined()
    expect(find(w, 'feedback-new').attributes('disabled')).toBeDefined()
    finish(message({ id: 'm2' }))
    await flushPromises()
    expect(find(w, 'feedback-ticket-8').attributes('disabled')).toBeUndefined()
  })

  it('shows no reply field on a closed ticket and deletes after confirmation', async () => {
    vi.mocked(feedbackApi.list).mockResolvedValue([summary({ status: 'CLOSED' })])
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail({ status: 'CLOSED' }))
    const remove = vi.spyOn(feedbackApi, 'remove').mockResolvedValue()
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    expect(find(w, 'feedback-reply-form').exists()).toBe(false)
    await find(w, 'feedback-delete').trigger('click')
    await flushPromises()
    expect(remove).not.toHaveBeenCalled()
    await find(w, 'feedback-delete-cancel').trigger('click')
    expect(remove).not.toHaveBeenCalled()
    await find(w, 'feedback-delete').trigger('click')
    await flushPromises()
    await find(w, 'feedback-delete-confirm').trigger('click')
    await flushPromises()
    expect(remove).toHaveBeenCalledWith('t1')
  })

  it('reloads the ticket when a reply meets a closed ticket', async () => {
    vi.mocked(feedbackApi.list).mockResolvedValue([summary()])
    const read = vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail())
    vi.spyOn(feedbackApi, 'reply').mockRejectedValue(new ApiRequestError('closed', 'TICKET_CLOSED', 409))
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    read.mockResolvedValue(detail({ status: 'CLOSED' }))
    await find(w, 'feedback-reply-text').setValue('more')
    await find(w, 'feedback-reply-form').trigger('submit')
    await flushPromises()
    expect(find(w, 'feedback-reply-form').exists()).toBe(false)
  })

  it('refreshes the unread count after reading a ticket', async () => {
    vi.mocked(feedbackApi.list).mockResolvedValue([summary({ unread: true })])
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail())
    vi.mocked(feedbackApi.unread).mockResolvedValue({ count: 0 })
    feedbackUnread.value = 1
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    expect(feedbackApi.unread).toHaveBeenCalled()
    expect(feedbackUnread.value).toBe(0)
  })
})

describe('screenshots', () => {
  async function paste(w: VueWrapper, files: File[]): Promise<void> {
    const event = new Event('paste', { bubbles: true }) as Event & { clipboardData: unknown }
    event.clipboardData = { files }
    w.element.dispatchEvent(event)
    await flushPromises()
  }

  it('adds pasted images up to three and refuses a fourth', async () => {
    const w = await box()
    await paste(w, [png('1.png'), png('2.png')])
    expect(w.findAll('.attachments__preview')).toHaveLength(2)
    await paste(w, [png('3.png'), png('4.png')])
    expect(w.findAll('.attachments__preview')).toHaveLength(3)
    expect(find(w, 'feedback-attach-refused').text()).toContain('At most 3')
  })

  it('refuses a 6 MB file and a GIF before upload and ignores a text paste', async () => {
    const w = await box()
    await paste(w, [png('big.png', 6 * 1024 * 1024)])
    expect(find(w, 'feedback-attach-refused').text()).toContain('5 MB')
    await paste(w, [new File(['g'], 'a.gif', { type: 'image/gif' })])
    expect(w.findAll('.attachments__preview')).toHaveLength(0)
    await paste(w, [])
    expect(w.findAll('.attachments__preview')).toHaveLength(0)
  })

  it('posts the text once, then one upload per preview, and keeps the ticket on a failed image', async () => {
    const create = vi.spyOn(feedbackApi, 'create').mockResolvedValue(detail())
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail())
    const attach = vi.spyOn(feedbackApi, 'attach').mockResolvedValueOnce({ id: 'i1' })
      .mockRejectedValueOnce(new ApiRequestError('Too big', 'IMAGE_TOO_LARGE', 413))
    const w = await box()
    await fill(w)
    await find(w, 'feedback-consent').setValue(true)
    await paste(w, [png('1.png'), png('2.png'), png('3.png')])
    await w.find('form').trigger('submit')
    await flushPromises()
    expect(create).toHaveBeenCalledTimes(1)
    expect(attach).toHaveBeenCalledTimes(2)
    expect(attach.mock.calls[0]!.slice(0, 2)).toEqual(['t1', 'm1'])
    expect(find(w, 'feedback-notice').text()).toBe('Screenshot 2 not added: Too big')
    expect(find(w, 'feedback-ticket').exists()).toBe(true)
  })

  it('revokes the preview URLs when a preview is removed', async () => {
    const w = await box()
    await paste(w, [png()])
    await find(w, 'feedback-attachment-remove').trigger('click')
    expect(revoked).toContain('blob:test-0')
  })
})

describe('limits', () => {
  it('counts a 30 s cooldown down on Send', async () => {
    vi.useFakeTimers()
    vi.spyOn(feedbackApi, 'create').mockRejectedValue(
      new ApiRequestError('Slow down', 'FEEDBACK_RATE_LIMITED', 429, null, 30))
    const w = await box()
    await fill(w)
    await find(w, 'feedback-consent').setValue(true)
    await w.find('form').trigger('submit')
    await flushPromises()
    expect(find(w, 'feedback-send').text()).toBe('Wait 30 s')
    expect(sendDisabled(w)).toBe(true)
    await vi.advanceTimersByTimeAsync(2000)
    expect(find(w, 'feedback-send').text()).toBe('Wait 28 s')
    await vi.advanceTimersByTimeAsync(28_000)
    expect(find(w, 'feedback-send').text()).toBe('Send')
    expect(sendDisabled(w)).toBe(false)
  })

  it('treats a longer wait as the daily limit and keeps Send disabled', async () => {
    vi.spyOn(feedbackApi, 'create').mockRejectedValue(
      new ApiRequestError('Too many', 'FEEDBACK_RATE_LIMITED', 429, null, 3600))
    const w = await box()
    await fill(w)
    await find(w, 'feedback-consent').setValue(true)
    await w.find('form').trigger('submit')
    await flushPromises()
    expect(find(w, 'feedback-notice').text()).toContain('Daily limit reached. Try again after')
    expect(sendDisabled(w)).toBe(true)
  })
})

describe('pending send', () => {
  function deferred<T>() {
    let resolve!: (value: T) => void
    const promise = new Promise<T>((done) => { resolve = done })
    return { promise, resolve }
  }
  const disabled = (w: VueWrapper, id: string) => (find(w, id).element as HTMLButtonElement).disabled

  it('locks the new-message form while the ticket is created', async () => {
    const pending = deferred<FeedbackDetail>()
    vi.spyOn(feedbackApi, 'create').mockReturnValue(pending.promise)
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail())
    const w = await box()
    await fill(w)
    await find(w, 'feedback-consent').setValue(true)
    await w.find('form').trigger('submit')
    for (const id of ['feedback-kind', 'feedback-title', 'feedback-text', 'feedback-reply-in-game',
      'feedback-consent', 'feedback-attach', 'feedback-send', 'feedback-new']) {
      expect(disabled(w, id), id).toBe(true)
    }
    pending.resolve(detail())
    await flushPromises()
    expect(find(w, 'feedback-ticket').exists()).toBe(true)
  })

  it('locks the reply form and ticket switching while a reply is sent, then clears the draft', async () => {
    const pending = deferred<FeedbackMessage>()
    vi.spyOn(feedbackApi, 'list').mockResolvedValue([summary(), summary({ id: 't2', number: 8, title: 'Other' })])
    vi.spyOn(feedbackApi, 'read').mockResolvedValue(detail())
    vi.spyOn(feedbackApi, 'reply').mockReturnValue(pending.promise)
    const w = await box()
    await find(w, 'feedback-ticket-7').trigger('click')
    await flushPromises()
    await find(w, 'feedback-reply-text').setValue('More')
    await w.find('[data-test="feedback-reply-form"]').trigger('submit')
    expect(disabled(w, 'feedback-reply-text')).toBe(true)
    expect(disabled(w, 'feedback-attach')).toBe(true)
    expect(disabled(w, 'feedback-send')).toBe(true)
    expect(disabled(w, 'feedback-ticket-8')).toBe(true)
    expect(disabled(w, 'feedback-new')).toBe(true)
    pending.resolve(message({ id: 'm2' }))
    await flushPromises()
    expect((find(w, 'feedback-reply-text').element as HTMLTextAreaElement).value).toBe('')
    expect(disabled(w, 'feedback-ticket-8')).toBe(false)
  })
})
