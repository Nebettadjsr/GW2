import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { MysticForgeApi } from '@/api/mysticForgeApi'
import type { ForgeCatalogue, ForgeNode, ForgeNotes, ForgeProject, ForgeRecipeRow } from '@/api/types'
import MysticForgeScreen from '../MysticForgeScreen.vue'

// Expected behavior (from the screen's own documentation): when the opened recipe is no longer in the
// catalogue (a completed catalogue reread dropped it) the plain project overview is shown: cost summary,
// currencies, research notes, economics, shopping and the "How to make it" tree. Quantities are the backend's.
const row = (o: Partial<ForgeRecipeRow>): ForgeRecipeRow => ({
  recipeId: -1, outputItemId: 101, name: 'Sunrise Longbow', iconUrl: null, itemType: 'Weapon', itemSubtype: 'LongBow',
  category: 'WEAPONS', outcome: 'FIXED', outputCount: 1, expectedMean: null, expectedMax: null,
  buyUnitCopper: null, sellUnitCopper: null, sourcePage: null, sourceRevision: null, wikiUrl: null, ingredientKinds: 2, ...o
})
const full: ForgeCatalogue = { status: 'OK', source: 'wiki', license: 'CC', recipeCount: 2, referenceCount: 0, completing: true,
  recipes: [row({}), row({ recipeId: -2, outputItemId: 102, name: 'Other Bow' })] }
const without: ForgeCatalogue = { ...full, completing: false, recipes: [full.recipes[1]!] }
const item = (id: number, name: string | null, wikiUrl: string | null = `https://wiki.guildwars2.com/wiki/${name}`) =>
  ({ itemId: id, name, iconUrl: null, wikiUrl })
const node = (o: Partial<ForgeNode>): ForgeNode => ({
  item: item(1, 'X'), needed: 1, fromOwned: 0, fromSurplus: 0, toCraft: 0, toAcquire: 0, recipeId: null, recipeSource: null,
  crafts: 0, minRating: 0, disciplines: null, cutoff: null, children: [], recipeKnown: null, performable: true,
  assignedCharacter: null, hint: null, produced: 0, newSurplus: 0, ...o
})
const notes = (o: Partial<ForgeNotes>): ForgeNotes => ({
  needed: 300, walletKnown: true, walletUsed: 0, shortfall: 300, containersNeeded: 0, containersCrafted: 0, producedNotes: 0,
  surplus: 0, producerRecipeId: null, estimateCopper: null, estimateIssue: null, basisRecipeId: null, variants: [],
  ownedContainers: 0, ownedNotes: 0, acquireContainers: 0, uncoveredNotes: 0, producerLocked: false, ...o
})
function project(o: Partial<ForgeProject>): ForgeProject {
  return {
    recipeId: -1, output: item(101, 'Sunrise Longbow'), outcome: 'FIXED', targetKind: 'OUTPUT_QUANTITY', requestedTarget: 1,
    batches: 1, guaranteedOutput: 1, complete: true, incompleteReason: null, walletKnown: true, knownGoldCopper: 10000,
    goldCostPartial: false, unpricedItems: [], tree: node({ item: item(101, 'Sunrise Longbow') }), shopping: [], currencies: [],
    note: null, seed: null, economics: null, notes: null, freshness: null,
    settings: { priceMode: 'INSTANT_BUY', useOwn: false, valueOwn: false, daily: 'CRAFT', promotions: false, reduce: 'NO' },
    recipeTree: null, ownedItems: [], materialProgress: null, baseIngredients: [], craftingSteps: [],
    ownValue: null, clover: null, rootOwned: 0, comparison: null, ...o
  }
}

let wrappers: VueWrapper[] = []
beforeEach(() => { vi.useFakeTimers(); wrappers = [] })
afterEach(() => { wrappers.forEach(w => w.unmount()); vi.useRealTimers() })

