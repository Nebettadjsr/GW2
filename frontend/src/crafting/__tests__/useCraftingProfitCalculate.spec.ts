import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { effectScope, type EffectScope } from 'vue'
import type { CraftingProfitResponse } from '@/api/types'
import { connection } from '@/api/accountSession'
import { choose } from '@/materials/__tests__/selectionFixture'
import { resetMaterialProtection, useMaterialProtection } from '@/materials/materialProtectionState'
import CraftingProfitScreen from '../CraftingProfitScreen.vue'
import { useCraftingProfit, type CraftingProfitState } from '../useCraftingProfit'
import { chooseScope } from './chooseScope'
import {
  FakeCraftingApi, clickCalculate, deferred, finalFreshness, profitResponse, profitableRow
} from './fixtures'

/**
 * Crafting Profit calculates on the Calculate button, never on each settings change
 * (STORY-WEB-482, host load). Driven through the composable and through the screen.
 */
const ports = { readTaskStatus: () => Promise.reject(new Error('unused')) }
const final = () => profitResponse([profitableRow], 'ALL', undefined, finalFreshness())

let scope: EffectScope
let api: FakeCraftingApi

beforeEach(() => {
  localStorage.clear()
  resetMaterialProtection()
  connection.accountId = 'aaaaaaaa-0000-0000-0000-000000000001'
  scope = effectScope()
  api = new FakeCraftingApi()
  api.profitHandler = () => Promise.resolve(final())
})

afterEach(() => {
  scope.stop()
  connection.accountId = null
  resetMaterialProtection()
  localStorage.clear()
})

async function opened(): Promise<CraftingProfitState> {
  const state = scope.run(() => useCraftingProfit(api, ports))!
  await state.open()
  await flushPromises()
  return state
}

describe('Calculate in the composable', () => {
  it('sendsNoRequestForThreeChangesAndExactlyOneCarryingAllOfThemOnCalculate', async () => {
    const state = await opened()
    expect(api.profitRequests).toHaveLength(1)

    state.applySettings({ ...state.settings.value!, allowBuying: true })
    state.applySettings({ ...state.settings.value!, maxBuyCopper: 25_000 })
    state.applySettings({ ...state.settings.value!, listingSell: false })
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)

    await state.calculate()
    expect(api.profitRequests).toHaveLength(2)
    expect(api.profitRequests[1]!.settings).toMatchObject({ allowBuying: true, maxBuyCopper: 25_000, listingSell: false })
  })

  it('enablesCalculateOnlyWhileTheFormDiffersFromTheLastCalculation', async () => {
    const state = await opened()
    expect(state.hasPendingChanges.value).toBe(false)

    const original = state.settings.value!
    state.applySettings({ ...original, allowBuying: true })
    expect(state.hasPendingChanges.value).toBe(true)

    state.applySettings({ ...original })
    expect(state.hasPendingChanges.value).toBe(false)

    state.applySettings({ ...original, allowBuying: true })
    await state.calculate()
    await flushPromises()
    expect(state.hasPendingChanges.value).toBe(false)
  })

  it('doesNothingOnCalculateWithoutPendingChanges', async () => {
    const state = await opened()
    await state.calculate()
    expect(api.profitRequests).toHaveLength(1)
  })

  it('changesTheScopeOnlyInTheFormUntilCalculate', async () => {
    const state = await opened()
    state.selectScope(state.scopeOptions.value[1]!.id)
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)
    expect(state.hasPendingChanges.value).toBe(true)
    await state.calculate()
    expect(api.profitRequests).toHaveLength(2)
  })

  it('keepsAScopeChosenWhileTheInitialCalculationRuns', async () => {
    const slow = deferred<CraftingProfitResponse>()
    api.profitHandler = () => slow.promise
    const state = scope.run(() => useCraftingProfit(api, ports))!
    const opening = state.open()
    await flushPromises()
    state.selectScope(state.scopeOptions.value[1]!.id)
    api.profitHandler = () => Promise.resolve(final())
    slow.resolve(final())
    await opening
    await flushPromises()
    expect(state.hasPendingChanges.value).toBe(true)
    expect(api.profitRequests).toHaveLength(1)

    await state.calculate()
    expect(api.profitRequests).toHaveLength(2)
    expect(api.profitRequests[1]!.scope).toEqual(expect.objectContaining({ kind: expect.any(String) }))
    expect(api.profitRequests[1]!.scope).not.toEqual(api.profitRequests[0]!.scope)
    expect(state.hasPendingChanges.value).toBe(false)
  })

  it('keepsAPendingEditWhenTheEchoOfAnEarlierRequestArrives', async () => {
    const state = await opened()
    const slow = deferred<CraftingProfitResponse>()
    api.profitHandler = () => slow.promise
    state.applySettings({ ...state.settings.value!, allowBuying: true })
    const running = state.calculate()
    state.applySettings({ ...state.settings.value!, allowBuying: true, maxBuyCopper: 777 })
    slow.resolve(profitResponse([profitableRow], 'ALL', undefined, finalFreshness()))
    await running
    await flushPromises()
    expect(state.settings.value!.maxBuyCopper).toBe(777)
    expect(state.appliedSettings.value!.maxBuyCopper).not.toBe(777)
    expect(state.hasPendingChanges.value).toBe(true)
  })

  it('includesPendingEditsInARefreshAndTurnsTheButtonOff', async () => {
    const state = await opened()
    state.applySettings({ ...state.settings.value!, allowBuying: true })
    await state.reload()
    expect(api.profitRequests.at(-1)!.settings?.allowBuying).toBe(true)
    expect(state.hasPendingChanges.value).toBe(false)
  })

  it('waitsForCalculateAfterASetAsideChange', async () => {
    const protection = useMaterialProtection()
    choose(protection, [3])
    const state = await opened()
    const before = api.profitRequests.length
    protection.setActivation(true)
    await flushPromises()
    expect(api.profitRequests).toHaveLength(before)
    expect(state.hasPendingChanges.value).toBe(true)
    await state.calculate()
    expect(api.profitRequests.at(-1)!.settings?.materialProtectionEnabled).toBe(true)
  })
})

