import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, type EffectScope } from 'vue'
import { ApiRequestError } from '@/api/http'
import type { CraftingDiscoveryResponse, SyncTaskAccepted, SyncTaskStatus } from '@/api/types'
import { DISCOVERY_REFRESH_MAX_POLLS, useCraftingDiscovery, type DiscoveryRefreshPorts } from '../useCraftingDiscovery'
import { FakeCraftingApi, deferred, echoedDiscoveryResponse, selectorOptions } from './fixtures'

/**
 * Discovery selection, keyed-refresh follow-up and stale-answer branches, with controlled promises
 * and sleeps. The messages asserted are the ones the person reads under the cached rows.
 */
let scope: EffectScope
let api: FakeCraftingApi
let ports: DiscoveryRefreshPorts
let parked: Array<() => void>

const needsKey = (request: Parameters<FakeCraftingApi['calculateDiscovery']>[0]): CraftingDiscoveryResponse =>
  ({ ...echoedDiscoveryResponse(request), freshness: { refresh: 'CREDENTIAL_REQUIRED' } }) as CraftingDiscoveryResponse
const accepted = (coversRequest?: boolean): SyncTaskAccepted => ({
  taskId: 't', operation: 'ACCOUNT_SYNC', statusUrl: '/api/sync/tasks/t', ...(coversRequest === undefined ? {} : { coversRequest })
})
const status = (state: string, failure: { error: string; message: string } | null = null): SyncTaskStatus =>
  ({ taskId: 't', operation: 'ACCOUNT_SYNC', state, submittedAt: 'x', startedAt: 'x', finishedAt: null, failure }) as SyncTaskStatus

beforeEach(() => {
  scope = effectScope()
  api = new FakeCraftingApi()
  parked = []
  ports = {
    hasKey: () => true,
    startAccountRefresh: async () => accepted(true),
    readTaskStatus: async () => status('SUCCEEDED'),
    sleep: () => new Promise<void>((resolve) => parked.push(resolve))
  }
})
afterEach(() => { scope.stop(); vi.useRealTimers() })

const open = (own: DiscoveryRefreshPorts | null = ports) => scope.run(() => useCraftingDiscovery(api, own))!

describe('selector and selection', () => {
  it('sends nothing and shows no result when the selector offers no character', async () => {
    api.selectorHandler = async () => ({ ...selectorOptions, characterOptions: [], characterOptionCount: 0 })
    const state = open()
    await state.open()
    expect(api.discoveryRequests).toHaveLength(0)
    expect(state.canCalculate.value).toBe(false)
    expect(state.selectedScopeId.value).toBeNull()
    expect(state.hasResult.value).toBe(false)
    expect(state.isLoading.value).toBe(false)
  })

  it('drops the selector answer and its failure once the owner is disposed', async () => {
    const options = deferred<typeof selectorOptions>()
    api.selectorHandler = () => options.promise
    const state = open()
    const pending = state.open()
    scope.stop()
    options.resolve(selectorOptions)
    await pending
    expect(state.scopeOptions.value).toEqual([])

    scope = effectScope()
    const failing = deferred<typeof selectorOptions>()
    api.selectorHandler = () => failing.promise
    const second = open()
    const pendingSecond = second.open()
    scope.stop()
    failing.reject(new Error('late'))
    await pendingSecond
    expect(second.selectorError.value).toBeNull()
  })

  it('shows a selector failure and sends no calculation', async () => {
    api.selectorHandler = () => Promise.reject(new ApiRequestError('down', 'BACKEND_UNREACHABLE', null))
    const state = open()
    await state.open()
    expect(state.selectorError.value).toBe('BACKEND_UNREACHABLE: down')
    expect(api.discoveryRequests).toHaveLength(0)
  })

  it('starts no request after disposal', async () => {
    const state = open()
    await state.open()
    scope.stop()
    await state.reload()
    expect(api.discoveryRequests).toHaveLength(1)
  })

  it('discards an older selection answer and failure that arrive after a newer one', async () => {
    const first = deferred<CraftingDiscoveryResponse>()
    const second = deferred<CraftingDiscoveryResponse>()
    const answers = [first, second]
    api.discoveryHandler = (_, index) => answers[index]!.promise
    const state = open()
    const older = state.open()
    await flushPromises()
    const newer = state.reload()
    await flushPromises()
    second.resolve(echoedDiscoveryResponse({ scope: { discipline: 'Weaponsmith', characterName: 'x', rating: 1 } }))
    await newer
    first.reject(new Error('older failure'))
    await older
    expect(state.requestError.value).toBeNull()
    expect(state.hasResult.value).toBe(true)
  })
})

