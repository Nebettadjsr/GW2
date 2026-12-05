import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import StockSaleBlock from '../StockSaleBlock.vue'
import SelectedResultDetail from '../SelectedResultDetail.vue'
import { profitableRow, resolutionResponse } from './fixtures'

const stock = {
  items: [
    { itemId: 1, name: 'Elder Wood Log', quantity: 770, valueCopper: 12000 },
    { itemId: 2, name: null, quantity: 4, valueCopper: 4400 }
  ],
  totalCopper: 16400
}

describe('StockSaleBlock', () => {
  it('lists the items with stack quantities, a fallback name and the total', () => {
    const wrapper = mount(StockSaleBlock, { props: { stock } })
    expect(wrapper.find('[data-test="stock-sale-total"]').text()).toBe('1g 64s 0c')
    const items = wrapper.findAll('[data-test="stock-sale-item"]')
    expect(items).toHaveLength(2)
    expect(items[0]!.text()).toContain('Elder Wood Log')
    expect(items[0]!.text()).toContain('3 × 250 + 20')
    expect(items[1]!.text()).toContain('Item 2')
    expect(wrapper.find('[data-test="stock-sale-total"]').classes()).toContain('numeric')
    expect(wrapper.find('[data-test="stock-sale-info-dialog"]').text()).toContain('already included in the profit')
  })
})

describe('SelectedResultDetail stock sale', () => {
  const props = (sellFromStock: typeof stock | null | undefined) => ({
    row: profitableRow, hiddenReason: null, settings: null, placeholder: 'x',
    resolutionPhase: 'ready' as const,
    resolutionDetail: resolutionResponse({ recipeId: profitableRow.recipeId, calculation: {} }, { sellFromStock }),
    resolutionFailure: null, resolutionRecipeId: profitableRow.recipeId
  })

  it('renders the block under the profit when the response has a list', () => {
    const wrapper = mount(SelectedResultDetail, { props: props(stock) })
    expect(wrapper.find('[data-test="stock-sale"]').exists()).toBe(true)
  })

  it('is absent for an empty or missing list', () => {
    expect(mount(SelectedResultDetail, { props: props({ items: [], totalCopper: 0 }) }).find('[data-test="stock-sale"]').exists()).toBe(false)
    expect(mount(SelectedResultDetail, { props: props(undefined) }).find('[data-test="stock-sale"]').exists()).toBe(false)
  })

  it('shows the backend profit before fees, never a computed one', () => {
    const row = { ...profitableRow, totalProfitBeforeFeeCopper: 1234 }
    const wrapper = mount(SelectedResultDetail, { props: { ...props(undefined), row } })
    expect(wrapper.find('[data-test="detail-profit-before-fee"]').text()).toBe('+12s 34c')
    expect(wrapper.find('[data-test="detail-profit-before-fee-label"]').text()).toBe('Profit before TP fees')
  })
})
