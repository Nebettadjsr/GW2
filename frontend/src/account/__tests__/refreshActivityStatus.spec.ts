import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, type EffectScope } from 'vue'
import { connection, resetAccountSession } from '@/api/accountSession'
import { craftingApi } from '@/api/craftingApi'
import { syncApi } from '@/api/syncApi'
import type { SyncTaskStatus } from '@/api/types'
import { useCraftingDiscovery, type DiscoveryRefreshPorts } from '@/crafting/useCraftingDiscovery'
import { useCraftingProfit, type ProfitRefreshPorts, type RecoveryAlarm } from '@/crafting/useCraftingProfit'
import { FakeCraftingApi, deferred, echoedDiscoveryResponse, profitResponse, profitableRow, provisionalFreshness, selectorOptions } from '@/crafting/__tests__/fixtures'
import { useAccountStatus } from '@/shell/accountStatus'
import type { SharedSyncOperations } from '@/sync/provideSyncOperations'
import { useAccountBootstrap } from '../useAccountBootstrap'
import { useAutomaticAccountRefresh } from '../useAutomaticAccountRefresh'
import { reactive } from 'vue'

/** The account icon follows each page-owned account refresh: running, failed, and gone after leaving. */
const idle = { operations: [] } as unknown as SharedSyncOperations
let scope: EffectScope
let icon: ReturnType<typeof useAccountStatus>

const task = (state: string): SyncTaskStatus =>
  ({ taskId: 't', operation: 'ACCOUNT_SYNC', state, submittedAt: 'x', startedAt: 'x', finishedAt: null,
    failure: state === 'FAILED' ? { error: 'BOOM', message: 'm' } : null }) as SyncTaskStatus
const accepted = { taskId: 't', operation: 'ACCOUNT_SYNC', statusUrl: '/api/sync/tasks/t', coversRequest: true }

beforeEach(() => {
  resetAccountSession()
  connection.phase = 'connected'
  scope = effectScope()
  icon = effectScope().run(() => useAccountStatus(idle))!
})
afterEach(() => { scope.stop(); vi.restoreAllMocks(); resetAccountSession() })

describe('Discovery account inputs', () => {
  const ports = (read: () => Promise<SyncTaskStatus>, started = deferred<typeof accepted>()): DiscoveryRefreshPorts => ({
    hasKey: () => true, startAccountRefresh: () => started.promise, readTaskStatus: read, sleep: async () => undefined
  })

  it('is running while refreshing, problem after a failure and current after leaving', async () => {
    const started = deferred<typeof accepted>()
    const state = scope.run(() => useCraftingDiscovery(new FakeCraftingApi(), ports(async () => task('FAILED'), started)))!
    await state.open()
    const running = state.refreshNow()
    expect(icon.status.value).toBe('running')
    started.resolve(accepted)
    await running
    expect(icon.status.value).toBe('problem')
    scope.stop()
    expect(icon.status.value).toBe('current')
  })

  it('returns to current when the refresh succeeds', async () => {
    const state = scope.run(() => useCraftingDiscovery(new FakeCraftingApi(), ports(async () => task('SUCCEEDED'), { promise: Promise.resolve(accepted) } as never)))!
    await state.open()
    await state.refreshNow()
    expect(icon.status.value).toBe('current')
  })
})