describe('the keyed refresh behind cached rows', () => {
  beforeEach(() => {
    api.discoveryHandler = (request, index) => Promise.resolve(index === 0 ? needsKey(request) : echoedDiscoveryResponse(request))
  })

  it('shows the cached rows and says a key is needed when the page has no refresh ports', async () => {
    const state = open(null)
    await state.open()
    expect(state.hasResult.value).toBe(true)
    expect(state.refreshNotice.value).toContain('no GW2 API key is connected')
  })

  it('reports a failed refresh task by its backend code, or as unknown', async () => {
    ports.readTaskStatus = async () => status('FAILED', { error: 'SYNC_FAILED', message: 'x' })
    const state = open()
    await state.open()
    expect(state.refreshNotice.value).toContain('(SYNC_FAILED)')

    api.discoveryRequests.length = 0
    scope = effectScope()
    ports.readTaskStatus = async () => status('FAILED')
    const other = open()
    await other.open()
    expect(other.refreshNotice.value).toContain('(unknown)')
  })

  it('clears the result without a failure notice when the refreshed selector is empty', async () => {
    ports.startAccountRefresh = async () => {
      api.selectorHandler = async () => ({ ...selectorOptions, characterOptions: [], characterOptionCount: 0 })
      return accepted(true)
    }
    const state = open()
    await state.open()
    expect(state.rows.value).toEqual([])
    expect(state.hasResult.value).toBe(false)
    expect(state.effectiveScope.value).toBeNull()
    expect(state.refreshNotice.value).toBeNull()
    expect(state.refreshFailed.value).toBe(false)
    expect(state.requestError.value).toBeNull()
    expect(state.isLoading.value).toBe(false)
  })

  it('keeps the cached rows and reports the shared failed state on a PENDING post-refresh answer', async () => {
    api.discoveryHandler = (request, index) =>
      Promise.resolve(
        index === 0
          ? needsKey(request)
          : ({ ...echoedDiscoveryResponse(request), rows: null, freshness: { status: 'PENDING' } }) as unknown as CraftingDiscoveryResponse
      )
    const state = open()
    await state.open()
    expect(state.hasResult.value).toBe(true)
    expect(state.rows.value.length).toBeGreaterThan(0)
    expect(state.refreshNotice.value).toBe('Account data still needs a refresh. Reload to try again.')
    expect(state.refreshFailed.value).toBe(true)
    expect(state.requestError.value).toBeNull()
  })

  it('says the refresh is still needed when the recalculation reports it again', async () => {
    api.discoveryHandler = (request) => Promise.resolve(needsKey(request))
    const state = open()
    await state.open()
    expect(state.refreshNotice.value).toBe('Account data still needs a refresh. Reload to try again.')
    expect(api.discoveryRequests).toHaveLength(2)
  })

  it('stops after the bounded number of status reads', async () => {
    let reads = 0
    ports.readTaskStatus = async () => { reads += 1; return status('RUNNING') }
    ports.sleep = async () => undefined
    const state = open()
    await state.open()
    expect(reads).toBe(DISCOVERY_REFRESH_MAX_POLLS)
    expect(state.refreshNotice.value).toContain('did not finish in time')
  })

  it('reports a refresh that could not be completed, with the cause', async () => {
    ports.startAccountRefresh = () => Promise.reject(new Error('offline'))
    const state = open()
    await state.open()
    expect(state.refreshNotice.value).toContain('could not be completed right now')
    expect(state.refreshNotice.value).toContain('(offline)')
  })

  it('does not treat a refresh that joined a narrower task as started', async () => {
    ports.startAccountRefresh = async () => accepted(false)
    const state = open()
    await state.open()
    expect(state.refreshNotice.value).toContain('waiting behind another task')
    expect(api.discoveryRequests).toHaveLength(1)
  })

  it('keeps the default sleep on browser timers', async () => {
    vi.useFakeTimers()
    let reads = 0
    delete ports.sleep
    ports.readTaskStatus = async () => (reads++ === 0 ? status('RUNNING') : status('SUCCEEDED'))
    const state = open()
    const pending = state.open()
    await vi.advanceTimersByTimeAsync(999)
    expect(reads).toBe(1)
    await vi.advanceTimersByTimeAsync(1)
    await pending
    expect(reads).toBe(2)
    expect(state.refreshNotice.value).toBeNull()
  })

  it('ignores each step of a refresh whose selection was replaced meanwhile', async () => {
    for (const stage of ['start', 'status', 'recalculate', 'sleep'] as const) {
      scope = effectScope()
      api = new FakeCraftingApi()
      parked = []
      const gate = deferred<void>()
      const local: DiscoveryRefreshPorts = {
        hasKey: () => true,
        startAccountRefresh: async () => { if (stage === 'start') await gate.promise; return accepted(true) },
        readTaskStatus: async () => {
          if (stage === 'status') await gate.promise
          return stage === 'sleep' ? status('RUNNING') : status('SUCCEEDED')
        },
        sleep: async () => { if (stage === 'sleep') await gate.promise }
      }
      api.discoveryHandler = async (request, index) => {
        if (stage === 'recalculate' && index === 1) await gate.promise
        return index === 0 ? needsKey(request) : echoedDiscoveryResponse(request)
      }
      const state = scope.run(() => useCraftingDiscovery(api, local))!
      const pending = state.open()
      await flushPromises()
      const requestsBefore = api.discoveryRequests.length
      api.discoveryHandler = async (request) => echoedDiscoveryResponse(request)
      await state.reload()
      const requestsAfterReload = api.discoveryRequests.length
      gate.resolve()
      await pending
      await flushPromises()
      expect(state.refreshNotice.value, stage).toBeNull()
      expect(api.discoveryRequests.length, stage).toBe(requestsAfterReload)
      expect(requestsAfterReload, stage).toBeGreaterThanOrEqual(requestsBefore)
      scope.stop()
    }
  })
})

