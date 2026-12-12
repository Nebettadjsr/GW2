import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import type { BankContents } from '@/api/types'
import { deferred, bankWithEmptySlots, materialStorage } from '@/account/__tests__/accountFixtures'
import {
  discoveryResolutionResponse,
  echoedDiscoveryResponse,
  profitResponse,
  selectorOptions
} from '@/crafting/__tests__/fixtures'
import { connection, connectKey, disconnect, installAccountSession, resetAccountSession } from '@/api/accountSession'
import { installAccountTransport } from '@/api/http'
import { resetMaterialProtection, useMaterialProtection } from '@/materials/materialProtectionState'
import { choose } from '@/materials/__tests__/selectionFixture'
import { accountLuck, itemMetadata, itemPrices, METADATA_IDS } from '@/ecto/__tests__/currentEctoFixtures'

/**
 * The application shell: navigation between the areas, what each navigation costs at the network
 * boundary, and what survives moving between them (STORY-WEB-004).
 *
 * `fetch` is stubbed, so every assertion here is about what the browser would request and when. The
 * real API clients are used on purpose — this is the check that opening an area calls that area's own
 * route, that no navigation submits a calculation or a synchronization operation, and that an
 * unfinished synchronization keeps being tracked without a second trigger or a second polling loop.
 */
interface RecordedRequest {
  readonly method: string
  readonly path: string
}

const requested: RecordedRequest[] = []
let bankAnswer: Promise<BankContents> = Promise.resolve(bankWithEmptySlots)
let wrapper: VueWrapper | null = null

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' }
  })
}

const SYNC_TASK_ID = 'task-account-1'

// Compile the Vue tree outside the first assertion's budget. On a cold Windows run, timing out the
// dynamic import before mount finishes can leave an untracked app alive for subsequent tests.
beforeAll(async () => { await import('../App.vue') }, 30_000)

async function answer(path: string, init?: RequestInit): Promise<Response> {
  if (path === '/api/crafting/selector-options') return jsonResponse(selectorOptions)
  if (path === '/api/crafting/profit') return jsonResponse(profitResponse())
  // The two Discovery routes answer from the request body, the way the contract does: the screen
  // reads its control state and its detail's identity out of that echo.
  if (path === '/api/crafting/discovery') {
    return jsonResponse(echoedDiscoveryResponse(JSON.parse(String(init?.body ?? '{}'))))
  }
  if (path === '/api/crafting/discovery/resolution') {
    return jsonResponse(discoveryResolutionResponse(JSON.parse(String(init?.body ?? '{}'))))
  }
  if (path.startsWith('/api/items/metadata?')) return jsonResponse(itemMetadata)
  if (path.startsWith('/api/items/prices?')) return jsonResponse(itemPrices)
  if (path === '/api/account/feedback/unread') return jsonResponse({ count: 0 })
  if (path === '/api/account/luck') return jsonResponse(accountLuck)
  if (path === '/api/account/bank') return jsonResponse(await bankAnswer)
  if (path === '/api/account/materials') return jsonResponse(materialStorage)
  if (path === '/api/system/status') return jsonResponse({
    running: false,
    lastCheckedAt: null,
    lastChangedAt: null,
    lastRecipeSyncAt: null,
    lastGraphRebuildAt: null,
    lastFailure: null,
    accountLastRefreshedAt: null,
    accountRefreshScope: null,
    cachedPriceItems: 0,
    stalePriceItems: 0,
    newestPriceFetchedAt: null,
    priceCacheError: null
  })
  if (path === '/api/sync/account') {
    return jsonResponse(
      {
        taskId: SYNC_TASK_ID,
        operation: 'ACCOUNT_SYNC',
        statusUrl: `/api/sync/tasks/${SYNC_TASK_ID}`
      },
      202
    )
  }
  if (path === `/api/sync/tasks/${SYNC_TASK_ID}`) {
    return jsonResponse({
      taskId: SYNC_TASK_ID,
      operation: 'ACCOUNT_SYNC',
      state: 'RUNNING',
      submittedAt: '2026-09-25T10:00:00Z',
      startedAt: '2026-09-25T10:00:01Z',
      finishedAt: null,
      failure: null
    })
  }
  throw new Error(`Unexpected request: ${path}`)
}

