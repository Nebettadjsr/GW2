import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { MysticForgeApi } from '@/api/mysticForgeApi'
import { connection } from '@/api/accountSession'
import type { ForgeCatalogue, ForgeItem, ForgePathMargins, ForgeProject, ForgeRecipeRow, ForgeSettings } from '@/api/types'
import ForgeRecipePaths from '../ForgeRecipePaths.vue'
import MysticForgeScreen from '../MysticForgeScreen.vue'
import { DEFAULT_FORGE_SETTINGS } from '../forgePreferences'
import { TARGET_DEBOUNCE_MS } from '../useMysticForge'

const item = (id: number, name: string): ForgeItem => ({ itemId: id, name, iconUrl: null, wikiUrl: null })
const row = (o: Partial<ForgeRecipeRow>): ForgeRecipeRow => ({
  recipeId: -1, outputItemId: 500, name: 'Twin Blade', iconUrl: null, itemType: 'Weapon', itemSubtype: 'Sword', category: 'WEAPONS', outcome: 'FIXED',
  outputCount: 1, expectedMean: null, expectedMax: null, buyUnitCopper: 100, sellUnitCopper: 200, sourcePage: null, sourceRevision: null,
  wikiUrl: null, ingredientKinds: 2, ...o })
const PATHS = [row({ recipeId: -1, pathLabel: 'From Cores' }), row({ recipeId: -2, pathLabel: 'From Gifts' }), row({ recipeId: -3, pathLabel: 'From Scraps' })]
const SINGLE = [row({ recipeId: -1 })]
const makeProject = (recipeId: number, target: number, settings?: ForgeSettings): ForgeProject => ({
  recipeId, output: item(1, 'X'), outcome: 'FIXED', targetKind: 'OUTPUT_QUANTITY', requestedTarget: target, batches: target, guaranteedOutput: target,
  complete: true, incompleteReason: null, walletKnown: true, knownGoldCopper: 100, goldCostPartial: false, unpricedItems: [],
  tree: null, recipeTree: null, materialProgress: null, baseIngredients: [], craftingSteps: [], ownedItems: [], shopping: [], currencies: [],
  note: null, seed: null, economics: null, notes: null, freshness: null, settings: settings ?? DEFAULT_FORGE_SETTINGS, ownValue: null, clover: null,
  rootOwned: 0, comparison: null })
const answer = (...signs: (boolean | null)[]): ForgePathMargins => ({ paths: signs.map((profitable, i) => ({ recipeId: -(i + 1), profitable })) })

describe('ForgeRecipePaths margin colours', () => {
  const mountPaths = (margins: Map<number, boolean | null> | null, selected = -1) =>
    mount(ForgeRecipePaths, { props: { paths: PATHS, selected, margins } })
  const classes = (w: ReturnType<typeof mountPaths>) => w.findAll('option').map(o => o.classes())

  it('colours profit success, loss danger and an unknown path not at all', () => {
    const w = mountPaths(new Map([[-1, true], [-2, false], [-3, null]]))
    expect(classes(w)).toEqual([['money--gain'], ['money--loss'], ['recipe-paths__neutral']])
  })

  it('colours the closed select like the selected path and follows a switch', async () => {
    const w = mountPaths(new Map([[-1, true], [-2, false], [-3, null]]))
    expect(w.get('select').classes()).toEqual(['money--gain'])
    await w.setProps({ selected: -2 })
    expect(w.get('select').classes()).toEqual(['money--loss'])
    await w.setProps({ selected: -3 })
    expect(w.get('select').classes()).toEqual(['recipe-paths__neutral'])
  })

  it('leaves everything uncoloured without an answer', () => {
    const w = mountPaths(null)
    expect(classes(w)).toEqual([['recipe-paths__neutral'], ['recipe-paths__neutral'], ['recipe-paths__neutral']])
    expect(w.get('select').classes()).toEqual(['recipe-paths__neutral'])
  })
})

