import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const ACCOUNT = '11111111-1111-1111-1111-111111111111'
const instances: FakeChannel[] = []
class FakeChannel {
  onmessage: ((e: MessageEvent) => void) | null = null
  posted: unknown[] = []
  constructor(public name: string) { instances.push(this) }
  postMessage(m: unknown): void { this.posted.push(m) }
}

async function load() {
  vi.resetModules()
  return import('../accountDeletionSignal')
}
beforeEach(() => { instances.length = 0; window.localStorage.clear() })
afterEach(() => vi.unstubAllGlobals())

describe('deletion signal via BroadcastChannel', () => {
  beforeEach(() => vi.stubGlobal('BroadcastChannel', FakeChannel))

  it('notifies listeners with the deleted account GUID only', async () => {
    const m = await load()
    const seen: string[] = []
    m.onDeletionSignal((id) => seen.push(id))
    instances[0]!.onmessage?.({ data: { type: 'account-data-deleted', accountId: ACCOUNT } } as MessageEvent)
    expect(instances[0]!.name).toBe(m.DELETION_CHANNEL)
    expect(seen).toEqual([ACCOUNT])
  })

  it.each([null, 'text', { type: 'other', accountId: ACCOUNT }, { type: 'account-data-deleted' }, { type: 'account-data-deleted', accountId: '' }])(
    'ignores a malformed message %j', async (data) => {
      const m = await load()
      const seen: string[] = []
      m.onDeletionSignal((id) => seen.push(id))
      instances[0]!.onmessage?.({ data } as MessageEvent)
      expect(seen).toEqual([])
    })

  it('posts the signal with only type and account GUID, and opens one channel', async () => {
    const m = await load()
    m.publishDeletionSignal(ACCOUNT)
    m.publishDeletionSignal(ACCOUNT)
    expect(instances).toHaveLength(1)
    expect(instances[0]!.posted[0]).toEqual({ type: 'account-data-deleted', accountId: ACCOUNT })
  })
})

describe('deletion signal storage fallback without BroadcastChannel', () => {
  beforeEach(() => vi.stubGlobal('BroadcastChannel', undefined))
  const fire = (key: string, newValue: string | null) =>
    window.dispatchEvent(new StorageEvent('storage', { key, newValue }))

  it('notifies listeners for a valid storage event and ignores other keys, removals and bad JSON', async () => {
    const m = await load()
    const seen: string[] = []
    m.onDeletionSignal((id) => seen.push(id))
    fire('other', JSON.stringify({ type: 'account-data-deleted', accountId: ACCOUNT }))
    fire(m.DELETION_STORAGE_SIGNAL, null)
    fire(m.DELETION_STORAGE_SIGNAL, '{not json')
    expect(seen).toEqual([])
    fire(m.DELETION_STORAGE_SIGNAL, JSON.stringify({ type: 'account-data-deleted', accountId: ACCOUNT, nonce: 1 }))
    expect(seen).toEqual([ACCOUNT])
  })

  it('publishes by writing then removing the storage signal key', async () => {
    const m = await load()
    const set = vi.spyOn(Storage.prototype, 'setItem')
    const remove = vi.spyOn(Storage.prototype, 'removeItem')
    m.publishDeletionSignal(ACCOUNT)
    const written = JSON.parse(set.mock.calls[0]![1] as string)
    expect(set.mock.calls[0]![0]).toBe(m.DELETION_STORAGE_SIGNAL)
    expect(written).toMatchObject({ type: 'account-data-deleted', accountId: ACCOUNT })
    expect(remove).toHaveBeenCalledWith(m.DELETION_STORAGE_SIGNAL)
    set.mockRestore(); remove.mockRestore()
  })

  it('does not throw when storage is unavailable', async () => {
    const m = await load()
    const set = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('denied') })
    expect(() => m.publishDeletionSignal(ACCOUNT)).not.toThrow()
    set.mockRestore()
  })
})
