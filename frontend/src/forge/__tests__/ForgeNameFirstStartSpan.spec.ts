import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { MysticForgeApi } from '@/api/mysticForgeApi'
import type { ForgeCatalogue, ForgeItem, ForgeProject, ForgeRecipeRow } from '@/api/types'
import MysticForgeScreen from '../MysticForgeScreen.vue'
import { TARGET_DEBOUNCE_MS } from '../useMysticForge'

const row = (o: Partial<ForgeRecipeRow>): ForgeRecipeRow => ({
  recipeId: -1, outputItemId: 100, name: 'Item', iconUrl: null, itemType: 'Weapon', itemSubtype: 'Sword',
  category: 'WEAPONS', outcome: 'FIXED', outputCount: 1, expectedMean: null, expectedMax: null,
  buyUnitCopper: null, sellUnitCopper: null, sourcePage: null, sourceRevision: null, wikiUrl: null, ingredientKinds: 2, ...o
})
const item = (itemId: number, name: string, rarity: string | null = null): ForgeItem =>
  ({ itemId, name, iconUrl: null, wikiUrl: null, rarity })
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


const material = (o: Partial<ForgeRecipeRow>) => row({ category: 'MATERIALS', itemType: 'CraftingMaterial', itemSubtype: null, ...o })
const names = (w: Awaited<ReturnType<typeof mountScreen>>) => w.findAll('[data-test="forge-row"] strong').map(e => e.text())
const search = (w: Awaited<ReturnType<typeof mountScreen>>, text: string) => w.get('[data-test="forge-search"]').setValue(text)

describe('search ranking', () => {
  const rows = [
    row({ recipeId: -1, outputItemId: 1, name: 'Aaa Sword', ingredientNames: ['Mystic Clover'] }),
    row({ recipeId: -2, outputItemId: 2, name: 'Bbb Sword', ingredientNames: ['Mystic Clover'] }),
    material({ recipeId: -3, outputItemId: 3, name: 'Mystic Clover Dust' }),
    material({ recipeId: -4, outputItemId: 4, name: 'Mystic Clover' }),
    material({ recipeId: -5, outputItemId: 5, name: 'Super Mystic Clover' })
  ]
  it('lists exact, starts-with and contains name matches before ingredient matches', async () => {
    const w = await mountScreen(rows)
    await search(w, 'Mystic Clover')
    expect(names(w)).toEqual(['Mystic Clover', 'Mystic Clover Dust', 'Super Mystic Clover', 'Aaa Sword', 'Bbb Sword'])
    w.unmount()
  })
  it('keeps the alphabetical order when no name matches and when there is no search', async () => {
    const w = await mountScreen(rows)
    expect(names(w)).toEqual(['Aaa Sword', 'Bbb Sword', 'Mystic Clover', 'Mystic Clover Dust', 'Super Mystic Clover'])
    await search(w, 'Mystic Coin')
    expect(names(w)).toEqual([])
    await search(w, 'Sword')
    expect(names(w)).toEqual(['Aaa Sword', 'Bbb Sword'])
    w.unmount()
  })
  it('puts name matches on the first page of many ingredient matches', async () => {
    const many = Array.from({ length: 70 }, (_, i) => row({ recipeId: -(100 + i), outputItemId: 100 + i, name: `A${String(i).padStart(2, '0')} Sword`, ingredientNames: ['Mystic Clover'] }))
    const w = await mountScreen([...many, material({ recipeId: -4, outputItemId: 4, name: 'Mystic Clover' })])
    await search(w, 'mystic clover')
    expect(names(w)).toHaveLength(60)
    expect(names(w)[0]).toBe('Mystic Clover')
    w.unmount()
  })
})

describe('start quantity', () => {
  const rows = [
    material({ recipeId: -1, outputItemId: 1, name: 'Gem', largestForgeNeed: 20 }),
    material({ recipeId: -2, outputItemId: 2, name: 'Bone', largestForgeNeed: null }),
    row({ recipeId: -3, outputItemId: 3, name: 'Sword', largestForgeNeed: 77 }),
    row({ recipeId: -4, outputItemId: 4, name: 'Blade', largestForgeNeed: null }),
    material({ recipeId: -5, outputItemId: 5, name: 'Random', outcome: 'UNKNOWN_QUANTITY', largestForgeNeed: 30 }),
    material({ recipeId: -6, outputItemId: 6, name: 'Old' })
  ]
  const target = async (id: number) => {
    const w = await mountScreen(rows)
    await openRecipe(w, id)
    const value = (w.get('label.forge-target input').element as HTMLInputElement).value
    w.unmount()
    return value
  }
  it('uses largestForgeNeed for FIXED rows of every category', async () => {
    expect(await target(-1)).toBe('20')
    expect(await target(-3)).toBe('77')
  })
  it('falls back to 250 for materials and 1 for others without the field', async () => {
    expect(await target(-2)).toBe('250')
    expect(await target(-4)).toBe('1')
    expect(await target(-6)).toBe('250')
  })
  it('keeps the default when the target counts batches', async () => {
    expect(await target(-5)).toBe('250')
  })
})

describe('tile amount span', () => {
  const amounts = (...counts: number[]) => counts.map(count => ({ count, rare: false, chance: null, approximate: false }))
  const expected = (o: Partial<ForgeRecipeRow>) => material({ outcome: 'EXPECTED', meanSource: 'DISCRETE', expectedMean: '3', ...o })
  const quantity = (w: Awaited<ReturnType<typeof mountScreen>>) => w.get('[data-test="forge-row-quantity"]')
  it('shows the span over all recipes of a tile, with the warning', async () => {
    const w = await mountScreen([
      expected({ recipeId: -1, outputItemId: 1, name: 'Gem', expectedAmounts: amounts(1, 5) }),
      expected({ recipeId: -2, outputItemId: 1, name: 'Gem', expectedAmounts: amounts(10, 25) })
    ])
    expect(quantity(w).text()).toContain('1–25 per batch')
    expect(w.find('[data-test="random-quantity-note"]').exists()).toBe(true)
    w.unmount()
  })
  it('shows the span when the representative recipe is FIXED, with the warning', async () => {
    const w = await mountScreen([
      material({ recipeId: -1, outputItemId: 1, name: 'Gem', outputCount: 1 }),
      expected({ recipeId: -2, outputItemId: 1, name: 'Gem', expectedAmounts: amounts(10, 25) })
    ])
    expect(quantity(w).text()).toContain('1–25 per batch')
    expect(w.find('[data-test="random-quantity-note"]').exists()).toBe(true)
    w.unmount()
  })
  it('keeps today\'s text when all recipes give the same amounts', async () => {
    const w = await mountScreen([
      expected({ recipeId: -1, outputItemId: 1, name: 'Gem', expectedAmounts: amounts(10, 25) }),
      expected({ recipeId: -2, outputItemId: 1, name: 'Gem', expectedAmounts: amounts(10, 25) })
    ])
    expect(quantity(w).text()).toContain('10 or 25 per batch')
    w.unmount()
  })
  it('shows no amount line for equal FIXED recipes', async () => {
    const w = await mountScreen([material({ recipeId: -1, outputItemId: 1, name: 'Gem' }), material({ recipeId: -2, outputItemId: 1, name: 'Gem' })])
    expect(w.find('[data-test="forge-row-quantity"]').exists()).toBe(false)
    w.unmount()
  })
})
