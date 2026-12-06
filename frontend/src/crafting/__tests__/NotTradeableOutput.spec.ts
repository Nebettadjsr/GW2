import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { shallowRef } from 'vue'
import type { CraftingRow } from '@/api/types'
import CraftingProfitTable from '../CraftingProfitTable.vue'
import DiscoveryTable from '../DiscoveryTable.vue'
import SelectedDiscoveryDetail from '../SelectedDiscoveryDetail.vue'
import SelectedResultDetail from '../SelectedResultDetail.vue'
import { compareRows } from '../marketTable'
import { useProfitTableView } from '../useProfitTableView'
import { lossRow, profitableRow, zeroProfitRow } from './fixtures'

const unknown: CraftingRow = {
  ...profitableRow,
  recipeId: 500,
  outputTradeable: false,
  totalSellValueCopper: 0,
  totalProfitCopper: -1234,
  totalProfitBeforeFeeCopper: -1000,
  roiPercent: -100
}

describe('not tradeable output', () => {
  it('showsQuestionMarksAndGreyProfitWithStarInCraftingProfitList', () => {
    const wrapper = mount(CraftingProfitTable, {
      props: { rows: [unknown], sortKey: 'totalProfitCopper', sortDirection: 'desc', selectedRecipeId: null }
    })
    expect(wrapper.get('[data-test="total-sell-value"]').text()).toBe('?')
    expect(wrapper.get('[data-test="roi"]').text()).toBe('?')
    const profit = wrapper.get('[data-test="total-profit"]')
    expect(profit.text()).toBe('12s 34c*')
    expect(profit.text()).not.toContain('-')
    expect(profit.find('.money--loss').exists()).toBe(false)
    expect(profit.find('[data-not-tradeable]').exists()).toBe(true)
    expect(profit.get('.not-tradeable-note').attributes('title')).toBe('Item not tradeable')
  })

  it('showsQuestionMarksInDiscoveryList', () => {
    const wrapper = mount(DiscoveryTable, {
      props: { rows: [unknown], sortKey: 'outputName', sortDirection: 'asc', selectedRecipeId: null }
    })
    expect(wrapper.get('[data-test="discovery-sell-value"]').text()).toBe('?')
    expect(wrapper.get('[data-test="discovery-roi"]').text()).toBe('?')
    expect(wrapper.get('[data-test="discovery-profit"]').text()).toBe('?*')
    expect(wrapper.get('.not-tradeable-note').attributes('title')).toBe('Item not tradeable')
  })

  it('leavesTradeableRowsUnchanged', () => {
    const wrapper = mount(CraftingProfitTable, {
      props: { rows: [lossRow], sortKey: 'totalProfitCopper', sortDirection: 'desc', selectedRecipeId: null }
    })
    expect(wrapper.find('.not-tradeable-note').exists()).toBe(false)
    expect(wrapper.get('[data-test="total-profit"]').text()).toContain('-')
  })

  it.each(['totalProfitCopper', 'roiPercent', 'totalSellValueCopper'])(
    'sortsJustAboveZeroInBothDirectionsBy_%s',
    (key) => {
      const gain = { ...profitableRow, recipeId: 1, [key]: 100 }
      const zero = { ...zeroProfitRow, recipeId: 2, [key]: 0 }
      const loss = { ...lossRow, recipeId: 3, [key]: -100 }
      const rows = [loss, unknown, zero, gain]
      const desc = [...rows].sort((a, b) => compareRows(a, b, key, 'desc')).map((r) => r.recipeId)
      const asc = [...rows].sort((a, b) => compareRows(a, b, key, 'asc')).map((r) => r.recipeId)
      expect(desc).toEqual([1, 500, 2, 3])
      expect(asc).toEqual([3, 2, 500, 1])
    }
  )

  it('keepsTheRowWhenHideProfitAtMostZeroIsOn', () => {
    const view = useProfitTableView(shallowRef([unknown, lossRow]))
    view.hideZeroCraftable.value = false
    view.hideNotAllowed.value = false
    expect(view.hideNonPositiveProfit.value).toBe(true)
    expect(view.visibleRows.value.map((r) => r.recipeId)).toEqual([unknown.recipeId])
  })

  it('showsQuestionMarkAndGreyStarredProfitInProfitDetail', () => {
    const wrapper = mount(SelectedResultDetail, {
      props: {
        row: unknown,
        hiddenReason: null,
        settings: null,
        placeholder: 'x',
        resolutionPhase: 'idle',
        resolutionDetail: null,
        resolutionFailure: null,
        resolutionRecipeId: null
      }
    })
    expect(wrapper.get('[data-test="detail-total-sell-value"]').text()).toBe('?')
    expect(wrapper.get('[data-test="detail-profit-before-fee"]').text()).toBe('10s 0c *')
    expect(wrapper.get('[data-test="detail-total-profit"]').text()).toBe('12s 34c *')
    expect(wrapper.get('[data-test="detail-total-profit"]').classes()).toContain('not-tradeable-amount')
    expect(wrapper.get('[data-test="detail-not-tradeable-note"]').text()).toBe('* Item not tradeable')
  })

  it('showsQuestionMarksInDiscoveryDetail', () => {
    const wrapper = mount(SelectedDiscoveryDetail, {
      props: {
        row: unknown,
        priceMode: 'INSTANT',
        hiddenBySearch: false,
        placeholder: 'x',
        resolutionPhase: 'idle',
        resolutionDetail: null,
        resolutionFailure: null,
        resolutionRecipeId: null
      } as never
    })
    expect(wrapper.get('[data-test="discovery-detail-output-revenue"]').text()).toBe('?')
    expect(wrapper.get('[data-test="discovery-detail-profit-before-fee"]').text()).toBe('? *')
    expect(wrapper.get('[data-test="discovery-detail-profit"]').text()).toBe('? *')
    expect(wrapper.get('[data-test="discovery-detail-not-tradeable-note"]').text()).toBe('* Item not tradeable')
  })
})