let marginRequests: { recipeId: number; target: number; settings: unknown }[]
let marginAnswer: (call: number) => Promise<ForgePathMargins>
const apiFor = (recipes: ForgeRecipeRow[]): MysticForgeApi => ({
  async loadCatalogue(): Promise<ForgeCatalogue> { return { status: 'OK', source: 'wiki', license: 'CC', recipeCount: recipes.length, referenceCount: 0, recipes } },
  loadProject(recipeId, target, settings) { return Promise.resolve(makeProject(recipeId, target, settings)) },
  loadPathMargins(recipeId, target, settings) { marginRequests.push({ recipeId, target, settings }); return marginAnswer(marginRequests.length) }
})
async function open(recipes: ForgeRecipeRow[]) {
  const w = mount(MysticForgeScreen, { props: { api: apiFor(recipes) }, attachTo: document.body })
  await flushPromises()
  await w.findAll('[data-test="forge-row"]')[0]!.trigger('click'); await flushPromises()
  return w
}
async function settle() { await vi.advanceTimersByTimeAsync(TARGET_DEBOUNCE_MS + 1); await flushPromises() }
const optionClasses = (w: ReturnType<typeof mount>) => w.findAll('[data-test="forge-recipe-path-select"] option').map(o => o.classes()[0])

describe('Forge path margins on the screen', () => {
  beforeEach(() => { marginRequests = []; marginAnswer = () => Promise.resolve(answer(true, false, null)); window.localStorage.clear(); connection.accountId = 'acc-1'; vi.useFakeTimers() })
  afterEach(() => { vi.useRealTimers(); connection.accountId = null })

  it('colours the options from the answer and the select follows the selected path', async () => {
    const w = await open(PATHS)
    expect(marginRequests).toEqual([{ recipeId: -1, target: 1, settings: { priceMode: 'INSTANT_BUY', daily: 'CRAFT', promotions: false } }])
    expect(optionClasses(w)).toEqual(['money--gain', 'money--loss', 'recipe-paths__neutral'])
    const select = w.get('[data-test="forge-recipe-path-select"]')
    expect(select.classes()).toEqual(['money--gain'])
    await select.setValue('-2'); await settle()
    expect(w.get('[data-test="forge-recipe-path-select"]').classes()).toEqual(['money--loss'])
    expect(marginRequests).toHaveLength(1) // a path switch sends nothing
    w.unmount()
  })

  it('sends nothing for a single-path detail', async () => {
    const w = await open(SINGLE)
    expect(marginRequests).toHaveLength(0)
    w.unmount()
  })

  it('sends one new request after the debounce for a settings change, none for use own, and colours nothing while loading', async () => {
    const w = await open(PATHS)
    marginAnswer = () => new Promise(() => { /* never answers */ })
    await w.get('[data-test="forge-target"]').setValue('2')
    await w.get('[data-test="forge-target"]').setValue('25')
    await w.get('[data-test="forge-setting-price"]').setValue('BUY_ORDER')
    expect(marginRequests).toHaveLength(1)
    await settle()
    expect(marginRequests).toHaveLength(2)
    expect(marginRequests[1]).toEqual({ recipeId: -1, target: 25, settings: { priceMode: 'BUY_ORDER', daily: 'CRAFT', promotions: false } })
    expect(optionClasses(w)).toEqual(['recipe-paths__neutral', 'recipe-paths__neutral', 'recipe-paths__neutral'])
    await w.get('[data-test="forge-setting-use-own"]').setValue('YES'); await settle()
    expect(marginRequests).toHaveLength(2)
    w.unmount()
  })

  it('ignores an answer for older settings that arrives after the newer one', async () => {
    const w = await open(PATHS)
    const resolvers: ((a: ForgePathMargins) => void)[] = []
    marginAnswer = () => new Promise(resolve => { resolvers.push(resolve) })
    await w.get('[data-test="forge-target"]').setValue('2'); await settle()
    await w.get('[data-test="forge-target"]').setValue('3'); await settle()
    expect(resolvers).toHaveLength(2)
    resolvers[1]!(answer(false, false, false)); await flushPromises()
    resolvers[0]!(answer(true, true, true)); await flushPromises()
    expect(optionClasses(w)).toEqual(['money--loss', 'money--loss', 'money--loss'])
    w.unmount()
  })

  it('leaves the dropdown uncoloured and shows no error when the request fails', async () => {
    marginAnswer = () => Promise.reject(new Error('boom'))
    const w = await open(PATHS)
    expect(optionClasses(w)).toEqual(['recipe-paths__neutral', 'recipe-paths__neutral', 'recipe-paths__neutral'])
    expect(w.text()).not.toContain('boom')
    w.unmount()
  })
})
