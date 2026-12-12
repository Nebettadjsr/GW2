import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { connection } from '@/api/accountSession'
import { ApiRequestError } from '@/api/http'
import { systemApi, type OwnerSystemDetails } from '@/api/systemApi'
import { feedbackApi, ownerFeedbackApi } from '@/feedback/feedbackApi'
import { feedbackUnread, ownerFeedback } from '@/feedback/feedbackUnread'
import { provideSyncOperations } from '../provideSyncOperations'
import { STATUS_POLL_INTERVAL_MS } from '../useSyncOperations'
import SyncScreen from '../SyncScreen.vue'
import { FakeSyncApi } from './syncFixtures'

/** Where the Feedback box stands on Account & settings, and what Delete cached data leaves of it. */
const Shell = defineComponent({
  setup() {
    provideSyncOperations(new FakeSyncApi())
    return () => h(SyncScreen)
  }
})

const OWNER_WITH_ACCOUNTS = {
  running: false, lastCheckedAt: null, lastChangedAt: null, lastRecipeSyncAt: null, lastGraphRebuildAt: null,
  lastFailure: null, cachedPriceItems: 0, stalePriceItems: 0, newestPriceFetchedAt: null, priceCacheError: null,
  accounts: { state: 'AVAILABLE', totalAccounts: 1, activeLast60Minutes: 1 }
} as unknown as OwnerSystemDetails

let wrapper: VueWrapper | null = null

beforeEach(() => {
  connection.phase = 'connected'
  vi.spyOn(systemApi, 'readStatus').mockResolvedValue({ globalHealth: 'OK', priceHealth: 'OK' })
  vi.spyOn(systemApi, 'readOwnerDetails').mockRejectedValue(new ApiRequestError('no', 'FORBIDDEN', 403))
  vi.spyOn(feedbackApi, 'list').mockResolvedValue([])
  vi.spyOn(feedbackApi, 'unread').mockResolvedValue({ count: 0 })
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  connection.phase = 'disconnected'
  vi.restoreAllMocks()
})

async function mountPage(): Promise<VueWrapper> {
  wrapper = mount(Shell)
  await flushPromises()
  return wrapper
}
const box = (w: VueWrapper) => w.find('[data-test="feedback-box"]')

describe('Feedback box on Account & settings', () => {
  it('is present for a connected player and reads the unread count when the page opens', async () => {
    const w = await mountPage()
    expect(box(w).exists()).toBe(true)
    expect(feedbackApi.unread).toHaveBeenCalled()
  })

  it('is absent while disconnected', async () => {
    connection.phase = 'disconnected'
    const w = await mountPage()
    expect(box(w).exists()).toBe(false)
    expect(feedbackApi.list).not.toHaveBeenCalled()
  })

  it('is absent in the owner layout and while the owner check is pending', async () => {
    vi.spyOn(systemApi, 'readOwnerDetails').mockResolvedValue(OWNER_WITH_ACCOUNTS)
    const w = await mountPage()
    expect(box(w).exists()).toBe(false)
  })

  it('shows the operator box, not the player box, in the owner layout and counts the operator unread', async () => {
    vi.spyOn(systemApi, 'readOwnerDetails').mockResolvedValue(OWNER_WITH_ACCOUNTS)
    vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue([])
    vi.spyOn(ownerFeedbackApi, 'unread').mockResolvedValue({ count: 2 })
    const w = await mountPage()
    expect(w.find('[data-test="owner-feedback-box"]').exists()).toBe(true)
    expect(w.find('[data-test="owner-feedback-title"]').text()).toBe('Feedback · 2 new')
    expect(ownerFeedback.value).toBe(true)
    expect(feedbackUnread.value).toBe(2)
  })

  it('reads the operator unread count once on entering the owner layout, not on every status refresh', async () => {
    vi.useFakeTimers()
    try {
      const details = vi.spyOn(systemApi, 'readOwnerDetails').mockResolvedValue(OWNER_WITH_ACCOUNTS)
      vi.spyOn(ownerFeedbackApi, 'list').mockResolvedValue([])
      const unread = vi.spyOn(ownerFeedbackApi, 'unread').mockResolvedValue({ count: 0 })
      await mountPage()
      await vi.advanceTimersByTimeAsync(STATUS_POLL_INTERVAL_MS * 2 + 100)
      expect(details.mock.calls.length).toBeGreaterThanOrEqual(2)
      expect(unread).toHaveBeenCalledTimes(1)
    } finally {
      vi.useRealTimers()
    }
  })

  it('has no operator box for a player and clears the owner flag', async () => {
    const w = await mountPage()
    expect(w.find('[data-test="owner-feedback-box"]').exists()).toBe(false)
    expect(ownerFeedback.value).toBe(false)
  })

  it('is absent while owner discovery is still checking', async () => {
    vi.spyOn(systemApi, 'readOwnerDetails').mockReturnValue(new Promise(() => undefined))
    const w = await mountPage()
    expect(box(w).exists()).toBe(false)
  })

  it('is gone once the session is no longer connected (the state after Delete cached data)', async () => {
    const w = await mountPage()
    connection.phase = 'disconnected'
    await flushPromises()
    expect(box(w).exists()).toBe(false)
  })

  it('keeps the box and its draft when the lease of the same account is renewed', async () => {
    const w = await mountPage()
    await w.find('[data-test="feedback-title"]').setValue('My draft')
    connection.leaseVersion += 1
    await flushPromises()
    expect(box(w).exists()).toBe(true)
    expect((w.find('[data-test="feedback-title"]').element as HTMLInputElement).value).toBe('My draft')
  })
})