describe('refreshNow (the Refresh button)', () => {
  it('with a key runs the account refresh and asks for the calculation once more, regardless of freshness', async () => {
    const start = vi.fn(async () => accepted(true))
    const read = vi.fn(async () => status('SUCCEEDED'))
    const state = open({ ...ports, startAccountRefresh: start, readTaskStatus: read })
    await state.open()
    expect(api.discoveryRequests).toHaveLength(1)
    const running = state.refreshNow()
    expect(state.isRefreshing.value).toBe(true)
    expect(state.isLoading.value).toBe(false)
    await running
    expect(start).toHaveBeenCalledTimes(1)
    expect(read).toHaveBeenCalledTimes(1)
    expect(api.discoveryRequests).toHaveLength(2)
    expect(state.isRefreshing.value).toBe(false)
    expect(state.refreshFailed.value).toBe(false)
    expect(state.refreshNotice.value).toBeNull()
  })

  it('without a key skips the account refresh, still calculates and shows the connect-a-key notice', async () => {
    const start = vi.fn(async () => accepted(true))
    const state = open({ ...ports, hasKey: () => false, startAccountRefresh: start })
    await state.open()
    await state.refreshNow()
    expect(start).not.toHaveBeenCalled()
    expect(api.discoveryRequests).toHaveLength(2)
    expect(state.refreshNotice.value).toContain('no GW2 API key is connected')
    expect(state.isRefreshing.value).toBe(false)
  })

  it('reports a failed task, a task that never finishes and a queued refresh as not refreshed', async () => {
    const failed = open({ ...ports, readTaskStatus: async () => status('FAILED', { error: 'BOOM', message: 'm' }) })
    await failed.open()
    await failed.refreshNow()
    expect(failed.refreshNotice.value).toContain('The account refresh failed (BOOM)')
    expect(failed.refreshFailed.value).toBe(true)
    expect(failed.hasResult.value).toBe(true)

    const queued = open({ ...ports, startAccountRefresh: async () => accepted(false) })
    await queued.open()
    await queued.refreshNow()
    expect(queued.refreshNotice.value).toContain('waiting behind another task')
    expect(queued.refreshFailed.value).toBe(true)

    const slow = open({ ...ports, readTaskStatus: async () => status('RUNNING'), sleep: async () => undefined })
    await slow.open()
    await slow.refreshNow()
    expect(slow.refreshNotice.value).toContain('did not finish in time')
    expect(slow.refreshFailed.value).toBe(true)
    expect(slow.isRefreshing.value).toBe(false)
  })

  it('ends the follow-up when a newer selection supersedes it', async () => {
    const state = open()
    await state.open()
    const running = state.refreshNow()
    await flushPromises()
    await state.selectScope('Chef|400|Sat Anat')
    await running
    expect(state.isRefreshing.value).toBe(false)
    expect(state.isLoading.value).toBe(false)
    expect(state.refreshFailed.value).toBe(false)
  })

  it('clears an earlier refresh failure once a newer calculation starts', async () => {
    const state = open({ ...ports, readTaskStatus: async () => status('FAILED', { error: 'BOOM', message: 'm' }) })
    await state.open()
    await state.refreshNow()
    expect(state.refreshFailed.value).toBe(true)
    await state.selectScope('Chef|400|Sat Anat')
    expect(state.refreshFailed.value).toBe(false)
    expect(state.refreshNotice.value).toBeNull()
  })

  it('runs the account refresh with a key although the selector offered no character yet', async () => {
    api.selectorHandler = async () => ({ ...selectorOptions, characterOptions: [], characterOptionCount: 0 })
    const started = vi.fn(ports.startAccountRefresh)
    const state = open({ ...ports, startAccountRefresh: started })
    await state.open()
    api.selectorHandler = async () => selectorOptions
    await state.refreshNow()
    expect(started).toHaveBeenCalledTimes(1)
    expect(state.canCalculate.value).toBe(true)
    expect(api.discoveryRequests).toHaveLength(1)
    expect(state.hasResult.value).toBe(true)
    expect(state.isRefreshing.value).toBe(false)
  })

  it('keeps the refresh notice when the account refresh fails and still no character exists', async () => {
    api.selectorHandler = async () => ({ ...selectorOptions, characterOptions: [], characterOptionCount: 0 })
    const state = open({ ...ports, readTaskStatus: async () => status('FAILED', { error: 'BOOM', message: 'm' }) })
    await state.open()
    await state.refreshNow()
    expect(api.discoveryRequests).toHaveLength(0)
    expect(state.refreshNotice.value).toContain('failed')
    expect(state.refreshFailed.value).toBe(true)
    expect(state.isRefreshing.value).toBe(false)
  })

  it('runs no account refresh without a key and shows the notice when no character exists', async () => {
    api.selectorHandler = async () => ({ ...selectorOptions, characterOptions: [], characterOptionCount: 0 })
    const started = vi.fn(ports.startAccountRefresh)
    const state = open({ ...ports, hasKey: () => false, startAccountRefresh: started })
    await state.open()
    await state.refreshNow()
    expect(started).not.toHaveBeenCalled()
    expect(api.discoveryRequests).toHaveLength(0)
    expect(state.refreshNotice.value).toContain('no GW2 API key')
    expect(state.isRefreshing.value).toBe(false)
  })

  it('reloads the scope options after a successful account refresh, not before it, when they loaded fine', async () => {
    const order: string[] = []
    const state = open({ ...ports, startAccountRefresh: async () => { order.push('refresh'); return accepted(true) } })
    await state.open()
    api.selectorHandler = async () => { order.push('options'); return selectorOptions }
    await state.refreshNow()
    expect(order).toEqual(['refresh', 'options'])
    api.selectorHandler = () => Promise.reject(new ApiRequestError('down', 'BACKEND_UNREACHABLE', null))
    await state.reload()
    expect(state.selectorError.value).not.toBeNull()
    api.selectorHandler = async () => selectorOptions
    await state.refreshNow()
    expect(state.selectorError.value).toBeNull()
  })

  it('falls back to a still offered scope when the refreshed options no longer contain the selected one', async () => {
    const state = open()
    await state.open()
    const before = state.selectedScopeId.value
    api.selectorHandler = async () => ({
      ...selectorOptions,
      characterOptions: selectorOptions.characterOptions.slice(1),
      characterOptionCount: selectorOptions.characterOptions.length - 1
    })
    await state.refreshNow()
    expect(state.scopeOptions.value.some((option) => option.id === before)).toBe(false)
    expect(state.selectedScopeId.value).toBe(state.scopeOptions.value[0]?.id)
    expect(api.discoveryRequests.at(-1)?.scope).toEqual(state.scopeOptions.value[0]?.request)
  })

  it.each([true, false])('keeps the last rows and marks the refresh failed when the calculation fails (key %s)', async (key) => {
    const state = open({ ...ports, hasKey: () => key })
    await state.open()
    const kept = state.rows.value
    api.discoveryHandler = () => Promise.reject(new ApiRequestError('down', 'BACKEND_UNREACHABLE', null))
    await state.refreshNow()
    expect(state.rows.value).toBe(kept)
    expect(state.hasResult.value).toBe(true)
    expect(state.refreshFailed.value).toBe(true)
    expect(state.isRefreshing.value).toBe(false)
  })
})

