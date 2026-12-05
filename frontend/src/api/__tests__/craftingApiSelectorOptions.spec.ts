import { beforeEach, describe, expect, it, vi } from 'vitest'
import { connection } from '@/api/accountSession'
import { craftingApi } from '@/api/craftingApi'
import { syncApi } from '@/api/syncApi'

const getJson = vi.fn<(path: string) => Promise<unknown>>()
vi.mock('@/api/http', async (importOriginal) => ({
  ...(await importOriginal<object>()),
  getJson: (p: string) => getJson(p)
}))

const answer = { characterOptions: [{ name: 'A' }], characterOptionCount: 1, pending: false }
const selectorCalls = () => getJson.mock.calls.filter((c) => c[0] === '/crafting/selector-options').length

describe('craftingApi.loadSelectorOptions sharing', () => {
  beforeEach(async () => {
    getJson.mockReset()
    getJson.mockResolvedValue(answer)
    // A finished task drops whatever an earlier test stored.
    getJson.mockResolvedValueOnce({ state: 'SUCCEEDED' })
    await syncApi.readTaskStatus('/api/tasks/reset')
    getJson.mockReset()
    getJson.mockResolvedValue(answer)
  })

  it('sends one request for two concurrent calls', async () => {
    const [a, b] = await Promise.all([craftingApi.loadSelectorOptions(), craftingApi.loadSelectorOptions()])
    expect(a).toEqual(b)
    expect(selectorCalls()).toBe(1)
  })

  it('reuses a successful answer without asking again', async () => {
    await craftingApi.loadSelectorOptions()
    await craftingApi.loadSelectorOptions()
    expect(selectorCalls()).toBe(1)
  })

  it('asks again after the connected account changed', async () => {
    await craftingApi.loadSelectorOptions()
    connection.generation += 1
    await craftingApi.loadSelectorOptions()
    expect(selectorCalls()).toBe(2)
  })

  it('asks again after a finished task status, but not after a running one', async () => {
    await craftingApi.loadSelectorOptions()
    getJson.mockResolvedValueOnce({ state: 'RUNNING' })
    await syncApi.readTaskStatus('/api/tasks/1')
    await craftingApi.loadSelectorOptions()
    expect(selectorCalls()).toBe(1)
    getJson.mockResolvedValueOnce({ state: 'SUCCEEDED' })
    await syncApi.readTaskStatus('/api/tasks/1')
    await craftingApi.loadSelectorOptions()
    expect(selectorCalls()).toBe(2)
  })

  it('does not store an answer requested before a task finished', async () => {
    const inFlight = craftingApi.loadSelectorOptions()
    getJson.mockResolvedValueOnce({ state: 'SUCCEEDED' })
    await syncApi.readTaskStatus('/api/tasks/1')
    await inFlight
    await craftingApi.loadSelectorOptions()
    expect(selectorCalls()).toBe(2)
  })

  it('does not reuse a pending answer', async () => {
    getJson.mockResolvedValueOnce({ pending: true })
    const first = await craftingApi.loadSelectorOptions()
    expect(first.pending).toBe(true)
    await craftingApi.loadSelectorOptions()
    expect(selectorCalls()).toBe(2)
  })

  it('does not reuse a failure, and concurrent callers share it', async () => {
    getJson.mockRejectedValueOnce(new Error('down'))
    const results = await Promise.allSettled([craftingApi.loadSelectorOptions(), craftingApi.loadSelectorOptions()])
    expect(results.map((r) => r.status)).toEqual(['rejected', 'rejected'])
    expect(selectorCalls()).toBe(1)
    await expect(craftingApi.loadSelectorOptions()).resolves.toEqual(answer)
    expect(selectorCalls()).toBe(2)
  })
})
