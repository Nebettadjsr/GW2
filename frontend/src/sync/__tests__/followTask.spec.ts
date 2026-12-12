import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, type EffectScope } from 'vue'
import { useSyncOperations, type SyncOperationsState } from '../useSyncOperations'
import { waitUntilIdle } from '../waitUntilIdle'
import { FakeSyncApi } from './syncFixtures'

let scope: EffectScope
let api: FakeSyncApi

beforeEach(() => {
  vi.useFakeTimers()
  scope = effectScope()
  api = new FakeSyncApi()
  api.statusHandler = () => Promise.resolve({
    taskId: 't9', operation: 'ACCOUNT_SYNC', state: 'RUNNING', submittedAt: 'x', startedAt: 'x', finishedAt: null, failure: null
  })
})
afterEach(() => {
  scope.stop()
  vi.useRealTimers()
})

const open = (): SyncOperationsState => scope.run(() => useSyncOperations(api))!
const account = (sync: SyncOperationsState) => sync.operations.find((view) => view.key === 'ACCOUNT_SYNC')!

describe('follow', () => {
  it('tracks the given task through its status URL without posting a trigger', async () => {
    const sync = open()
    sync.follow('ACCOUNT_SYNC', 't 9')
    await vi.advanceTimersByTimeAsync(0)
    expect(api.submissions).toEqual([])
    expect(api.statusRequests).toEqual(['/api/sync/tasks/t%209'])
    expect(account(sync).isTracking).toBe(true)
    expect(account(sync).taskId).toBe('t 9')
  })

  it('does nothing while busy or for a task it already tracked', async () => {
    const sync = open()
    sync.follow('ACCOUNT_SYNC', 't9')
    sync.follow('ACCOUNT_SYNC', 'other')
    sync.follow('ACCOUNT_SYNC', 't9')
    await vi.advanceTimersByTimeAsync(0)
    expect(api.statusRequests).toHaveLength(1)
    expect(account(sync).taskId).toBe('t9')
  })

  it('does not follow the same finished task again', async () => {
    api.statusHandler = () => Promise.resolve({
      taskId: 't9', operation: 'ACCOUNT_SYNC', state: 'SUCCEEDED', submittedAt: 'x', startedAt: 'x', finishedAt: 'x', failure: null
    })
    const sync = open()
    sync.follow('ACCOUNT_SYNC', 't9')
    await vi.advanceTimersByTimeAsync(0)
    expect(account(sync).isBusy).toBe(false)
    sync.follow('ACCOUNT_SYNC', 't9')
    await vi.advanceTimersByTimeAsync(0)
    expect(api.statusRequests).toHaveLength(1)
  })
})

describe('waitUntilIdle', () => {
  it('resolves at once when idle, when the task ends, and at the bound otherwise', async () => {
    const sync = open()
    await waitUntilIdle(account(sync))
    sync.follow('ACCOUNT_SYNC', 't9')
    let done = false
    void waitUntilIdle(account(sync), 5_000).then(() => { done = true })
    await vi.advanceTimersByTimeAsync(4_000)
    expect(done).toBe(false)
    await vi.advanceTimersByTimeAsync(1_000)
    expect(done).toBe(true)
    account(sync).isTracking = false
  })
})