/** Imported late, so each test sees the shell with the location hash it set up. */
async function openApp(): Promise<VueWrapper> {
  const App = (await import('../App.vue')).default
  wrapper = mount(App, { attachTo: document.body })
  await flushPromises()
  return wrapper
}

async function navigateTo(open: VueWrapper, destination: string): Promise<void> {
  await open.find(`[data-test="nav-${destination}"]`).trigger('click')
  await flushPromises()
}

/** The shell reads the feedback unread count whenever a session connects (STORY-WEB-476); that is no screen's own read. */
const UNREAD_PATH = '/api/account/feedback/unread'

function pathsOf(prefix: string): string[] {
  return requested.filter((request) => request.path.startsWith(prefix) && request.path !== UNREAD_PATH).map(({ path }) => path)
}

function currentDestination(open: VueWrapper): string | undefined {
  return open.find('[aria-current="page"]').attributes('data-test')
}

beforeEach(async () => {
  // The shell shows account areas only for a connected key: prove one before the recorded requests start.
  resetAccountSession()
  installAccountSession()
  vi.stubGlobal('fetch', vi.fn(async () => jsonResponse({
    accessContext: 'ctx-test', expiresAt: '2099-01-01T00:00:00Z', grants: ['account']
  })))
  await connectKey('TEST-KEY-0000')
  requested.length = 0
  bankAnswer = Promise.resolve(bankWithEmptySlots)
  // These workspace regressions open Crafting explicitly; Home owns the default landing route.
  window.history.replaceState(null, '', '/#/crafting')
  vi.stubGlobal(
    'fetch',
    vi.fn((input: string, init?: RequestInit) => {
      requested.push({ method: init?.method ?? 'GET', path: input })
      return answer(input, init)
    })
  )
})

afterEach(() => {
  // Unmounted so no tracked task keeps a timer alive past the test that started it.
  wrapper?.unmount()
  wrapper = null
  installAccountTransport(null)
  resetAccountSession()
  vi.unstubAllGlobals()
})

