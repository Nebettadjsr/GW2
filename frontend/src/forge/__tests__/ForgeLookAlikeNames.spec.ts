import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { MysticForgeApi } from '@/api/mysticForgeApi'
import type { ForgeAcquisition, ForgeCatalogue, ForgeItem, ForgeProject, ForgeRecipeRow } from '@/api/types'
import MysticForgeScreen from '../MysticForgeScreen.vue'
import { forgeIngredientNamer } from '../forgeIngredientName'
import { tileSuffixes, TARGET_DEBOUNCE_MS } from '../useMysticForge'

const row = (o: Partial<ForgeRecipeRow>): ForgeRecipeRow => ({
  recipeId: -1, outputItemId: 100, name: 'Item', iconUrl: null, itemType: 'Weapon', itemSubtype: 'Sword',
  category: 'WEAPONS', outcome: 'FIXED', outputCount: 1, expectedMean: null, expectedMax: null,
  buyUnitCopper: null, sellUnitCopper: null, sourcePage: null, sourceRevision: null, wikiUrl: null, ingredientKinds: 2, ...o
})
const item = (itemId: number, name: string, rarity: string | null = null): ForgeItem =>
  ({ itemId, name, iconUrl: null, wikiUrl: null, rarity })
const vendor = (name: string): ForgeAcquisition => ({ kind: 'VENDOR', name, link: `https://wiki.example/${name}`, icon: null, category: null,
  requirements: [], prerequisite: null, cost: [], disciplines: [], level: null })

const gemstoneRows = [
  row({ recipeId: -1, outputItemId: 1, name: 'Amalgamated Gemstone', category: 'MATERIALS', itemType: 'CraftingMaterial', itemSubtype: null, ingredientNames: ['Glob of Ectoplasm', 'Mystic Coin'] }),
  row({ recipeId: -2, outputItemId: 1, name: 'Amalgamated Gemstone', category: 'MATERIALS', itemType: 'CraftingMaterial', itemSubtype: null, ingredientNames: ['Glob of Ectoplasm', 'Crystal'] }),
  row({ recipeId: -3, outputItemId: 2, name: 'Amalgamated Gemstone', category: 'OTHER', itemType: 'Gizmo', itemSubtype: null, ingredientNames: ['Pile of Crystalline Dust', 'Mystic Coin'] }),
  row({ recipeId: -4, outputItemId: 3, name: 'Amalgamated Gemstone', category: 'OTHER', itemType: 'Gizmo', itemSubtype: null, ingredientNames: ['Pile of Crystalline Dust', 'Crest'] }),
  row({ recipeId: -5, outputItemId: 4, name: 'Plain Sword', ingredientNames: ['Mystic Coin'] })
]

function project(recipeId: number, o: Partial<ForgeProject>): ForgeProject {
  return {
    recipeId, output: item(1, 'Out'), outcome: 'FIXED', targetKind: 'OUTPUT_QUANTITY', requestedTarget: 1, batches: 1, guaranteedOutput: 1,
    complete: true, incompleteReason: null, walletKnown: true, knownGoldCopper: 0, goldCostPartial: false, unpricedItems: [], tree: null,
    shopping: [], currencies: [], note: null, seed: null, economics: null, notes: null, freshness: null,
    settings: { priceMode: 'INSTANT_BUY', useOwn: false, valueOwn: false, daily: 'CRAFT', promotions: false, reduce: 'NO' },
    recipeTree: null, ownedItems: [], materialProgress: null, baseIngredients: [], craftingSteps: [],
    ownValue: null, clover: null, rootOwned: 0, comparison: null, ...o
  }
}

async function mountScreen(recipes: ForgeRecipeRow[], build: (recipeId: number) => Partial<ForgeProject> = () => ({})) {
  const catalogue: ForgeCatalogue = { status: 'OK', source: 'wiki', license: 'CC', recipeCount: recipes.length, referenceCount: 0, recipes }
  const api: MysticForgeApi = {
    async loadCatalogue() { return catalogue },
    loadProject: (recipeId) => Promise.resolve(project(recipeId, build(recipeId)))
  }
  const w = mount(MysticForgeScreen, { props: { api }, attachTo: document.body })
  await flushPromises()
  return w
}
async function openRecipe(w: Awaited<ReturnType<typeof mountScreen>>, recipeId: number) {
  await w.get(`[data-recipe-id="${recipeId}"]`).trigger('click')
  await flushPromises()
  await vi.advanceTimersByTimeAsync(TARGET_DEBOUNCE_MS + 10)
  await flushPromises()
}

beforeEach(() => {
  localStorage.clear(); vi.useFakeTimers()
  vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ item: null, instantBuyCopper: null, instantSellCopper: null, completing: false }),
    { status: 200, headers: { 'Content-Type': 'application/json' } })))
})
afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals() })

describe('same-name tiles', () => {
  it('suffixes both tiles with the ingredient only they share, and the detail heading uses the suffixed name', async () => {
    const w = await mountScreen(gemstoneRows)
    const names = w.findAll('[data-test="forge-row"] strong').map(e => e.text())
    expect(names).toEqual(['Amalgamated Gemstone (from Pile of Crystalline Dust)', 'Amalgamated Gemstone (from Glob of Ectoplasm)', 'Plain Sword'])
    await openRecipe(w, -3)
    expect(w.get('[data-test="forge-item-summary"] h2').text()).toBe('Amalgamated Gemstone (from Pile of Crystalline Dust)')
    w.unmount()
  })
  it('depends only on the catalogue rows, and a single tile has no suffix', () => {
    expect(tileSuffixes(gemstoneRows).size).toBe(2)
    expect(tileSuffixes([gemstoneRows[0]!, gemstoneRows[4]!]).size).toBe(0)
  })
  it('falls back to the category name without a distinguishing ingredient, and to no suffix when that does not help', () => {
    const a = row({ recipeId: -1, outputItemId: 1, name: 'Twin', category: 'MATERIALS', ingredientNames: ['Coin'] })
    const b = row({ recipeId: -2, outputItemId: 2, name: 'Twin', category: 'OTHER', ingredientNames: ['Coin'] })
    expect([...tileSuffixes([a, b]).values()]).toEqual(['Materials', 'Other'])
    expect(tileSuffixes([a, { ...b, category: 'MATERIALS' }]).size).toBe(0)
  })
})

