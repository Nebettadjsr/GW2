import { defineComponent, h, KeepAlive, ref } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import type { SyncApi } from '@/api/syncApi'
import { requestProfitSearch, pendingProfitSearch } from '@/materials/profitSearchIntent'
import { resetMaterialProtection, useMaterialProtection } from '@/materials/materialProtectionState'
import { chooseScope } from './chooseScope'
import CraftingProfitScreen from '../CraftingProfitScreen.vue'
import { FakeCraftingApi, deferred, selectorOptions, allRows, notAllowedRow, priceUnavailableRow, profitResponse, profitableRow, clickCalculate } from './fixtures'

const syncApi = {} as SyncApi
const ACCOUNT = 'acc-1'
const KEPT_KEY = 'gw2.materialProtection.v1.' + ACCOUNT
const KEPT_VALUE = JSON.stringify({ version: 1, enabled: false, protectedItemIds: [19721] })
let wrapper: VueWrapper | null = null

async function openScreen(api: FakeCraftingApi): Promise<VueWrapper> {
  wrapper = mount(CraftingProfitScreen, { props: { api, refreshApi: syncApi } })
  await flushPromises()
  return wrapper
}
const checked = (w: VueWrapper, name: string) => (w.find(`[data-test="${name}"]`).element as HTMLInputElement).checked

beforeEach(() => {
  localStorage.clear()
  pendingProfitSearch.value = null
  resetMaterialProtection()
  useMaterialProtection().state.accountId = ACCOUNT
  localStorage.setItem(KEPT_KEY, KEPT_VALUE)
})
afterEach(() => { wrapper?.unmount(); wrapper = null; pendingProfitSearch.value = null; resetMaterialProtection() })

describe('Crafting Profit arriving from a right-click', () => {
  it('resetsSettingsAndDisplayFiltersRunsOneDefaultCalculationAndFillsTheSearch', async () => {
    const api = new FakeCraftingApi()
    const w = await openScreen(api)
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await clickCalculate(w)
    await w.find('[data-test="filter-zero-craftable"]').setValue(false)
    await w.find('[data-test="filter-non-positive-profit"]').setValue(false)
    const before = api.profitRequests.length
    expect(api.profitRequests.at(-1)?.settings?.allowBuying).toBe(true)

    requestProfitSearch(ACCOUNT, 'Iron Ore')
    await flushPromises()

    expect(api.profitRequests).toHaveLength(before + 1)
    const request = api.profitRequests.at(-1)!
    expect(request.settings).toBeUndefined()
    expect(checked(w, 'filter-zero-craftable')).toBe(true)
    expect(checked(w, 'filter-not-allowed')).toBe(true)
    expect(checked(w, 'filter-non-positive-profit')).toBe(true)
    expect((w.find('[data-test="search"]').element as HTMLInputElement).value).toBe('Iron Ore')
    expect(checked(w, 'setting-allowBuying')).toBe(false)
    expect(pendingProfitSearch.value).toBeNull()
  })

  it('requestsTheDefaultCalculationWhenOnlyTheFormIsBackAtTheDefaultScope', async () => {
    const api = new FakeCraftingApi()
    const w = await openScreen(api)
    await chooseScope(w, 'scope-selector', 'DISCIPLINE|Chef')
    await clickCalculate(w)
    const afterChef = api.profitRequests.length
    expect(api.profitRequests.at(-1)?.scope).toEqual({ kind: 'DISCIPLINE', discipline: 'Chef' })
    await chooseScope(w, 'scope-selector', 'ALL') // back to All without Calculate

    requestProfitSearch(ACCOUNT, 'Iron Ore')
    await flushPromises()

    expect(api.profitRequests).toHaveLength(afterChef + 1)
    expect(api.profitRequests.at(-1)?.scope).toEqual({ kind: 'ALL' })
    expect((w.find('[data-test="profit-calculate"]').element as HTMLButtonElement).disabled).toBe(true)
  })

  it('leavesKeptItemsUntouched', async () => {
    const api = new FakeCraftingApi()
    await openScreen(api)
    requestProfitSearch(ACCOUNT, 'Iron Ore')
    await flushPromises()
    expect(localStorage.getItem(KEPT_KEY)).toBe(KEPT_VALUE)
    expect(useMaterialProtection().state.accountId).toBe(ACCOUNT)
  })

  it('sendsNoRequestWithOldSettingsWhenTheIntentIsPendingBeforeTheFirstOpen', async () => {
    requestProfitSearch(ACCOUNT, 'Iron Ore')
    const api = new FakeCraftingApi()
    const w = await openScreen(api)
    expect(api.profitRequests).toEqual([{}])
    expect((w.find('[data-test="search"]').element as HTMLInputElement).value).toBe('Iron Ore')
  })

  it('keepsTheChoicesWhenOpenedWithoutTheIntent', async () => {
    const api = new FakeCraftingApi()
    const w = await openScreen(api)
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await w.find('[data-test="filter-zero-craftable"]').setValue(false)
    await flushPromises()
    const before = api.profitRequests.length
    await w.vm.$nextTick()
    expect(api.profitRequests).toHaveLength(before)
    expect(checked(w, 'filter-zero-craftable')).toBe(false)
    expect(checked(w, 'setting-allowBuying')).toBe(true)
  })
})

