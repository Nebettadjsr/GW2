/**
 * Real-browser check of the application shell: navigation, responsive layout, zoom, keyboard focus
 * and text contrast (STORY-WEB-004, FRONTEND_UX_GUIDELINES 2, 3, 7, 8).
 *
 * Runs the built frontend against a *controlled* API boundary (`scripts/stubOrigin.mjs`): this script
 * answers every route the areas read, so no real backend, no database and no GW2 API is involved
 * and no synchronization can be started. The real App restores and proves a synthetic retained key
 * through `controlledAccountSession.mjs`, which also rejects unexpected routes/methods/raw keys and
 * blocks off-origin requests; Home is public and must read nothing. It therefore evidences structure, layout and interaction —
 * never real data, and never page-load performance (TEST_STRATEGY performance evidence).
 *
 * Usage:  npm run build && npm run smoke:layout
 * Environment:
 *   GW2_LAYOUT_SMOKE_PORT  port for the stub origin  (default 5175)
 *   GW2_BROWSER_PATH       browser executable        (default: the first installed Chrome/Edge)
 *   GW2_SMOKE_TIMEOUT_MS   per-step wait             (default 30000)
 *
 * Exits 0 when every step passed, 1 otherwise.
 */
import { fileURLToPath } from 'node:url'
import { chromium } from 'playwright-core'
import { requireFreshBundle } from './bundleFreshness.mjs'
import { createControlledAccountSession } from './controlledAccountSession.mjs'
import { resolveBrowserPath } from './resolveBrowserPath.mjs'
import { startStubOrigin } from './stubOrigin.mjs'
import { newLocalePage } from './browserLocale.mjs'

const PORT = Number(process.env.GW2_LAYOUT_SMOKE_PORT ?? 5175)
const TIMEOUT_MS = Number(process.env.GW2_SMOKE_TIMEOUT_MS ?? 30_000)
const DIST_DIR = fileURLToPath(new URL('../dist/', import.meta.url))

/** Supported tool widths; public reading and the below-minimum notice have separate journeys. */
const VIEWPORTS = [
  { name: 'desktop 1440×900', width: 1440, height: 900 },
  { name: 'minimum desktop 1024×900', width: 1024, height: 900 }
]

/**
 * One entry per navigation destination `shell/destinations.ts` offers: the heading and document title
 * it must name, and the element that says its content is on screen. The set is not a literal this
 * script may fall behind on — step 1 requires it to match the destinations the shell actually rendered,
 * so a destination added without an entry here fails instead of quietly going unchecked.
 */
const AREAS = [
  // Public Home is its own document (`/home`): it has its own heading and title, no account read and
  // no hash route, and it is the one destination whose link is not a `#/…` fragment.
  {
    id: 'home',
    heading: 'Nebet’s GW2 Crafting Tool',
    title: 'GW2 Crafting Tool · Gold & Beginner Tips · Unofficial fan project',
    url: '/home',
    href: '/home',
    ready: '[data-test="home-screen"]'
  },
  { id: 'crafting', heading: 'Crafting Profit', ready: '[data-test="profit-table"]' },
  { id: 'discovery', heading: 'Crafting Discovery', ready: '[data-test="discovery-table"]' },
  // The Forge overview lists the public recipe catalogue; a page still loading has
  // no `forge-row`, so the row is the proof that the catalogue answer arrived and rendered. The
  // destination id is `forge` but its hash route is `#/mystic-forge`.
  {
    id: 'forge',
    heading: 'Mystic Forge',
    url: '/#/mystic-forge',
    href: '#/mystic-forge',
    ready: '[data-test="forge-row"]'
  },
  // The structured salvage calculation needs the TP quotes and the Luck section needs the account
  // answer, so a page that rendered only one of them is not ready. `ecto-result` is attached only
  // once the screen's metadata and quotes arrived and the effective cost was computed, which the
  // always-rendered `ecto-screen` root says nothing about.
  {
    id: 'ecto',
    heading: 'Ecto Salvage',
    ready: '[data-test="ecto-result"]:has([data-test="ecto-account-luck"])'
  },
  // `SyncScreen.vue` shows the account card before the status answer arrives. The readiness selector
  // therefore names the account-health badge in the state the supplied status produces, so a
  // page still showing "Loading status…" or "Status unavailable" fails the wait instead of being
  // measured as ready.
  {
    id: 'synchronization',
    heading: 'Account & settings',
    ready: '[data-test="account-health"].status--success'
  },
  { id: 'bank', heading: 'Bank', ready: '[data-test="bank-slots"]' },
  { id: 'materials', heading: 'Materials', ready: '[data-test="material-category"]' },
  { id: 'characters', heading: 'Characters', ready: '[data-test="roster-item"]' }
]

/** Resolved by id, never by index, so reordering or extending `AREAS` cannot silently retarget a step. */
function areaOf(id) {
  const area = AREAS.find((candidate) => candidate.id === id)
  if (area === undefined) throw new Error(`This check has no area entry for ${id}.`)
  return area
}

/** The area the table, zoom, focus, contrast and reduced-motion steps are taken on. */
const PROFIT_AREA = areaOf('crafting')

/**
 * The pair the required-pair guard is proved on. No page renders an introduction sentence any more
 * (`PageHeader.vue`'s `intro` has no caller), so the guard is exercised on the page heading, which
 * every page renders and which `measureContrast` must therefore always find.
 */
const REQUIRED_SAMPLE = 'page heading'

const steps = []

function record(name, detail) {
  steps.push({ name, detail })
  console.log(`  ok   ${name}${detail === undefined ? '' : ` — ${detail}`}`)
}

function check(condition, message) {
  if (!condition) throw new Error(message)
}

/**
 * DOMAIN_SPEC 2.1.1's three display filters, which open enabled. Switching them off puts the rows
 * they hide — a zero count, a not-allowed state and a loss — back on screen; it changes nothing
 * about what those rows render.
 */
const DISPLAY_FILTERS = ['filter-zero-craftable', 'filter-not-allowed', 'filter-non-positive-profit']

async function showEveryRow(page) {
  for (const filter of DISPLAY_FILTERS) {
    await page.setChecked(`[data-test="${filter}"]`, false)
  }
}

