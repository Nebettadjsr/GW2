import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { ApiRequestError } from '@/api/http'
import type { SelectorOptions } from '@/api/types'
import type { SyncApi } from '@/api/syncApi'
import CraftingProfitScreen from '../CraftingProfitScreen.vue'
import CraftingProfitTable from '../CraftingProfitTable.vue'
import { chooseScope, scopeValue } from './chooseScope'

const completedSyncApi: SyncApi = {
  async startAccountSync() { return { taskId: 'account', operation: 'ACCOUNT_SYNC', statusUrl: '/api/sync/tasks/account' } },
  async startProfitDataRefresh() { return { taskId: 'profit-data', operation: 'ACCOUNT_SYNC', statusUrl: '/api/sync/tasks/profit-data' } },
  async startGlobalSync() { return { taskId: 'global', operation: 'GLOBAL_SYNC', statusUrl: '/api/sync/tasks/global' } },
  async startFullCatalog() { throw new Error('not used') },
  async startPriceRefresh(variant) { return { taskId: variant, operation: `PRICE_REFRESH_${variant}`, statusUrl: `/api/sync/tasks/${variant}` } },
  async readTaskStatus(statusUrl) {
    const taskId = statusUrl.split('/').at(-1) ?? 'task'
    return { taskId, operation: taskId, state: 'SUCCEEDED', submittedAt: '', startedAt: '', finishedAt: '', failure: null }
  }
}
import {
  DEFAULT_SETTINGS,
  FakeCraftingApi,
  allRows,
  cycleDetectedRow,
  deferred,
  lessProfitableRow,
  lossRow,
  movedReasonRows,
  noResultRow,
  notAllowedRow,
  priceUnavailableRow,
  profitResponse,
  profitableRow,
  selectorOptions,
  zeroProfitRow, afterSettingsDebounce } from './fixtures'

async function openScreen(api: FakeCraftingApi): Promise<VueWrapper> {
  const wrapper = mount(CraftingProfitScreen, { props: { api, refreshApi: completedSyncApi } })
  await flushPromises()
  return wrapper
}

/**
 * Opens the screen and switches DOMAIN_SPEC 2.1.1's three default filters off, so a test about
 * something else still sees every row the backend returned. The filters' own behavior — including
 * that all three are on to begin with — is covered by the display-control tests further down.
 */
async function openScreenListingEveryRow(api: FakeCraftingApi): Promise<VueWrapper> {
  const wrapper = await openScreen(api)
  await wrapper.find('[data-test="filter-zero-craftable"]').setValue(false)
  await wrapper.find('[data-test="filter-not-allowed"]').setValue(false)
  await wrapper.find('[data-test="filter-non-positive-profit"]').setValue(false)
  return wrapper
}

function totalProfits(wrapper: VueWrapper): string[] {
  return wrapper.findAll('[data-test="total-profit"]').map((element) => element.text())
}

function totalSellValues(wrapper: VueWrapper): string[] {
  return wrapper.findAll('[data-test="total-sell-value"]').map((element) => element.text())
}

function recipeNames(wrapper: VueWrapper): string[] {
  return wrapper.findAll('[data-test="profit-row"] .recipe-name').map((element) => element.text())
}

/** Selects a row by the recipe it belongs to, never by its position in the current ordering. */
async function selectRecipe(wrapper: VueWrapper, recipeName: string): Promise<void> {
  const index = recipeNames(wrapper).indexOf(recipeName)
  if (index < 0) throw new Error(`No row for "${recipeName}" — rows: ${recipeNames(wrapper).join(', ')}`)
  await wrapper.findAll('[data-test="select-row"]')[index]?.trigger('click')
}

function detailTotalProfit(wrapper: VueWrapper): string {
  return wrapper.find('[data-test="detail-total-profit"]').text()
}

/**
 * Commits a typed maximum the way the control takes it: on the committed entry, not per keystroke.
 * The value is written straight onto the element because the control binds `:value` one way, which
 * is what lets it refuse an entry by putting the effective maximum back.
 */
async function typeMaximum(wrapper: VueWrapper, value: string): Promise<void> {
  const input = wrapper.find('[data-test="max-displayed"]')
  ;(input.element as HTMLInputElement).value = value
  await input.trigger('change')
}

function maximumInput(wrapper: VueWrapper): HTMLInputElement {
  return wrapper.find('[data-test="max-displayed"]').element as HTMLInputElement
}

function isChecked(wrapper: VueWrapper, test: string): boolean {
  return (wrapper.find(`[data-test="${test}"]`).element as HTMLInputElement).checked
}