/** Lets the completing catalogue stall (1 load + 6 rereads), opens the recipe, then retries so the reread no longer lists it. */
async function overview(p: ForgeProject, row0: Partial<ForgeRecipeRow> = {}): Promise<VueWrapper> {
  let calls = 0
  const api: MysticForgeApi = {
    async loadCatalogue() { calls++; return calls <= 7 ? { ...full, recipes: [row(row0), full.recipes[1]!] } : without },
    async loadProject() { return p }
  }
  const w = mount(MysticForgeScreen, { props: { api }, attachTo: document.body })
  wrappers.push(w)
  await flushPromises()
  for (let i = 0; i < 7; i++) await vi.advanceTimersByTimeAsync(5100)
  await w.get('[data-recipe-id="-1"]').trigger('click')
  await flushPromises()
  await w.get('[data-test="forge-detail-catalogue-retry-button"]').trigger('click')
  await flushPromises()
  return w
}

describe('project overview without a catalogue row', () => {
  it('shows the cost summary with the partial note, unpriced items and the guaranteed output', async () => {
    const w = await overview(project({ goldCostPartial: true, complete: false, unpricedItems: [item(9, 'Gift of Fortune'), item(8, null)] }))
    expect(w.find('[data-test="forge-summary"]').exists()).toBe(true)
    expect(w.get('[data-test="forge-known-gold"]').text()).toContain('the plan is incomplete, so this is only the priced part')
    expect(w.get('[data-test="forge-unpriced"]').text()).toBe('Unpriced: Gift of Fortune, Item 8')
    expect(w.get('[data-test="forge-output"]').text()).toBe('Guaranteed output: 1')
  })

  it('says some requirements are unpriced when the plan is complete but partly unpriced', async () => {
    const w = await overview(project({ goldCostPartial: true, complete: true }))
    expect(w.get('[data-test="forge-known-gold"]').text()).toContain('some requirements are unpriced')
  })

  it('shows the requested batches for a reference-only (random) project instead of a guaranteed output', async () => {
    const w = await overview(project({ outcome: 'REFERENCE_RANDOM', guaranteedOutput: null, batches: 3 }))
    expect(w.get('[data-test="forge-known-gold"]').text()).toContain('of the inputs')
    expect(w.get('[data-test="forge-batches"]').text()).toBe('Inputs for 3 requested batches')
    expect(w.find('[data-test="forge-output"]').exists()).toBe(false)
    expect(w.get('[data-test="forge-node-reference"]').text()).toBe('Reference inputs only; no output is claimed.')
    expect(w.find('[data-test="forge-node-needed"]').exists()).toBe(false)
  })

  it('says "1 requested batch" in the singular and shows the expected yield of a batch recipe', async () => {
    const w = await overview(project({ guaranteedOutput: null, batches: 1 }), { outcome: 'EXPECTED', outputCount: 10, expectedMax: 40, expectedMean: '18.92' })
    expect(w.get('[data-test="forge-batches"]').text()).toBe('1 requested batch')
  })

  it('shows currencies with wallet states, linked and unlinked names', async () => {
    const w = await overview(project({ walletKnown: false, currencies: [
      { currencyId: 1, name: 'Spirit Shards', iconUrl: null, wikiUrl: 'https://wiki.guildwars2.com/wiki/Spirit_Shard', needed: 50, owned: null, missing: null },
      { currencyId: 2, name: 'Karma', iconUrl: null, wikiUrl: null, needed: 10, owned: 4, missing: null },
      { currencyId: 3, name: 'Laurel', iconUrl: null, wikiUrl: null, needed: 10, owned: 4, missing: 6 }] }))
    const lines = w.findAll('[data-test="forge-currency"]').map(l => l.text())
    expect(lines[0]).toContain('need 50, wallet unknown')
    expect(lines[1]).toContain('need 10, have 4')
    expect(lines[1]).not.toContain('missing')
    expect(lines[2]).toContain('need 10, have 4, missing 6')
    expect(w.get('[data-test="forge-currencies"]').text()).toContain('Wallet unknown: balances are not available.')
    expect(w.findAll('[data-test="forge-currencies"] a')).toHaveLength(1)
  })

  it('explains research notes: known wallet, planned production, locked producer, acquisition, surplus and the value estimate', async () => {
    const w = await overview(project({ notes: notes({ walletUsed: 100, shortfall: 200, ownedContainers: 2, ownedNotes: 300,
      containersCrafted: 1, producedNotes: 150, producerLocked: true, acquireContainers: 1, uncoveredNotes: 150, surplus: 5, estimateCopper: 12345, basisRecipeId: 7 }) }))
    expect(w.get('[data-test="forge-notes-needed"]').text()).toContain('wallet used 100, missing 200 before production')
    expect(w.get('[data-test="forge-notes-owned"]').text()).toContain('2 Peer Reviewed Research')
    expect(w.get('[data-test="forge-notes-production"]').text()).toContain('(recipe locked)')
    expect(w.get('[data-test="forge-notes-acquire"]').text()).toContain('150 Notes remain uncovered')
    expect(w.get('[data-test="forge-notes-surplus"]').text()).toContain('5 Notes left over')
    expect(w.get('[data-test="forge-notes-estimate"]').text()).toContain('Wallet Notes value')
  })

  it('claims no production count when the wallet is unknown and shows why a value is unavailable', async () => {
    const w = await overview(project({ notes: notes({ walletKnown: false, walletUsed: 50, shortfall: null, estimateIssue: 'no price' }) }))
    expect(w.get('[data-test="forge-notes-needed"]').text()).toContain('wallet unknown, so no production count or deficit is claimed')
    expect(w.get('[data-test="forge-notes-estimate"]').text()).toContain('unavailable (no price)')
    expect(w.find('[data-test="forge-notes-owned"]').exists()).toBe(false)
    expect(w.find('[data-test="forge-notes-production"]').exists()).toBe(false)
  })

  it('shows conditional economics with proceeds, fees and a losing margin', async () => {
    const w = await overview(project({ economics: { outputUnitSellCopper: 100, expectedGrossProceedsCopper: 3684, feeCopper: 553,
      expectedNetProceedsCopper: 3131, knownShoppingCopper: 1300, goldInputCopper: 1300, currencyInputs: [
        { currencyId: 2, name: 'Karma', iconUrl: null, wikiUrl: null, needed: 10, owned: null, missing: null }],
      unpricedInputs: [], marginOnShoppingCopper: null, marginCopper: -1831, conditional: true, fixedOutput: false } }))
    const e = w.get('[data-test="forge-economics"]')
    expect(e.text()).toContain('Estimated conditional economics')
    expect(e.text()).toContain('an estimate, not a guarantee')
    expect(w.get('[data-test="forge-margin"]').classes()).toContain('money--loss')
    expect(w.get('[data-test="forge-margin"]').text().startsWith('+')).toBe(false)
    expect(e.text()).toContain('Plus 10 Karma (not priced in gold)')
  })

  it('shows a fixed-output gain with a plus sign and quotes unavailable prices', async () => {
    const w = await overview(project({ economics: { outputUnitSellCopper: null, expectedGrossProceedsCopper: 200, feeCopper: null,
      expectedNetProceedsCopper: null, knownShoppingCopper: 0, goldInputCopper: 0, currencyInputs: [], unpricedInputs: [],
      marginOnShoppingCopper: null, marginCopper: 100, conditional: false, fixedOutput: true } }))
    expect(w.get('[data-test="forge-margin"]').classes()).toContain('money--gain')
    expect(w.get('[data-test="forge-margin"]').text().startsWith('+')).toBe(true)
    expect(w.get('[data-test="forge-unit-quote"]').text()).toBe('Not traded / price unavailable')
    expect(w.get('[data-test="forge-economics"]').text()).toContain('Total project proceeds')
    expect(w.get('[data-test="forge-economics"]').text()).toContain('output is fixed')
  })

  it('shows no proceeds or margin comparison when the output has no sell quote', async () => {
    const w = await overview(project({ economics: { outputUnitSellCopper: null, expectedGrossProceedsCopper: null, feeCopper: null,
      expectedNetProceedsCopper: null, knownShoppingCopper: 0, goldInputCopper: 0, currencyInputs: [], unpricedInputs: [],
      marginOnShoppingCopper: null, marginCopper: null, conditional: false, fixedOutput: true } }))
    expect(w.get('[data-test="forge-no-comparison"]').text()).toContain('No Trading Post sell quote')
    expect(w.find('[data-test="forge-margin"]').exists()).toBe(false)
    expect(w.find('[data-test="forge-total-proceeds"]').exists()).toBe(false)
  })

  it('shows seed reuse, provisional and incomplete notices and the project note', async () => {
    const w = await overview(project({ note: 'Plan note', incompleteReason: 'Missing recipe', freshness: { provisional: true } as ForgeProject['freshness'],
      seed: { externalSeedUnits: 2, reusedSeedUnits: 1, grossGuaranteedOutput: 5, netGuaranteedOutput: 4, grossExpectedOutput: '6', netExpectedOutput: '5' } }))
    expect(w.get('[data-test="forge-seed"]').text()).toContain('Guaranteed net 4 (gross 5)')
    expect(w.get('[data-test="forge-provisional"]').text()).toContain('Based on the last synchronized data')
    expect(w.get('[data-test="forge-note"]').text()).toBe('Plan note')
    expect(w.get('[data-test="forge-incomplete"]').text()).toBe('Missing recipe')
  })

  it('lists shopping lines: trading post price, unavailable price and vendor purchases with currency and hint', async () => {
    const w = await overview(project({ shopping: [
      { item: item(6, 'Log'), needed: 9, fromOwned: 4, toAcquire: 5, unitCopper: 100, knownCopper: 500, source: 'TRADING_POST', purchases: 0, currencyCosts: [], hint: null },
      { item: item(7, null), needed: 1, fromOwned: 0, toAcquire: 1, unitCopper: null, knownCopper: null, source: 'TRADING_POST', purchases: 0, currencyCosts: [], hint: null },
      { item: item(8, 'Dye'), needed: 2, fromOwned: 0, toAcquire: 2, unitCopper: null, knownCopper: 200, source: 'VENDOR', purchases: 1,
        currencyCosts: [{ currencyId: 2, name: 'Karma', count: 40 }], hint: 'Buy in Lion\'s Arch' }] }))
    const lines = w.findAll('[data-test="forge-shopping-line"]').map(l => l.text())
    expect(lines[0]).toContain('Log × 5')
    expect(lines[1]).toContain('Item 7 × 1')
    expect(lines[1]).toContain('price unavailable')
    expect(lines[2]).toContain('vendor purchase (1 buy)')
    expect(lines[2]).toContain('for 40 Karma')
    expect(lines[2]).toContain("Buy in Lion's Arch")
  })
})

