import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { connection } from '@/api/accountSession'
import type { MysticForgeApi } from '@/api/mysticForgeApi'
import type { ForgeCatalogue, ForgeRecipeRow } from '@/api/types'
import MysticForgeScreen from '../MysticForgeScreen.vue'
import { pendingForgeSearch, requestForgeSearch } from '../forgeSearchIntent'
import { DEFAULT_FORGE_SETTINGS } from '../forgePreferences'

const row = (o: Partial<ForgeRecipeRow>): ForgeRecipeRow => ({
  recipeId: -1, outputItemId: 100, name: 'Item', iconUrl: null, itemType: 'Weapon', itemSubtype: 'Sword',
  category: 'WEAPONS', outcome: 'FIXED', outputCount: 1, expectedMean: null, expectedMax: null,
  buyUnitCopper: null, sellUnitCopper: null, sourcePage: null, sourceRevision: null, wikiUrl: null, ingredientKinds: 1, ...o
})
const sword = row({ recipeId: -1, outputItemId: 1, name: 'Fine Sword', rarity: 'Rare' })
const swordExotic = row({ recipeId: -2, outputItemId: 2, name: 'Fine Blade', rarity: 'Exotic' })
const coat = row({ recipeId: -3, outputItemId: 3, name: 'Fine Coat', category: 'ARMOR', itemType: 'Armor', itemSubtype: 'Coat', weightClass: 'Light', rarity: 'Rare' })
const catalogue = { status: 'OK', source: 'wiki', license: 'CC', recipeCount: 3, referenceCount: 0, completing: false,
  recipes: [sword, swordExotic, coat] } as ForgeCatalogue
const api = { loadCatalogue: async () => catalogue } as unknown as MysticForgeApi
const ACCOUNT = 'acc-1'
const SETTINGS_KEY = 'gw2.mysticForge.settings.v1.' + ACCOUNT
const KEPT_KEY = 'gw2.materialProtection.v1.' + ACCOUNT
let previous: string | null

beforeEach(() => {
  localStorage.clear()
  pendingForgeSearch.value = null
  previous = connection.accountId
  connection.accountId = ACCOUNT
})
afterEach(() => { connection.accountId = previous; pendingForgeSearch.value = null })

describe('Mystic Forge arriving from a right-click', () => {
  it('resetsCategoryTypeRarityAndSettingsAndKeepsKeptItems', async () => {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify({ ...DEFAULT_FORGE_SETTINGS, priceMode: 'BUY_ORDER', useOwn: true }))
    localStorage.setItem(KEPT_KEY, 'kept')
    const w = mount(MysticForgeScreen, { props: { api } })
    await flushPromises()
    await w.find('[data-test="forge-filter-category"]').setValue('WEAPONS')
    expect(w.findAll('[data-test="forge-row"]')).toHaveLength(2)

    requestForgeSearch(ACCOUNT, 3)
    await flushPromises()

    expect((w.find('[data-test="forge-search"]').element as HTMLInputElement).value).toBe('3')
    expect(w.findAll('[data-test="forge-row"]')).toHaveLength(1)
    expect(w.find('[data-test="forge-row"]').text()).toContain('Fine Coat')
    expect(JSON.parse(localStorage.getItem(SETTINGS_KEY)!)).toEqual(DEFAULT_FORGE_SETTINGS)
    expect(localStorage.getItem(KEPT_KEY)).toBe('kept')
    expect(w.find('[data-test="hidden-by-filters"]').exists()).toBe(false)
    w.unmount()
  })

  it('keepsSavedSettingsAndFiltersWithoutTheIntent', async () => {
    const saved = { ...DEFAULT_FORGE_SETTINGS, useOwn: true }
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(saved))
    const w = mount(MysticForgeScreen, { props: { api } })
    await flushPromises()
    await w.find('[data-test="forge-filter-category"]').setValue('WEAPONS')
    expect(JSON.parse(localStorage.getItem(SETTINGS_KEY)!)).toEqual(saved)
    expect(w.findAll('[data-test="forge-row"]')).toHaveLength(2)
    w.unmount()
  })
})

describe('Mystic Forge "hidden by filters"', () => {
  it('countsWhatTheFiltersHideAndShowThemSwitchesOffOnlyHidingFilters', async () => {
    const w = mount(MysticForgeScreen, { props: { api } })
    await flushPromises()
    expect(w.find('[data-test="hidden-by-filters"]').exists()).toBe(false)

    await w.find('[data-test="forge-filter-category"]').setValue('WEAPONS')
    expect(w.find('[data-test="hidden-by-filters-count"]').text()).toBe('1 hidden by filters')

    // The search stays; a search that only the visible rows match hides nothing.
    await w.find('[data-test="forge-search"]').setValue('blade')
    expect(w.find('[data-test="hidden-by-filters"]').exists()).toBe(false)
    await w.find('[data-test="forge-search"]').setValue('fine')
    expect(w.find('[data-test="hidden-by-filters-count"]').text()).toBe('1 hidden by filters')

    await w.find('[data-test="hidden-by-filters-show"]').trigger('click')
    expect((w.find('[data-test="forge-search"]').element as HTMLInputElement).value).toBe('fine')
    expect(w.findAll('[data-test="forge-row"]')).toHaveLength(3)
    expect(w.find('[data-test="hidden-by-filters"]').exists()).toBe(false)
    w.unmount()
  })

  it('replacesTheEmptyListWithTheLineAndKeepsNoMatchingRecipesForAnEmptySearch', async () => {
    const w = mount(MysticForgeScreen, { props: { api } })
    await flushPromises()
    await w.find('[data-test="forge-filter-category"]').setValue('ARMOR')
    await w.find('[data-test="forge-search"]').setValue('sword')
    expect(w.findAll('[data-test="forge-row"]')).toHaveLength(0)
    expect(w.text()).not.toContain('No matching recipes.')
    expect(w.find('[data-test="hidden-by-filters-count"]').text()).toBe('2 hidden by filters')

    await w.find('[data-test="forge-search"]').setValue('nothing like this')
    expect(w.text()).toContain('No matching recipes.')
    expect(w.find('[data-test="hidden-by-filters"]').exists()).toBe(false)
    w.unmount()
  })
})