describe('same-name ingredient', () => {
  const output = item(10, 'Glorious Pauldrons', 'Legendary')
  it('namer shows the rarity only for a different item with the output name', () => {
    const name = forgeIngredientNamer(output, [])
    expect(name(item(11, 'Glorious Pauldrons', 'Ascended'))).toBe('Glorious Pauldrons (Ascended)')
    expect(name(item(10, 'Glorious Pauldrons', 'Legendary'))).toBe('Glorious Pauldrons')
    expect(name(item(12, 'Mystic Coin', 'Rare'))).toBe('Mystic Coin')
  })
  it('equal rarity uses the suffix of the catalogue page of that item, else stays unchanged', () => {
    const ring = item(20, "Rurik's Ring", 'Ascended')
    const rows = [row({ outputItemId: 21, sourcePage: "Rurik's Ring (Infused)" })]
    expect(forgeIngredientNamer(ring, rows)(item(21, "Rurik's Ring", 'Ascended'))).toBe("Rurik's Ring (Infused)")
    expect(forgeIngredientNamer(ring, [])(item(21, "Rurik's Ring", 'Ascended'))).toBe("Rurik's Ring")
  })
  it('ignores the recipe fragment and subpage of the real catalogue source page', () => {
    const ring = item(20, "Rurik's Engagement Ring", 'Ascended')
    for (const sourcePage of ["Rurik's Engagement Ring (infused)#recipe1", "Rurik's Engagement Ring (infused)/Recipe#recipe1"]) {
      const rows = [row({ outputItemId: 21, sourcePage })]
      expect(forgeIngredientNamer(ring, rows)(item(21, "Rurik's Engagement Ring", 'Ascended'))).toBe("Rurik's Engagement Ring (infused)")
    }
  })
  it('shows (Ascended) on the base recipe, shopping, owned and steps lines and leaves other ingredients unchanged', async () => {
    const same = item(11, 'Glorious Pauldrons', 'Ascended')
    const other = item(12, 'Mystic Coin', 'Rare')
    const w = await mountScreen([row({ recipeId: -7, outputItemId: 10, name: 'Glorious Pauldrons', category: 'OTHER', itemType: 'Armor', detailLayout: 'COMPACT' })], () => ({
      output: output,
      baseIngredients: [{ item: same, quantity: 1 }, { item: other, quantity: 2 }],
      shopping: [{ item: same, needed: 1, fromOwned: 0, fromSurplus: 0, toAcquire: 1, unitCopper: 1, knownCopper: 1, source: 'TRADING_POST', purchases: 0, currencyCosts: [], hint: null } as never],
      ownedItems: [{ item: same, count: 1, locations: ['Bank'], valueCopper: 1 }]
    }))
    await openRecipe(w, -7)
    expect(w.get('[data-test="forge-base-ingredient"] .base-name').text()).toBe('Glorious Pauldrons (Ascended)')
    expect(w.findAll('[data-test="forge-base-ingredient"] .base-name')[1]!.text()).toBe('Mystic Coin')
    expect(w.get('[data-test="forge-shopping-line"]').text()).toContain('Glorious Pauldrons (Ascended)')
    expect(w.get('[data-test="forge-owned-line"]').text()).toContain('Glorious Pauldrons (Ascended)')
    w.unmount()
  })
})

describe('also sold by vendors', () => {
  const recipes = [row({ recipeId: -8, outputItemId: 10, name: 'Mystic Clover', category: 'OTHER', itemType: 'Gizmo', wikiUrl: 'https://wiki.example/Mystic_Clover', detailLayout: 'FULL' })]
  async function summaryFor(entries: ForgeAcquisition[]) {
    const w = await mountScreen(recipes, () => ({ outputAcquisition: entries }))
    await openRecipe(w, -8)
    return w
  }
  it('two or more distinct vendors show "various vendors" with the output wiki link', async () => {
    const w = await summaryFor([vendor('Miyani'), vendor('Karma Vendor'), vendor('Miyani')])
    const line = w.get('[data-test="forge-output-vendors"]')
    expect(line.text()).toBe('Also sold by various vendors')
    expect(line.get('a').attributes('href')).toBe('https://wiki.example/Mystic_Clover')
    w.unmount()
  })
  it('one vendor shows its name linked, and a non-vendor entry or none shows no line', async () => {
    const one = await summaryFor([vendor('Miyani'), { ...vendor('Craft'), kind: 'CRAFTING' }])
    expect(one.get('[data-test="forge-output-vendors"]').text()).toBe('Also sold by Miyani')
    expect(one.get('[data-test="forge-output-vendors"] a').attributes('href')).toBe('https://wiki.example/Miyani')
    one.unmount()
    const none = await summaryFor([])
    expect(none.find('[data-test="forge-output-vendors"]').exists()).toBe(false)
    none.unmount()
  })
})
