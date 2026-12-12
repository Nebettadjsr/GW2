import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiRequestError } from '@/api/http'
import { ownerFeedbackApi, type FeedbackDetail, type FeedbackMessage, type FeedbackSummary } from '../feedbackApi'
import { feedbackUnread, ownerFeedback } from '../feedbackUnread'
import OwnerFeedbackBox from '../OwnerFeedbackBox.vue'

function message(over: Partial<FeedbackMessage> = {}): FeedbackMessage {
  return { id: 'm1', author: 'USER', text: 'Hello', systemEvent: null, createdAt: '2026-12-12T10:00:00Z', images: [], ...over }
}
function detail(over: Partial<FeedbackDetail> = {}): FeedbackDetail {
  return { id: 't1', number: 7, status: 'OPEN', deletedBy: null, lastMessageAt: '2026-12-12T10:00:00Z', kind: 'BUG',
    title: 'Broken', replyInGame: true, accountName: 'Alice.1234', clientInfo: 'Firefox 133 · Windows 10 · 1920×1080',
    unread: false, messages: [message()], ...over }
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
  feedbackUnread.value = 0
  ownerFeedback.value = true
  vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue([])
  vi.spyOn(ownerFeedbackApi, 'unread').mockResolvedValue({ count: 0 })
  vi.spyOn(ownerFeedbackApi, 'image').mockResolvedValue(new Blob(['x'], { type: 'image/png' }))
  vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(detail())
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  ownerFeedback.value = false
  vi.restoreAllMocks()
  vi.useRealTimers()
})

async function box(): Promise<VueWrapper> {
  wrapper = mount(OwnerFeedbackBox, { attachTo: document.body })
  await flushPromises()
  return wrapper
}
const find = (w: VueWrapper, id: string) => w.find(`[data-test="${id}"]`)
async function openTicket(w: VueWrapper, number = 7): Promise<void> {
  await find(w, `owner-feedback-entry-${number}`).trigger('click')
  await flushPromises()
}

