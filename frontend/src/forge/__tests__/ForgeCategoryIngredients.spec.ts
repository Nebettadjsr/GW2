import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { ForgeCategoryLine, ForgeItem, ForgeProject, ForgeRecipePart, ForgeRecipeRow, ForgeSettings } from '@/api/types'
import ForgeEquipmentDetail from '../ForgeEquipmentDetail.vue'
import { searchText } from '../useMysticForge'

// Expected behavior (UI_SPEC AC-FC-UI-4): a category ingredient reads "{needed} {name} (any)", links to the wiki, is priced "?"
// and a missing remainder is listed as still to acquire, never as a Trading Post purchase.
const item = (id: number, name: string): ForgeItem => ({ itemId: id, name, iconUrl: null, wikiUrl: `https://wiki.guildwars2.com/wiki/${name}` })
const part = (it: ForgeItem, children: ForgeRecipePart[] = []): ForgeRecipePart => ({
  item: it, quantity: 1, children, currencies: [], copper: null, attempts: null, approximate: false, cutoff: null,
  acquired: 0, progressPercent: 0, coveredByParent: false, acquisition: []
})
const category = (o: Partial<ForgeCategoryLine> = {}): ForgeCategoryLine => ({
  name: 'Ascended scepter', needed: 1, perBatch: 1, wikiUrl: 'https://wiki.guildwars2.com/wiki/Ascended_scepter', priceCopper: null,
  owned: 0, consumed: [], missing: 1, ...o
})
const settings: ForgeSettings = { priceMode: 'INSTANT_BUY', useOwn: false, valueOwn: false, daily: 'CRAFT', promotions: false, reduce: 'NO' }

function mountDetail(categories: ForgeCategoryLine[], ownedItems: ForgeProject['ownedItems'] = [], useOwn = false) {
  const out = item(1, 'Antonina')
  const project = {
    recipeId: -1, output: out, guaranteedOutput: 1, settings, knownGoldCopper: 0, shopping: [], currencies: [], unpricedItems: [], notes: null, economics: null, seed: null,
    recipeTree: part(out, [part(item(2, 'Gift'), [part(item(3, 'Mystic Coin'))])]), ownedItems, categories,
    materialProgress: null, baseIngredients: [], craftingSteps: []
  } as unknown as ForgeProject
  const row = { recipeId: -1, outputItemId: 1, name: 'Antonina', category: 'WEAPONS', outcome: 'FIXED' } as ForgeRecipeRow
  return mount(ForgeEquipmentDetail, { props: { row, project, settings: { ...settings, useOwn } } })
}

describe('forge category ingredients', () => {
  it('lists the category line in the material list with its wiki link and a "?" price', () => {
    const w = mountDetail([category()])
    const line = w.get('[data-test="forge-recipe-table"] [data-test="forge-category-line"]')
    expect(line.text()).toMatch(/^1\s*Ascended scepter \(any\)/)
    const link = line.get('a')
    expect(link.attributes('href')).toBe('https://wiki.guildwars2.com/wiki/Ascended_scepter')
    expect(link.attributes('target')).toBe('_blank')
    expect(line.get('[data-test="forge-category-price"]').text()).toBe('?')
  })

  it('shows owned/needed progress on the line when own materials are used', () => {
    const w = mountDetail([category({ needed: 2, owned: 1, missing: 1 })], [], true)
    expect(w.get('[data-test="forge-category-line"] [role="progressbar"]').text()).toBe('1 / 2 · 50%')
  })

  it('lists a consumed scepter once under owned and the missing remainder in shopping without a Trading Post price', () => {
    const scepter = item(50, 'Dragonfire Scepter')
    const w = mountDetail([category({ needed: 2, owned: 1, consumed: [{ item: scepter, count: 1 }], missing: 1 })],
      [{ item: scepter, count: 1, locations: ['Bank'], valueCopper: 0 }])
    expect(w.findAll('[data-test="forge-owned-line"]').filter(l => l.text().includes('Dragonfire Scepter'))).toHaveLength(1)
    const shopping = w.get('[data-test="forge-shopping-category"]')
    expect(shopping.text()).toContain('1')
    expect(shopping.text()).toContain('Ascended scepter (any)')
    expect(shopping.text()).toContain('?')
    expect(shopping.text()).not.toContain('Trading Post')
    expect(shopping.get('a').attributes('href')).toBe('https://wiki.guildwars2.com/wiki/Ascended_scepter')
  })

  it('adds no shopping line when nothing is missing and no category line for recipes without categories', () => {
    expect(mountDetail([category({ owned: 1, missing: 0 })]).find('[data-test="forge-shopping-category"]').exists()).toBe(false)
    expect(mountDetail([]).find('[data-test="forge-category-line"]').exists()).toBe(false)
  })

  it('search matches categoryIngredients and leaves other rows unchanged', () => {
    const base = { recipeId: -1, outputItemId: 1, name: 'Antonina', category: 'WEAPONS' } as ForgeRecipeRow
    expect(searchText({ ...base, categoryIngredients: ['Ascended scepter'] })).toContain('ascended scepter')
    expect(searchText(base)).not.toContain('ascended')
    expect(searchText({ ...base, name: 'Other' })).toBe(searchText({ ...base, name: 'Other', categoryIngredients: [] }))
  })
})

