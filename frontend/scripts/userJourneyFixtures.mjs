import assert from 'node:assert/strict'
import { bankSnapshot, materials, tableResponse, detailResponse, scopeOf, node, DEFAULTS, TABLE, DETAIL } from './reservationBrowserFixtures.mjs'

export const KEY_A = 'synthetic-journey-key-A'
export const KEY_B = 'synthetic-journey-key-B'
export const BAD_KEY = 'synthetic-journey-refused-key'
export const ACCOUNT_A = '00000000-0000-4000-8000-000000000243'
export const ACCOUNT_B = '00000000-0000-4000-8000-000000000244'
export const FORGE_FIXED = -3105801
export const FORGE_VARIABLE = -3105802

/* ---- Mystic Forge destination: literal backend answers (web.dto.MysticForgeDtos); the browser derives none of them. ---- */
const fItem = (itemId, name) => ({ itemId, name, iconUrl: null, wikiUrl: null })
const fRow = (recipeId, outputItemId, name, itemType, itemSubtype, category, extra = {}) => ({
  recipeId, outputItemId, name, iconUrl: null, itemType, itemSubtype, category, outcome: 'FIXED', outputCount: 1,
  expectedMean: null, expectedMax: null, buyUnitCopper: 5000, sellUnitCopper: 6000, sourcePage: null, sourceRevision: null,
  wikiUrl: null, ingredientKinds: 3, ...extra })
export const FORGE_BOW = -7001
export const FORGE_SCRAP = -7002
export const FORGE_CLOVER = -1100000001
const FORGE_FILLER = Array.from({ length: 40 }, (_, index) =>
  fRow(-7100 - index, 87100 + index, `Filler Sword ${String(index).padStart(2, '0')}`, 'Weapon', 'Sword', 'WEAPONS'))
export const forgeCatalogue = {
  status: 'OK', source: 'wiki', license: 'CC BY-NC-SA', recipeCount: 43, referenceCount: 1, completing: false,
  recipes: [
    fRow(FORGE_BOW, 87001, 'Sunrise Longbow', 'Weapon', 'LongBow', 'WEAPONS', { rarity: 'Exotic' }),
    fRow(FORGE_SCRAP, 19745, 'Gossamer Scrap', 'CraftingMaterial', null, 'MATERIALS',
      { outcome: 'EXPECTED', outputCount: 10, expectedMean: '18.92', expectedMax: 40, buyUnitCopper: 100, sellUnitCopper: 120 }),
    fRow(FORGE_CLOVER, 19675, 'Mystic Clover', 'CraftingMaterial', null, 'MATERIALS',
      { outcome: 'REFERENCE_RANDOM', outputCount: 0, buyUnitCopper: null, sellUnitCopper: null }),
    ...FORGE_FILLER]
}
const fNode = (itemId, name, o = {}) => ({ item: fItem(itemId, name), needed: 1, fromOwned: 0, fromSurplus: 0, toCraft: 0, toAcquire: 1,
  recipeId: null, recipeSource: null, crafts: 0, minRating: 0, disciplines: null, cutoff: null, children: [], recipeKnown: null,
  performable: true, assignedCharacter: null, hint: null, ...o })
const fFresh = { requestId: 'r', calculationId: 'c', evaluatedAt: '2026-11-15T20:00:00Z', provisional: false, resultAvailable: true,
  accountSources: [], tradingPost: {}, outstandingWork: [], failures: [] }
export const FORGE_DEFAULT_SETTINGS = { priceMode: 'INSTANT_BUY', useOwn: false, valueOwn: false, daily: 'CRAFT', promotions: false, reduce: 'NO' }
const fPart = (itemId, name, quantity, children = []) => ({ item: fItem(itemId, name), quantity, children, currencies: [], copper: null,
  attempts: null, approximate: false, cutoff: null, acquired: 0, progressPercent: 0, coveredByParent: false })