/**
 * Formatting only, in `formatCopper.ts`'s gold/silver/copper text. Every amount passed to it is one
 * this script itself supplied, so nothing here computes a money value, and a value that was not
 * supplied keeps the page's own missing marker rather than becoming a zero (DOMAIN_SPEC 21).
 */
function money(copper) {
  if (copper === null || copper === undefined) return '—'
  const sign = copper < 0 ? '-' : ''
  const amount = Math.abs(copper)
  const gold = Math.floor(amount / 10_000)
  const silver = Math.floor((amount % 10_000) / 100)
  const head = gold > 0 ? `${gold}g ${silver}s ` : silver > 0 ? `${silver}s ` : ''
  return `${sign}${head}${amount % 100}c`
}

/**
 * A row set wide enough to need the table's own horizontal scrolling, with real null cases.
 *
 * `totalSellValueCopper` and `totalMatsSellValueCopper` are supplied here because both tables render
 * the first of them — `CraftingProfitTable.vue` as "Sell value", `DiscoveryTable.vue` as "Sell
 * value" — and an omitted field left those cells showing the "not supplied" marker, so the money
 * presentation of the widest column was never on screen to be laid out or measured.
 *
 * The supplied total sell value is deliberately *not* the product of this row's own parts (1 284 509
 * is neither 12 × 111 110 nor 1 × 111 110), so a page that multiplied a count by a per-craft value
 * would print a different string and fail step 4 rather than agree with the fixture by coincidence
 * (TEST_STRATEGY 12.1 rule 2). The owned-material total, which no table derives or scales, stays the
 * straightforward 12 × 4 321 its per-craft basis implies.
 *
 * Every field of `CraftingRow` in `frontend/src/api/types.ts` is supplied on every row — `iconUrl`
 * included, as an explicit null rather than an omission, so no cell reads an `undefined` the real
 * response can never contain.
 */
function profitRows() {
  const row = (recipeId, outputName, overrides) => ({
    recipeId,
    outputItemId: 1000 + recipeId,
    outputName,
    outputCount: 1,
    disciplines: 'Armorsmith,Weaponsmith',
    minRating: 400,
    craftableCount: 12,
    profitCopper: 12_345,
    totalProfitCopper: 148_140,
    buyCostCopper: 98_765,
    matsSellValueCopper: 4_321,
    totalMatsSellValueCopper: 51_852,
    totalMaterialsCopper: 150_617,
    revenueCopper: 111_110,
    totalSellValueCopper: 1_284_509,
    resultAvailable: true,
    blockedReason: 'NONE',
    outputPrice: { buyUnitCopper: 120_000, sellUnitCopper: 130_000 },
    missingToBuy: [],
    missingToBuyOne: [],
    // No icon is offered for any item this check answers for (see `itemMetadata`), so the no-icon
    // treatment is what every table renders and no extra subresource is requested. Display metadata
    // only: a missing icon says nothing about this row's economics.
    iconUrl: null,
    ...overrides
  })

  /**
   * One material the calculation still needs, with every `MissingItem` field of
   * `frontend/src/api/types.ts` supplied. This material carries no quote at all — the state
   * `PRICE_UNAVAILABLE` names — so its selected acquisition price and that price times the quantity
   * are null, which is the contract's own meaning of "unavailable" and not a zero.
   */
  const missingCore = (quantity) => ({
    itemId: 19_699,
    itemName: 'Charged Core',
    quantity,
    price: null,
    purchaseUnitPriceCopper: null,
    totalPurchaseCostCopper: null,
    iconUrl: null
  })

  return [
    row(1, 'Deldrimor Steel Ingot'),
    // No craft was counted, so both totals are a supplied zero — `0c`, which is not the "not
    // supplied" marker the unavailable row below shows.
    row(2, 'Elonian Leather Square', {
      blockedReason: 'BUYING_DISABLED',
      craftableCount: 0,
      totalSellValueCopper: 0,
      totalMatsSellValueCopper: 0,
      totalMaterialsCopper: 0
    }),
    // A missing *ingredient* price: the output is still quoted, so the two totals stay supplied
    // while the profit figures do not.
    row(3, 'Spiritwood Plank of Considerable Length and Name', {
      blockedReason: 'PRICE_UNAVAILABLE',
      profitCopper: null,
      totalProfitCopper: null,
      missingToBuy: [missingCore(3)],
      missingToBuyOne: [missingCore(1)]
    }),
    // No result was calculated, so *every* result-derived field is null — what `CraftingRow` states
    // for `resultAvailable: false` and what `web.CraftingRowMapper` actually sends for a recipe with
    // no result. The blocking code, the owned-material value and the revenue are among them: this row
    // used to keep the available row's 4 321 and 111 110, so the page printed an "Own materials"
    // amount for a calculation that produced none (DOMAIN_SPEC 21 — a null is never a zero, and here
    // not a leftover either). `outputPrice` and the two missing-material lists stay null as the other
    // contract-valid case for an unquoted output and an absent list, which no other fixture row shows.
    row(4, 'Bolt of Damask', {
      resultAvailable: false,
      blockedReason: null,
      craftableCount: null,
      buyCostCopper: null,
      matsSellValueCopper: null,
      totalMatsSellValueCopper: null,
      totalMaterialsCopper: null,
      revenueCopper: null,
      profitCopper: null,
      totalSellValueCopper: null,
      totalProfitCopper: null,
      outputPrice: null,
      missingToBuy: null,
      missingToBuyOne: null
    }),
    // A loss, so the negative money treatment is on screen to be measured as well as the positive.
    row(5, 'Charged Quartz Crystal', { profitCopper: -3_400, totalProfitCopper: -40_800 })
  ]
}

/**
 * The names `CraftingRow` requires, and the subset of them it derives from a calculation result —
 * "Every result-derived field is null when `resultAvailable` is false" (`frontend/src/api/types.ts`,
 * DOMAIN_SPEC 21). `ingredientNames` is the contract's one optional member and no step here reads it,
 * so it is not required of this fixture.
 */