describe('Discovery automatic refresh and cached reads', () => {
  function keyedApi(): FakeCraftingApi {
    const api = new FakeCraftingApi()
    api.discoveryHandler = (request, i) => {
      const response = echoedDiscoveryResponse(request, [])
      return Promise.resolve(i === 0 ? { ...response, freshness: { status: 'STALE', refresh: 'CREDENTIAL_REQUIRED' } } : response)
    }
    return api
  }

  it('shows running, then problem when the automatic refresh fails', async () => {
    const started = deferred<typeof accepted>()
    const state = scope.run(() => useCraftingDiscovery(keyedApi(), {
      hasKey: () => true, startAccountRefresh: () => started.promise,
      readTaskStatus: async () => task('FAILED'), sleep: async () => undefined
    }))!
    const opening = state.open()
    await vi.waitFor(() => expect(icon.status.value).toBe('running'))
    started.resolve(accepted)
    await opening
    expect(icon.status.value).toBe('problem')
  })

  it('shows problem when the automatic refresh is not admitted', async () => {
    const state = scope.run(() => useCraftingDiscovery(keyedApi(), {
      hasKey: () => true, startAccountRefresh: () => Promise.reject(new Error('refused')),
      readTaskStatus: async () => task('SUCCEEDED'), sleep: async () => undefined
    }))!
    await state.open()
    expect(icon.status.value).toBe('problem')
  })

  it('stays red when an already-current Bank page is activated after a Discovery failure', async () => {
    vi.useFakeTimers()
    vi.spyOn(document, 'hidden', 'get').mockReturnValue(false)
    const discovery = scope.run(() => useCraftingDiscovery(keyedApi(), {
      hasKey: () => true, startAccountRefresh: () => Promise.reject(new Error('refused')),
      readTaskStatus: async () => task('SUCCEEDED'), sleep: async () => undefined
    }))!
    await discovery.open()
    expect(icon.status.value).toBe('problem')
    const operation = reactive({ key: 'BANK_SYNC', isBusy: false, status: null, submissionError: null, lookupError: null })
    const shared = { operations: [operation], trigger: vi.fn() } as unknown as SharedSyncOperations
    const bank = scope.run(() => useAutomaticAccountRefresh({
      operation: 'BANK_SYNC', load: async () => undefined, stale: () => false, timestamps: () => []
    }, shared))!
    await bank.run()
    expect(shared.trigger).not.toHaveBeenCalled()
    expect(icon.status.value).toBe('problem')
    vi.useRealTimers()
  })
})

describe('crafting bootstrap', () => {
  it('is running while syncing, problem on failure and current after leaving', async () => {
    vi.spyOn(craftingApi, 'loadSelectorOptions').mockResolvedValue({ ...selectorOptions, pending: true })
    const started = deferred<typeof accepted>()
    vi.spyOn(syncApi, 'startProfitDataRefresh').mockReturnValue(started.promise)
    vi.spyOn(syncApi, 'readTaskStatus').mockResolvedValue(task('FAILED'))
    const bootstrap = scope.run(() => useAccountBootstrap(async () => undefined))!
    const run = bootstrap.run()
    await vi.waitFor(() => expect(icon.status.value).toBe('running'))
    started.resolve(accepted)
    await run
    expect(icon.status.value).toBe('problem')
    scope.stop()
    expect(icon.status.value).toBe('current')
  })

  it('returns to current once ready', async () => {
    vi.spyOn(craftingApi, 'loadSelectorOptions').mockResolvedValue({ ...selectorOptions, pending: true })
    vi.spyOn(syncApi, 'startProfitDataRefresh').mockResolvedValue(accepted)
    vi.spyOn(syncApi, 'readTaskStatus').mockResolvedValue(task('SUCCEEDED'))
    await scope.run(() => useAccountBootstrap(async () => undefined))!.run()
    expect(icon.status.value).toBe('current')
  })
})

describe('Profit recovery', () => {
  const credentialFailure = {
    kind: 'ACCOUNT', taskId: null, taskStatusUrl: null, code: 'CREDENTIAL_REQUIRED', message: 'A key is needed', retryable: true
  }
  function profit(refresh: Partial<ProfitRefreshPorts>) {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse([profitableRow], 'ALL', undefined,
      provisionalFreshness({ outstandingWork: [], failures: [credentialFailure] })))
    const ports: ProfitRefreshPorts = {
      readTaskStatus: async () => task('SUCCEEDED'),
      now: () => 1_700_000_000_000,
      sleep: () => new Promise<void>(() => undefined),
      alarm: (): RecoveryAlarm => ({ expired: new Promise<void>(() => undefined), cancel: () => undefined }),
      ...refresh
    }
    return scope.run(() => useCraftingProfit(api, ports))!
  }

  it('is running during recovery, problem when it stops and current after leaving', async () => {
    const started = deferred<typeof accepted>()
    const state = profit({ hasKey: () => true, startAccountRefresh: () => started.promise })
    const opening = state.open()
    await vi.waitFor(() => expect(icon.status.value).toBe('running'))
    started.reject(new Error('refused'))
    await opening
    await flushPromises()
    expect(state.recoveryFailure.value).not.toBeNull()
    expect(icon.status.value).toBe('problem')
    scope.stop()
    expect(icon.status.value).toBe('current')
  })
})