describe('forge category ingredients in the base recipe of a batch recipe', () => {
  it('lists the category line after the base ingredients', () => {
    const out = item(1, 'Mystic Facet')
    const project = { recipeId: -1, output: out, guaranteedOutput: 1, batches: 1, settings, shopping: [], currencies: [], unpricedItems: [], notes: null, economics: null,
      seed: null, recipeTree: null, ownedItems: [], categories: [category()], materialProgress: null, baseIngredients: [], craftingSteps: [] } as unknown as ForgeProject
    const row = { recipeId: -1, outputItemId: 1, name: 'Mystic Facet', category: 'MATERIALS', outcome: 'EXPECTED' } as ForgeRecipeRow
    const w = mount(ForgeEquipmentDetail, { props: { row, project, settings } })
    expect(w.get('[data-test="forge-base-category"]').text()).toMatch(/^1\s*Ascended scepter \(any\)/)
  })

  it('shows one batch of the category in the base recipe when planning ten batches', () => {
    const out = item(1, 'Mystic Facet')
    const project = { recipeId: -1, output: out, guaranteedOutput: 10, batches: 10, settings, shopping: [], currencies: [], unpricedItems: [], notes: null, economics: null,
      seed: null, recipeTree: null, ownedItems: [], categories: [category({ needed: 10, perBatch: 1, missing: 10 })], materialProgress: null, baseIngredients: [], craftingSteps: [] } as unknown as ForgeProject
    const row = { recipeId: -1, outputItemId: 1, name: 'Mystic Facet', category: 'MATERIALS', outcome: 'EXPECTED' } as ForgeRecipeRow
    const w = mount(ForgeEquipmentDetail, { props: { row, project, settings } })
    expect(w.get('[data-test="forge-base-category"]').text()).toMatch(/^1\s*Ascended scepter \(any\)/)
    expect(w.get('[data-test="forge-shopping-category"] strong').text()).toBe('10')
  })
})

describe('forge shopping origin text', () => {
  const crate = { kind: 'OTHER', name: 'Crate', link: 'https://wiki/Crate', icon: null, category: null, requirements: [], prerequisite: null, cost: [], disciplines: [], level: null, note: 'Opened from Fractal Weapon Crate' } as ForgeRecipePart['acquisition'] extends (infer E)[] | undefined ? E : never
  const line = (id: number, unitCopper: number | null) => ({ item: item(id, `Item${id}`), toAcquire: 1, source: 'TRADING_POST', unitCopper, knownCopper: unitCopper })
  function mountShopping(lines: unknown[], withTree = true) {
    const out = item(1, 'Antonina')
    const leaf = { ...part(item(2, 'Item2')), acquisition: [crate] }
    const project = { recipeId: -1, output: out, guaranteedOutput: 1, settings, knownGoldCopper: 0, shopping: lines, currencies: [], unpricedItems: [], notes: null, economics: null, seed: null,
      recipeTree: withTree ? part(out, [leaf, part(item(3, 'Item3'))]) : null, ownedItems: [], categories: [], materialProgress: null, baseIngredients: [], craftingSteps: [] } as unknown as ForgeProject
    const row = { recipeId: -1, outputItemId: 1, name: 'Antonina', category: 'WEAPONS', outcome: 'FIXED' } as ForgeRecipeRow
    return mount(ForgeEquipmentDetail, { props: { row, project, settings } })
  }

  it('shows the origin text for an unpriced line and keeps Trading Post on a priced one', () => {
    const w = mountShopping([line(2, null), line(3, 100)])
    const origin = w.get('[data-test="forge-shopping-origin"]')
    expect(origin.text()).toBe('Opened from Fractal Weapon Crate')
    expect(origin.attributes('href')).toBe('https://wiki/Crate')
    expect(w.findAll('[data-test="forge-shopping-origin"]')).toHaveLength(1)
    expect(w.get('[data-test="forge-shopping"]').text()).toContain('Trading Post')
  })

  it('does not replace Trading Post on a priced line with an origin entry', () => {
    expect(mountShopping([line(2, 100)]).find('[data-test="forge-shopping-origin"]').exists()).toBe(false)
  })

  it('shows no origin without a recipe tree', () => {
    expect(mountShopping([line(2, null)], false).find('[data-test="forge-shopping-origin"]').exists()).toBe(false)
  })
})
