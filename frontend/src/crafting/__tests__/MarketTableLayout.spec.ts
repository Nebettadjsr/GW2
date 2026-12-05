import { readFileSync } from 'node:fs'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import CraftingProfitTable from '../CraftingProfitTable.vue'
import DiscoveryTable from '../DiscoveryTable.vue'
import { lossRow, profitableRow } from './fixtures'

const css = readFileSync('src/crafting/marketTable.css', 'utf8')

function profitTable(rows = [profitableRow]) {
  return mount(CraftingProfitTable, {
    props: { rows, sortKey: 'outputName', sortDirection: 'asc', selectedRecipeId: null }
  })
}

describe('Market tables layout', () => {
  it('stacksEachDisciplineOnItsOwnLineWithoutAComma', () => {
    const first = profitTable().find('.discipline')
    const cell = first.element.parentElement!
    const lines = Array.from(cell.querySelectorAll('.discipline')).map((line) => line.textContent)
    expect(lines).toEqual(['Armorsmith', 'Weaponsmith'])
    expect(cell.textContent).not.toContain(',')
  })

  it('placesTheUnvaluedHintInTheMaterialsCellAfterTheAmountGroup', () => {
    const wrapper = profitTable([{ ...profitableRow, unvaluedOwnedInput: true }])
    const cell = wrapper.find('[data-test="materials"]')
    const hint = cell.find('[data-test="unvalued-owned-input"]')
    expect(hint.exists()).toBe(true)
    expect(cell.find('.money-line [data-test="unvalued-owned-input"]').exists()).toBe(false)
    expect(cell.element.children[0]!.classList.contains('money-line')).toBe(true)
    expect(css).toMatch(/\.market-table td > \.unvalued-note\s*\{[^}]*display:\s*block;[^}]*white-space:\s*normal/)
  })

  it('keepsTheProfitAmountAndItsMarkersInOneNowrapGroup', () => {
    const wrapper = profitTable([
      { ...profitableRow, currencyCosts: { ...profitableRow.currencyCosts, estimate: 1 } } as never
    ])
    const group = wrapper.find('[data-test="total-profit"] .money-line')
    expect(group.find('.money').exists()).toBe(true)
    expect(css).toMatch(/\.market-table \.money-line\s*\{[^}]*white-space:\s*nowrap/)
  })

  it('leftAlignsEveryHeaderAndCellAndKeepsTheNumericClass', () => {
    expect(css).toMatch(/\.market-table th,\s*\.market-table td\s*\{[^}]*text-align:\s*left/)
    expect(css).not.toContain('flex-end')
    const profit = profitTable([lossRow])
    expect(profit.findAll('thead th.numeric').length).toBeGreaterThan(0)
    expect(profit.findAll('tbody td.numeric').length).toBeGreaterThan(0)
  })

  it('hasNoRecipeMinimumNoteOnTheDiscoveryLevelHeader', () => {
    const wrapper = mount(DiscoveryTable, {
      props: { rows: [profitableRow], sortKey: 'outputName', sortDirection: 'asc', selectedRecipeId: null }
    })
    expect(wrapper.text()).not.toContain('recipe minimum')
  })
})