const RESULT_DERIVED_ROW_FIELDS = [
  'craftableCount',
  'buyCostCopper',
  'matsSellValueCopper',
  'totalMatsSellValueCopper',
  'totalMaterialsCopper',
  'revenueCopper',
  'profitCopper',
  'totalSellValueCopper',
  'totalProfitCopper',
  'blockedReason'
]
const ROW_FIELDS = [
  'recipeId',
  'outputItemId',
  'outputName',
  'outputCount',
  'disciplines',
  'minRating',
  'resultAvailable',
  'outputPrice',
  'missingToBuy',
  'missingToBuyOne',
  'iconUrl',
  ...RESULT_DERIVED_ROW_FIELDS
]
const MISSING_ITEM_FIELDS = [
  'itemId',
  'itemName',
  'quantity',
  'price',
  'purchaseUnitPriceCopper',
  'totalPurchaseCostCopper',
  'iconUrl'
]

/**
 * The controlled rows against the response contract they stand in for, before any of them reaches a
 * page.
 *
 * This is not the same question as the on-screen comparisons below: those read each cell against the
 * value this very fixture supplied, so they agree with a row carrying an amount no real response
 * could — an unavailable result keeping the available row's owned-material figure is exactly how that
 * went unnoticed. Here the fixture itself is the subject: every required name present as a value or
 * an explicit null rather than omitted, and nothing result-derived on a row that has no result.
 */
function checkRowContract(rows) {
  const problems = []
  for (const row of rows) {
    for (const field of ROW_FIELDS) {
      if (!Object.hasOwn(row, field)) problems.push(`recipe ${row.recipeId} omits ${field}`)
    }
    if (row.resultAvailable === false) {
      for (const field of RESULT_DERIVED_ROW_FIELDS) {
        if (row[field] !== null) {
          problems.push(
            `recipe ${row.recipeId} has no result but supplies ${field} = ${JSON.stringify(row[field])}`
          )
        }
      }
    }
    for (const item of [...(row.missingToBuy ?? []), ...(row.missingToBuyOne ?? [])]) {
      for (const field of MISSING_ITEM_FIELDS) {
        if (!Object.hasOwn(item, field)) {
          problems.push(`recipe ${row.recipeId}'s missing item ${item.itemId} omits ${field}`)
        }
      }
    }
  }
  check(
    problems.length === 0,
    'These controlled rows are not answers the backend could give: ' + problems.join('; ')
  )
  // Each case the contract distinguishes has to be among them, or this check passed on rows that
  // never exercised it.
  const withoutResult = rows.filter((row) => !row.resultAvailable)
  const withMissingMaterial = rows.filter((row) => (row.missingToBuy ?? []).length > 0)
  const available = rows.filter((row) => row.resultAvailable && row.totalSellValueCopper !== null)
  check(withoutResult.length > 0, 'No row without a result, so that half of the contract went unchecked.')
  check(withMissingMaterial.length > 0, 'No row with a missing material, so MissingItem went unchecked.')
  check(available.length > 0, 'No row with a supplied result, so nothing was compared on screen.')
  return (
    `${rows.length} rows: ${available.length} with a supplied result, ` +
    `${withMissingMaterial.length} with an unpriced material, ` +
    `${withoutResult.length} with no result and every result-derived field null`
  )
}

function bankSlots() {
  return Array.from({ length: 12 }, (_, index) => {
    const isEmpty = index === 3 || index === 7
    return {
      slot: index,
      itemId: isEmpty ? null : 24_295 + index,
      count: isEmpty ? null : 250,
      iconUrl: null
    }
  })
}

/** The item ids a `/items/…` request asked for, so these fixtures answer what the page asked. */
function requestedIds(url) {
  return (url.searchParams.get('ids') ?? '')
    .split(',')
    .map((id) => Number.parseInt(id.trim(), 10))
    .filter((id) => Number.isFinite(id))
}

const ITEM_NAMES = {
  19_721: 'Glob of Ectoplasm',
  24_277: 'Pile of Crystalline Dust'
}

/**
 * Names for the items a page shows. The ids are echoed from the request rather than listed here, so
 * this stays an answer to what the page asked for as its item set changes. No icon is offered: the
 * bank fixture already renders the no-icon case, and an icon here would only add a subresource.
 */
function itemMetadata(ids) {
  return { items: ids.map((itemId) => ({ itemId, name: ITEM_NAMES[itemId] ?? null, iconUrl: null })) }
}

/**
 * Trading Post quotes. Every value is distinct — per item and per side — so a page reading the buy
 * where it meant the sell, or Dust where it meant Ectoplasm, prints a visibly wrong number instead of
 * the same one twice.
 */
function itemPrices(ids) {
  const quotes = {
    19_721: { buyUnitCopper: 23_416, sellUnitCopper: 24_837 },
    24_277: { buyUnitCopper: 6_142, sellUnitCopper: 6_573 }
  }
  return {
    prices: ids.map((itemId) => ({
      itemId,
      ...(quotes[itemId] ?? { buyUnitCopper: null, sellUnitCopper: null })
    }))
  }
}

/**
 * An account part-way to its next Magic Find percent, so the Ectoplasm Salvage page renders its Luck
 * summary, a partly filled progress bar and every Magic Find target row rather than the unavailable
 * notice. `consumedLuck` sits between the current and next cumulative values, which is what keeps that
 * bar inside its track.
 */
function accountLuck() {
  return {
    consumedLuck: 4_318_772,
    currentLuckMagicFindPercent: 152,
    cumulativeLuckForCurrentPercent: 4_280_000,
    nextMagicFindPercent: 153,
    cumulativeLuckForNextPercent: 4_400_000,
    luckRemainingToNextPercent: 81_228,
    luckRemainingToCap: 9_481_228,
    cumulativeLuckForCap: 13_800_000,
    fetchedAt: '2026-09-29T08:15:00Z',
    // All three target kinds, so each label the page can print is on screen.
    targets: [
      { kind: 'PLUS_5', magicFindPercent: 157, cumulativeLuck: 4_960_000, luckRemaining: 641_228 },
      { kind: 'PLUS_10', magicFindPercent: 162, cumulativeLuck: 5_700_000, luckRemaining: 1_381_228 },
      { kind: 'CAP', magicFindPercent: 300, cumulativeLuck: 13_800_000, luckRemaining: 9_481_228 }
    ]
  }
}

