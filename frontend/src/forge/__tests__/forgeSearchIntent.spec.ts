import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { connection } from '@/api/accountSession'
import type { MysticForgeApi } from '@/api/mysticForgeApi'
import type { ForgeCatalogue, ForgeRecipeRow } from '@/api/types'
import MysticForgeScreen from '../MysticForgeScreen.vue'
import { pendingForgeSearch, requestForgeSearch, takeForgeSearch } from '../forgeSearchIntent'
import { matchesQuery } from '../useMysticForge'

const row = (o: Partial<ForgeRecipeRow>): ForgeRecipeRow => ({
  recipeId: -1, outputItemId: 100, name: 'Item', iconUrl: null, itemType: 'Weapon', itemSubtype: 'Sword',
  category: 'WEAPONS', outcome: 'FIXED', outputCount: 1, expectedMean: null, expectedMax: null,
  buyUnitCopper: null, sellUnitCopper: null, sourcePage: null, sourceRevision: null, wikiUrl: null, ingredientKinds: 1, ...o
})
const longRow = row({ recipeId: -11, outputItemId: 1234, name: 'Long Id Sword', ingredientIds: [777] })
const shortRow = row({ recipeId: -12, outputItemId: 123, name: 'Short Id Sword', ingredientIds: [888] })
const viaIngredient = row({ recipeId: -13, outputItemId: 555, name: 'Ingredient Sword', ingredientIds: [123456, 999] })
const viaRecipe = row({ recipeId: -4321, outputItemId: 556, name: 'Recipe Sword' })

describe('exact numeric Forge search', () => {
  it('matches a pure number only by equality with output, recipe or ingredient id', () => {
    expect(matchesQuery(longRow, ['123'])).toBe(false)
    expect(matchesQuery(shortRow, ['123'])).toBe(true)
    expect(matchesQuery(longRow, ['1234'])).toBe(true)
    expect(matchesQuery(longRow, ['777'])).toBe(true)
    expect(matchesQuery(viaIngredient, ['999'])).toBe(true)
    expect(matchesQuery(viaIngredient, ['12345'])).toBe(false)
    expect(matchesQuery(viaRecipe, ['556'])).toBe(true)
    expect(matchesQuery(row({ recipeId: 77, outputItemId: 1 }), ['77'])).toBe(true)
  })
  it('treats a negative recipe id as an exact number', () => {
    const a = row({ recipeId: -123, outputItemId: 900 })
    const b = row({ recipeId: -1234, outputItemId: 901 })
    expect(matchesQuery(a, ['-123'])).toBe(true)
    expect(matchesQuery(b, ['-123'])).toBe(false)
    expect(matchesQuery(b, ['-1234'])).toBe(true)
  })
  it('keeps substring matching for text and multi-word queries', () => {
    expect(matchesQuery(longRow, ['long'])).toBe(true)
    expect(matchesQuery(longRow, ['123'.concat('x')])).toBe(false)
    expect(matchesQuery(longRow, ['sword', '123'])).toBe(true)
  })
})

describe('forge search intent', () => {
  beforeEach(() => { pendingForgeSearch.value = null })
  it('is consumed once and ignored for another account', () => {
    requestForgeSearch('acc-1', 4711)
    expect(takeForgeSearch('acc-2')).toBeNull()
    expect(takeForgeSearch(null)).toBeNull()
    expect(takeForgeSearch('acc-1')).toBe(4711)
    expect(takeForgeSearch('acc-1')).toBeNull()
  })
})

describe('Mystic Forge page taking the intent', () => {
  const catalogue: ForgeCatalogue = {
    status: 'OK', source: 'wiki', license: 'CC', recipeCount: 3, referenceCount: 0, completing: false,
    recipes: [longRow, shortRow, viaIngredient]
  } as ForgeCatalogue
  const api = { loadCatalogue: async () => catalogue } as unknown as MysticForgeApi
  let previous: string | null
  beforeEach(() => { pendingForgeSearch.value = null; previous = connection.accountId; connection.accountId = 'acc-1' })
  afterEach(() => { connection.accountId = previous; pendingForgeSearch.value = null })

  it('writes the item id into the search field and lists only matching recipes', async () => {
    requestForgeSearch('acc-1', 999)
    const w = mount(MysticForgeScreen, { props: { api } })
    await flushPromises()
    expect((w.find('[data-test="forge-search"]').element as HTMLInputElement).value).toBe('999')
    const rows = w.findAll('[data-test="forge-row"]')
    expect(rows).toHaveLength(1)
    expect(rows[0]!.text()).toContain('Ingredient Sword')
    expect(takeForgeSearch('acc-1')).toBeNull()
    w.unmount()
  })
  it('closes an open project when consuming the intent, without reloading it', async () => {
    let projectLoads = 0
    const projApi = { loadCatalogue: async () => catalogue, loadProject: async () => { projectLoads++; return null } } as unknown as MysticForgeApi
    const w = mount(MysticForgeScreen, { props: { api: projApi } })
    await flushPromises()
    await w.findAll('[data-test="forge-row"]')[0]!.trigger('click')
    await flushPromises()
    const loadsAfterOpen = projectLoads
    expect(w.find('[data-test="forge-overview"]').attributes('style') ?? '').toContain('display: none')
    requestForgeSearch('acc-1', 999)
    await flushPromises()
    expect(w.find('[data-test="forge-overview"]').attributes('style') ?? '').not.toContain('display: none')
    expect((w.find('[data-test="forge-search"]').element as HTMLInputElement).value).toBe('999')
    expect(w.findAll('[data-test="forge-row"]')).toHaveLength(1)
    expect(projectLoads).toBe(loadsAfterOpen)
    w.unmount()
  })
  it('leaves an intent of another account pending and the list unfiltered', async () => {
    requestForgeSearch('acc-2', 999)
    const w = mount(MysticForgeScreen, { props: { api } })
    await flushPromises()
    expect(w.findAll('[data-test="forge-row"]')).toHaveLength(3)
    expect(takeForgeSearch('acc-2')).toBe(999)
    w.unmount()
  })
})