describe('Crafting Profit right-click arrival after leaving the page', () => {
  async function mountShell(api: FakeCraftingApi) {
    useMaterialProtection().state.status = 'ready' // verified account, so kept-item edits change the request context
    useMaterialProtection().setActivation(true)
    const Shell = defineComponent({
      setup() {
        const open = ref(true)
        return () => [
          h('button', { 'data-test': 'toggle', onClick: () => (open.value = !open.value) }, 'toggle'),
          h(KeepAlive, null, { default: () => (open.value ? h(CraftingProfitScreen, { api, refreshApi: syncApi }) : null) })
        ]
      }
    })
    wrapper = mount(Shell)
    await flushPromises()
    return wrapper
  }

  it('runsOneDefaultCalculationWhenKeptItemsChangedWhileAway', async () => {
    const api = new FakeCraftingApi()
    const w = await mountShell(api)
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await clickCalculate(w)
    await w.find('[data-test="toggle"]').trigger('click')
    await flushPromises()
    useMaterialProtection().togglePending(19721, 'bank') // kept-item change while the page is inactive
    await flushPromises()
    const before = api.profitRequests.length
    const selector = deferred<typeof selectorOptions>()
    api.selectorHandler = () => selector.promise
    requestProfitSearch(ACCOUNT, 'Iron Ore')
    await w.find('[data-test="toggle"]').trigger('click')
    await flushPromises()
    selector.resolve(selectorOptions)
    await flushPromises()
    expect(api.profitRequests).toHaveLength(before + 1)
    expect(api.profitRequests.at(-1)?.settings?.allowBuying).not.toBe(true)
  })

  it('runsOneDefaultCalculationWhenACalculationWasInterruptedWhileAway', async () => {
    const api = new FakeCraftingApi()
    const w = await mountShell(api)
    const pending = deferred<ReturnType<typeof profitResponse>>()
    api.profitHandler = () => pending.promise
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await clickCalculate(w) // reason: STORY-WEB-482 Calculate button starts the calculation that leaving interrupts
    await w.find('[data-test="toggle"]').trigger('click')
    await flushPromises()
    api.profitHandler = () => Promise.resolve(profitResponse([profitableRow]))
    const before = api.profitRequests.length
    const selector = deferred<typeof selectorOptions>()
    api.selectorHandler = () => selector.promise
    requestProfitSearch(ACCOUNT, 'Iron Ore')
    await w.find('[data-test="toggle"]').trigger('click')
    await flushPromises()
    selector.resolve(selectorOptions)
    await flushPromises()
    expect(api.profitRequests).toHaveLength(before + 1)
    expect(api.profitRequests.at(-1)?.settings).toBeUndefined()
  })

  it('doesNotCalculateWhenTheSettingsAlreadyAreTheDefaults', async () => {
    const api = new FakeCraftingApi()
    const w = await openScreen(api)
    const before = api.profitRequests.length
    requestProfitSearch(ACCOUNT, 'Iron Ore')
    await flushPromises()
    expect(api.profitRequests).toHaveLength(before)
    expect((w.find('[data-test="search"]').element as HTMLInputElement).value).toBe('Iron Ore')
  })

  it('doesNotCalculateOffscreenWhenTheSelectorResolvesAfterLeavingAndCalculatesOnceOnReturn', async () => {
    const api = new FakeCraftingApi()
    const w = await mountShell(api)
    await w.find('[data-test="setting-allowBuying"]').setValue(true)
    await clickCalculate(w)
    const before = api.profitRequests.length
    const selector = deferred<typeof selectorOptions>()
    api.selectorHandler = () => selector.promise
    requestProfitSearch(ACCOUNT, 'Iron Ore')
    await w.find('[data-test="toggle"]').trigger('click') // leave while the selector read is pending
    await flushPromises()
    selector.resolve(selectorOptions)
    await flushPromises()
    expect(api.profitRequests).toHaveLength(before)
    api.selectorHandler = () => Promise.resolve(selectorOptions)
    await w.find('[data-test="toggle"]').trigger('click')
    await flushPromises()
    expect(api.profitRequests).toHaveLength(before + 1)
    expect(api.profitRequests.at(-1)?.settings).toBeUndefined()
  })
})