/**
 * A settled system status: nothing running, every timestamp and count supplied, no failure. The
 * Account & settings area is read-only here — this answer is what lets it render its facts instead of its
 * "Status unavailable" notice, and nothing in this check submits a synchronization (step 11).
 */
function systemStatus() {
  return {
    globalHealth: 'OK',
    priceHealth: 'OK',
    accountLastRefreshedAt: '2026-09-29T07:55:00Z',
    accountRefreshScope: 'Characters, bank and material storage'
  }
}

/** One roster character, so the Characters area renders its list rather than an empty notice. */
function characterRoster() {
  return {
    state: 'AVAILABLE',
    characterCount: 1,
    characters: [{
      name: 'A Long Character Name', profession: 'Guardian', race: 'Human', gender: 'Female', level: 80,
      createdAt: '2020-01-01T00:00:00Z',
      craftingDisciplines: [{ discipline: 'Chef', rating: 500, active: true }]
    }]
  }
}

const session = createControlledAccountSession({
  calculationRoutes: ['/api/crafting/profit', '/api/crafting/discovery'],
  searchQueries: [],
  accountReadRoutes: [
    '/api/account/feedback/tickets', '/api/system/feedback/tickets', '/api/system/status', '/api/system/status/details', '/api/account/luck',
    '/api/account/bank', '/api/account/materials', '/api/account/characters'
  ],
  publicReadRoutes: [
    '/api/items/metadata', '/api/items/prices', '/api/items/order-books',
    '/api/mystic-forge/recipes', '/api/mystic-forge/menu-items'
  ],
  publicDocumentPaths: ['/home']
})

function answerApi(context) {
  if (session.answer(context)) return
  const { url, sendJson } = context
  if (url.pathname === '/api/account/feedback/tickets' || url.pathname === '/api/system/feedback/tickets') return sendJson(200, [])
  if (url.pathname === '/api/system/status/details') {
    return sendJson(403, { error: 'FORBIDDEN', message: 'Not an owner account.' })
  }
  if (url.pathname === '/api/account/characters') return sendJson(200, characterRoster())
  if (url.pathname === '/api/system/status') {
    return sendJson(200, systemStatus())
  }
  if (url.pathname === '/api/crafting/selector-options') {
    return sendJson(200, {
      defaultScopeKind: 'ALL',
      disciplines: ['Armorsmith', 'Chef', 'Weaponsmith'],
      characterOptionCount: 1,
      characterOptions: [
        { characterName: 'A Long Character Name', discipline: 'Chef', rating: 500, active: true }
      ]
    })
  }
  if (url.pathname === '/api/crafting/profit') {
    const rows = profitRows()
    return sendJson(200, {
      scope: { kind: 'ALL', discipline: null, characterName: null, rating: 0 },
      settings: {
        useOwnMats: true,
        allowBuying: true,
        maxBuyCopper: 250_000,
        listingSell: false,
        listingBuy: false,
        allowDailyCrafts: true,
      },
      rowCount: rows.length,
      rows
    })
  }
  // Discovery's rows are the same shape as Profit's, so the same fixture serves both tables; what this
  // check needs from this route is a rendered comparison list, not a second set of candidates.
  //
  // The envelope is `CraftingDiscoveryResponse`/`EffectiveDiscoverySettings` as they stand: one
  // combined character/discipline scope, so there is no separate inventory character to echo, and no
  // buying budget — Profit's own `maxBuyCopper` above is a Profit field and stays.
  if (url.pathname === '/api/crafting/discovery') {
    const rows = profitRows()
    return sendJson(200, {
      scope: { discipline: 'Chef', characterName: 'A Long Character Name', rating: 500 },
      settings: { priceMode: 'INSTANT', allowDailyCrafts: false },
      rowCount: rows.length,
      rows
    })
  }
  // What the Ectoplasm Salvage page loads: names for the items it shows, quotes for Ectoplasm and
  // Crystalline Dust, and the account's Luck.
  if (url.pathname === '/api/items/metadata') {
    return sendJson(200, itemMetadata(requestedIds(url)))
  }
  // Depth for the items the Ectoplasm Salvage and Mystic Forge pages price; the shape is the one the
  // journeys' fixtures use, and a deep book keeps every amount at the unit quote.
  if (url.pathname === '/api/items/order-books') {
    return sendJson(200, {
      books: requestedIds(url).map((itemId) => ({
        itemId, state: 'READY', fresh: true,
        sells: [{ unitPrice: 120, cumulativeQuantity: 100000 }],
        buys: [{ unitPrice: 100, cumulativeQuantity: 100000 }]
      }))
    })
  }
  if (url.pathname === '/api/items/prices') {
    return sendJson(200, itemPrices(requestedIds(url)))
  }
  // The Mystic Forge overview: one public recipe, so the list renders a row without any account data.
  if (url.pathname === '/api/mystic-forge/recipes') {
    return sendJson(200, {
      status: 'READY',
      source: 'controlled fixture',
      license: 'controlled fixture',
      recipeCount: 1,
      referenceCount: 0,
      recipes: [{
        recipeId: 1, outputItemId: 19721, name: 'Glob of Ectoplasm', iconUrl: null,
        itemType: 'CraftingMaterial', itemSubtype: null, category: 'MATERIALS', outcome: 'FIXED',
        outputCount: 1, expectedMean: null, expectedMax: null, buyUnitCopper: 1000, sellUnitCopper: 1200,
        sourcePage: null, sourceRevision: null, wikiUrl: null, ingredientKinds: 1
      }]
    })
  }
  if (url.pathname === '/api/mystic-forge/menu-items') {
    return sendJson(200, { forgeItemIds: [19721], craftingItemIds: [] })
  }
  if (url.pathname === '/api/account/luck') {
    return sendJson(200, accountLuck())
  }
  if (url.pathname === '/api/account/bank') {
    const slots = bankSlots()
    return sendJson(200, { slotCount: slots.length, slots })
  }
  if (url.pathname === '/api/account/materials') {
    return sendJson(200, {
      categoryCount: 2,
      categories: [
        {
          name: 'Basic Crafting Materials',
          materials: [
            { category: 5, itemId: 19_697, count: 250, iconUrl: null },
            { category: 5, itemId: 19_699, count: 41, iconUrl: null }
          ]
        },
        {
          name: 'Category 38',
          materials: [{ category: 38, itemId: 46_731, count: 7, iconUrl: null }]
        }
      ]
    })
  }
  sendJson(404, { error: 'NOT_FOUND', message: url.pathname })
}