const fStep = (itemId, name, o = {}) => ({ item: fItem(itemId, name), recipeId: null, recipeSource: null, crafts: 0, produced: 0, toAcquire: 0,
  newSurplus: 0, disciplines: null, hint: null, recipeKnown: null, performable: true, assignedCharacter: null, cutoff: null, root: false,
  ingredients: [], ...o })
const fVendor = (itemId, name, count, currencyCosts, o = {}) => ({ item: fItem(itemId, name), needed: count, fromOwned: 0, toAcquire: count,
  unitCopper: null, knownCopper: null, source: 'VENDOR', purchases: count, currencyCosts, hint: null, ...o })
/** Literal backend oracles for Gossamer Scrap#recipe1 (mean 18.92, 1-unit self seed): 2 batches -> 36.84 expected, 1831c margin. */
const SCRAP_BATCHES = { 250: 14, 19: 2 }
const SCRAP_BASE = [[19748, 'Bolt of Gossamer', 250], [19745, 'Gossamer Scrap', 1], [24277, 'Pile of Crystalline Dust', 5], [20796, "Philosopher's Stone", 5]]
export function forgeProject(recipeId, target, requested = {}) {
  const settings = { ...FORGE_DEFAULT_SETTINGS, ...Object.fromEntries(Object.entries(requested).filter(([key]) => key in FORGE_DEFAULT_SETTINGS)) }
  const base = { settings, ownValue: null, clover: null, rootOwned: 0, notes: null, comparison: null, recipeId, requestedTarget: target, complete: false, incompleteReason: null, freshness: fFresh, note: null, seed: null,
    unpricedItems: [], shopping: [], currencies: [], walletKnown: false, goldCostPartial: true, knownGoldCopper: 4200,
    recipeTree: null, ownedItems: [], materialProgress: null, baseIngredients: [], craftingSteps: [] }
  if (recipeId === FORGE_BOW) return { ...base, output: fItem(87001, 'Sunrise Longbow'), outcome: 'FIXED', targetKind: 'OUTPUT_QUANTITY',
    batches: target, guaranteedOutput: null, unpricedItems: [fItem(9001, 'Gift of Fortune')],
    clover: { missing: 18, attempts: 59, percent: 31 },
    ownValue: settings.valueOwn ? { knownCopper: 100, unpricedItems: [] } : null,
    comparison: { unitBuyCopper: 6000, unitSellCopper: 5000, outputBuyTotalCopper: 6000 * target, savingsCopper: 6000 * target - 4200,
      conditional: true, excludesOwnValue: !settings.valueOwn },
    currencies: [{ currencyId: 23, name: 'Spirit Shards', iconUrl: null, wikiUrl: null, needed: 50 * target, owned: null, missing: null },
      { currencyId: 2, name: 'Karma', iconUrl: null, wikiUrl: null, needed: 2100 * 59, owned: null, missing: null }],
    shopping: [fVendor(20796, "Philosopher's Stone", 5 * target, [{ currencyId: 23, name: 'Spirit Shards', count: 50 * target }]),
      fVendor(19925, 'Obsidian Shard', 59, [{ currencyId: 2, name: 'Karma', count: 2100 * 59 }])],
    recipeTree: fPart(87001, 'Sunrise Longbow', target, [fPart(87010, 'Locked Plank', 3 * target, [fPart(19721, 'Glob of Ectoplasm', 9 * target)])]),
    craftingSteps: [
      fStep(87010, 'Locked Plank', { recipeId: 5501, recipeSource: 'CRAFT', recipeKnown: false, performable: false, crafts: 3 * target, produced: 3 * target,
        ingredients: [{ item: fItem(19721, 'Glob of Ectoplasm'), quantity: 9 * target }] }),
      fStep(20796, "Philosopher's Stone", { recipeId: -1000000001, recipeSource: 'VENDOR', crafts: 5 * target, produced: 5 * target, toAcquire: 5 * target }),
      fStep(19675, 'Mystic Clover', { toAcquire: 18, crafts: 59 }),
      fStep(19925, 'Obsidian Shard', { recipeId: -1000000002, recipeSource: 'VENDOR', crafts: 59, produced: 59, toAcquire: 59,
        hint: 'Tactician Deathstrider, Temple of Balthazar (Glorious Victory Waypoint): 2100 Karma each' }),
      fStep(87001, 'Sunrise Longbow', { recipeId, crafts: target, produced: target, root: true })],
    tree: fNode(87001, 'Sunrise Longbow', { needed: target, toCraft: target, toAcquire: 0, recipeId, crafts: target }),
    economics: { outputUnitSellCopper: 5000, expectedGrossProceedsCopper: 4250 * target, feeCopper: 750 * target,
      expectedNetProceedsCopper: 3500 * target, knownShoppingCopper: 4200, goldInputCopper: 4200, currencyInputs: [], unpricedInputs: [],
      marginOnShoppingCopper: 9999999, marginCopper: 3500 * target - 4200, conditional: true, fixedOutput: true } }
  if (recipeId === FORGE_SCRAP) return { ...base, output: fItem(19745, 'Gossamer Scrap'), outcome: 'EXPECTED', targetKind: 'OUTPUT_QUANTITY',
    batches: SCRAP_BATCHES[target] ?? 1, guaranteedOutput: null, goldCostPartial: false, walletKnown: true,
    baseIngredients: SCRAP_BASE.map(([itemId, name, quantity]) => ({ item: fItem(itemId, name), quantity })),
    seed: { externalSeedUnits: 1, reusedSeedUnits: 1, grossGuaranteedOutput: 20, netGuaranteedOutput: 19, grossExpectedOutput: '37.84', netExpectedOutput: '36.84' },
    tree: fNode(19745, 'Gossamer Scrap', { needed: 10, toCraft: 10, toAcquire: 0, recipeId, crafts: SCRAP_BATCHES[target] ?? 1, children: [
      fNode(19748, 'Bolt of Gossamer', { needed: 250, toAcquire: 250 })] }),
    economics: { outputUnitSellCopper: 100, expectedGrossProceedsCopper: 3684, feeCopper: 553,
      expectedNetProceedsCopper: 3131, knownShoppingCopper: 1300, goldInputCopper: 1300, currencyInputs: [], unpricedInputs: [],
      marginOnShoppingCopper: 8888888, marginCopper: 1831, conditional: true, fixedOutput: false } }
  return { ...base, output: fItem(19675, 'Mystic Clover'), outcome: 'REFERENCE_RANDOM', targetKind: 'BATCHES', batches: target,
    guaranteedOutput: null, economics: null, note: 'Random outcome: reference inputs only; no output, profit or completion is claimed.',
    baseIngredients: [{ item: fItem(19925, 'Obsidian Shard'), quantity: 1 }],
    tree: fNode(19675, 'Mystic Clover', { needed: 0, toAcquire: 0, recipeId, crafts: target, children: [
      fNode(19925, 'Obsidian Shard', { needed: target, toAcquire: target })] }) }
}