describe('refreshNow state table', () => {
  const down = () => Promise.reject(new ApiRequestError('down', 'BACKEND_UNREACHABLE', null))
  const empty = async () => ({ ...selectorOptions, characterOptions: [], characterOptionCount: 0 })
  interface Row {
    name: string
    key: boolean
    emptyScope?: boolean
    start?: () => Promise<SyncTaskAccepted>
    read?: () => Promise<SyncTaskStatus>
    reloadFails?: boolean
    calcFails?: boolean
    // expected
    rows: 'kept' | 'empty'
    hasResult: boolean
    failed: boolean
    notice: string | null
    calcs: number // calculation requests after the initial open
  }
  const rowsTable: Row[] = [
    { name: 'no key, scope present, calculation ok', key: false, rows: 'kept', hasResult: true, failed: false, notice: 'no GW2 API key', calcs: 1 },
    { name: 'no key, scope present, calculation fails', key: false, calcFails: true, rows: 'kept', hasResult: true, failed: true, notice: null, calcs: 1 },
    { name: 'no key, empty scope', key: false, emptyScope: true, rows: 'empty', hasResult: false, failed: false, notice: 'no GW2 API key', calcs: 0 },
    { name: 'key, empty scope, refresh succeeds, scope appears', key: true, emptyScope: true, rows: 'kept', hasResult: true, failed: false, notice: null, calcs: 1 },
    { name: 'key, scope, refresh queued', key: true, start: async () => accepted(false), rows: 'kept', hasResult: true, failed: true, notice: 'waiting behind another task', calcs: 0 },
    { name: 'key, scope, refresh start rejects', key: true, start: down, rows: 'kept', hasResult: true, failed: true, notice: 'could not be completed', calcs: 0 },
    { name: 'key, scope, task failed', key: true, read: async () => status('FAILED', { error: 'BOOM', message: 'm' }), rows: 'kept', hasResult: true, failed: true, notice: 'failed (BOOM)', calcs: 0 },
    { name: 'key, scope, task times out', key: true, read: async () => status('RUNNING'), rows: 'kept', hasResult: true, failed: true, notice: 'did not finish in time', calcs: 0 },
    { name: 'key, scope, succeeded, reload fails', key: true, reloadFails: true, rows: 'kept', hasResult: true, failed: true, notice: 'could not be reloaded', calcs: 0 },
    { name: 'key, scope, succeeded, calculation fails', key: true, calcFails: true, rows: 'kept', hasResult: true, failed: true, notice: 'could not be completed', calcs: 1 },
    { name: 'key, scope, succeeded, everything ok', key: true, rows: 'kept', hasResult: true, failed: false, notice: null, calcs: 1 }
  ]

  it.each(rowsTable)('$name', async (row) => {
    const state = open({
      ...ports,
      hasKey: () => row.key,
      sleep: async () => undefined,
      ...(row.start ? { startAccountRefresh: row.start } : {}),
      ...(row.read ? { readTaskStatus: row.read } : {})
    })
    await state.open()
    const kept = state.rows.value
    expect(kept.length).toBeGreaterThan(0)
    const opened = api.discoveryRequests.length
    if (row.emptyScope) {
      api.selectorHandler = empty
      await state.reload()
      expect(state.hasResult.value).toBe(false)
      api.selectorHandler = async () => selectorOptions
      if (!row.key || row.read || row.start) api.selectorHandler = empty
    }
    const before = api.discoveryRequests.length
    if (row.reloadFails) api.selectorHandler = down
    if (row.calcFails) api.discoveryHandler = down
    await state.refreshNow()
    expect(api.discoveryRequests.length - before).toBe(row.calcs)
    expect(state.isRefreshing.value).toBe(false)
    expect(state.isLoading.value).toBe(false)
    expect(state.hasResult.value).toBe(row.hasResult)
    expect(state.refreshFailed.value).toBe(row.failed)
    if (row.notice === null) expect(state.refreshNotice.value).toBeNull()
    else expect(state.refreshNotice.value).toContain(row.notice)
    if (row.rows === 'kept') expect(state.rows.value.length).toBeGreaterThan(0)
    else expect(state.rows.value).toEqual([])
    expect(opened).toBe(1)
  })

  it('keeps the selected character and discipline when only its rating changes, adopting the new rating', async () => {
    const state = open()
    await state.open()
    await state.selectScope(state.scopeOptions.value[1]!.id)
    api.selectorHandler = async () => ({
      ...selectorOptions,
      characterOptions: selectorOptions.characterOptions.map((o) => (o.discipline === 'Chef' ? { ...o, rating: 425 } : o))
    })
    await state.refreshNow()
    expect(state.selectedScopeId.value).toBe('Chef|425|Sat Anat')
    expect(api.discoveryRequests.at(-1)?.scope).toEqual({ discipline: 'Chef', characterName: 'Sat Anat', rating: 425 })
  })

  it('does not calculate a scope the refresh removed; the refresh stays a success and the rows clear', async () => {
    const state = open()
    await state.open()
    const before = api.discoveryRequests.length
    api.selectorHandler = empty
    await state.refreshNow()
    expect(api.discoveryRequests.length).toBe(before)
    expect(state.refreshFailed.value).toBe(false)
    expect(state.refreshNotice.value).toBeNull()
    expect(state.hasResult.value).toBe(false)
    expect(state.rows.value).toEqual([])
  })

  it.each([true, false])('keeps the saved rows and reports an incomplete refresh on a PENDING answer (key %s)', async (key) => {
    const state = open({ ...ports, hasKey: () => key })
    await state.open()
    const kept = state.rows.value
    api.discoveryHandler = async (request) =>
      ({ ...echoedDiscoveryResponse(request), rows: null, freshness: { status: 'PENDING' } }) as unknown as CraftingDiscoveryResponse
    await state.refreshNow()
    expect(state.rows.value).toBe(kept)
    expect(state.hasResult.value).toBe(true)
    expect(state.refreshFailed.value).toBe(true)
    expect(state.refreshNotice.value).toContain('still needs a refresh')
    expect(state.requestError.value).toBeNull()
  })

  it('does not recalculate with the stale scope when the options cannot be reloaded', async () => {
    const state = open()
    await state.open()
    const kept = state.rows.value
    const id = state.selectedScopeId.value
    api.selectorHandler = down
    await state.refreshNow()
    expect(api.discoveryRequests).toHaveLength(1)
    expect(state.rows.value).toBe(kept)
    expect(state.selectedScopeId.value).toBe(id)
    expect(state.selectorError.value).not.toBeNull()
  })

  it('lets a newer open() during the option reload win over the refresh', async () => {
    const state = open()
    await state.open()
    const gate = deferred<typeof selectorOptions>()
    api.selectorHandler = () => gate.promise
    const running = state.refreshNow()
    await flushPromises()
    api.selectorHandler = async () => selectorOptions
    await state.open()
    gate.resolve(selectorOptions)
    await running
    expect(state.isRefreshing.value).toBe(false)
    expect(state.refreshFailed.value).toBe(false)
    expect(state.hasResult.value).toBe(true)
  })
})
