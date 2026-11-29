import { mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { connection } from '@/api/accountSession'
import type { InventoryBag } from '@/api/types'
import { pendingForgeSearch } from '@/forge/forgeSearchIntent'
import { pendingProfitSearch } from '@/materials/profitSearchIntent'
import { resetMaterialProtection } from '@/materials/materialProtectionState'
import InventoryPanel from '../InventoryPanel.vue'

const ACCOUNT = 'aaaaaaaa-0000-0000-0000-000000000529'
const bags: InventoryBag[] = [{ bag: 0, installed: true, capacity: 2, slots: [
  { slot: 0, empty: false, item: { itemId: 11, resolved: true, name: 'Iron Ore' }, quantity: 250 },
  { slot: 1, empty: true }] }]
const mounted: VueWrapper[] = []
async function open() {
  const wrapper = mount(InventoryPanel, { props: { bags }, attachTo: document.body })
  mounted.push(wrapper)
  return wrapper
}

beforeEach(() => {
  resetMaterialProtection()
  connection.accountId = ACCOUNT
  window.history.replaceState(null, '', '/#/characters')
})
afterEach(() => {
  mounted.splice(0).forEach(w => w.unmount())
  connection.accountId = null
  resetMaterialProtection()
  pendingForgeSearch.value = null
  pendingProfitSearch.value = null
  document.body.replaceChildren()
})

describe('character inventory item menu', () => {
  it('opens on right-click with the two navigation entries and no reserve entry', async () => {
    const w = await open()
    await w.get('.inventory-tile').trigger('contextmenu', { button: 2, clientX: 10, clientY: 10 })
    expect(w.get('[data-test="item-menu"]').attributes('aria-label')).toBe('Actions for Iron Ore')
    expect(w.find('[data-test="menu-reserve"]').exists()).toBe(false)
    expect(w.get('[data-test="menu-open-profit"]').text()).toBe('Open Crafting Profit')
    expect(w.get('[data-test="menu-open-forge"]').text()).toBe('Open Mystic Forge')
  })

  it('opens with the ContextMenu key and Shift+F10 on the focused slot, and Escape closes it', async () => {
    const w = await open()
    const slot = w.get('[data-test="inventory-slot"]')
    await slot.trigger('keydown', { key: 'ContextMenu' })
    expect(w.find('[data-test="item-menu"]').exists()).toBe(true)
    await w.get('[data-test="item-actions"]').trigger('keydown', { key: 'Escape' })
    expect(w.find('[data-test="item-menu"]').exists()).toBe(false)
    await slot.trigger('keydown', { key: 'F10', shiftKey: true })
    expect(w.find('[data-test="item-menu"]').exists()).toBe(true)
    expect(w.find('[data-test="menu-reserve"]').exists()).toBe(false)
  })

  it('does not open a menu for an empty slot', async () => {
    const w = await open()
    await w.findAll('[data-test="inventory-slot"]')[1]!.trigger('keydown', { key: 'ContextMenu' })
    expect(w.find('[data-test="item-menu"]').exists()).toBe(false)
  })

  it('Open Mystic Forge sets the item-id intent, navigates and closes the menu', async () => {
    const w = await open()
    await w.get('.inventory-tile').trigger('contextmenu', { button: 2, clientX: 10, clientY: 10 })
    await w.get('[data-test="menu-open-forge"]').trigger('click')
    expect(pendingForgeSearch.value).toEqual({ accountId: ACCOUNT, itemId: 11 })
    expect(window.location.hash).toBe('#/mystic-forge')
    expect(w.find('[data-test="item-menu"]').exists()).toBe(false)
  })

  it('Open Crafting Profit searches the item name and navigates to crafting', async () => {
    const w = await open()
    await w.get('.inventory-tile').trigger('contextmenu', { button: 2, clientX: 10, clientY: 10 })
    await w.get('[data-test="menu-open-profit"]').trigger('click')
    expect(pendingProfitSearch.value).toEqual({ accountId: ACCOUNT, text: 'Iron Ore' })
    expect(window.location.hash).toBe('#/crafting')
  })
})