/** Public item summary route: literal applicable cached metadata only (no damage for a material, no invented fields). */
export function forgeItemSummary(itemId) {
  const empty = { type: null, subtype: null, rarity: null, level: null, minPower: null, maxPower: null, damageType: null, defense: null,
    weightClass: null, binding: null, prefix: null, complete: true }
  if (itemId === 87001) return { item: { ...empty, type: 'Weapon', subtype: 'LongBow', rarity: 'Exotic', level: 80, minPower: 970, maxPower: 1100,
    damageType: 'Physical', binding: 'Account' }, instantBuyCopper: 6000, instantSellCopper: 5000, completing: false }
  if (itemId === 19745) return { item: { ...empty, type: 'CraftingMaterial', rarity: 'Basic', level: 0 }, instantBuyCopper: 100, instantSellCopper: 120, completing: false }
  return { item: null, instantBuyCopper: null, instantSellCopper: null, completing: false }
}

const NOTE_ESTIMATE = { perCraftNotes: 1, totalNotes: 1, perCraftCopper: 2, totalCopper: 2, basisRecipeId: 5001,
  variants: [{ recipeId: 5001, outputName: 'Research Note', notesPerBatch: 100, batchCostCopper: 200, per100NotesCopper: 200, basis: true,
    ingredients: [{ itemId: 19721, name: 'Glob of Ectoplasm', count: 1, unitPriceCopper: 200, totalCopper: 200, iconUrl: null }] }] }