describe('App shell', () => {
  it('opensBookmarkedCraftingProfitWithThatDestinationMarkedAndNothingElseRequested', async () => {
    const open = await openApp()

    expect(open.find('[data-test="profit-table"]').exists()).toBe(true)
    expect(open.find('[data-test="page-heading"]').text()).toBe('Crafting Profit')
    expect(currentDestination(open)).toBe('nav-crafting')
    expect(document.title).toBe('Crafting Profit · GW2 Crafting Tool · Unofficial fan project')
    expect(pathsOf('/api/account')).toEqual([])
    expect(pathsOf('/api/sync')).toEqual([])
  })

  it('offersOnlyTheImplementedDestinationsAsRealLinks', async () => {
    const open = await openApp()

    const links = open.findAll('[data-test="screen-nav"] a')
    expect(links.map((link) => link.attributes('href'))).toEqual([
      '/home',
      '#/crafting',
      '#/discovery',
      '#/mystic-forge',
      '#/ecto',
      '#/bank',
      '#/materials',
      '#/characters',
      // System Status is the account page, reached through the account icon at the end (STORY-WEB-413).
      '#/synchronization'
    ])
    expect(open.find('.site-nav__list').text()).not.toContain('Account & settings')
    // Real links, so they are reachable and operable by keyboard without any handler of ours.
    expect(links.every((link) => link.element.tagName === 'A')).toBe(true)
    expect(open.find('.skip-link').attributes('href')).toBe('#main-content')
  })

  it('opensEachDestinationWithItsOwnUrlTitleAndFocusedHeading', async () => {
    const open = await openApp()

    await navigateTo(open, 'synchronization')

    expect(window.location.hash).toBe('#/synchronization')
    expect(document.title).toBe('Account & settings · GW2 Crafting Tool · Unofficial fan project')
    expect(currentDestination(open)).toBe('nav-synchronization')
    const heading = open.find('[data-test="page-heading"]')
    expect(heading.text()).toBe('Account & settings')
    expect(document.activeElement).toBe(heading.element)
  })

  it('opensCraftingDiscoveryAsItsOwnAddressableDestinationAndCalculatesThere', async () => {
    const open = await openApp()

    await navigateTo(open, 'discovery')

    // A real URL of its own, so Back, Forward, a bookmark and a reload all work (STORY-WEB-012).
    expect(window.location.hash).toBe('#/discovery')
    expect(document.title).toBe('Crafting Discovery · GW2 Crafting Tool · Unofficial fan project')
    expect(currentDestination(open)).toBe('nav-discovery')
    const heading = open.find('[data-test="page-heading"]')
    expect(heading.text()).toBe('Crafting Discovery')
    expect(document.activeElement).toBe(heading.element)

    // Opening it posts its own calculation once, on its own route, and nothing else.
    expect(pathsOf('/api/crafting/discovery')).toEqual(['/api/crafting/discovery'])
    expect(open.find('[data-test="discovery-table"]').exists()).toBe(true)
    expect(open.find('[data-test="profit-table"]').exists()).toBe(false)
    expect(pathsOf('/api/account')).toEqual([])
    expect(pathsOf('/api/sync')).toEqual([])
  })

  it('opensEctoplasmSalvageAsItsOwnAddressableDestinationAndLoadsItsThreeInputs', async () => {
    const open = await openApp()

    await navigateTo(open, 'ecto')

    // A real URL of its own, so Back, Forward, a bookmark and a reload all work (STORY-WEB-013).
    expect(window.location.hash).toBe('#/ecto')
    expect(document.title).toBe('Ecto Salvage · GW2 Crafting Tool · Unofficial fan project')
    expect(currentDestination(open)).toBe('nav-ecto')
    const heading = open.find('[data-test="page-heading"]')
    expect(heading.text()).toBe('Ecto Salvage')
    expect(document.activeElement).toBe(heading.element)
    // The destination is named the same way in all three places (STORY-WEB-022): the navigation link,
    // the page's own heading and the document title, so no one name can be renamed on its own.
    expect(open.find('[data-test="nav-ecto"]').text()).toBe(heading.text())

    expect(pathsOf('/api/ecto')).toEqual([])
    expect(pathsOf('/api/items/metadata')).toHaveLength(1)
    expect(pathsOf('/api/items/prices')).toEqual(['/api/items/prices?ids=19721,24277'])
    expect(new URL(pathsOf('/api/items/metadata')[0]!, 'http://test.local').searchParams.get('ids')?.split(',').map(Number))
      .toEqual(METADATA_IDS)
    expect(pathsOf('/api/account')).toEqual(['/api/account/luck'])
    expect(open.find('[data-test="ecto-screen"]').exists()).toBe(true)
    // The screen root is rendered before its inputs answer, so the loaded, locally calculated
    // result is asserted through its own readiness hook rather than through the root or a style class.
    expect(open.find('[data-test="ecto-result"]').exists()).toBe(true)
    expect(open.find('[data-test="ecto-account-luck"]').exists()).toBe(true)
    expect(pathsOf('/api/sync')).toEqual([])
  })

  it('reloadsEctoplasmInputsOnReturnWithoutCallingTheRemovedCalculationRoute', async () => {
    const open = await openApp()

    await navigateTo(open, 'ecto')
    await navigateTo(open, 'bank')
    await navigateTo(open, 'ecto')

    expect(pathsOf('/api/ecto')).toEqual([])
    expect(pathsOf('/api/items/metadata')).toHaveLength(2)
    expect(pathsOf('/api/items/prices')).toHaveLength(2)
    expect(pathsOf('/api/account/luck')).toHaveLength(2)
  })

  it('keepsTheTwoCraftingScreensSeparateAndPostsNoSecondCalculationOnReturn', async () => {
    const open = await openApp()
    const profitCalculations = pathsOf('/api/crafting/profit').length

    await navigateTo(open, 'discovery')
    await open.find('[data-test="discovery-search"]').setValue('Iron')
    await open.findAll('[data-test="discovery-select-row"]')[0]?.trigger('click')
    await flushPromises()
    const selectedRecipe = open.find('[data-test="discovery-detail-name"]').text()
    expect(pathsOf('/api/crafting/discovery/resolution')).toHaveLength(1)

    await navigateTo(open, 'synchronization')
    expect(open.find('[data-test="api-key-input"]').exists()).toBe(true)
    await navigateTo(open, 'crafting')

    // Opening System Status did not destroy either crafting cache or re-post a calculation.
    // Opening Discovery did not re-post Profit's calculation, and returning to Profit does not
    // re-post it either: the two screens are independent kept-alive boundaries.
    expect(pathsOf('/api/crafting/profit')).toHaveLength(profitCalculations)

    await navigateTo(open, 'synchronization')
    await navigateTo(open, 'discovery')

    // The Discovery selection survived the trip with no second table calculation; only the detail is
    // asked for again, freshly, as 13.4 requires after leaving the view.
    expect(pathsOf('/api/crafting/discovery')).toEqual([
      '/api/crafting/discovery',
      '/api/crafting/discovery/resolution',
      '/api/crafting/discovery/resolution'
    ])
    expect((open.find('[data-test="discovery-search"]').element as HTMLInputElement).value).toBe('Iron')
    expect(open.find('[data-test="discovery-detail-name"]').text()).toBe(selectedRecipe)
  })

  it('clearsAndRemasksTheDraftAtOnceOnAnExternalDisconnectWhileItsOwnProofIsHeld', async () => {
    const open = await openApp()
    await navigateTo(open, 'synchronization')
    let release!: (response: Response) => void
    vi.stubGlobal('fetch', vi.fn(async (path: string) => (
      path === '/api/session' ? new Promise<Response>((resolve) => { release = resolve }) : new Response(null, { status: 204 })
    )))
    await open.get('[data-test="api-key-input"]').setValue('NEW-KEY-1111')
    await open.get('[data-test="toggle-key-visibility"]').trigger('click')
    await open.get('form').trigger('submit')
    await flushPromises()
    // The panel was re-created by the attempt's own generation bump; its draft is still there.
    expect((open.get('[data-test="api-key-input"]').element as HTMLInputElement).value).toBe('NEW-KEY-1111')

    await disconnect()
    await flushPromises()
    // Cleaned before the old proof resolves.
    const field = open.get('[data-test="api-key-input"]')
    expect((field.element as HTMLInputElement).value).toBe('')
    expect(field.attributes('type')).toBe('password')

    release(jsonResponse({ accessContext: 'ctx-late', expiresAt: '2099-01-01T00:00:00Z', grants: [] }))
    await flushPromises()
    expect((open.get('[data-test="api-key-input"]').element as HTMLInputElement).value).toBe('')
    expect(connection.phase).toBe('disconnected')
  })

  it('opensHomeWhenTheUrlNamesNoKnownDestinationWithoutLoadingAccountData', async () => {
    window.history.replaceState(null, '', '#/not-a-screen')

    const open = await openApp()

    expect(open.find('[data-test="home-screen"]').exists()).toBe(true)
    expect(currentDestination(open)).toBe('nav-home')
    // The address bar is corrected rather than left claiming a destination that does not exist.
    expect(window.location.pathname).toBe('/home')
    expect(window.location.hash).toBe('')
    expect(requested.filter((request) => request.path !== UNREAD_PATH)).toEqual([])
  })

  it('followsTheBrowsersOwnHashNavigationSoBackAndForwardWork', async () => {
    const open = await openApp()
    await navigateTo(open, 'bank')

    window.history.replaceState(null, '', '#/materials')
    window.dispatchEvent(new HashChangeEvent('hashchange'))
    await flushPromises()

    expect(open.find('[data-test="materials-screen"]').exists()).toBe(true)
    expect(currentDestination(open)).toBe('nav-materials')
  })

  it('loadsTheBankRouteWhenTheBankScreenIsOpened', async () => {
    const open = await openApp()

    await navigateTo(open, 'bank')

    expect(pathsOf('/api/account')).toEqual(['/api/account/bank'])
    expect(open.find('[data-test="bank-screen"]').exists()).toBe(true)
    expect(open.find('[data-test="profit-table"]').exists()).toBe(false)
  })

  it('loadsTheMaterialsRouteWhenTheMaterialsScreenIsOpenedAndTheBankRouteAgainOnReturn', async () => {
    const open = await openApp()

    await navigateTo(open, 'bank')
    await navigateTo(open, 'materials')
    await navigateTo(open, 'bank')

    expect(pathsOf('/api/account')).toEqual([
      '/api/account/bank',
      '/api/account/materials',
      '/api/account/bank'
    ])
    expect(open.find('[data-test="materials-screen"]').exists()).toBe(false)
    expect(open.findAll('[data-test="bank-slot"]')).toHaveLength(bankWithEmptySlots.slots.length)
  })

  it('triggersNoSynchronizationAndCallsNoOtherHostWhileNavigating', async () => {
    const open = await openApp()

    await navigateTo(open, 'bank')
    await navigateTo(open, 'synchronization')
    await navigateTo(open, 'materials')
    await navigateTo(open, 'crafting')

    // Opening the synchronization area is not a trigger, and returning from it is not a second one.
    expect(pathsOf('/api/sync')).toEqual([])
    expect(pathsOf('/api/prices')).toEqual([])
    expect(requested.every((request) => request.path.startsWith('/api/'))).toBe(true)
  })

  it('keepsTheCraftingSelectionAndPostsNoSecondCalculationWhenReturningToIt', async () => {
    const open = await openApp()
    await open.find('[data-test="search"]').setValue('Iron')
    // The display controls are part of that selection: they too must survive leaving and returning.
    await open.find('[data-test="filter-zero-craftable"]').setValue(false)
    // The maximum is applied when the entry is committed, not on every keystroke.
    const maximum = open.find('[data-test="max-displayed"]')
    ;(maximum.element as HTMLInputElement).value = '25'
    await maximum.trigger('change')
    await flushPromises()
    const rowsBefore = open.findAll('[data-test="profit-row"]').length
    const calculationsBefore = pathsOf('/api/crafting/profit').length

    await navigateTo(open, 'bank')
    await navigateTo(open, 'synchronization')
    await navigateTo(open, 'crafting')

    expect(pathsOf('/api/crafting/profit')).toHaveLength(calculationsBefore)
    expect((open.find('[data-test="search"]').element as HTMLInputElement).value).toBe('Iron')
    expect((open.find('[data-test="filter-zero-craftable"]').element as HTMLInputElement).checked).toBe(false)
    expect((open.find('[data-test="max-displayed"]').element as HTMLInputElement).value).toBe('25')
    expect(open.findAll('[data-test="profit-row"]')).toHaveLength(rowsBefore)
  })

  it('keepsTheCraftingSelectionAndPostsNoCalculationWhenVisitingFooterInformationPagesAndBack', async () => {
    const open = await openApp()
    await open.find('[data-test="search"]').setValue('Iron')
    await open.find('[data-test="filter-zero-craftable"]').setValue(false)
    await flushPromises()
    const calculationsBefore = pathsOf('/api/crafting/profit').length
    const requestsBefore = requested.length

    await open.find('[data-test="footer-link-privacy"]').trigger('click')
    await flushPromises()
    expect(open.find('[data-test="page-heading"]').text()).toBe('Privacy')
    await open.find('[data-test="footer-link-storage"]').trigger('click')
    await flushPromises()
    expect(requested.length).toBe(requestsBefore)
    await navigateTo(open, 'crafting')

    expect(pathsOf('/api/crafting/profit')).toHaveLength(calculationsBefore)
    expect((open.find('[data-test="search"]').element as HTMLInputElement).value).toBe('Iron')
    expect((open.find('[data-test="filter-zero-craftable"]').element as HTMLInputElement).checked).toBe(false)
  })

  it('keepsTheProfitSelectionWhenFollowingTheProtectionLinksToBankAndMaterialsAndBack', async () => {
    connection.accountId = 'aaaaaaaa-0000-0000-0000-000000000001'
    const protection = useMaterialProtection()
    choose(protection, [3, 4])
    try {
      const open = await openApp()
      await open.find('[data-test="search"]').setValue('Iron')
      const maximum = open.find('[data-test="max-displayed"]')
      ;(maximum.element as HTMLInputElement).value = '25'
      await maximum.trigger('change')
      await open.find('[data-test="protection-toggle"]').setValue(true)
      await open.find('[data-test="profit-calculate"]').trigger('click') // reason: STORY-WEB-482 Calculate button
      await flushPromises()
      const calculationsBefore = pathsOf('/api/crafting/profit').length
      const lastBody = () => JSON.parse(String((vi.mocked(fetch).mock.calls.filter((c) => c[0] === '/api/crafting/profit').at(-1)![1] as RequestInit).body))
      // Protection is sent per source view; the combined list is intentionally empty.
      expect(lastBody().settings).toMatchObject({ materialProtectionEnabled: true, protectedItemIds: [], protectedBankItemIds: [3, 4], protectedMaterialItemIds: [3, 4] })

      for (const target of ['bank', 'materials']) {
        const href = open.find(`[data-test="protection-${target}-link"]`).attributes('href')!
        expect(href).toBe(`#/${target}`)
        // jsdom does not follow anchors; apply the link's target the way the browser would.
        window.location.hash = href
        window.dispatchEvent(new HashChangeEvent('hashchange'))
        await flushPromises()
        expect(currentDestination(open)).toBe(`nav-${target}`)
        await navigateTo(open, 'crafting')
        expect((open.find('[data-test="search"]').element as HTMLInputElement).value).toBe('Iron')
        expect((open.find('[data-test="max-displayed"]').element as HTMLInputElement).value).toBe('25')
        expect((open.find('[data-test="protection-toggle"]').element as HTMLInputElement).checked).toBe(true)
        expect(pathsOf('/api/crafting/profit')).toHaveLength(calculationsBefore)
      }
    } finally {
      connection.accountId = null
      resetMaterialProtection()
      localStorage.clear()
    }
  })

  it('keepsAnUnfinishedSynchronizationTrackedWhileAnotherAreaIsOpen', async () => {
    const open = await openApp()
    await navigateTo(open, 'synchronization')
    await open.find('[data-test="sync-trigger-ACCOUNT_SYNC"]').trigger('click')
    await flushPromises()

    expect(open.find('[data-test="sync-state-ACCOUNT_SYNC"]').text()).toBe('Running')
    const triggersWhileOnThePage = pathsOf('/api/sync/account').length
    const lookupsWhileOnThePage = pathsOf(`/api/sync/tasks/`).length

    await navigateTo(open, 'materials')

    // The activity indication is on the link to that area; it is not a control and starts nothing.
    expect(open.find('[data-test="nav-sync-activity"]').text()).toBe('1 task running')
    expect(pathsOf('/api/sync/account')).toHaveLength(triggersWhileOnThePage)

    await navigateTo(open, 'synchronization')

    expect(open.find('[data-test="sync-state-ACCOUNT_SYNC"]').text()).toBe('Running')
    expect(open.find('[data-test="sync-task-ACCOUNT_SYNC"]').text()).toContain(SYNC_TASK_ID)
    // Neither the trigger nor a second polling loop followed from leaving and coming back.
    expect(pathsOf('/api/sync/account')).toHaveLength(triggersWhileOnThePage)
    expect(pathsOf('/api/sync/tasks/')).toHaveLength(lookupsWhileOnThePage)
  })

  it('doesNotLetABankAnswerThatArrivesAfterNavigationReachTheMaterialsScreen', async () => {
    const pendingBank = deferred<BankContents>()
    bankAnswer = pendingBank.promise
    const open = await openApp()

    await navigateTo(open, 'bank')
    expect(open.find('[data-test="bank-loading"]').exists()).toBe(true)

    await navigateTo(open, 'materials')
    pendingBank.resolve(bankWithEmptySlots)
    await flushPromises()

    expect(open.find('[data-test="materials-screen"]').exists()).toBe(true)
    expect(open.findAll('[data-test="material-category"]')).toHaveLength(
      materialStorage.categories.length
    )
    expect(open.find('[data-test="bank-screen"]').exists()).toBe(false)
    expect(open.findAll('[data-test="bank-slot"]')).toHaveLength(0)
  })
})
