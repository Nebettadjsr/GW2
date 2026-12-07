import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { MysticForgeApi } from '@/api/mysticForgeApi'
import { connection } from '@/api/accountSession'
import type { ForgeCatalogue, ForgeRecipeRow } from '@/api/types'
import ForgeItemSummary from '../ForgeItemSummary.vue'
import MysticForgeScreen from '../MysticForgeScreen.vue'
import { readForgeFavorites, saveForgeFavorites } from '../forgeFavorites'

const KEY = (account: string) => `gw2.mysticForge.favorites.v1.${account}`
const row = (o: Partial<ForgeRecipeRow>): ForgeRecipeRow => ({
  recipeId: -1, outputItemId: 100, name: 'Item', iconUrl: null, itemType: 'Weapon', itemSubtype: 'Sword',
  category: 'WEAPONS', outcome: 'FIXED', outputCount: 1, expectedMean: null, expectedMax: null,
  buyUnitCopper: 12345, sellUnitCopper: 23456, sourcePage: null, sourceRevision: null, wikiUrl: null, ingredientKinds: 4, ...o
})
const catalogue: ForgeCatalogue = {
  status: 'OK', source: 'wiki', license: 'CC', recipeCount: 3, referenceCount: 0,
  recipes: [
    row({ recipeId: -1, outputItemId: 101, name: 'Sunrise Longbow', itemSubtype: 'LongBow', rarity: 'Exotic' }),
    row({ recipeId: -2, outputItemId: 102, name: 'Shadow Shortbow', itemSubtype: 'ShortBow', rarity: 'Rare' }),
    row({ recipeId: -3, outputItemId: 103, name: 'Gift Coat', itemType: 'Armor', itemSubtype: 'Coat', category: 'ARMOR', rarity: 'Exotic' })
  ]
}
const api: MysticForgeApi = { async loadCatalogue() { return catalogue }, loadProject: () => new Promise(() => {}) }

async function mounted() {
  const w = mount(MysticForgeScreen, { props: { api }, attachTo: document.body })
  await flushPromises()
  return w
}
const star = (w: Awaited<ReturnType<typeof mounted>>, name: string) =>
  w.findAll('[data-test="forge-row"]').findIndex(r => r.text().includes(name)) >= 0
    ? w.findAll('[data-test="forge-star"]')[w.findAll('[data-test="forge-row"]').findIndex(r => r.text().includes(name))]!
    : (() => { throw new Error(`no card ${name}`) })()
const names = (w: Awaited<ReturnType<typeof mounted>>) => w.findAll('[data-test="forge-row"]').map(r => r.find('strong').text())