const NOTE_COSTS = { walletState: 'KNOWN', goldMarginIsConditional: true, economicsFromHypotheticalCraft: false,
  costs: [{ currencyId: 61, name: 'Research Note', perCraft: 1, total: 1 }], estimate: NOTE_ESTIMATE }

/** Literal backend answers: the browser only displays these; it derives no Forge economics. */
function forgeRow(base, recipeId, name, yieldFacts) {
  return { ...base, recipeId, outputItemId: Math.abs(recipeId), outputName: name, disciplines: '', minRating: 0, craftableCount: 19,
    totalSellValueCopper: 3684, totalProfitCopper: 1831, profitCopper: 96, blockedReason: 'NONE', expectedYield: yieldFacts }
}
const FIXED_YIELD = { source: 'MYSTIC_FORGE', estimated: false, expectedOutputPerCraft: null, minOutput: 1, maxOutput: 1,
  expectedSellableUnitsTotal: null, guaranteedSellableUnitsTotal: null, reusedSeedUnits: 0 }
const VARIABLE_YIELD = { source: 'MYSTIC_FORGE', estimated: true, expectedOutputPerCraft: '18.92', minOutput: 10, maxOutput: 40,
  expectedSellableUnitsTotal: '36.84', guaranteedSellableUnitsTotal: 19, reusedSeedUnits: 1 }

function forgeTable(input, id) {
  const response = tableResponse(input, id)
  response.rows[0] = { ...response.rows[0], currencyCosts: NOTE_COSTS }
  if (response.settings.allowMysticForge === true) {
    const base = response.rows[0]
    response.rows.unshift(forgeRow(base, FORGE_FIXED, 'Mystic Crystal', FIXED_YIELD), forgeRow(base, FORGE_VARIABLE, 'Gossamer Scrap', VARIABLE_YIELD))
  }
  response.rowCount = response.rows.length
  return response
}

function forgeDetail(input) {
  const settings = { ...DEFAULTS, ...input.calculation.settings }
  const row = forgeTable({ settings, scope: input.calculation.scope }, 'forge-detail').rows.find(candidate => candidate.recipeId === input.recipeId)
  assert.ok(row, `Forge detail requested for a row the table did not offer: ${input.recipeId}`)
  if (input.recipeId === 11) return { ...detailResponse(input), row }
  let tree = null
  if (input.recipeId === FORGE_VARIABLE) {
    tree = node({ itemId: 19745, itemName: 'Gossamer Scrap', requestedQuantity: 19, craftedQuantity: 19, recipeId: FORGE_VARIABLE, craftCount: 2,
      producedQuantity: 19, methods: ['CRAFT'], effectiveCostCopper: 1300, effectiveUnitCostCopper: 68, effectiveUnitCostApproximate: true,
      forgeStep: { source: 'MYSTIC_FORGE', expectedOutputPerCraft: '18.92', minOutput: 10, maxOutput: 40, batches: 2, grossProduced: 20,
        reusedSeed: 1, guaranteedProducedTotal: 19, expectedProducedTotal: '36.84', usedQuantity: 0, surplusQuantity: 0 },
      children: [node({ itemId: 20796, itemName: "Philosopher's Stone", requestedQuantity: 10, boughtQuantity: 10, methods: ['BUY'],
        effectiveCostCopper: 100,
        forgeStep: { source: 'VENDOR', expectedOutputPerCraft: null, minOutput: 10, maxOutput: 10, batches: 1, grossProduced: 10,
          reusedSeed: 0, guaranteedProducedTotal: 10, expectedProducedTotal: null, usedQuantity: 10, surplusQuantity: 0 },
        currencies: [{ currencyId: 23, name: 'Spirit Shard', quantity: 1, fromWallet: 1, walletBalance: 5, iconUrl: null }] })] })
  }
  return { recipeId: input.recipeId, status: 'CALCULATED', calculation: { scope: scopeOf(input.calculation.scope), settings },
    consistency: 'FRESH_CALCULATION', calculatedAt: '2026-11-15T20:00:00Z', row,
    treeStatus: tree === null ? 'UNAVAILABLE' : 'AVAILABLE', treeBasis: 'SELECTED_RESULT_OUTPUT_QUANTITY', tree }
}