/** Page-level horizontal overflow: the failure section 3 forbids outright. */
async function pageOverflow(page) {
  return page.evaluate(() => {
    const root = document.documentElement
    return { scrollWidth: root.scrollWidth, clientWidth: root.clientWidth }
  })
}

/**
 * Opens an area by a fresh load of its own URL. The reload matters: a `goto` that only changes the
 * fragment is a same-document navigation, which would test in-page routing rather than the direct
 * URL — and would leave the previous page's focus and state in place.
 */
async function openArea(page, origin, area) {
  await page.goto(`${origin}${area.url ?? `/#/${area.id}`}`, { waitUntil: 'networkidle', timeout: TIMEOUT_MS })
  // A fragment-only goto resolves at once while the new area is still reading in the *old* document;
  // letting it finish keeps those reads from landing after the reload has started its own proof.
  await page.waitForSelector(area.ready, { timeout: TIMEOUT_MS })
  await page.waitForLoadState('networkidle', { timeout: TIMEOUT_MS })
  await page.reload({ waitUntil: 'networkidle', timeout: TIMEOUT_MS })
  await page.waitForSelector(area.ready, { timeout: TIMEOUT_MS })
}

async function textOf(page, selector) {
  return (await page.$eval(selector, (element) => element.textContent ?? ''))
    .replace(/\s+/g, ' ')
    .trim()
}

/**
 * One table's rendered money column, each cell paired with the recipe id printed in its own row.
 * Pairing by id rather than by position means the comparison does not depend on the sort order or on
 * which rows a display filter left on screen.
 */
async function moneyColumn(page, rowTest, cellTest) {
  return page.$$eval(
    `[data-test="${rowTest}"]`,
    (rows, cellSelector) =>
      rows.map((row) => ({
        recipeId: Number.parseInt(
          row.dataset.recipeId ?? '',
          10
        ),
        text: (row.querySelector(cellSelector)?.textContent ?? '').replace(/\s+/g, ' ').trim()
      })),
    `[data-test="${cellTest}"]`
  )
}

/**
 * Every rendered cell against the value this script supplied in `field` for that very row — the only
 * expectation available here, since the browser may not compute one. A page that multiplied a count by
 * a per-craft value prints a different string, and a field the fixture omitted prints the missing
 * marker where an amount was supplied; both fail here instead of being laid out unnoticed.
 *
 * The missing marker is as much an expectation as an amount: the row with no result supplies null for
 * every result-derived field, so each of its cells must read `—` and none of them may show a leftover
 * figure from a calculation that did not happen (DOMAIN_SPEC 21).
 */
function checkSuppliedColumn(rendered, column, where, field) {
  const supplied = new Map(profitRows().map((row) => [row.recipeId, money(row[field])]))
  check(rendered.length > 0, `${where}: no row was on screen, so ${column} was not measured.`)
  const wrong = rendered.filter((cell) => cell.text !== supplied.get(cell.recipeId))
  check(
    wrong.length === 0,
    `${where}: ${column} did not show the supplied ${field} for ` +
      wrong
        .map((cell) => `recipe ${cell.recipeId} (${cell.text}, supplied ${supplied.get(cell.recipeId)})`)
        .join(', ')
  )
  const amounts = rendered.filter((cell) => cell.text !== money(null) && cell.text !== money(0))
  check(
    amounts.length > 0,
    `${where}: ${column} rendered no monetary amount at all, only ` +
      `${rendered.map((cell) => cell.text).join(', ')} — the column was not exercised.`
  )
  return rendered.map((cell) => `recipe ${cell.recipeId} ${cell.text}`).join(', ')
}

/**
 * Measures real text/background pairs from computed styles and returns WCAG contrast ratios. Token
 * values alone establish nothing; these are the combinations the browser actually rendered.
 *
 * `only` restricts the set to the named pairs, so a pair that belongs to another area can be measured
 * where it is actually rendered without re-measuring this page's pairs. A pair whose element is absent
 * is still skipped here — `assertMeasured` decides which names may not be missing.
 */
async function measureContrast(page, { only = null } = {}) {
  return page.evaluate((onlyNames) => {
    const channel = (value) => {
      const srgb = value / 255
      return srgb <= 0.03928 ? srgb / 12.92 : ((srgb + 0.055) / 1.055) ** 2.4
    }
    const luminance = ([r, g, b]) =>
      0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    const parse = (color) => (color.match(/\d+(\.\d+)?/g) ?? ['0', '0', '0']).map(Number)
    const ratio = (foreground, background) => {
      const light = Math.max(luminance(foreground), luminance(background))
      const dark = Math.min(luminance(foreground), luminance(background))
      return (light + 0.05) / (dark + 0.05)
    }
    const opaqueBackgroundOf = (element) => {
      let node = element
      while (node !== null) {
        const background = getComputedStyle(node).backgroundColor
        if (background !== 'rgba(0, 0, 0, 0)' && background !== 'transparent') return background
        node = node.parentElement
      }
      return getComputedStyle(document.body).backgroundColor
    }

    const samples = []
    const sample = (name, element) => {
      if (onlyNames !== null && !onlyNames.includes(name)) return
      if (element === null) return
      const style = getComputedStyle(element)
      const background = opaqueBackgroundOf(element)
      samples.push({
        name,
        color: style.color,
        background,
        fontSize: Number.parseFloat(style.fontSize),
        bold: Number(style.fontWeight) >= 700,
        ratio: ratio(parse(style.color), parse(background))
      })
    }

    sample('page heading', document.querySelector('[data-page-heading]'))
    sample('secondary text', document.querySelector('.meta'))
    sample('primary action', document.querySelector('.button--primary'))
    sample('quiet action', document.querySelector('.table-region button'))
    sample('current destination', document.querySelector('[aria-current="page"]'))
    sample('other destination', document.querySelector('.site-nav__link:not([aria-current])'))
    sample('table cell', document.querySelector('.profit-table tbody td'))
    sample('column basis note', document.querySelector('.column-note'))
    sample('recipe name', document.querySelector('.recipe-name'))
    sample('settings summary', document.querySelector('.settings-disclosure > summary'))
    sample('blocked row state', document.querySelector('.status--caution'))
    sample('unavailable row state', document.querySelector('.status--unknown'))
    sample('ok row state', document.querySelector('.status--success'))
    sample('profit value', document.querySelector('.money--gain'))
    sample('loss value', document.querySelector('.money--loss'))

    // Status tones the current page does not happen to show, measured from the shared treatments
    // themselves rather than asserted from token values.
    const probe = document.createElement('span')
    probe.textContent = 'probe'
    document.body.append(probe)
    for (const tone of ['success', 'failure', 'busy', 'unknown', 'idle']) {
      probe.className = `status status--${tone}`
      sample(`status tone ${tone}`, probe)
    }
    probe.remove()

    return samples
  }, only)
}

/**
 * Fails the run when a pair that must be measured was not. A `sample` whose element is absent is
 * skipped silently, which is how the removal of the Crafting Profit introduction left the `page intro`
 * pair unmeasured while the sample-count floor kept passing (STORY-WEB-015 F001). A missing name, a
 * name no `sample` call produced, and an unusable ratio are all reported here instead of counting as
 * coverage.
 */
function assertMeasured(samples, required, where) {
  const unmeasured = required.filter((name) => {
    const taken = samples.find((sample) => sample.name === name)
    return taken === undefined || !Number.isFinite(taken.ratio)
  })
  check(
    unmeasured.length === 0,
    `${where}: no measurable element for ${unmeasured.join(', ')}. That contrast pair was not ` +
      'measured, so it cannot count as coverage — point the sample at a rendered element.'
  )
}

/**
 * The destinations the shell actually rendered, in document order, as their `data-test` names.
 *
 * Both the areas this check must cover and the navigation stops the focus order must contain are
 * derived from this rather than from a literal count. A count written here goes stale the day a
 * destination is added — which is exactly what happened to the four Crafting Discovery and Ectoplasm
 * Salvage arrived with (STORY-WEB-017 F001/F002).
 */
async function renderedDestinations(page) {
  return page.$$eval('[data-test="screen-nav"] .site-nav__link', (links) =>
    links.map((link) => link.getAttribute('data-test'))
  )
}

async function focusWalk(page, stepCount) {
  const focused = []
  for (let step = 0; step < stepCount; step += 1) {
    await page.keyboard.press('Tab')
    focused.push(
      await page.evaluate(() => {
        const active = document.activeElement
        if (active === null) return null
        const style = getComputedStyle(active)
        return {
          tag: active.tagName,
          test: active.getAttribute('data-test'),
          text: (active.textContent ?? '').replace(/\s+/g, ' ').trim().slice(0, 40),
          outlineStyle: style.outlineStyle,
          outlineWidth: Number.parseFloat(style.outlineWidth)
        }
      })
    )
  }
  return focused
}

async function run() {
  const bundle = requireFreshBundle()

  const browserPath = resolveBrowserPath()
  const stub = await startStubOrigin({ port: PORT, distDir: DIST_DIR, answerApi })
  console.log(`Browser : ${browserPath}`)
  console.log(`Bundle  : ${bundle}`)
  console.log(`Page    : ${stub.origin} (stub backend in this process)\n`)

  const browser = await chromium.launch({ executablePath: browserPath })
  const page = await newLocalePage(browser, { viewport: VIEWPORTS[0] })
  await session.install(page, stub.origin)
  const pageErrors = []
  page.on('pageerror', (error) => pageErrors.push(String(error)))
  const browserCalls = []
  page.on('response', (response) => browserCalls.push(new URL(response.url()).pathname))

  try {
    // What this script is about to answer with: a fixture that is not a possible response makes
    // every comparison below agree with the wrong thing.
    record('every controlled row is a valid CraftingRow answer', checkRowContract(profitRows()))

    await page.goto(`${stub.origin}/home`, { waitUntil: 'networkidle', timeout: TIMEOUT_MS })
    check(
      stub.servedCount() > 0,
      `The page at ${stub.origin} was not served by this script — stop whatever else is listening ` +
        'on that port. Nothing was checked.'
    )
    record('page served by this script', `${stub.servedCount()} requests answered so far`)

    // 1. What follows has to cover what the shell offers. A destination in the navigation with no
    // `AREAS` entry gets no heading, title, `aria-current` or reflow check at all, and an entry for a
    // destination that no longer exists cannot open — both are reported here, by name, rather than
    // leaving the per-viewport line claiming a coverage the list no longer has.
    const navStopNames = await renderedDestinations(page)
    const navIds = navStopNames.map((name) => String(name).replace(/^nav-/, ''))
    check(navIds.length > 0, 'The shell rendered no navigation destination, so nothing could be covered.')
    const uncovered = navIds.filter((id) => !AREAS.some((area) => area.id === id))
    check(
      uncovered.length === 0,
      `The navigation offers ${uncovered.join(', ')}, which this check does not cover — add an AREAS ` +
        'entry naming its heading and its ready selector, or that destination stays unchecked.'
    )
    const absent = AREAS.map((area) => area.id).filter((id) => !navIds.includes(id))
    check(
      absent.length === 0,
      `This check covers ${absent.join(', ')}, which the navigation no longer offers: ${navIds.join(', ')}.`
    )
    record(`all ${navIds.length} rendered destinations are covered by this check`, navIds.join(', '))

    // 2. Every area reachable by its own URL, named and marked at supported desktop widths.
    for (const viewport of VIEWPORTS) {
      await page.setViewportSize({ width: viewport.width, height: viewport.height })
      // The headings this pass actually read, reported below: a step line that only claims "reflow"
      // cannot show which labels were compared, which is what STORY-WEB-022 needs from this run.
      const namedAreas = []
      for (const area of AREAS) {
        await openArea(page, stub.origin, area)

        check(
          (await textOf(page, '[data-page-heading]')) === area.heading,
          `${area.id} at ${viewport.name}: the page heading did not read "${area.heading}".`
        )
        check(
          (await page.title()) === (area.title ?? `${area.heading} · GW2 Crafting Tool · Unofficial fan project`),
          `${area.id}: the document title did not name the area (${await page.title()}).`
        )
        const current = await page.$eval('[aria-current="page"]', (link) => ({
          test: link.getAttribute('data-test'),
          href: link.getAttribute('href')
        }))
        check(
          current.test === `nav-${area.id}` && current.href === (area.href ?? `#/${area.id}`),
          `${area.id}: the marked destination was ${current.test} (${current.href}).`
        )

        const overflow = await pageOverflow(page)
        check(
          overflow.scrollWidth <= overflow.clientWidth + 1,
          `${area.id} at ${viewport.name}: the page itself scrolls horizontally ` +
            `(${overflow.scrollWidth} > ${overflow.clientWidth}).`
        )
        namedAreas.push(`${area.id} "${area.heading}"`)
      }
      record(
        `all ${AREAS.length} areas are named, marked and reflow at ${viewport.name}`,
        `no page-level horizontal scrolling; heading and title verified for ${namedAreas.join(', ')}`
      )
    }

    // 3. The wide comparison table keeps its scrolling local, and is reachable by keyboard.
    await page.setViewportSize({ width: 1024, height: 900 })
    await openArea(page, stub.origin, PROFIT_AREA)
    const region = await page.$eval('.table-region', (element) => ({
      scrollWidth: element.scrollWidth,
      clientWidth: element.clientWidth,
      tabindex: element.getAttribute('tabindex'),
      role: element.getAttribute('role'),
      label: element.getAttribute('aria-label')
    }))
    check(
      region.scrollWidth > region.clientWidth,
      'The table did not overflow its region at1024px, so this check proved nothing.'
    )
    check(
      region.tabindex === '0' && region.role === 'region' && region.label !== null,
      `The scrollable region is not a named, focusable region: ${JSON.stringify(region)}`
    )
    record(
      'table scrolling stays inside its own region at1024px',
      `region ${region.clientWidth}px wide holds ${region.scrollWidth}px of columns`
    )

    // 4. The money column both tables render from a backend total, on screen and reading exactly the
    // amount this script supplied for each row. The column step 3 measured was a column of missing
    // markers while the fixture omitted the field. The display filters are switched off so every
    // fixture row is included — the supplied zero of the zero-count row and the missing marker of the
    // row with no result among them.
    await page.setViewportSize({ width: 1440, height: 900 })
    await openArea(page, stub.origin, PROFIT_AREA)
    await showEveryRow(page)
    const profitCells = await moneyColumn(page, 'profit-row', 'total-sell-value')
    check(
      profitCells.length === profitRows().length,
      `${PROFIT_AREA.id}: ${profitCells.length} of ${profitRows().length} supplied rows were on ` +
        'screen, so the column was compared against only part of the fixture.'
    )
    const profitColumn = checkSuppliedColumn(
      profitCells,
      '"Sell value"',
      PROFIT_AREA.id,
      'totalSellValueCopper'
    )
    // The Materials column of the same rows: the row with no result must read the missing marker
    // rather than another row's amount, and this is the cell that says so on screen.
    const ownMaterialsColumn = checkSuppliedColumn(
      await moneyColumn(page, 'profit-row', 'materials'),
      '"Materials"',
      PROFIT_AREA.id,
      'totalMaterialsCopper'
    )
    // The same rows under Discovery's own column heading, on the area that renders them.
    const discoveryArea = areaOf('discovery')
    await openArea(page, stub.origin, discoveryArea)
    const discoveryColumn = checkSuppliedColumn(
      await moneyColumn(page, 'discovery-row', 'discovery-sell-value'),
      '"Sell value"',
      discoveryArea.id,
      'totalSellValueCopper'
    )
    record(
      'both tables show the supplied total sell value, and no result means no amount',
      `${PROFIT_AREA.id} "Sell value": ${profitColumn}; ` +
        `${PROFIT_AREA.id} "Materials": ${ownMaterialsColumn}; ` +
        `${discoveryArea.id} "Sell value": ${discoveryColumn}`
    )

    // 5. Browser zoom: doubling the text size must reflow, not overflow the page.
    await page.setViewportSize({ width: 1440, height: 900 })
    await openArea(page, stub.origin, PROFIT_AREA)
    await page.evaluate(() => {
      document.documentElement.style.fontSize = '200%'
    })
    const zoomed = await pageOverflow(page)
    check(
      zoomed.scrollWidth <= zoomed.clientWidth + 1,
      `At 200% text size the page scrolls horizontally (${zoomed.scrollWidth} > ${zoomed.clientWidth}).`
    )
    check(
      (await page.$eval('[data-page-heading]', (h) => h.getBoundingClientRect().height)) > 0,
      'The page heading was not rendered at 200% text size.'
    )
    await page.evaluate(() => {
      document.documentElement.style.fontSize = ''
    })
    record('reflows at 200% text size', `${zoomed.scrollWidth}px content in ${zoomed.clientWidth}px`)

    // 6. Keyboard: the skip link and every destination are focusable, visibly, in document order.
    // The walk is as long as the shell's own navigation, and the stops after the skip link must be
    // exactly that navigation, in its order — a count written here would only assert an older shell.
    await openArea(page, stub.origin, PROFIT_AREA)
    const walk = await focusWalk(page, navStopNames.length + 1)
    check(walk[0]?.test === null && walk[0]?.tag === 'A', `First stop was not the skip link: ${JSON.stringify(walk[0])}`)
    const navStops = walk.slice(1).map((stop) => stop?.test ?? null)
    check(
      navStops.length === navStopNames.length &&
        navStops.every((stop, index) => stop === navStopNames[index]),
      `Expected the ${navStopNames.length} rendered destinations in the focus order ` +
        `(${navStopNames.join(', ')}), saw ${navStops.join(', ')}.`
    )
    const invisibleFocus = walk.filter(
      (stop) => stop === null || stop.outlineStyle === 'none' || stop.outlineWidth < 1
    )
    check(
      invisibleFocus.length === 0,
      `Keyboard focus was not visible on: ${JSON.stringify(invisibleFocus)}`
    )
    record('keyboard focus order and visible focus', walk.map((stop) => stop.test ?? 'skip link').join(' → '))

    // 7. Enter on a focused destination opens it, and the new page's heading takes focus.
    await page.focus('[data-test="nav-bank"]')
    await page.keyboard.press('Enter')
    await page.waitForSelector('[data-test="bank-slots"]', { timeout: TIMEOUT_MS })
    const focusedAfterNavigation = await page.evaluate(
      () => document.activeElement?.getAttribute('data-test') ?? null
    )
    check(
      focusedAfterNavigation === 'page-heading',
      `After keyboard navigation the focus sat on ${focusedAfterNavigation}.`
    )
    check(
      (await textOf(page, '[data-page-heading]')) === 'Bank',
      'Enter on the Bank destination did not open the Bank area.'
    )
    record('destinations are operable by keyboard', 'Enter opened Bank and focused its heading')

    // 8. Contrast of the combinations actually rendered, not of the token values.
    await openArea(page, stub.origin, PROFIT_AREA)
    // Two of the display filters hide exactly the rows whose treatments are measured here (a loss
    // and a zero count), so they are switched off; it changes nothing about the styles measured.
    await showEveryRow(page)
    const profitSamples = await measureContrast(page)
    const samples = profitSamples
    assertMeasured(samples, [REQUIRED_SAMPLE], `contrast on ${PROFIT_AREA.id}`)
    check(samples.length >= 15, `Too few contrast samples were taken: ${samples.length}`)
    const failures = samples.filter((sample) => {
      const isLargeText = sample.fontSize >= 24 || (sample.fontSize >= 18.66 && sample.bold)
      return sample.ratio < (isLargeText ? 3 : 4.5)
    })
    check(
      failures.length === 0,
      `Insufficient contrast: ${failures
        .map((sample) => `${sample.name} ${sample.ratio.toFixed(2)}:1 (${sample.color} on ${sample.background})`)
        .join('; ')}`
    )
    const worst = samples.reduce((lowest, sample) => (sample.ratio < lowest.ratio ? sample : lowest))
    const heading = samples.find((sample) => sample.name === REQUIRED_SAMPLE)
    record(
      `${samples.length} rendered text/background pairs meet WCAG AA`,
      `lowest ${worst.name} at ${worst.ratio.toFixed(2)}:1; ${REQUIRED_SAMPLE} measured on ` +
        `${PROFIT_AREA.id} at ${heading.ratio.toFixed(2)}:1`
    )

    // 9. The required-pair guard is what turns a vanished target into a failure. With the rendered
    // page heading taken out of the page, the same measurement must report the pair as unmeasured
    // rather than return a smaller set that still satisfies the sample floor above.
    const headingRemoved = await page.evaluate(() => {
      document.querySelector('[data-page-heading]')?.remove()
      return document.querySelector('[data-page-heading]') === null
    })
    check(headingRemoved, 'The control could not remove the page heading, so it proved nothing.')
    const control = await measureContrast(page, { only: [REQUIRED_SAMPLE] })
    check(
      control.length === 0,
      `The control still measured something without the page heading: ${JSON.stringify(control)}`
    )
    let reported = null
    try {
      assertMeasured(control, [REQUIRED_SAMPLE], 'control')
    } catch (error) {
      reported = error
    }
    check(
      reported !== null && reported.message.includes(REQUIRED_SAMPLE),
      `A missing contrast target did not fail the check: ${reported?.message ?? 'nothing was thrown'}`
    )
    record('a missing contrast target fails the check', reported.message)

    // 10. Reduced motion: the decorative transitions are actually switched off.
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await openArea(page, stub.origin, PROFIT_AREA)
    const durations = await page.evaluate(() =>
      [...document.querySelectorAll('.site-nav__link, .button--primary')].map(
        (element) => getComputedStyle(element).transitionDuration
      )
    )
    check(
      durations.length > 0 && durations.every((duration) => duration === '0s'),
      `Transitions still run under prefers-reduced-motion: ${durations.join(', ')}`
    )
    await page.emulateMedia({ reducedMotion: null })
    record('reduced-motion preference respected', `${durations.length} controls at 0s`)

    // 11. Nothing in any of the above submitted a synchronization or called another host (the session
    // helper also aborts and records any off-origin request, and rejects unlisted routes and methods).
    check(
      stub.requestsTo('/api/sync').length === 0 && stub.requestsTo('/api/prices').length === 0,
      `Navigating submitted a synchronization request: ${JSON.stringify(stub.requestsTo('/api'))}`
    )
    const foreignCalls = browserCalls.filter(
      (path) => path !== '/' && path !== '/home' && !path.startsWith('/api/') && !path.startsWith('/assets/')
    )
    check(foreignCalls.length === 0, `Calls outside the backend API and page assets: ${foreignCalls.join(', ')}`)
    check(pageErrors.length === 0, `Uncaught page errors: ${pageErrors.join(' | ')}`)
    const unexpectedWrites = stub.requests.filter((request) => request.method !== 'GET' && request.path !== '/api/session' &&
      !['/api/crafting/profit', '/api/crafting/discovery'].includes(request.path))
    check(unexpectedWrites.length === 0, `Unexpected non-read requests: ${JSON.stringify(unexpectedWrites)}`)
    record(
      'no synchronization, no foreign call, no page error',
      `${stub.requests.length} API requests; ${session.verify()}`
    )

    console.log(`\nLayout and accessibility browser check PASSED (${steps.length} steps).`)
    console.log('Every backend answer was produced by this script; no real data was read or written.')
  } finally {
    await browser.close()
    stub.close()
  }
}

run().catch((error) => {
  console.error(`\nLayout and accessibility browser check FAILED after ${steps.length} step(s): ${error.message}`)
  process.exitCode = 1
})
