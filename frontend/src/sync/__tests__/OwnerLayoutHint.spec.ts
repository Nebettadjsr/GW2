import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { connection } from '@/api/accountSession'
import { ApiRequestError } from '@/api/http'
import { systemApi, type OwnerSystemDetails } from '@/api/systemApi'
import { provideSyncOperations } from '../provideSyncOperations'
import SyncScreen from '../SyncScreen.vue'
import { FakeSyncApi } from './syncFixtures'

const Shell = defineComponent({
  setup() {
    provideSyncOperations(new FakeSyncApi())
    return () => h(SyncScreen)
  }
})

async function settle(): Promise<void> {
  for (let step = 0; step < 10; step += 1) await Promise.resolve()
  await nextTick()
}

const KEY = 'gw2.ownerLayout'
const OWNER_DETAILS = { accounts: { state: 'AVAILABLE', totalAccounts: 1, activeLast60Minutes: 1, activeNow: { state: 'COMPLETE', exactCount: 1, lowerBound: null } } } as unknown as OwnerSystemDetails

beforeEach(() => {
  vi.useFakeTimers()
  localStorage.clear()
  vi.spyOn(systemApi, 'readStatus').mockResolvedValue({ globalHealth: 'OK', priceHealth: 'OK' })
})
afterEach(() => {
  connection.phase = 'disconnected'
  vi.restoreAllMocks()
  vi.useRealTimers()
  localStorage.clear()
})

describe('Account & settings owner layout hint', () => {
  it('shows a non-owner without the hint the split layout at once, with no wait', async () => {
    connection.phase = 'connected'
    vi.spyOn(systemApi, 'readOwnerDetails').mockReturnValue(new Promise(() => undefined))
    const w = mount(Shell)
    const page = w.find('.system-status-page')
    expect(page.classes()).toContain('page--split')
    expect(page.classes()).not.toContain('page--owner-row')
    expect(page.classes()).not.toContain('system-status-page--waiting')
    w.unmount()
  })

  it('predicts the split layout while a stored key is still connecting', () => {
    connection.phase = 'connecting'
    vi.spyOn(systemApi, 'readOwnerDetails').mockReturnValue(new Promise(() => undefined))
    const w = mount(Shell)
    expect(w.find('.system-status-page').classes()).toContain('page--split')
    w.unmount()
  })

  it('shows an owner with the hint the owner row from the first render, content hidden until the check answers', async () => {
    localStorage.setItem(KEY, 'true')
    connection.phase = 'restoring'
    let answer: (details: OwnerSystemDetails) => void = () => undefined
    vi.spyOn(systemApi, 'readOwnerDetails').mockReturnValue(new Promise((resolve) => { answer = resolve }))
    const w = mount(Shell)
    let page = w.find('.system-status-page')
    expect(page.classes()).toContain('page--owner-row')
    expect(page.classes()).not.toContain('page--split')
    expect(page.classes()).toContain('system-status-page--waiting')

    connection.phase = 'connected'
    await settle()
    page = w.find('.system-status-page')
    expect(page.classes()).toContain('page--owner-row')
    expect(page.classes()).toContain('system-status-page--waiting')

    answer(OWNER_DETAILS)
    await settle()
    page = w.find('.system-status-page')
    expect(page.classes()).toContain('page--owner-row')
    expect(page.classes()).not.toContain('system-status-page--waiting')
    w.unmount()
  })

  it('writes the hint when the owner layout appears', async () => {
    connection.phase = 'connected'
    vi.spyOn(systemApi, 'readOwnerDetails').mockResolvedValue(OWNER_DETAILS)
    const w = mount(Shell)
    await settle()
    expect(localStorage.getItem(KEY)).toBe('true')
    w.unmount()
  })

  it('removes the hint when the owner check answers 403 and falls back to the split layout', async () => {
    localStorage.setItem(KEY, 'true')
    connection.phase = 'connected'
    vi.spyOn(systemApi, 'readOwnerDetails').mockRejectedValue(new ApiRequestError('no', 'OWNER_REQUIRED', 403))
    const w = mount(Shell)
    await settle()
    expect(localStorage.getItem(KEY)).toBeNull()
    const page = w.find('.system-status-page')
    expect(page.classes()).toContain('page--split')
    expect(page.classes()).not.toContain('system-status-page--waiting')
    w.unmount()
  })

  it('works when storage throws', async () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => { throw new Error('denied') })
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('denied') })
    connection.phase = 'connected'
    vi.spyOn(systemApi, 'readOwnerDetails').mockResolvedValue(OWNER_DETAILS)
    const w = mount(Shell)
    await settle()
    expect(w.find('.system-status-page').classes()).toContain('page--owner-row')
    w.unmount()
  })
})