export const storageKey = account => `gw2.materialProtection.v1.${account}`

/** Strict scripted HTTP boundary. All quantities/economics are backend answers, not derived here. */
export function createJourneyBackend() {
  const failures = []
  const calls = []
  const proofs = []
  let context = null
  let account = null
  let sequence = 0
  let stale = false
  let holdBank = false
  let heldBank = null
  let heldTask = null
  let holdProfit = false
  let forgeMode = false
  let holdForgeProject = false
  let heldForge = null
  let heldProfit = null

  function snapshot(owner = account) {
    const value = bankSnapshot(300)
    value.slots[0].itemName = owner === ACCOUNT_B ? 'B Copper Ore' : 'A Copper Ore'
    if (stale) {
      value.slots[0].count = 42
      value.freshness = { status: 'STALE', completedAt: '2020-01-01T00:00:00Z' }
    } else if (sequence > 0) value.slots[0].count = 77
    return value
  }

  function answerApi({ request, response, url, body, sendJson }) {
    const path = url.pathname
    const key = request.headers['x-gw2-api-key']
    const ticket = request.headers['x-account-context']
    calls.push({ path, method: request.method, account, context: ticket ?? null, body })
    try {
      for (const secret of [KEY_A, KEY_B, BAD_KEY]) {
        assert.ok(!url.href.includes(secret) && !body.includes(secret), 'A key entered a URL or body')
      }
      if (path === '/api/session') {
        assert.equal(request.method, 'POST')
        assert.equal(body, '')
        assert.ok([KEY_A, KEY_B, BAD_KEY].includes(key), 'Unexpected proof key')
        if (key === BAD_KEY) return sendJson(401, { error: 'INVALID_CREDENTIAL', message: 'Controlled key refusal.' })
        account = key === KEY_A ? ACCOUNT_A : ACCOUNT_B
        context = `journey-context-${proofs.length + 1}`
        proofs.push({ account, context })
        return sendJson(200, { accountId: account, accessContext: context,
          expiresAt: '2099-01-01T00:00:00Z', grants: ['account', 'inventories', 'characters', 'unlocks'] })
      }
      if (path === '/api/mystic-forge/recipes') {
        assert.equal(request.method, 'GET')
        return sendJson(200, forgeCatalogue)
      }
      if (path === '/api/mystic-forge/project') {
        assert.equal(request.method, 'POST')
        assert.notEqual(context, null, 'Forge project preceded proof')
        assert.equal(ticket, context, 'Wrong account context on Forge project')
        const input = JSON.parse(body)
        const value = forgeProject(input.recipeId, input.target, input)
        if (holdForgeProject) {
          holdForgeProject = false
          heldForge = () => sendJson(200, value)
          return
        }
        return sendJson(200, value)
      }
      if (path === '/api/mystic-forge/menu-items') {
        assert.equal(request.method, 'GET')
        assert.equal(ticket, undefined, 'Public menu item sets carried account context')
        assert.equal(key, undefined, 'Public menu item sets carried a key')
        const ids = [19721, 24277, 44602, 23041, 89409, 67027, 19986, 19745, 87001]
        return sendJson(200, { forgeItemIds: ids, craftingItemIds: ids })
      }
      const summary = /^\/api\/mystic-forge\/items\/(\d+)\/summary$/.exec(path)
      if (summary) {
        assert.equal(request.method, 'GET')
        assert.equal(ticket, undefined, 'Public Forge item summary carried account context')
        assert.equal(key, undefined, 'Public Forge item summary carried a key')
        return sendJson(200, forgeItemSummary(Number(summary[1])))
      }
      const sharedItemRead = ['/api/items/metadata', '/api/items/prices', '/api/items/order-books'].includes(path)
      if (sharedItemRead) assert.equal(ticket, undefined, `Public item read carried account context on ${path}`)
      else {
        assert.notEqual(context, null, `Protected request preceded proof: ${path}`)
        assert.equal(ticket, context, `Wrong account context on ${path}`)
      }
      const keyed = ['/api/sync/account', '/api/sync/account/bank'].includes(path)
      assert.equal(key, keyed ? (account === ACCOUNT_A ? KEY_A : KEY_B) : undefined, `Wrong key forwarding on ${path}`)
      if (path === '/api/session/logout') {
        assert.equal(request.method, 'POST')
        assert.equal(body, '')
        context = null
        account = null
        response.writeHead(204)
        return response.end()
      }
      if (path === '/api/sync/account/bank' || path === '/api/sync/account') {
        assert.equal(request.method, 'POST')
        assert.deepEqual(JSON.parse(body), {})
        const automatic = path.endsWith('/bank')
        return sendJson(202, { taskId: automatic ? 'bank-refresh' : 'account-refresh',
          operation: automatic ? 'BANK_SYNC' : 'ACCOUNT_SYNC',
          statusUrl: `/api/sync/tasks/${automatic ? 'bank-refresh' : 'account-refresh'}`, coversRequest: true })
      }
      if (path === '/api/sync/tasks/bank-refresh') {
        assert.equal(request.method, 'GET')
        assert.equal(heldTask, null, 'Duplicate automatic task polling while first response held')
        heldTask = () => sendJson(200, { taskId: 'bank-refresh', operation: 'BANK_SYNC', state: 'FAILED',
          failure: { code: 'UPSTREAM_UNAVAILABLE', message: 'Controlled refresh failure.' } })
        return
      }
      if (path === '/api/sync/tasks/account-refresh') {
        assert.equal(request.method, 'GET')
        stale = false
        sequence += 1
        return sendJson(200, { taskId: 'account-refresh', operation: 'ACCOUNT_SYNC', state: 'SUCCEEDED', failure: null })
      }
      if (path === TABLE || path === DETAIL) {
        assert.equal(request.method, 'POST')
        const input = JSON.parse(body)
        if (path === TABLE && holdProfit) {
          holdProfit = false
          const value = tableResponse(input, 'held-profit-answer')
          value.rows[0].outputName = 'Held Profit Answer'
          heldProfit = () => sendJson(200, value)
          return
        }
        if (forgeMode) return sendJson(200, path === TABLE ? forgeTable(input, 'forge-table') : forgeDetail(input))
        return sendJson(200, path === TABLE ? tableResponse(input, 'journey-result') : detailResponse(input))
      }
      assert.equal(request.method, 'GET')
      assert.equal(body, '')
      if (path === '/api/account/bank') {
        const value = snapshot()
        if (holdBank && account === ACCOUNT_A) {
          holdBank = false
          value.slots[0].itemName = 'Late A stack'
          value.slots[0].count = 999
          heldBank = () => sendJson(200, value)
          return
        }
        return sendJson(200, value)
      }
      if (path === '/api/account/materials') return sendJson(200, materials)
      if (path === '/api/account/characters') return sendJson(200, { state: 'AVAILABLE', characterCount: 0, characters: [],
        freshness: { status: 'CURRENT', completedAt: '2099-01-01T00:00:00Z', refresh: 'CURRENT' } })
      if (path === '/api/items/metadata') {
        assert.equal(url.searchParams.get('ids'), '19721,24277,44602,23041,89409,67027,19986')
        return sendJson(200, { items: [19721, 24277, 44602, 23041, 89409, 67027, 19986].map(itemId => ({
          itemId, name: itemId === 19721 ? 'Glob of Ectoplasm' : itemId === 24277 ? 'Pile of Crystalline Dust' : 'Salvage tool', iconUrl: null
        })) })
      }
      if (path === '/api/items/prices') {
        assert.equal(url.searchParams.get('ids'), '19721,24277')
        return sendJson(200, { prices: [
          { itemId: 19721, buyUnitCopper: 100, sellUnitCopper: 120 },
          { itemId: 24277, buyUnitCopper: 200, sellUnitCopper: 240 }
        ] })
      }
      if (path === '/api/items/order-books') {
        assert.equal(url.searchParams.get('ids'), '19721,24277')
        // Depth deep enough that journey amounts are priced at the unit quotes along the book.
        return sendJson(200, { books: [
          { itemId: 19721, state: 'READY', fresh: true,
            sells: [{ unitPrice: 120, cumulativeQuantity: 100000 }, { unitPrice: 125, cumulativeQuantity: 200000 }],
            buys: [{ unitPrice: 100, cumulativeQuantity: 100000 }, { unitPrice: 96, cumulativeQuantity: 200000 }] },
          { itemId: 24277, state: 'READY', fresh: true,
            sells: [{ unitPrice: 240, cumulativeQuantity: 100000 }, { unitPrice: 250, cumulativeQuantity: 200000 }],
            buys: [{ unitPrice: 200, cumulativeQuantity: 100000 }, { unitPrice: 190, cumulativeQuantity: 200000 }] }
        ] })
      }
      if (path === '/api/account/luck') return sendJson(200, {
        consumedLuck: 14134, currentLuckMagicFindPercent: 50, cumulativeLuckForCurrentPercent: 13790,
        nextMagicFindPercent: 51, cumulativeLuckForNextPercent: 14550, luckRemainingToNextPercent: 416,
        luckRemainingToCap: 4281316, cumulativeLuckForCap: 4295450, fetchedAt: '2099-01-01T00:00:00Z',
        targets: [{ kind: 'PLUS_5', magicFindPercent: 55, cumulativeLuck: 17930, luckRemaining: 3796 }]
      })
      if (path === '/api/crafting/selector-options') return sendJson(200, {
        defaultScopeKind: 'ALL', disciplines: ['Armorsmith'], characterOptionCount: 0, characterOptions: [] })
      if (path === '/api/account/feedback/unread') return sendJson(200, { count: 0 })
      if (path === '/api/account/feedback/tickets') return sendJson(200, [])
      if (path === '/api/system/status') return sendJson(200, { globalHealth: 'OK', priceHealth: 'OK',
        accountLastRefreshedAt: '2099-01-01T00:00:00Z' })
      if (path === '/api/system/status/details') return sendJson(403, { error: 'FORBIDDEN', message: 'Not an owner account.' })
      assert.fail(`Unexpected controlled route ${path}`)
    } catch (error) {
      failures.push(error.message)
      sendJson(400, { error: 'INVALID_JOURNEY_REQUEST', message: error.message })
    }
  }

  return { answerApi, calls, proofs, failures,
    staleBank() { stale = true },
    useForgeFixtures() { forgeMode = true },
    holdNextForgeProject() { holdForgeProject = true },
    hasHeldForge: () => heldForge !== null,
    releaseForge() { heldForge?.(); heldForge = null },
    holdNextBank() { holdBank = true },
    hasHeldBank: () => heldBank !== null,
    hasHeldTask: () => heldTask !== null,
    holdNextProfit() { holdProfit = true },
    hasHeldProfit: () => heldProfit !== null,
    releaseProfit() { heldProfit?.(); heldProfit = null },
    releaseBank() { heldBank?.(); heldBank = null },
    failRefresh() { heldTask?.(); heldTask = null },
    verify() { assert.deepEqual(failures, [], 'Controlled HTTP boundary violations') },
    cleanup() { heldForge?.(); heldForge = null; heldBank?.(); heldTask?.(); heldProfit?.(); heldBank = null; heldTask = null; heldProfit = null }
  }
}
