import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import CraftingProfitTable from '../CraftingProfitTable.vue'
import { profitableRow } from './fixtures'

const SENTENCE = 'More profit by selling some of your materials'

describe('CraftingProfitTable stock-sale hint', () => {
  const mountRows = (rows: unknown[]) =>
    mount(CraftingProfitTable, {
      props: { rows: rows as never, sortKey: 'totalProfitCopper', sortDirection: 'desc', selectedRecipeId: null }
    })

  it('renders the (i) only for rows with includesStockSale true', () => {
    const wrapper = mountRows([
      { ...profitableRow, recipeId: 1, includesStockSale: true },
      { ...profitableRow, recipeId: 2, includesStockSale: false },
      { ...profitableRow, recipeId: 3 }
    ])
    const rows = wrapper.findAll('[data-test="profit-row"]')
    expect(rows.map((r) => r.find('[data-test="stock-sale-info"]').exists())).toEqual([true, false, false])
  })

  it('shows exactly the sentence on hover and on focus', async () => {
    const wrapper = mountRows([{ ...profitableRow, includesStockSale: true }])
    const hint = wrapper.get('[data-test="stock-sale-info"]')
    const panel = wrapper.get('[data-test="stock-sale-info-panel"]')
    expect(panel.text()).toBe(SENTENCE)
    expect(panel.isVisible()).toBe(false)
    await hint.trigger('mouseenter')
    expect(panel.attributes('style') ?? '').not.toContain('display: none')
    await hint.trigger('mouseleave')
    expect(panel.attributes('style')).toContain('display: none')
    await wrapper.get('[data-test="stock-sale-info-button"]').trigger('focusin')
    expect(panel.attributes('style') ?? '').not.toContain('display: none')
  })

  it('does not select the row when the (i) or its panel is clicked', async () => {
    const wrapper = mountRows([{ ...profitableRow, includesStockSale: true }])
    await wrapper.get('[data-test="stock-sale-info-button"]').trigger('click')
    await wrapper.get('[data-test="stock-sale-info-panel"]').trigger('click')
    expect(wrapper.emitted('select')).toBeUndefined()
    await wrapper.get('[data-test="select-row"]').trigger('click')
    expect(wrapper.emitted('select')).toHaveLength(1)
  })
})