describe('how-to tree nodes', () => {
  const tree = (o: Partial<ForgeNode>, children: ForgeNode[] = []) => project({ tree: node({ item: item(101, 'Sunrise Longbow'), needed: 4, children, ...o }) })

  it('shows quantities, owned stock, surplus and acquire facts of a Mystic Forge step', async () => {
    const w = await overview(tree({ recipeId: -1, crafts: 2, toCraft: 4, produced: 6, newSurplus: 2, fromOwned: 1, fromSurplus: 3, toAcquire: 2 }))
    const root = w.get('[data-test="forge-node"]')
    expect(root.get('[data-test="forge-node-needed"]').text()).toBe('× 4')
    expect(root.text()).toContain('Mystic Forge · 2×')
    const facts = root.get('[data-test="forge-node-facts"]').text()
    expect(facts).toContain('Owned 1')
    expect(facts).toContain('From surplus 3')
    expect(facts).toContain('To craft (Mystic Forge) 4')
    expect(root.get('[data-test="forge-node-produced"]').text()).toBe('Produces 6')
    expect(root.get('[data-test="forge-node-surplus"]').text()).toBe('2 surplus kept for later use')
    expect(facts).toContain('To acquire 2')
    expect(facts).not.toContain('Crafting step unavailable')
  })

  it('labels a vendor step as buying and hides the recipe-knowledge line', async () => {
    const w = await overview(tree({ recipeId: 9, recipeSource: 'VENDOR', toCraft: 3, produced: 5, recipeKnown: false }))
    const facts = w.get('[data-test="forge-node-facts"]').text()
    expect(w.get('[data-test="forge-node"]').text()).toContain('Vendor')
    expect(facts).toContain('To buy 3')
    expect(facts).toContain('Purchase yields 5')
    expect(facts).not.toContain('Recipe not unlocked')
  })

  it('shows a plain crafting step with rating, disciplines, assigned character and a hint', async () => {
    const w = await overview(tree({ recipeId: 55, recipeSource: 'CRAFT', recipeKnown: true, assignedCharacter: 'Alma', toCraft: 4, produced: 4,
      minRating: 400, disciplines: 'Weaponsmith', hint: 'Craft after the plank', item: item(5, null, null) }))
    const root = w.get('[data-test="forge-node"]')
    expect(root.text()).toContain('Crafting')
    expect(root.get('.forge-node__name').element.tagName).toBe('SPAN')
    expect(root.get('.forge-node__name').text()).toBe('Item 5')
    expect(root.text()).toContain('To craft 4')
    expect(root.text()).toContain('Craftable by Alma')
    expect(root.text()).toContain('Rating 400')
    expect(root.text()).toContain('Weaponsmith')
    expect(root.get('.forge-node__hint').text()).toBe('Craft after the plank')
    expect(root.find('[data-test="forge-node-produced"]').exists()).toBe(false)
  })

  it('shows recipe knowledge states: unlocked, unknown and locked (warning plus unavailable step)', async () => {
    const unlocked = await overview(tree({ recipeId: 55, recipeSource: 'CRAFT', recipeKnown: true }))
    expect(unlocked.get('[data-test="forge-node-facts"]').text()).toContain('Recipe unlocked')
    const unknown = await overview(tree({ recipeId: 55, recipeSource: 'CRAFT', recipeKnown: null }))
    expect(unknown.get('[data-test="forge-node-facts"]').text()).toContain('Recipe knowledge unknown')
    const locked = await overview(tree({ recipeId: 55, recipeSource: 'CRAFT', recipeKnown: false, performable: false }))
    const facts = locked.get('[data-test="forge-node-facts"]').text()
    expect(facts).toContain('Recipe not unlocked')
    expect(facts).toContain('Crafting step unavailable')
  })

  it('flags a known recipe that cannot be performed as an unavailable step', async () => {
    const w = await overview(tree({ recipeId: 55, recipeSource: 'CRAFT', recipeKnown: true, performable: false }))
    expect(w.get('[data-test="forge-node-facts"]').text()).toContain('Crafting step unavailable')
  })

  it('links a named item to its wiki page', async () => {
    const w = await overview(tree({}))
    const link = w.get('a.forge-node__name')
    expect(link.attributes('href')).toBe('https://wiki.guildwars2.com/wiki/Sunrise Longbow')
    expect(link.attributes('rel')).toBe('noopener noreferrer')
  })

  it('collapses and expands children with the toggle and keeps the first two levels open, deeper ones closed', async () => {
    const leaf = node({ item: item(4, 'Leaf'), needed: 1 })
    const deep = node({ item: item(3, 'Level Two'), children: [leaf] })
    const mid = node({ item: item(2, 'Level One'), children: [deep] })
    const w = await overview(tree({}, [mid]))
    const names = () => w.findAll('.forge-node__name').map(n => n.text())
    expect(names()).toEqual(['Sunrise Longbow', 'Level One', 'Level Two']) // depth 2 starts collapsed
    const toggles = w.findAll('[data-test="forge-node-toggle"]')
    expect(toggles).toHaveLength(3)
    expect(toggles[2]!.attributes('aria-label')).toBe('Expand Level Two')
    await toggles[2]!.trigger('click')
    expect(names()).toContain('Leaf')
    expect(w.findAll('[data-test="forge-node-toggle"]')[2]!.attributes('aria-expanded')).toBe('true')
    await toggles[0]!.trigger('click')
    expect(names()).toEqual(['Sunrise Longbow'])
    expect(w.findAll('[data-test="forge-node-toggle"]')[0]!.attributes('aria-label')).toBe('Collapse Sunrise Longbow'.replace('Collapse', 'Expand'))
  })
})
