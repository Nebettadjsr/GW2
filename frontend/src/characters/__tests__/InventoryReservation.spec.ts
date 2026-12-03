import { mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { connection } from '@/api/accountSession'
import type { InventoryBag } from '@/api/types'
import { PREFERENCE_KEY_PREFIX, resetMaterialProtection, useMaterialProtection } from '@/materials/materialProtectionState'
import InventoryPanel from '../InventoryPanel.vue'

const ACCOUNT = 'aaaaaaaa-0000-0000-0000-000000000543'
const ore = { itemId: 11, resolved: true, name: 'Iron Ore' }
// Two same-item stacks in ascending slot order: bag 0 slot 0 (250) and bag 0 slot 2 (100).
const bags: InventoryBag[] = [{ bag: 0, installed: true, capacity: 4, slots: [
  { slot: 0, empty: false, item: ore, quantity: 250 },
  { slot: 1, empty: true },
  { slot: 2, empty: false, item: ore, quantity: 100 },
  { slot: 3, empty: false, item: { itemId: 12, resolved: true, name: 'Gold Ore' }, quantity: 5 }] }]
const mounted: VueWrapper[] = []
function open(character = 'Aria') {
  const wrapper = mount(InventoryPanel, { props: { bags, character }, attachTo: document.body })
  mounted.push(wrapper)
  return wrapper
}
const boxes = (w: VueWrapper) => w.findAll<HTMLInputElement>('[data-test="protect-checkbox"]')

beforeEach(() => {
  window.localStorage.clear()
  resetMaterialProtection()
  connection.accountId = ACCOUNT
})
afterEach(() => {
  mounted.splice(0).forEach(w => w.unmount())
  connection.accountId = null
  resetMaterialProtection()
  window.localStorage.clear()
  document.body.replaceChildren()
})

describe('character inventory reservations (like Bank)', () => {
  it('shows a protection checkbox on every stack and a click toggles full <-> 0 for that stack only', async () => {
    const w = open()
    expect(boxes(w)).toHaveLength(3)
    await boxes(w)[0]!.trigger('click')
    const p = useMaterialProtection()
    expect(p.characterQuantityFor('Aria', 11)).toBe(250)
    expect(boxes(w)[0]!.element.checked).toBe(true)
    expect(boxes(w)[1]!.element.checked).toBe(false)
    expect(w.findAll('.inventory-tile--reserved')).toHaveLength(1)
    await boxes(w)[1]!.trigger('click')
    expect(p.characterQuantityFor('Aria', 11)).toBe(350)
    await boxes(w)[0]!.trigger('click')
    expect(p.characterQuantityFor('Aria', 11)).toBe(100)
    await boxes(w)[1]!.trigger('click')
    expect(p.characterQuantityFor('Aria', 11)).toBe(0)
    expect(p.characterQuantitiesFor()).toEqual({})
  })

  it('numeric entry allocates ascending by slot: mixed state, keeping label and note', async () => {
    const w = open()
    await w.get('.inventory-tile').trigger('contextmenu', { button: 2, clientX: 5, clientY: 5 })
    await w.get('[data-test="menu-reserve"]').trigger('click')
    expect(w.get('[data-test="reserve-dialog"]').attributes('aria-label')).toMatch(/^Set aside /)
    expect(w.get('[data-test="reserve-dialog"] h2').text()).toMatch(/^Set aside /)
    expect(w.get('[data-test="reserve-dialog"]').text()).toContain('350')
    await w.get('[data-test="reserve-input"]').setValue('300')
    await w.get('[data-test="reserve-dialog"]').trigger('submit')
    const p = useMaterialProtection()
    expect(p.characterQuantityFor('Aria', 11)).toBe(300)
    expect(boxes(w)[0]!.element.checked).toBe(true)
    expect(boxes(w)[1]!.element.indeterminate).toBe(true)
    expect(boxes(w)[1]!.attributes('aria-label')).toBe('Set aside Iron Ore (setting aside 50)')
    expect(w.findAll('.inventory-tile--reserved')).toHaveLength(2)
    expect(w.get('[data-test="reservation-note"]').text()).toContain('Iron Ore')
    // Changed: notes use the shared list (heading "Inventory · Set aside", name and quantity columns); "set aside" is no longer repeated per line.
    expect(w.get('[data-test="reservation-notes-heading"]').text()).toBe('Inventory · Set aside')
    expect(w.get('[data-test="reservation-note-quantity"]').text()).toBe('300')
  })

  it('opens the menu for an item in no recipe with Set aside… (navigation entries are gated as today)', async () => {
    const w = open()
    await w.findAll('.inventory-tile')[2]!.trigger('contextmenu', { button: 2, clientX: 5, clientY: 5 })
    expect(w.find('[data-test="menu-reserve"]').exists()).toBe(true)
    expect(w.get('[data-test="menu-reserve"]').text()).toBe('Set aside…')
  })

  it('persists per account and character across reloads, and builds the request fields', async () => {
    const w = open()
    await boxes(w)[0]!.trigger('click')
    expect(window.localStorage.getItem(PREFERENCE_KEY_PREFIX + ACCOUNT)).toContain('"Aria"')
    w.unmount()
    resetMaterialProtection()
    const p = useMaterialProtection()
    expect(p.characterQuantityFor('Aria', 11)).toBe(250)
    expect(p.characterQuantitiesFor()).toEqual({ Aria: { 11: 250 } })
    expect(p.characterAllocationsFor()).toEqual([{ character: 'Aria', slot: 0, itemId: 11, reservedUnits: 250, observedCount: 250, binding: null, boundTo: null },
      { character: 'Aria', slot: 2, itemId: 11, reservedUnits: 0, observedCount: 100, binding: null, boundTo: null }])
  })

  it('never changes another character, Bank or Materials', async () => {
    const p = useMaterialProtection()
    p.reserveQuantity(11, 'bank', 7)
    p.reserveQuantity(11, 'materials', 9)
    const w = open('Aria')
    await boxes(w)[0]!.trigger('click')
    expect(p.characterQuantityFor('Bria', 11)).toBe(0)
    expect(p.quantityFor('bank', 11)).toBe(7)
    expect(p.quantityFor('materials', 11)).toBe(9)
    const other = open('Bria')
    expect(other.findAll('.inventory-tile--reserved')).toHaveLength(0)
    expect(other.find('[data-test="reservation-note"]').exists()).toBe(false)
    p.reserveCharacterQuantity('Bria', 11, 5)
    expect(p.characterQuantityFor('Aria', 11)).toBe(250)
  })

  it('Delete cached data clears character reservations', async () => {
    const w = open()
    await boxes(w)[0]!.trigger('click')
    const p = useMaterialProtection()
    p.forgetAccount(ACCOUNT)
    expect(p.characterQuantitiesFor()).toEqual({})
    expect(p.characterAllocationsFor()).toEqual([])
    expect(window.localStorage.getItem(PREFERENCE_KEY_PREFIX + ACCOUNT)).toBeNull()
  })
})

describe('Crafting Profit (i) panel and request', () => {
  it('links to Characters when a character stack is reserved, and sends the character fields', async () => {
    const { default: MaterialProtectionControl } = await import('@/crafting/MaterialProtectionControl.vue')
    const p = useMaterialProtection()
    p.reserveCharacterQuantity('Aria', 11, 40)
    p.setActivation(true)
    const w = mount(MaterialProtectionControl, { attachTo: document.body })
    mounted.push(w)
    expect(w.get('[data-test="protection-count"]').text()).toContain('1 item')
    expect(w.get('[data-test="protection-characters-link"]').attributes('href')).toBe('#/characters')
    expect(w.find('[data-test="protection-bank-link"]').exists()).toBe(false)
    expect(p.characterQuantitiesFor()).toEqual({ Aria: { 11: 40 } })
    expect(p.state.activation).toBe(true)
  })

  it('gives no checkbox to a stack the backend marks ineligible, keeping unknown metadata selectable', () => {
    const mixedBags: InventoryBag[] = [{ bag: 0, installed: true, capacity: 2, slots: [
      { slot: 0, empty: false, item: ore, quantity: 5, protectionSelectable: false },
      { slot: 1, empty: false, item: { itemId: 12, resolved: false }, quantity: 5 }] }]
    const w = mount(InventoryPanel, { props: { bags: mixedBags, character: 'Aria' }, attachTo: document.body })
    mounted.push(w)
    expect(boxes(w)).toHaveLength(1)
  })
})