describe('CraftingProfitScreen', () => {
  it('shows Details for nerds right of the About TP prices button with the Crafting Profit keywords in order', async () => {
    const wrapper = await openScreen(new FakeCraftingApi())
    const info = wrapper.get('[data-test="page-info"]')
    const triggers = [...info.element.querySelectorAll('.button--info')].map((e) => e.getAttribute('data-test'))
    expect(triggers.at(-1)).toBe('nerds-trigger')
    expect(info.get('[data-test="nerds-trigger"]').text()).toContain('Details for nerds')
    const dialog = wrapper.get('[data-test="nerds-dialog"]')
    expect(dialog.get('h2').text()).toBe('Details for nerds · Crafting Profit')
    const keywords = dialog.findAll('.nerds__keyword').map((k) => k.text())
    expect(keywords[0]).toBe('Recipes')
    expect(keywords.at(-1)).toBe('Data age')
    expect(dialog.find('[data-test="nerds-close"]').exists()).toBe(true)
  })

  // Changed: the list note was replaced by the gold "About TP prices" button (UI_SPEC AC-OB-UI-2, AC-OB-UI-5).
  it('shows the About TP prices button instead of the red warning or a note', async () => {
    const wrapper = await openScreen(new FakeCraftingApi())

    expect(wrapper.find('[data-test="tp-price-disclaimer-trigger"]').exists()).toBe(false)
    // Page title row order: Refresh, then the info button (no Back on this page), the info button in the info style.
    // Changed: the buttons moved from the Opportunities box row up into the page title row (UI_SPEC section 11).
    const row = wrapper.get('[data-test="page-buttons"]')
    const order = [...row.element.querySelectorAll('[data-test="stale-refresh"], [data-test="tp-about-trigger"]')].map((e) => e.getAttribute('data-test'))
    expect(order).toEqual(['stale-refresh', 'tp-about-trigger'])
    expect(row.get('[data-test="stale-refresh"]').classes()).toContain('button--refresh')
    expect(row.get('[data-test="tp-about-trigger"]').classes()).toContain('button--info')
    expect(wrapper.find('[data-test="page-actions"] [data-test="stale-refresh"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="tp-price-disclaimer-dialog"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="order-book-note"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="tp-about-trigger"]').text()).toContain('About TP prices')
    const dialog = wrapper.find('[data-test="tp-about-dialog"]')
    expect(dialog.find('h2').text()).toBe('About TP prices')
    const text = dialog.text().replace(/\s+/g, '')
    const squash = (value: string): string => value.replace(/\s+/g, '')
    expect(text).toContain(squash('Our calculations use the Trading Post order book: every price and how many items are offered at it.'))
    expect(text).toContain(squash('Example: you need 10 Silk Scraps'))
    expect(text).toContain(squash('Best price 10 × 1s = 10s'))
    expect(text).toContain(squash('But only 3 are offered at 1s, the rest costs 2s:'))
    expect(text).toContain(squash('Real cost 3 × 1s + 7 × 2s = 17s'))
    expect(text).toContain(squash('So Crafting Profit only plans as many crafts as stay profitable at real prices.'))
    expect(dialog.find('.tp-about__bridge').exists()).toBe(true)
    expect(dialog.find('.tp-about__gold').text()).toBe('17s')
    expect(dialog.find('[data-test="tp-about-close"]').exists()).toBe(true)
  })

  it('asksTheBackendForItsOwnDefaultsWhenOpened', async () => {
    const api = new FakeCraftingApi()

    const wrapper = await openScreenListingEveryRow(api)

    expect(api.profitRequests).toEqual([{}])
    expect(wrapper.findAll('[data-test="profit-row"]')).toHaveLength(allRows.length)
    await wrapper.get('[data-test="scope-selector"]').trigger('click')
    expect(wrapper.get('[data-test="scope-selector-list"]').findAll('[role="option"]').at(0)?.text()).toBe('All')
    expect(scopeValue(wrapper, 'scope-selector')).toBe('ALL')
  })

  it('takesTheSettingsControlStateFromTheResponseEcho', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(profitResponse(allRows, 'ALL', { ...DEFAULT_SETTINGS, allowBuying: true, maxBuyCopper: 250 }))

    const wrapper = await openScreen(api)

    expect((wrapper.find('[data-test="setting-allowBuying"]').element as HTMLInputElement).checked).toBe(true)
    expect((wrapper.find('[data-test="setting-maxBuyGold"]').element as HTMLInputElement).value).toBe('0')
    expect((wrapper.find('[data-test="setting-maxBuySilver"]').element as HTMLInputElement).value).toBe('2')
    expect((wrapper.find('[data-test="setting-maxBuyCopper"]').element as HTMLInputElement).value).toBe('50')
  })

  it('requestsFreshResultsForAChangedScope', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await chooseScope(wrapper, 'scope-selector', 'CHARACTER_DISCIPLINE|Armorsmith|500|Nbt Anch')
    await flushPromises()

    expect(api.profitRequests.at(1)).toEqual({
      scope: { kind: 'CHARACTER_DISCIPLINE', discipline: 'Armorsmith', characterName: 'Nbt Anch', rating: 500 },
      settings: DEFAULT_SETTINGS
    })
  })

  it('requestsFreshResultsForChangedSettingsWithinTheCurrentScope', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await chooseScope(wrapper, 'scope-selector', 'DISCIPLINE|Chef')
    await flushPromises()
    await wrapper.find('[data-test="setting-allowBuying"]').setValue(true)
    await afterSettingsDebounce()

    expect(api.profitRequests.at(2)).toEqual({
      scope: { kind: 'DISCIPLINE', discipline: 'Chef' },
      settings: { ...DEFAULT_SETTINGS, allowBuying: true }
    })
  })

  it('sendsExpertModeOnlyWhileOwnMaterialsAndBuyingAreBothOn', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)
    const box = () => wrapper.find('[data-test="setting-expertMode"]')

    expect((box().element as HTMLInputElement).disabled).toBe(true)
    await wrapper.find('[data-test="setting-allowBuying"]').setValue(true)
    await afterSettingsDebounce()
    expect((box().element as HTMLInputElement).disabled).toBe(false)

    await box().setValue(true)
    await afterSettingsDebounce()
    expect(api.profitRequests.at(-1)?.settings?.expertMode).toBe(true)

    // Disabling a prerequisite keeps the stored choice but never sends it.
    await wrapper.find('[data-test="setting-allowBuying"]').setValue(false)
    await afterSettingsDebounce()
    expect(api.profitRequests.at(-1)?.settings?.expertMode).toBeUndefined()
    expect((box().element as HTMLInputElement).checked).toBe(false)

    // The backend echo (expert off) must not erase the stored choice: re-enabling restores it.
    await wrapper.find('[data-test="setting-allowBuying"]').setValue(true)
    await afterSettingsDebounce()
    expect((box().element as HTMLInputElement).checked).toBe(true)
    expect(api.profitRequests.at(-1)?.settings?.expertMode).toBe(true)
  })

  it('keepsAnExplicitDailyCraftChoiceThroughTheRequestAndEffectiveSettingsEcho', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await wrapper.find('[data-test="setting-allowDailyCrafts"]').setValue(true)
    await afterSettingsDebounce()

    expect(api.profitRequests.at(1)?.settings?.allowDailyCrafts).toBe(true)
    expect((wrapper.find('[data-test="setting-allowDailyCrafts"]').element as HTMLInputElement).checked)
      .toBe(true)

    await wrapper.find('[data-test="setting-allowDailyCrafts"]').setValue(false)
    await afterSettingsDebounce()

    expect(api.profitRequests.at(2)?.settings?.allowDailyCrafts).toBe(false)
    expect((wrapper.find('[data-test="setting-allowDailyCrafts"]').element as HTMLInputElement).checked)
      .toBe(false)
  })

  it('offersNoMysticForgeToggleAndNeverSendsTheRetiredFlag', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    expect(wrapper.find('[data-test="setting-allowMysticForge"]').exists()).toBe(false)
    await wrapper.find('[data-test="setting-useOwnMats"]').setValue(false)
    await afterSettingsDebounce()
    for (const request of api.profitRequests) {
      expect(request.settings?.allowMysticForge).toBeUndefined()
    }
  })

  it('keepsScopeSettingsSearchAndSortAcrossAManualReload', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await chooseScope(wrapper, 'scope-selector', 'DISCIPLINE|Chef')
    await flushPromises()
    await wrapper.find('[data-test="setting-useOwnMats"]').setValue(false)
    await afterSettingsDebounce()
    await wrapper.find('[data-test="search"]').setValue('o')
    await wrapper.find('[data-test="sort-outputName"]').trigger('click')
    const sortedBeforeReload = wrapper.findAll('[data-test="profit-row"]').map((row) => row.text())

    await wrapper.find('[data-test="stale-refresh"]').trigger('click')
    await flushPromises()

    expect(api.profitRequests.at(3)).toEqual({
      scope: { kind: 'DISCIPLINE', discipline: 'Chef' },
      settings: { ...DEFAULT_SETTINGS, useOwnMats: false }
    })
    expect((wrapper.find('[data-test="search"]').element as HTMLInputElement).value).toBe('o')
    expect(wrapper.findAll('[data-test="profit-row"]').map((row) => row.text())).toEqual(sortedBeforeReload)
  })

  it('showsTheSharedGoldLoadingLabelAndAWaitingButtonWhileTheCalculationRuns', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)
    expect(wrapper.find('[data-test="stale-loading"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="stale-refresh"]').text()).toBe('Refresh')

    const pending = deferred<ReturnType<typeof profitResponse>>()
    api.profitHandler = () => pending.promise
    await wrapper.get('[data-test="stale-refresh"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="stale-loading"]').text()).toBe('Loading…')
    expect(wrapper.find('[data-test="stale-data-indicator"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="stale-refresh"]').attributes('disabled')).toBeDefined()

    pending.resolve(profitResponse())
    await flushPromises()
    expect(wrapper.find('[data-test="stale-loading"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="stale-refresh"]').attributes('disabled')).toBeUndefined()
  })

  it('fallsBackToTheDefaultScopeWhenTheSelectedOptionIsNoLongerOffered', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await chooseScope(wrapper, 'scope-selector', 'CHARACTER_DISCIPLINE|Chef|400|Sat Anat')
    await flushPromises()

    const withoutThatCharacter: SelectorOptions = {
      ...selectorOptions,
      characterOptionCount: 1,
      characterOptions: selectorOptions.characterOptions.slice(0, 1)
    }
    api.selectorHandler = () => Promise.resolve(withoutThatCharacter)
    await wrapper.find('[data-test="stale-refresh"]').trigger('click')
    await flushPromises()

    expect(scopeValue(wrapper, 'scope-selector')).toBe('ALL')
    expect(api.profitRequests.at(2)).toEqual({ scope: { kind: 'ALL' }, settings: DEFAULT_SETTINGS })
  })

  it('showsALoadingStateWhileTheRequestIsInFlight', async () => {
    const api = new FakeCraftingApi()
    const pending = deferred<ReturnType<typeof profitResponse>>()
    api.profitHandler = () => pending.promise

    const wrapper = mount(CraftingProfitScreen, { props: { api } })
    await flushPromises()

    expect(wrapper.find('[data-test="loading"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="profit-table"]').exists()).toBe(false)

    pending.resolve(profitResponse())
    await flushPromises()

    expect(wrapper.find('[data-test="loading"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="profit-table"]').exists()).toBe(true)
  })

  it('showsAnEmptyStateWhenTheBackendReturnsNoRows', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse([]))

    const wrapper = await openScreen(api)

    expect(wrapper.find('[data-test="empty"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="profit-table"]').exists()).toBe(false)
  })

  it('showsTheBackendErrorCodeAndNoRowsWhenTheRequestFails', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.reject(new ApiRequestError('The data store is unavailable.', 'DATA_STORE_UNAVAILABLE', 503))

    const wrapper = await openScreen(api)

    expect(wrapper.find('[data-test="request-error"]').text()).toContain(
      'The calculation could not be loaded'
    )
    expect(wrapper.text()).not.toContain('Backend answer')
    expect(wrapper.text()).not.toContain('DATA_STORE_UNAVAILABLE')
    expect(wrapper.find('[data-test="profit-table"]').exists()).toBe(false)
  })

  it('reportsAFailedSelectorLoadWithoutLosingTheDefaultResults', async () => {
    const api = new FakeCraftingApi()
    api.selectorHandler = () => Promise.reject(new ApiRequestError('unavailable', 'DATA_STORE_UNAVAILABLE', 503))

    const wrapper = await openScreenListingEveryRow(api)

    expect(wrapper.find('[data-test="selector-error"]').exists()).toBe(true)
    expect(wrapper.findAll('[data-test="profit-row"]')).toHaveLength(allRows.length)
  })

  it('discardsALateResponseThatBelongsToASupersededSelection', async () => {
    const api = new FakeCraftingApi()
    const slowFirstScope = deferred<ReturnType<typeof profitResponse>>()
    const wrapper = await openScreen(api)

    api.profitHandler = (_request, callIndex) =>
      callIndex === 1 ? slowFirstScope.promise : Promise.resolve(profitResponse([profitableRow], 'DISCIPLINE'))

    await chooseScope(wrapper, 'scope-selector', 'DISCIPLINE|Chef')
    await flushPromises()
    await chooseScope(wrapper, 'scope-selector', 'DISCIPLINE|Huntsman')
    await flushPromises()

    slowFirstScope.resolve(profitResponse([lessProfitableRow, noResultRow], 'DISCIPLINE'))
    await flushPromises()

    expect(wrapper.findAll('[data-test="profit-row"]')).toHaveLength(1)
    expect(wrapper.find('[data-test="profit-row"]').text()).toContain(profitableRow.outputName)
  })

  it('displaysTheSuppliedTotalProfitAndSortsByIt', async () => {
    const api = new FakeCraftingApi()

    const wrapper = await openScreen(api)

    // 900 for 5 crafts at 100 each, and 600 for 3 at 400: both are the backend's own totals.
    expect(totalProfits(wrapper).slice(0, 2)).toEqual(['+9s 0c', '+6s 0c'])
  })

  it('displaysTheSuppliedTotalSellValueAndMaterialsWithoutWorkingEitherOut', async () => {
    const api = new FakeCraftingApi()

    const wrapper = await openScreen(api)

    // 5 x 380 would be 19s 0c and 3 x 500 would be 15s 0c; the backend supplied 2222 and 1777.
    expect(totalSellValues(wrapper).slice(0, 2)).toEqual(['22s 22c', '17s 77c'])
    // Materials is the supplied all-crafts input value (owned 600 + bought 250), never 5 x 120 or a browser sum.
    expect(
      wrapper.findAll('[data-test="materials"]').slice(0, 2).map((cell) => cell.text())
    ).toEqual(['8s 50c', '2s 10c'])
  })

  it('showsRoiInWholePercentWithTheLossToneAndDashWhereMaterialsOrProfitAreUnknown', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(
        profitResponse([
          profitableRow,
          { ...lossRow, totalProfitCopper: -1_000, roiPercent: -9 },
          { ...lessProfitableRow, totalMaterialsCopper: 0, roiPercent: null }
        ])
      )

    const wrapper = await openScreenListingEveryRow(api)

    // Default order is Profit, highest first: 900, 600, -1000.
    expect(wrapper.findAll('[data-test="roi"]').map((cell) => cell.text())).toEqual(['106 %', '—', '-9 %'])
    expect(wrapper.findAll('[data-test="roi"] .money--loss')).toHaveLength(1)
  })

  it('sortsByRoiWithUnknownRoiAfterValuedRowsInBothDirections', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(
        profitResponse([
          { ...profitableRow, roiPercent: 27 },
          { ...lossRow, roiPercent: -12 },
          { ...lessProfitableRow, roiPercent: null }
        ])
      )

    const wrapper = await openScreenListingEveryRow(api)
    const roi = () => wrapper.findAll('[data-test="roi"]').map((cell) => cell.text())

    await wrapper.find('[data-test="sort-roiPercent"]').trigger('click')
    expect(roi()).toEqual(['27 %', '-12 %', '—'])
    await wrapper.find('[data-test="sort-roiPercent"]').trigger('click')
    expect(roi()).toEqual(['-12 %', '27 %', '—'])
  })

  it('sortsByTheSuppliedTotalSellValueWhenThatColumnIsChosen', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse([lessProfitableRow, lossRow, profitableRow]))

    const wrapper = await openScreenListingEveryRow(api)
    await wrapper.find('[data-test="sort-totalSellValueCopper"]').trigger('click')

    // Supplied 2222, 1777, 1650. A browser deriving revenue x count would put lossRow (1800) second.
    expect(recipeNames(wrapper)).toEqual([
      profitableRow.outputName,
      lessProfitableRow.outputName,
      lossRow.outputName
    ])
  })

  it('keepsGenericRowStatesOutOfTheComparisonTableAndSelectedResult', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse(movedReasonRows))

    const wrapper = await openScreenListingEveryRow(api)

    // Every one of the five is on screen as an ordinary row, with no label of its own anywhere.
    expect(recipeNames(wrapper)).toHaveLength(movedReasonRows.length)
    expect(wrapper.findAll('[data-test="row-diagnostic"]')).toHaveLength(0)
    const tableText = wrapper.find('[data-test="profit-table"]').text()
    for (const row of movedReasonRows) {
      expect(tableText).not.toContain(row.blockedReason as string)
    }
    expect(tableText).not.toContain('Buying is off')
    expect(tableText).not.toContain('Recipe not allowed')

    // Selecting one preserves its economics without exposing resolver codes in the UI.
    await selectRecipe(wrapper, 'Restricted Recipe 5')
    expect(wrapper.find('[data-test="detail-state-code"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="detail-diagnostics"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('INSUFFICIENT_BUDGET')
    expect(wrapper.find('[data-test="detail-buy-cost"]').text()).toBe('2s 50c')
  })

  it('keepsRawCycleCodeOutOfTheVisibleDetailWithoutARowBadge', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(profitResponse([profitableRow, cycleDetectedRow, ...movedReasonRows]))

    const wrapper = await openScreen(api)

    expect(wrapper.findAll('[data-test="row-diagnostic"]')).toHaveLength(0)
    expect(wrapper.find('[data-test="profit-table"]').text()).not.toContain('CYCLE_DETECTED')

    await selectRecipe(wrapper, cycleDetectedRow.outputName as string)
    expect(wrapper.find('[data-test="detail-state-code"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('CYCLE_DETECTED')
  })

  it('rendersUnavailableAndBlockedRowsWithoutSubstitutingZero', async () => {
    const api = new FakeCraftingApi()

    const wrapper = await openScreenListingEveryRow(api)

    // No generic state badge appears; missing economics remain `—`, never zero.
    expect(wrapper.findAll('[data-test="row-diagnostic"]')).toHaveLength(0)
    expect(totalProfits(wrapper).slice(2)).toEqual(['—', '—'])
    expect(totalSellValues(wrapper).slice(2)).toEqual(['—', '—'])

    const unavailableRow = wrapper.findAll('[data-test="profit-row"]').at(3)
    expect(unavailableRow?.text()).toContain(noResultRow.outputName)
    expect(unavailableRow?.findAll('[data-test="craftable-count"]').at(0)?.text()).toBe('—')

    const blockedRow = wrapper.findAll('[data-test="profit-row"]').at(2)
    expect(blockedRow?.text()).toContain(priceUnavailableRow.outputName)
  })

  it('comparesOnlyTheScanningColumnsAndKeepsTheRestInTheDetail', async () => {
    const api = new FakeCraftingApi()

    const wrapper = await openScreenListingEveryRow(api)

    const headers = wrapper
      .findAll('[data-test="profit-table"] thead th')
      .map((th) => th.text().replace(/\s+/g, ' '))
    // DOMAIN_SPEC 2.1.1's required comparison content, with each money column stating whether it is
    // all-crafts basis, and no general State column among them.
    expect(headers).toEqual([
      'Recipe',
      'Disciplines',
      'Craftable crafts',
      'Materials all crafts',
      'Sell value all crafts',
      'Profit all crafts▼',
      'ROI'
    ])
    expect(headers.some((header) => header.startsWith('State'))).toBe(false)

    // The supplementary values are out of the table, but still reachable once a row is chosen.
    const tableText = wrapper.find('[data-test="profit-table"]').text()
    expect(tableText).not.toContain('Charged Core')
    expect(tableText).not.toContain('Output TP')

    await selectRecipe(wrapper, priceUnavailableRow.outputName as string)
    expect(wrapper.find('[data-test="missing-all"]').text()).toContain('Charged Core')
    expect(wrapper.find('[data-test="detail-output-quote"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="detail-output-unavailable"]').text()).toContain('Not available on TP')
    expect(wrapper.find('[data-test="detail-output-unavailable"] a').attributes('href')).toContain('Mystic%20Curio')
  })

  it('opensTheDetailForTheChosenRecipeWithAKeyboardOperableControl', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    expect(wrapper.find('[data-test="detail-placeholder"]').text()).toContain('Choose a recipe')

    const control = wrapper.findAll('[data-test="select-row"]')[0]
    // An ordinary button, so Tab reaches it and Enter/Space activate it without a custom widget.
    expect(control?.element.tagName).toBe('BUTTON')
    expect(control?.attributes('tabindex')).toBeUndefined()

    await selectRecipe(wrapper, profitableRow.outputName as string)

    expect(wrapper.find('[data-test="detail-placeholder"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(profitableRow.outputName)
    expect(detailTotalProfit(wrapper)).toBe('+9s 0c')
  })

  it('marksTheSelectedRowVisiblyAndForAssistiveTechnology', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await selectRecipe(wrapper, lessProfitableRow.outputName as string)

    const selected = wrapper.findAll('[data-test="profit-row"]').filter((row) => row.classes('selected'))
    expect(selected).toHaveLength(1)
    expect(selected[0]?.attributes('aria-current')).toBe('true')
    expect(selected[0]?.find('[data-test="select-row"]').attributes('aria-current')).toBe('true')
    expect(selected[0]?.text()).toContain('Selected')
  })

  it('keepsTheSelectedRecipeWhenSortingReordersTheRows', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await selectRecipe(wrapper, lessProfitableRow.outputName as string)
    const before = recipeNames(wrapper)

    await wrapper.find('[data-test="sort-outputName"]').trigger('click')

    expect(recipeNames(wrapper)).not.toEqual(before)
    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(lessProfitableRow.outputName)
    const selected = wrapper.findAll('[data-test="profit-row"]').filter((row) => row.classes('selected'))
    expect(selected[0]?.text()).toContain(lessProfitableRow.outputName as string)
  })

  it('showsTheReplacementCalculationsValuesUnderTheSameSelectedRecipe', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)
    await selectRecipe(wrapper, profitableRow.outputName as string)
    expect(detailTotalProfit(wrapper)).toBe('+9s 0c')

    api.profitHandler = () =>
      Promise.resolve(profitResponse([{ ...profitableRow, totalProfitCopper: 111 }, lessProfitableRow]))
    await wrapper.find('[data-test="setting-allowBuying"]').setValue(true)
    await afterSettingsDebounce()

    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(profitableRow.outputName)
    expect(detailTotalProfit(wrapper)).toBe('+1s 11c')
  })

  it('clearsTheDetailWhenTheReplacementCalculationDropsTheSelectedRecipe', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)
    await selectRecipe(wrapper, lessProfitableRow.outputName as string)

    api.profitHandler = () => Promise.resolve(profitResponse([profitableRow]))
    await wrapper.find('[data-test="stale-refresh"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="detail-name"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="detail-placeholder"]').text()).toContain('Choose a recipe')
    expect(wrapper.findAll('[data-test="profit-row"]').filter((row) => row.classes('selected'))).toHaveLength(0)
  })

  it('doesNotLetASupersededResponseReplaceTheSelectedDetail', async () => {
    const api = new FakeCraftingApi()
    const slowFirstScope = deferred<ReturnType<typeof profitResponse>>()
    const wrapper = await openScreen(api)

    api.profitHandler = (_request, callIndex) =>
      callIndex === 1
        ? slowFirstScope.promise
        : Promise.resolve(profitResponse([{ ...profitableRow, totalProfitCopper: 111 }], 'DISCIPLINE'))

    await chooseScope(wrapper, 'scope-selector', 'DISCIPLINE|Chef')
    await flushPromises()
    await chooseScope(wrapper, 'scope-selector', 'DISCIPLINE|Huntsman')
    await flushPromises()
    await selectRecipe(wrapper, profitableRow.outputName as string)
    expect(detailTotalProfit(wrapper)).toBe('+1s 11c')

    slowFirstScope.resolve(profitResponse([{ ...profitableRow, totalProfitCopper: 999 }], 'DISCIPLINE'))
    await flushPromises()

    expect(detailTotalProfit(wrapper)).toBe('+1s 11c')
  })

  it('keepsSearchSortAndSelectionThroughAnExplicitReload', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await wrapper.find('[data-test="search"]').setValue('o')
    await wrapper.find('[data-test="sort-outputName"]').trigger('click')
    await selectRecipe(wrapper, lessProfitableRow.outputName as string)

    await wrapper.find('[data-test="stale-refresh"]').trigger('click')
    await flushPromises()

    expect((wrapper.find('[data-test="search"]').element as HTMLInputElement).value).toBe('o')
    expect(wrapper.find('[data-test="sort-outputName"]').text()).toContain('▲')
    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(lessProfitableRow.outputName)
  })

  it('keepsTheSelectedDetailReachableWhileTheSearchHidesItsRow', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)
    await selectRecipe(wrapper, lessProfitableRow.outputName as string)

    await wrapper.find('[data-test="search"]').setValue('Iron')

    expect(recipeNames(wrapper)).toEqual([profitableRow.outputName])
    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(lessProfitableRow.outputName)
    expect(wrapper.find('[data-test="detail-hidden"]').text()).toContain('search or display filters')
  })

  it('rendersSettingsFromTheEffectiveResponse', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(profitResponse(allRows, 'ALL', { ...DEFAULT_SETTINGS, allowBuying: true, maxBuyCopper: 250 }))

    const wrapper = await openScreen(api)

    // Values are reflected by the actual input controls; copper is split into coin units.
    expect(isChecked(wrapper, 'setting-useOwnMats')).toBe(true)
    expect(isChecked(wrapper, 'setting-allowBuying')).toBe(true)
    expect((wrapper.find('[data-test="setting-maxBuySilver"]').element as HTMLInputElement).value).toBe('2')
    expect((wrapper.find('[data-test="setting-maxBuyCopper"]').element as HTMLInputElement).value).toBe('50')
  })

  it('tellsTheDetailRegionsOwnStatesApart', async () => {
    const failing = new FakeCraftingApi()
    failing.profitHandler = () =>
      Promise.reject(new ApiRequestError('The data store is unavailable.', 'DATA_STORE_UNAVAILABLE', 503))
    expect((await openScreen(failing)).find('[data-test="detail-placeholder"]').text()).toContain(
      'could not be loaded'
    )

    const empty = new FakeCraftingApi()
    empty.profitHandler = () => Promise.resolve(profitResponse([]))
    expect((await openScreen(empty)).find('[data-test="detail-placeholder"]').text()).toContain(
      'no recipe fits these settings'
    )

    const slow = new FakeCraftingApi()
    const pending = deferred<ReturnType<typeof profitResponse>>()
    slow.profitHandler = () => pending.promise
    const loading = mount(CraftingProfitScreen, { props: { api: slow } })
    await flushPromises()
    expect(loading.find('[data-test="detail-placeholder"]').text()).toContain(
      'once the calculation has answered'
    )
    pending.resolve(profitResponse())
    await flushPromises()
  })

  it('filtersTheDisplayedRowsBySearchWithoutRequestingAgain', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await wrapper.find('[data-test="search"]').setValue('Iron')

    expect(wrapper.findAll('[data-test="profit-row"]')).toHaveLength(1)
    expect(wrapper.find('[data-test="profit-row"]').text()).toContain('Iron Ingot')
    expect(api.profitRequests).toHaveLength(1)

    await wrapper.find('[data-test="search"]').setValue('no such recipe')

    expect(wrapper.find('[data-test="no-matches"]').exists()).toBe(true)
  })

  it('matchesDirectIngredientNamesAndKeepsTheCalculatedRowsUnique', async () => {
    const api = new FakeCraftingApi()
    const rows = [
      { ...profitableRow, ingredientNames: ['Fresh Cabbage', 'Onion'] },
      lessProfitableRow,
      { ...lossRow, outputName: 'Cabbage Tart' }
    ]
    api.profitHandler = (request) => Promise.resolve(profitResponse(rows, request.scope?.kind ?? 'ALL'))
    const wrapper = await openScreenListingEveryRow(api)

    await wrapper.find('[data-test="search"]').setValue('cAbBaGe')
    expect(recipeNames(wrapper)).toEqual(['Iron Ingot', 'Cabbage Tart'])
    expect(api.profitRequests).toHaveLength(1)
  })

  it('showsIndirectIngredientMatchesFromTheCachedSearchWithoutRecalculating', async () => {
    const api = new FakeCraftingApi()
    api.ingredientSearchHandler = () => Promise.resolve([profitableRow.recipeId, 999999])
    const wrapper = await openScreenListingEveryRow(api)

    await wrapper.find('[data-test="search"]').setValue('cab')
    await wrapper.find('[data-test="search"]').setValue('cabb')
    await wrapper.find('[data-test="search"]').setValue('cabbage')
    await new Promise((resolve) => setTimeout(resolve, 300))

    expect(recipeNames(wrapper)).toEqual([profitableRow.outputName])
    expect(api.ingredientSearchRequests).toEqual(['cabbage'])
    expect(api.profitRequests).toHaveLength(1)
  })

  it('opensTheThreeDisplayFiltersEnabledWithA250Maximum', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(profitResponse([...allRows, notAllowedRow, zeroProfitRow]))

    const wrapper = await openScreen(api)

    expect(isChecked(wrapper, 'filter-zero-craftable')).toBe(true)
    expect(isChecked(wrapper, 'filter-not-allowed')).toBe(true)
    expect(isChecked(wrapper, 'filter-non-positive-profit')).toBe(true)
    expect(maximumInput(wrapper).value).toBe('250')
    expect(isChecked(wrapper, 'show-all')).toBe(false)

    // One row per filter is gone; the rows whose count and profit were not supplied are not.
    expect(recipeNames(wrapper)).toEqual([
      profitableRow.outputName,
      lessProfitableRow.outputName,
      noResultRow.outputName
    ])
    expect(api.profitRequests).toEqual([{}])
  })

  it('keepsSearchAndFiltersInDisplayedResultsAndPlacesTheLimitInTheOpportunitiesToolbar', async () => {
    const api = new FakeCraftingApi()

    const wrapper = await openScreen(api)

    // DOMAIN_SPEC 2.1.1: a Displayed results subgroup of the controls panel, beside the Calculation
    // subgroup — not a section of its own in the results region.
    const controls = wrapper.find('[data-test="display-controls"]')
    const panel = wrapper.find('[data-test="calculation-controls"]').element.parentElement
    expect(panel?.contains(controls.element)).toBe(true)
    expect(wrapper.find('[data-test="results-region"]').element.contains(controls.element)).toBe(false)
    expect(controls.find('legend').text()).toBe('Displayed results')
    expect(wrapper.find('[data-test="calculation-controls"]').find('.box-title').text())
      .toBe('Calculation')
    // #662: search, filters and the list controls (Show, Show all) all live in Displayed results;
    // there is no "Opportunities" heading row.
    expect(controls.element.contains(wrapper.find('[data-test="search"]').element)).toBe(true)
    expect(controls.element.contains(wrapper.find('[data-test="max-displayed"]').element)).toBe(true)
    expect(controls.element.contains(wrapper.find('[data-test="show-all"]').element)).toBe(true)
    expect(controls.find('[data-test="opportunities-limit"] span').text()).toBe('Show')
    expect(wrapper.find('.opportunities-toolbar').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Opportunities')

    // The prose the correction removes: the group's own note, the row-selection/keyboard
    // instructions and the paragraph explaining the display limit.
    expect(controls.text()).not.toContain('never recalculate anything')
    expect(wrapper.find('[data-test="table-note"]').exists()).toBe(false)
    await typeMaximum(wrapper, '1')
    expect(wrapper.find('[data-test="limit-note"]').exists()).toBe(false)
  })

  it('opensWithNoIntroductorySentenceUnderTheHeading', async () => {
    const wrapper = await openScreen(new FakeCraftingApi())

    // The exact sentence DOMAIN_SPEC 2.1.1 removes, and the element that carried it.
    expect(wrapper.find('[data-test="page-intro"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain(
      'Crafting opportunities the backend calculated for the selected scope'
    )
    // The heading itself stays, and so does everything that names the page's content.
    expect(wrapper.find('[data-test="page-heading"]').text()).toBe('Crafting Profit')
    expect(wrapper.find('[data-test="profit-table"]').exists()).toBe(true)
  })

  it('appliesEachDisplayFilterReversiblyWithoutAskingTheBackendAgain', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(profitResponse([profitableRow, zeroProfitRow, notAllowedRow, priceUnavailableRow]))
    const wrapper = await openScreen(api)

    // All three on: only the row none of them describes is listed.
    expect(recipeNames(wrapper)).toEqual([profitableRow.outputName])

    await wrapper.find('[data-test="filter-zero-craftable"]').setValue(false)
    // The blocked row's profit is null, not zero or less, so only the count filter was holding it.
    expect(recipeNames(wrapper)).toEqual([profitableRow.outputName, priceUnavailableRow.outputName])

    await wrapper.find('[data-test="filter-not-allowed"]').setValue(false)
    expect(recipeNames(wrapper)).toContain(notAllowedRow.outputName)
    expect(recipeNames(wrapper)).not.toContain(zeroProfitRow.outputName)

    await wrapper.find('[data-test="filter-non-positive-profit"]').setValue(false)
    expect(recipeNames(wrapper)).toHaveLength(4)

    // And each switches back on again, on its own.
    await wrapper.find('[data-test="filter-not-allowed"]').setValue(true)
    expect(recipeNames(wrapper)).not.toContain(notAllowedRow.outputName)
    expect(recipeNames(wrapper)).toContain(zeroProfitRow.outputName)

    expect(api.profitRequests).toEqual([{}])
  })

  it('reportsDisplayedAgainstMatchingAndCalculatedCounts', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(profitResponse([profitableRow, lessProfitableRow, notAllowedRow, priceUnavailableRow]))
    const wrapper = await openScreen(api)

    // Two of four match (the not-allowed and zero-count rows are filtered out); both are displayed.
    expect(wrapper.find('[data-test="summary"]').text().replace(/\s+/g, ' ')).toBe(
      '2 of 4 recipes match the filters'
    )

    await typeMaximum(wrapper, '1')

    // The maximum is not part of the line: it counts matching of calculated.
    expect(wrapper.find('[data-test="summary"]').text().replace(/\s+/g, ' ')).toBe(
      '2 of 4 recipes match the filters'
    )
  })

  it('suspendsTheMaximumWhileShowAllIsOnWithoutForgettingIt', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await typeMaximum(wrapper, '1')
    expect(maximumInput(wrapper).disabled).toBe(false)

    await wrapper.find('[data-test="show-all"]').setValue(true)
    expect(maximumInput(wrapper).disabled).toBe(true)
    expect(maximumInput(wrapper).value).toBe('1')

    await wrapper.find('[data-test="show-all"]').setValue(false)
    expect(maximumInput(wrapper).disabled).toBe(false)
    expect(recipeNames(wrapper)).toEqual([profitableRow.outputName])
  })

  it('appliesTheMaximumAfterTheSearchFiltersAndSortSoShowAllRevealsTheMatchingSet', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () =>
      Promise.resolve(profitResponse([profitableRow, lessProfitableRow, zeroProfitRow, priceUnavailableRow]))
    const wrapper = await openScreen(api)

    // The zero-profit and zero-count rows are already out, by the filters the screen opens with.
    await wrapper.find('[data-test="sort-outputName"]').trigger('click')
    await typeMaximum(wrapper, '1')

    expect(recipeNames(wrapper)).toEqual([lessProfitableRow.outputName])

    await wrapper.find('[data-test="show-all"]').setValue(true)

    // The full *matching* set in the chosen order — not the rows the filters removed.
    expect(recipeNames(wrapper)).toEqual([lessProfitableRow.outputName, profitableRow.outputName])
    expect(maximumInput(wrapper).value).toBe('1')
    expect(api.profitRequests).toEqual([{}])
  })

  it('refusesAnUnusableMaximumAndKeepsTheOneInEffect', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await typeMaximum(wrapper, '0')

    expect(wrapper.find('[data-test="max-displayed-rejected"]').exists()).toBe(true)
    expect(maximumInput(wrapper).value).toBe('250')
    expect(recipeNames(wrapper)).toHaveLength(3)

    await typeMaximum(wrapper, '1')

    expect(wrapper.find('[data-test="max-displayed-rejected"]').exists()).toBe(false)
    expect(recipeNames(wrapper)).toEqual([profitableRow.outputName])
  })

  it('explainsAnEmptyListByNamingEveryRestrictionInForce', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = () => Promise.resolve(profitResponse([priceUnavailableRow, notAllowedRow]))
    const wrapper = await openScreen(api)

    // Every row is hidden by the display filters alone: the "hidden by filters" line replaces the empty list
    // (UI_SPEC section 10); the restrictions notice remains for a search that itself finds nothing.
    expect(wrapper.find('[data-test="no-matches"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="hidden-by-filters-count"]').text()).toBe('2 hidden by filters')
    await wrapper.find('[data-test="search"]').setValue('no such recipe')

    expect(wrapper.find('[data-test="no-matches"]').text()).toContain('The calculation returned 2 recipes')
    const restrictions = wrapper.find('[data-test="active-restrictions"]').text()
    expect(restrictions).toContain('craftable count of 0')
    expect(restrictions).toContain('not allowed')
    expect(restrictions).toContain('hiding a profit of 0 or less')

    // Only what is actually applied is named: a filter switched off leaves the list.
    await wrapper.find('[data-test="filter-non-positive-profit"]').setValue(false)
    expect(wrapper.find('[data-test="active-restrictions"]').text()).not.toContain('profit of 0 or less')

    // The controls stay reachable so the user can undo what emptied the list.
    expect(wrapper.find('[data-test="display-controls"]').exists()).toBe(true)
    expect(api.profitRequests).toEqual([{}])
  })

  it('selectsTheRecipeWhenAnyNonInteractivePartOfItsRowIsClicked', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    // A plain cell, not the recipe control: the whole row is the target.
    const rows = wrapper.findAll('[data-test="profit-row"]')
    await rows[1]?.find('[data-test="total-profit"]').trigger('click')

    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(lessProfitableRow.outputName)
    expect(wrapper.findAll('[data-test="profit-row"]').filter((row) => row.classes('selected'))).toHaveLength(1)
  })

  it('doesNotSelectTwiceWhenTheRowsOwnControlIsUsed', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)
    const table = wrapper.findComponent(CraftingProfitTable)

    await wrapper.findAll('[data-test="select-row"]')[0]?.trigger('click')

    // One click on the nested button is one selection action, not the button's plus the row's.
    expect(table.emitted('select')).toEqual([[profitableRow.recipeId]])
    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(profitableRow.outputName)
  })

  it('keepsASelectedRecipeTheDisplayControlsHideAndSaysItIsOutsideTheList', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)
    await selectRecipe(wrapper, lessProfitableRow.outputName as string)

    await typeMaximum(wrapper, '1')

    expect(recipeNames(wrapper)).toEqual([profitableRow.outputName])
    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(lessProfitableRow.outputName)
    expect(wrapper.find('[data-test="detail-hidden"]').text()).toContain('Show all')

    // The same recipe, now removed by a filter rather than by the maximum.
    await wrapper.find('[data-test="show-all"]').setValue(true)
    await wrapper.find('[data-test="filter-non-positive-profit"]').setValue(true)
    await wrapper.find('[data-test="search"]').setValue('Soup')
    await wrapper.find('[data-test="filter-zero-craftable"]').setValue(true)
    expect(wrapper.find('[data-test="detail-name"]').text()).toBe(lessProfitableRow.outputName)

    // But a replacement result set without that recipe still clears it, as WEB-005 requires.
    api.profitHandler = () => Promise.resolve(profitResponse([profitableRow]))
    await wrapper.find('[data-test="stale-refresh"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="detail-name"]').exists()).toBe(false)
  })

  it('keepsTheDisplayControlsThroughAnExplicitReload', async () => {
    const api = new FakeCraftingApi()
    const wrapper = await openScreen(api)

    await wrapper.find('[data-test="filter-zero-craftable"]').setValue(false)
    await wrapper.find('[data-test="filter-not-allowed"]').setValue(false)
    await typeMaximum(wrapper, '3')
    await wrapper.find('[data-test="show-all"]').setValue(true)

    await wrapper.find('[data-test="stale-refresh"]').trigger('click')
    await flushPromises()

    expect(isChecked(wrapper, 'filter-zero-craftable')).toBe(false)
    expect(isChecked(wrapper, 'filter-not-allowed')).toBe(false)
    expect(isChecked(wrapper, 'filter-non-positive-profit')).toBe(true)
    expect(isChecked(wrapper, 'show-all')).toBe(true)
    expect(maximumInput(wrapper).value).toBe('3')
    // The reload asked for the same scope and settings; no display control reached the request.
    expect(api.profitRequests.at(1)).toEqual({ scope: { kind: 'ALL' }, settings: DEFAULT_SETTINGS })
  })


})