describe('list and filters', () => {
  const all = [
    summary({ id: 'a', number: 1, title: 'Open one', unread: true }),
    summary({ id: 'b', number: 2, title: 'Closed one', status: 'CLOSED' }),
    summary({ id: 'c', number: 3, status: 'DELETED', deletedBy: 'USER', kind: undefined, title: undefined }),
    summary({ id: 'd', number: 4, status: 'DELETED', deletedBy: 'OPERATOR', kind: undefined, title: undefined }),
    summary({ id: 'e', number: 5, status: 'DELETED', deletedBy: 'ACCOUNT_DELETED', kind: undefined, title: undefined })
  ]
  const entries = (w: VueWrapper) => w.findAll('[data-test^="owner-feedback-entry-"]').map((e) => e.attributes('data-test'))

  it('defaults to Open and filters Closed, Deleted and All in the browser', async () => {
    vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue(all)
    const w = await box()
    expect(ownerFeedbackApi.list).toHaveBeenCalledTimes(1)
    expect(entries(w)).toEqual(['owner-feedback-entry-1'])
    await find(w, 'owner-feedback-filter-closed').trigger('click')
    expect(entries(w)).toEqual(['owner-feedback-entry-2'])
    await find(w, 'owner-feedback-filter-deleted').trigger('click')
    expect(entries(w)).toEqual(['owner-feedback-entry-3', 'owner-feedback-entry-4', 'owner-feedback-entry-5'])
    await find(w, 'owner-feedback-filter-all').trigger('click')
    expect(entries(w)).toHaveLength(5)
    expect(ownerFeedbackApi.list).toHaveBeenCalledTimes(1)
  })

  it('shows tombstones without a title', async () => {
    vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue(all)
    const w = await box()
    await find(w, 'owner-feedback-filter-deleted').trigger('click')
    const text = w.findAll('[data-test^="owner-feedback-entry-"]').map((e) => e.text())
    expect(text[0]).toContain('#3 · Deleted by user')
    expect(text[1]).toContain('#4 · Deleted by you')
    expect(text[2]).toContain('#5 · Deleted (account data removed)')
    expect(text.join(' ')).not.toContain('Broken')
  })

  it('marks filters holding unread tickets or unseen tombstones with a dot', async () => {
    vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue([all[0]!, summary({ id: 'c', number: 3, status: 'DELETED', deletedBy: 'USER', unread: true })])
    const w = await box()
    expect(find(w, 'owner-feedback-filter-dot-open').exists()).toBe(true)
    expect(find(w, 'owner-feedback-filter-dot-deleted').exists()).toBe(true)
    expect(find(w, 'owner-feedback-filter-dot-closed').exists()).toBe(false)
    expect(find(w, 'owner-feedback-filter-dot-all').exists()).toBe(true)
  })

  it('reading a ticket clears its dot and refreshes the count; a tombstone shows only its facts line', async () => {
    vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue(all)
    const w = await box()
    await openTicket(w, 1)
    expect(ownerFeedbackApi.read).toHaveBeenCalledWith('a')
    expect(ownerFeedbackApi.unread).toHaveBeenCalled()
    expect(find(w, 'owner-feedback-unread-dot').exists()).toBe(false)
    await find(w, 'owner-feedback-filter-deleted').trigger('click')
    vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(detail({ id: 'c', number: 3, status: 'DELETED', deletedBy: 'USER' }))
    await openTicket(w, 3)
    expect(find(w, 'owner-feedback-facts').text()).toMatch(/^#3 · Deleted by user · /)
    expect(find(w, 'owner-feedback-ticket').exists()).toBe(false)
    expect(find(w, 'owner-feedback-delete').exists()).toBe(false)
  })

  it('titles the box with the unread count, or plain Feedback at 0', async () => {
    const w = await box()
    expect(find(w, 'owner-feedback-title').text()).toBe('Feedback')
    feedbackUnread.value = 3
    await flushPromises()
    expect(find(w, 'owner-feedback-title').text()).toBe('Feedback · 3 new')
  })

  it('emits denied on a 403', async () => {
    vi.spyOn(ownerFeedbackApi, 'list').mockRejectedValue(new ApiRequestError('no', 'FORBIDDEN', 403))
    const w = await box()
    expect(w.emitted('denied')).toHaveLength(1)
  })
})

describe('facts line', () => {
  beforeEach(() => { vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue([summary()]) })

  it('shows the account name only with replyInGame and copies it', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { clipboard: { writeText } })
    const w = await box()
    await openTicket(w)
    const facts = find(w, 'owner-feedback-facts').text()
    expect(facts).toContain('#7 · Bug · Open')
    expect(facts).toContain('Reply in game: Alice.1234')
    expect(facts).toContain('Firefox 133 · Windows 10 · 1920×1080')
    await find(w, 'owner-feedback-copy').trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('Alice.1234')
    expect(find(w, 'owner-feedback-copy-status').text()).toBe('Copied')
  })

  it('says Could not copy when the clipboard refuses, and clears the status after 2 s', async () => {
    vi.stubGlobal('navigator', { clipboard: { writeText: vi.fn().mockRejectedValue(new Error('no')) } })
    const w = await box()
    await openTicket(w)
    vi.useFakeTimers()
    await find(w, 'owner-feedback-copy').trigger('click')
    await flushPromises()
    expect(find(w, 'owner-feedback-copy-status').text()).toBe('Could not copy')
    vi.advanceTimersByTime(2000)
    await flushPromises()
    expect(find(w, 'owner-feedback-copy-status').exists()).toBe(false)
  })

  it('shows No in-game reply and no name without replyInGame', async () => {
    vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(detail({ replyInGame: false, accountName: undefined, clientInfo: null }))
    const w = await box()
    await openTicket(w)
    expect(find(w, 'owner-feedback-facts').text()).toContain('No in-game reply')
    expect(find(w, 'owner-feedback-facts').text()).not.toContain('Alice.1234')
    expect(find(w, 'owner-feedback-copy').exists()).toBe(false)
  })
})