describe('Crafting Profit "hidden by filters"', () => {
  it('showsTheCountOnlyWhileAFilterHidesASearchedRowAndShowThemSwitchesOffOnlyThoseFilters', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse([profitableRow, notAllowedRow, priceUnavailableRow]))
    const w = await openScreen(api)
    const line = () => w.find('[data-test="hidden-by-filters"]')
    expect(line().exists()).toBe(true)
    const hidden = Number(line().text().match(/^(\d+) hidden by filters/)?.[1])
    expect(hidden).toBeGreaterThan(0)
    expect(w.findAll('[data-test="profit-row"]')).toHaveLength(3 - hidden)

    // A search that matches only the visible row hides nothing: the line is gone.
    await w.find('[data-test="search"]').setValue(profitableRow.outputName ?? '')
    expect(line().exists()).toBe(false)
    await w.find('[data-test="search"]').setValue('')

    const search = (w.find('[data-test="search"]').element as HTMLInputElement)
    await w.find('[data-test="hidden-by-filters-show"]').trigger('click')
    // Only filters that hid something are off; the search is unchanged.
    expect(search.value).toBe('')
    expect(line().exists()).toBe(false)
    expect(w.findAll('[data-test="profit-row"]')).toHaveLength(3)
  })

  it('leavesAFilterThatHidesNothingOn', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse([profitableRow, notAllowedRow]))
    const w = await openScreen(api)
    await w.find('[data-test="hidden-by-filters-show"]').trigger('click')
    expect(checked(w, 'filter-not-allowed')).toBe(false)
    expect(checked(w, 'filter-zero-craftable')).toBe(true)
    expect(checked(w, 'filter-non-positive-profit')).toBe(true)
  })

  it('replacesTheEmptyListWithTheLineWhenEveryResultIsHidden', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse([priceUnavailableRow, notAllowedRow]))
    const w = await openScreen(api)
    expect(w.findAll('[data-test="profit-row"]')).toHaveLength(0)
    expect(w.find('[data-test="no-matches"]').exists()).toBe(false)
    expect(w.find('[data-test="hidden-by-filters-count"]').text()).toBe('2 hidden by filters')
    await w.find('[data-test="hidden-by-filters-show"]').trigger('click')
    expect(w.findAll('[data-test="profit-row"]')).toHaveLength(2)
  })

  it('keepsTheNoMatchesNoticeWhenTheSearchItselfFindsNothing', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse(allRows))
    const w = await openScreen(api)
    await w.find('[data-test="search"]').setValue('no such recipe anywhere')
    expect(w.find('[data-test="no-matches"]').exists()).toBe(true)
    expect(w.find('[data-test="hidden-by-filters"]').exists()).toBe(false)
  })
})
