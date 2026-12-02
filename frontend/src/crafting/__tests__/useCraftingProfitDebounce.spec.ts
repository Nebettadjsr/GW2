import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, effectScope, h, KeepAlive, nextTick, ref, type EffectScope } from 'vue'
import type { CraftingProfitResponse, EffectiveSettings } from '@/api/types'
import { SETTINGS_DEBOUNCE_MS, useCraftingProfit, type CraftingProfitState } from '../useCraftingProfit'
import { FakeCraftingApi, finalFreshness, profitResponse, profitableRow, provisionalFreshness } from './fixtures'

/**
 * Settings changes are applied after a short pause and every superseded calculation is aborted on
 * the wire (STORY-PERF-417). Driven through the composable with fake timers.
 */
const ports = { readTaskStatus: () => Promise.reject(new Error('unused')) }
const final = () => profitResponse([profitableRow], 'ALL', undefined, finalFreshness())

let scope: EffectScope
let api: FakeCraftingApi
let base: EffectiveSettings

beforeEach(() => {
  vi.useFakeTimers()
  scope = effectScope()
  api = new FakeCraftingApi()
  api.profitHandler = () => Promise.resolve(final())
})

afterEach(() => {
  scope.stop()
  vi.useRealTimers()
})

async function opened(): Promise<CraftingProfitState> {
  const state = scope.run(() => useCraftingProfit(api, ports))!
  await state.open()
  await flushPromises()
  base = state.settings.value!
  return state
}

/** A handler whose answers stay pending but reject like fetch does once their signal aborts. */
function hangUntilAborted(pending: Array<(r: CraftingProfitResponse) => void>): void {
  api.profitHandler = (_request, index) =>
    new Promise<CraftingProfitResponse>((resolve, reject) => {
      pending.push(resolve)
      api.profitSignals[index]?.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')))
    })
}

describe('debounced settings', () => {
  it('sendsExactlyOneRequestWithTheFinalSettingsForABurstOfChanges', async () => {
    const state = await opened()
    const before = api.profitRequests.length

    void state.applySettings({ ...base, maxBuyCopper: 1 })
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS - 100)
    void state.applySettings({ ...base, maxBuyCopper: 12 })
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS - 100)
    void state.applySettings({ ...base, maxBuyCopper: 123, allowBuying: true })
    expect(api.profitRequests).toHaveLength(before)

    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS)
    expect(api.profitRequests).toHaveLength(before + 1)
    expect(api.profitRequests.at(-1)?.settings).toMatchObject({ maxBuyCopper: 123, allowBuying: true })
  })

  it('aSingleChangeStillCalculatesAfterThePauseWithoutFurtherInput', async () => {
    const state = await opened()
    const before = api.profitRequests.length
    void state.applySettings({ ...base, allowBuying: true })
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS)
    expect(api.profitRequests).toHaveLength(before + 1)
  })

  it('showsTheLoadingStateWhileAChangeWaits', async () => {
    const state = await opened()
    expect(state.isLoading.value).toBe(false)
    void state.applySettings({ ...base, allowBuying: true })
    expect(state.isLoading.value).toBe(true)
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS)
    await flushPromises()
    expect(state.isLoading.value).toBe(false)
  })
})

describe('aborting superseded requests', () => {
  it('abortsTheRunningRequestWhenNewSettingsSupersedeItAndShowsNoError', async () => {
    const state = await opened()
    const pending: Array<(r: CraftingProfitResponse) => void> = []
    hangUntilAborted(pending)
    const first = api.profitRequests.length
    void state.applySettings({ ...base, allowBuying: true })
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS)
    expect(api.profitSignals[first]?.aborted).toBe(false)

    void state.applySettings({ ...base, allowBuying: true, useOwnMats: false })
    expect(api.profitSignals[first]?.aborted).toBe(true)
    await flushPromises()
    expect(state.requestError.value).toBeNull()
    expect(state.isLoading.value).toBe(true) // the waiting change, not the aborted request

    api.profitHandler = () => Promise.resolve(final())
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS)
    await flushPromises()
    expect(state.isLoading.value).toBe(false)
    expect(state.requestError.value).toBeNull()
    expect(state.hasResult.value).toBe(true)
  })

  it('abortsOnDisposeLeavingNoErrorAndNoLoadingStateOnReturn', async () => {
    const state = await opened()
    hangUntilAborted([])
    const index = api.profitRequests.length
    void state.reload()
    await flushPromises()
    scope.stop()
    expect(api.profitSignals[index]?.aborted).toBe(true)
    await flushPromises()
    expect(state.requestError.value).toBeNull()
  })

  it('abortsAWaitingChangeOnDisposeSoNoRequestIsSent', async () => {
    const state = await opened()
    const before = api.profitRequests.length
    void state.applySettings({ ...base, allowBuying: true })
    scope.stop()
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS * 2)
    expect(api.profitRequests).toHaveLength(before)
  })

  it('abortsAnEarlierRequestWhenAReloadSupersedesIt', async () => {
    const state = await opened()
    hangUntilAborted([])
    const index = api.profitRequests.length
    void state.reload()
    await flushPromises()
    void state.reload()
    await flushPromises()
    expect(api.profitSignals[index]?.aborted).toBe(true)
    expect(api.profitSignals[index + 1]?.aborted).toBe(false)
    expect(state.requestError.value).toBeNull()
  })

  it('abortsOnDeactivateAndLeavesNoLoadingState', async () => {
    let state: CraftingProfitState | null = null
    const shown = ref(true)
    const Host = defineComponent({
      setup() {
        state = useCraftingProfit(api, ports)
        return () => h('div')
      }
    })
    const Outer = defineComponent({
      setup: () => () => h(KeepAlive, null, { default: () => (shown.value ? h(Host) : null) })
    })
    const wrapper = mount(Outer)
    await state!.open()
    await flushPromises()
    hangUntilAborted([])
    const index = api.profitRequests.length
    void state!.reload()
    await flushPromises()
    expect(state!.isLoading.value).toBe(true)

    shown.value = false
    await nextTick()
    expect(api.profitSignals[index]?.aborted).toBe(true)
    await flushPromises()
    expect(state!.isLoading.value).toBe(false)
    expect(state!.requestError.value).toBeNull()
    wrapper.unmount()
  })
})

describe('a failed recovery followed by a waiting change', () => {
  it('clearsTheFailureAndLetsARefreshInsideThePauseSettleLoadingWithResultsShown', async () => {
    const credentialFailure = {
      kind: 'ACCOUNT', taskId: null, taskStatusUrl: null, code: 'CREDENTIAL_REQUIRED', message: 'A key is needed', retryable: true
    }
    api.profitHandler = () =>
      Promise.resolve(
        profitResponse([profitableRow], 'ALL', undefined, provisionalFreshness({ outstandingWork: [], failures: [credentialFailure] }))
      )
    const state = await opened()
    expect(state.recoveryFailure.value).not.toBeNull()

    void state.applySettings({ ...base, allowBuying: true })
    expect(state.isLoading.value).toBe(true)
    expect(state.recoveryFailure.value).toBeNull()

    api.profitHandler = () => Promise.resolve(final())
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS - 100)
    const before = api.profitRequests.length
    void state.retryRefresh()
    await vi.advanceTimersByTimeAsync(SETTINGS_DEBOUNCE_MS * 2)
    await flushPromises()

    expect(api.profitRequests).toHaveLength(before + 1)
    expect(state.isLoading.value).toBe(false)
    expect(state.requestError.value).toBeNull()
    expect(state.hasResult.value).toBe(true)
    expect(state.recoveryFailure.value).toBeNull()
  })
})