describe('thread and actions', () => {
  const withImage = detail({ messages: [message({ images: [{ id: 'img1', width: 10, height: 10 }] })] })
  beforeEach(() => {
    vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue([summary()])
    vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(withImage)
  })

  it('renders XSS strings and URLs as literal text', async () => {
    const evil = '<img src=x onerror=alert(1)> <script>alert(2)</script> https://evil.example/x'
    vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(detail({ clientInfo: '<b>x</b>', messages: [message({ text: evil })] }))
    const w = await box()
    await openTicket(w)
    const thread = find(w, 'feedback-thread')
    expect(thread.text()).toContain(evil)
    expect(thread.find('img[src="x"]').exists()).toBe(false)
    expect(thread.find('script').exists()).toBe(false)
    expect(thread.find('a').exists()).toBe(false)
    expect(find(w, 'owner-feedback-client').text()).toContain('<b>x</b>')
    expect(find(w, 'owner-feedback-client').find('b').exists()).toBe(false)
  })

  it('labels the operator "You" and words the system line for the operator', async () => {
    vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(detail({ messages: [
      message(), message({ id: 'm2', author: 'OPERATOR', text: 'Hi' }),
      message({ id: 'm3', author: 'SYSTEM', text: '2', systemEvent: 'IMAGES_REMOVED' })] }))
    const w = await box()
    await openTicket(w)
    expect(w.findAll('[data-test="feedback-message"]')[1]!.text()).toContain('You')
    expect(find(w, 'feedback-system-line').text()).toBe('2 screenshots removed by you')
  })

  it('loads images through the owner route and revokes the object URLs on unmount', async () => {
    const w = await box()
    await openTicket(w)
    expect(ownerFeedbackApi.image).toHaveBeenCalledWith('img1', expect.any(AbortSignal))
    expect(created).toBe(1)
    w.unmount()
    wrapper = null
    expect(revoked).toContain('blob:test-0')
  })

  it('deletes one screenshot after the inline confirmation', async () => {
    const remove = vi.spyOn(ownerFeedbackApi, 'removeImage').mockResolvedValue(undefined)
    const w = await box()
    await openTicket(w)
    await find(w, 'owner-feedback-image-remove').trigger('click')
    expect(remove).not.toHaveBeenCalled()
    await find(w, 'owner-feedback-image-no').trigger('click')
    expect(find(w, 'owner-feedback-image-remove').exists()).toBe(true)
    await find(w, 'owner-feedback-image-remove').trigger('click')
    await find(w, 'owner-feedback-image-yes').trigger('click')
    await flushPromises()
    expect(remove).toHaveBeenCalledWith('img1')
  })

  it('removes all screenshots only when the ticket has images', async () => {
    const removeAll = vi.spyOn(ownerFeedbackApi, 'removeAllImages').mockResolvedValue(undefined)
    const w = await box()
    await openTicket(w)
    await find(w, 'owner-feedback-remove-all').trigger('click')
    await flushPromises()
    expect(removeAll).toHaveBeenCalledWith('t1')
    vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(detail())
    await openTicket(w)
    expect(find(w, 'owner-feedback-remove-all').exists()).toBe(false)
  })

  it('deletes the ticket after the confirm dialog', async () => {
    const remove = vi.spyOn(ownerFeedbackApi, 'remove').mockResolvedValue(undefined)
    const w = await box()
    await openTicket(w)
    await find(w, 'owner-feedback-delete').trigger('click')
    await flushPromises()
    expect(remove).not.toHaveBeenCalled()
    await find(w, 'owner-feedback-delete-confirm').trigger('click')
    await flushPromises()
    expect(remove).toHaveBeenCalledWith('t1')
    expect(find(w, 'owner-feedback-ticket').exists()).toBe(false)
  })

  it('closes an open ticket and reopens a closed one, which has no reply field', async () => {
    const close = vi.spyOn(ownerFeedbackApi, 'close').mockResolvedValue(undefined)
    const reopen = vi.spyOn(ownerFeedbackApi, 'reopen').mockResolvedValue(undefined)
    const w = await box()
    await openTicket(w)
    expect(find(w, 'owner-feedback-reply-text').attributes('placeholder')).toBe('Reply (paste screenshots here)')
    expect(find(w, 'owner-feedback-reply-text').attributes('rows')).toBe('4')
    expect(find(w, 'owner-feedback-reply-text').attributes('maxlength')).toBe('4000')
    await find(w, 'owner-feedback-close').trigger('click')
    await flushPromises()
    expect(close).toHaveBeenCalledWith('t1')
    vi.spyOn(ownerFeedbackApi, 'read').mockResolvedValue(detail({ status: 'CLOSED' }))
    await openTicket(w)
    expect(find(w, 'owner-feedback-reply-form').exists()).toBe(false)
    expect(find(w, 'owner-feedback-attach').exists()).toBe(false)
    expect(find(w, 'owner-feedback-close').exists()).toBe(false)
    await find(w, 'owner-feedback-reopen').trigger('click')
    await flushPromises()
    expect(reopen).toHaveBeenCalledWith('t1')
  })

  it('sends a reply with its screenshot', async () => {
    const reply = vi.spyOn(ownerFeedbackApi, 'reply').mockResolvedValue(message({ id: 'm9', author: 'OPERATOR' }))
    const attach = vi.spyOn(ownerFeedbackApi, 'attach').mockResolvedValue({ id: 'i' })
    const w = await box()
    await openTicket(w)
    const file = new File([new Uint8Array(5)], 'a.png', { type: 'image/png' })
    ;(w.findComponent({ name: 'FeedbackAttachments' }).vm as unknown as { addFiles(f: File[]): void }).addFiles([file])
    await find(w, 'owner-feedback-reply-text').setValue('  Fixed  ')
    await find(w, 'owner-feedback-reply-form').trigger('submit')
    await flushPromises()
    expect(reply).toHaveBeenCalledWith('t1', 'Fixed')
    expect(attach).toHaveBeenCalledWith('t1', 'm9', file)
  })
})