describe('Calculate on the screen', () => {
  async function openScreen(): Promise<VueWrapper> {
    const wrapper = mount(CraftingProfitScreen, { props: { api, refreshApi: {} as never } })
    await flushPromises()
    return wrapper
  }
  const button = (w: VueWrapper) => w.find('[data-test="profit-calculate"]')
  const disabled = (w: VueWrapper) => (button(w).element as HTMLButtonElement).disabled

  it('sendsTheFirstRequestWithoutAClickAndKeepsTheButtonDisabled', async () => {
    const w = await openScreen()
    expect(api.profitRequests).toHaveLength(1)
    expect(disabled(w)).toBe(true)
  })

  it('threeChangesSendNothingAndOneClickSendsOneRequest', async () => {
    const w = await openScreen()
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await w.find('[data-test="setting-maxBuyGold"]').setValue(3)
    await w.find('[data-test="setting-maxBuyGold"]').trigger('change')
    await w.find('[data-test="setting-listingSell"]').setValue(false)
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)
    expect(disabled(w)).toBe(false)

    await clickCalculate(w)
    expect(api.profitRequests).toHaveLength(2)
    expect(api.profitRequests[1]!.settings).toMatchObject({ allowBuying: true, maxBuyCopper: 30_000 })
    expect(disabled(w)).toBe(true)
  })

  it('disablesTheButtonAgainWhenAChangeIsChangedBack', async () => {
    const w = await openScreen()
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await flushPromises()
    expect(disabled(w)).toBe(false)
    await w.find('[data-test="setting-allowBuying"]').setValue(false)
    await flushPromises()
    expect(disabled(w)).toBe(true)
  })

  it('theScopeSelectorWaitsForCalculate', async () => {
    const w = await openScreen()
    await chooseScope(w, 'scope-selector', 'DISCIPLINE|Chef')
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)
    await clickCalculate(w)
    expect(api.profitRequests).toHaveLength(2)
    expect(api.profitRequests[1]!.scope).toMatchObject({ kind: 'DISCIPLINE', discipline: 'Chef' })
  })

  it('theSetAsideCheckboxWaitsForCalculate', async () => {
    const protection = useMaterialProtection()
    choose(protection, [3])
    const w = await openScreen()
    await w.find('[data-test="protection-toggle"]').setValue(true)
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)
    await clickCalculate(w)
    expect(api.profitRequests).toHaveLength(2)
    expect(api.profitRequests[1]!.settings?.materialProtectionEnabled).toBe(true)
  })

  it('enterInMaxBuyTriggersOneRequestOnlyWhileTheButtonIsEnabled', async () => {
    const w = await openScreen()
    await w.find('[data-test="setting-maxBuyGold"]').trigger('keydown.enter')
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)

    const input = w.find('[data-test="setting-maxBuyGold"]')
    ;(input.element as HTMLInputElement).value = '5'
    await input.trigger('keydown.enter')
    await flushPromises()
    expect(api.profitRequests).toHaveLength(2)
    expect(api.profitRequests[1]!.settings?.maxBuyCopper).toBe(50_000)
  })

  it('doesNotAskForAnotherDetailWhileOnlyTheFormChanges', async () => {
    const w = await openScreen()
    await w.findAll('tbody tr')[0]!.trigger('click')
    await flushPromises()
    const detailRequests = api.resolutionRequests.length
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await flushPromises()
    expect(api.resolutionRequests).toHaveLength(detailRequests)
  })
})
