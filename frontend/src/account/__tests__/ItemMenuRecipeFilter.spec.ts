import { shellProvide } from '@/sync/__tests__/shellProvide'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { connection } from '@/api/accountSession'
import { mysticForgeApi } from '@/api/mysticForgeApi'
import type { InventoryBag, MenuItemSets } from '@/api/types'
import { resetMenuItemSets } from '@/items/menuItemSets'
import { resetMaterialProtection } from '@/materials/materialProtectionState'
import InventoryPanel from '@/characters/InventoryPanel.vue'
import BankScreen from '../BankScreen.vue'
import MaterialsScreen from '../MaterialsScreen.vue'
import { FakeAccountApi } from './accountFixtures'

const ACCOUNT = 'aaaaaaaa-0000-0000-0000-000000000534'
const ITEM = 19697
const mounted: VueWrapper[] = []
const bags: InventoryBag[] = [{ bag: 0, installed: true, capacity: 1, slots: [
  { slot: 0, empty: false, item: { itemId: ITEM, resolved: true, name: 'Copper Ore' }, quantity: 5 }] }]

type Place = 'bank' | 'materials' | 'inventory'
async function open(place: Place) {
  const api = new FakeAccountApi()
  let wrapper: VueWrapper
  if (place === 'inventory') {
    wrapper = mount(InventoryPanel, { props: { bags }, attachTo: document.body })
  } else if (place === 'bank') {
    api.bankHandler = async () => ({ slotCount: 1, slots: [{ slot: 0, itemId: ITEM, itemName: 'Copper Ore', count: 5, iconUrl: null, rarity: 'Basic' }] })
    wrapper = mount(BankScreen, { props: { api }, attachTo: document.body, global: { provide: shellProvide() } })
  } else {
    api.materialsHandler = async () => ({ categoryCount: 1, categories: [{ category: 5, name: 'Named Materials', order: 1,
      materials: [{ position: 0, itemId: ITEM, count: 5, iconUrl: null, rarity: null }] }] })
    wrapper = mount(MaterialsScreen, { props: { api }, attachTo: document.body, global: { provide: shellProvide() } })
  }
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}
async function rightClick(wrapper: VueWrapper) {
  await wrapper.get('.inventory-tile').trigger('contextmenu', { button: 2, clientX: 12, clientY: 20 })
  await flushPromises()
}
const sets = (forge: number[], crafting: number[]): MenuItemSets => ({ forgeItemIds: forge, craftingItemIds: crafting })
const entries = (w: VueWrapper) => ({
  reserve: w.find('[data-test="menu-reserve"]').exists(),
  profit: w.find('[data-test="menu-open-profit"]').exists(),
  forge: w.find('[data-test="menu-open-forge"]').exists(),
  menu: w.find('[data-test="item-menu"]').exists()
})

beforeEach(() => {
  resetMaterialProtection()
  resetMenuItemSets()
  connection.accountId = ACCOUNT
  window.history.replaceState(null, '', '/#/bank')
  vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('Unexpected network request'))))
})
afterEach(() => {
  mounted.splice(0).forEach(w => w.unmount())
  connection.accountId = null
  resetMaterialProtection()
  resetMenuItemSets()
  document.body.replaceChildren()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe.each(['bank', 'materials', 'inventory'] as const)('item menu recipe filter on %s', (where) => {
  const withReserve = where !== 'inventory'

  it.each([
    ['in both sets', sets([ITEM], [ITEM]), { profit: true, forge: true }],
    ['only in a Forge recipe', sets([ITEM], []), { profit: false, forge: true }],
    ['only in a crafting recipe', sets([], [ITEM]), { profit: true, forge: false }]
  ])('shows the entries per set (%s)', async (_label, loaded, expected) => {
    vi.spyOn(mysticForgeApi, 'loadMenuItems').mockResolvedValue(loaded)
    const w = await open(where)
    await rightClick(w) // first open triggers the lazy load
    await rightClick(w)
    expect(entries(w)).toEqual({ reserve: withReserve, menu: true, ...expected })
  })

  it('shows both entries before the sets have loaded', async () => {
    vi.spyOn(mysticForgeApi, 'loadMenuItems').mockReturnValue(new Promise(() => undefined))
    const w = await open(where)
    await rightClick(w)
    expect(entries(w)).toEqual({ reserve: withReserve, menu: true, profit: true, forge: true })
  })

  it('shows both entries when the sets failed to load', async () => {
    vi.spyOn(mysticForgeApi, 'loadMenuItems').mockRejectedValue(new Error('down'))
    const w = await open(where)
    await rightClick(w)
    await rightClick(w)
    expect(entries(w)).toEqual({ reserve: withReserve, menu: true, profit: true, forge: true })
  })

  it('an item in no recipe: reserve stays, and the inventory menu does not open at all', async () => {
    vi.spyOn(mysticForgeApi, 'loadMenuItems').mockResolvedValue(sets([1], [2]))
    const w = await open(where)
    await rightClick(w)
    await rightClick(w)
    if (withReserve) {
      expect(entries(w)).toEqual({ reserve: true, menu: true, profit: false, forge: false })
    } else {
      expect(entries(w).menu).toBe(false)
      expect(w.find('[data-test="item-actions"]').exists()).toBe(false)
    }
  })
})

it('loads the sets once per session', async () => {
  const load = vi.spyOn(mysticForgeApi, 'loadMenuItems').mockResolvedValue(sets([ITEM], [ITEM]))
  const w = await open('bank')
  await rightClick(w)
  await rightClick(w)
  await rightClick(w)
  expect(load).toHaveBeenCalledTimes(1)
})

describe('a set that arrives while the menu is open', () => {
  function delayed(loaded: MenuItemSets) {
    let resolve: (value: MenuItemSets) => void = () => undefined
    vi.spyOn(mysticForgeApi, 'loadMenuItems').mockReturnValue(new Promise(r => { resolve = r }))
    return () => resolve(loaded)
  }

  it('moves focus to a surviving entry when the focused one is removed', async () => {
    const release = delayed(sets([ITEM], []))
    const w = await open('inventory')
    await rightClick(w)
    expect(document.activeElement?.getAttribute('data-test')).toBe('menu-open-profit')
    release()
    await flushPromises()
    expect(entries(w)).toMatchObject({ menu: true, profit: false, forge: true })
    expect(document.activeElement?.getAttribute('data-test')).toBe('menu-open-forge')
  })

  it('closes the menu and restores focus to the opener when nothing is left', async () => {
    const release = delayed(sets([], []))
    const w = await open('inventory')
    const tile = w.get('[data-test="inventory-slot"]').element as HTMLElement
    tile.focus()
    await rightClick(w)
    release()
    await flushPromises()
    expect(entries(w).menu).toBe(false)
    expect(document.activeElement).toBe(tile)
  })
})