describe('forge favorites', () => {
  beforeEach(() => { window.localStorage.clear(); connection.accountId = 'acc-1' })
  afterEach(() => { vi.restoreAllMocks(); connection.accountId = null })

  it('stars a card without opening it, keeps the place, and survives a reload', async () => {
    const w = await mounted()
    const s = star(w, 'Shadow Shortbow')
    expect(s.attributes('aria-label')).toBe('Add to favorites')
    expect(s.attributes('aria-pressed')).toBe('false')
    expect(s.attributes('data-recipe-id')).toBeUndefined()
    await s.trigger('click')
    expect(w.find('[data-test="forge-overview"]').isVisible()).toBe(true)
    expect(star(w, 'Shadow Shortbow').attributes('aria-pressed')).toBe('true')
    expect(star(w, 'Shadow Shortbow').attributes('aria-label')).toBe('Remove from favorites')
    expect(star(w, 'Shadow Shortbow').text()).toBe('★')
    expect(JSON.parse(window.localStorage.getItem(KEY('acc-1'))!)).toEqual([102])
    w.unmount()
    const again = await mounted()
    expect(star(again, 'Shadow Shortbow').attributes('aria-pressed')).toBe('true')
    await star(again, 'Shadow Shortbow').trigger('click')
    expect(JSON.parse(window.localStorage.getItem(KEY('acc-1'))!)).toEqual([])
    again.unmount()
  })

  it('keeps separate lists per account', () => {
    saveForgeFavorites('acc-1', [101])
    saveForgeFavorites('acc-2', [102, 103])
    expect(readForgeFavorites('acc-1').ids).toEqual([101])
    expect(readForgeFavorites('acc-2').ids).toEqual([102, 103])
    expect(readForgeFavorites(null).ids).toEqual([])
  })

  it('lists only favorites in the Favorites category, combines with search and rarity, and ignores unknown ids', async () => {
    window.localStorage.setItem(KEY('acc-1'), JSON.stringify([101, 102, 999]))
    const w = await mounted()
    const options = w.get('[data-test="forge-filter-category"]').findAll('option').map(o => o.text())
    expect(options.slice(0, 2)).toEqual(['All', '★ Favorites (2)'])
    await w.get('[data-test="forge-filter-category"]').setValue('FAVORITES')
    expect(names(w)).toEqual(['Shadow Shortbow', 'Sunrise Longbow'])
    await w.get('[data-test="forge-search"]').setValue('sunrise')
    expect(names(w)).toEqual(['Sunrise Longbow'])
    await w.get('[data-test="forge-search"]').setValue('')
    await w.get('[data-test="forge-filter-rarity"]').setValue('Rare')
    expect(names(w)).toEqual(['Shadow Shortbow'])
    await w.get('[data-test="forge-search"]').setValue('zzz')
    expect(names(w)).toEqual([])
    expect(w.find('[data-test="forge-no-favorites"]').exists()).toBe(false)
    expect(w.text()).toContain('No matching recipes.')
    w.unmount()
  })

  it('shows the empty text without favorites and removing the last favorite empties the list', async () => {
    window.localStorage.setItem(KEY('acc-1'), JSON.stringify([101]))
    const w = await mounted()
    await w.get('[data-test="forge-filter-category"]').setValue('FAVORITES')
    await star(w, 'Sunrise Longbow').trigger('click')
    expect(w.get('[data-test="forge-no-favorites"]').text()).toBe('No favorites yet. Click ☆ on a recipe.')
    expect(w.text()).not.toContain('No matching recipes.')
    expect(w.text()).toContain('★ Favorites (0)')
    w.unmount()
  })

  it('keeps favorites for the visit when storage is unavailable, with the existing notice', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new DOMException('full', 'QuotaExceededError') })
    const w = await mounted()
    await star(w, 'Sunrise Longbow').trigger('click')
    expect(star(w, 'Sunrise Longbow').attributes('aria-pressed')).toBe('true')
    expect(w.get('[data-test="forge-preferences-unavailable"]').text()).toBe('Settings are kept for this visit; browser storage is unavailable.')
    await w.get('[data-test="forge-filter-category"]').setValue('FAVORITES')
    expect(names(w)).toEqual(['Sunrise Longbow'])
    w.unmount()
  })

  it('keeps favorites in memory without an account', async () => {
    connection.accountId = null
    const w = await mounted()
    await star(w, 'Gift Coat').trigger('click')
    expect(star(w, 'Gift Coat').attributes('aria-pressed')).toBe('true')
    expect(window.localStorage.length).toBe(0)
    expect(w.find('[data-test="forge-preferences-unavailable"]').exists()).toBe(false)
    w.unmount()
  })

  it('toggles the favorite from the detail star and the card shows the same state', async () => {
    const w = await mounted()
    await w.findAll('[data-test="forge-row"]').find(r => r.text().includes('Shadow Shortbow'))!.trigger('click')
    await flushPromises()
    const detail = w.find('[data-test="forge-detail-star"]')
    expect(detail.attributes('aria-label')).toBe('Add to favorites')
    expect(detail.attributes('aria-pressed')).toBe('false')
    await detail.trigger('click')
    expect(w.find('[data-test="forge-detail-star"]').attributes('aria-pressed')).toBe('true')
    expect(w.find('[data-test="forge-detail-star"]').text()).toBe('★')
    expect(JSON.parse(window.localStorage.getItem(KEY('acc-1'))!)).toEqual([102])
    await w.find('[data-test="forge-back"]').trigger('click')
    expect(star(w, 'Shadow Shortbow').attributes('aria-pressed')).toBe('true')
    w.unmount()
  })

  // owner 2026-12-07: star on every detail page, including the compact Materials summary
  it('renders the star in the compact summary', () => {
    const w = mount(ForgeItemSummary, { props: { row: row({ category: 'MATERIALS' }), compact: true } })
    expect(w.find('[data-test="forge-detail-star"]').exists()).toBe(true)
    w.unmount()
  })

  it('toggles the same favorite from a MATERIALS detail star and its card star', async () => {
    const mat = row({ recipeId: -4, outputItemId: 104, name: 'Platinum Ore', itemType: 'CraftingMaterial', itemSubtype: '', category: 'MATERIALS' })
    const matApi: MysticForgeApi = { async loadCatalogue() { return { ...catalogue, recipes: [mat] } }, loadProject: () => new Promise(() => {}) }
    const w = mount(MysticForgeScreen, { props: { api: matApi }, attachTo: document.body })
    await flushPromises()
    await w.find('[data-test="forge-row"]').trigger('click')
    await flushPromises()
    const detail = w.find('[data-test="forge-detail-star"]')
    expect(detail.exists()).toBe(true)
    await detail.trigger('click')
    expect(JSON.parse(window.localStorage.getItem(KEY('acc-1'))!)).toEqual([104])
    await w.find('[data-test="forge-back"]').trigger('click')
    expect(w.find('[data-test="forge-star"]').attributes('aria-pressed')).toBe('true')
    w.unmount()
  })
})
