import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { CraftingRow, OrderBookInfo } from '@/api/types'
import CraftingProfitTable from '../CraftingProfitTable.vue'
import SelectedResultDetail from '../SelectedResultDetail.vue'
import { stopReasonText } from '../orderBookPresentation'
import { profitableRow } from './fixtures'

function withBook(book: OrderBookInfo, extra: Partial<CraftingRow> = {}): CraftingRow {
  return { ...profitableRow, ...extra, orderBook: book }
}

const applied = (o: Partial<OrderBookInfo>): OrderBookInfo => ({
  state: 'APPLIED', plannedCount: 8, possibleCount: 250, totalProfitCopper: 5000, stopReason: 'LOSS', lossPoint: 9, ...o
})

function table(rows: CraftingRow[]) {
  return mount(CraftingProfitTable, {
    props: { rows, sortKey: 'profitCopper', sortDirection: 'desc', selectedRecipeId: null }
  })
}

function detail(row: CraftingRow) {
  return mount(SelectedResultDetail, {
    props: {
      row, hiddenReason: null, settings: null, placeholder: '', resolutionPhase: 'idle',
      resolutionDetail: null, resolutionFailure: null, resolutionRecipeId: null
    }
  })
}

describe('order-book craft count (AC-OB-UI-1)', () => {
  it('reads "8 of 250" when planned is below possible', () => {
    const w = table([withBook(applied({}), { craftableCount: 8 })])
    expect(w.find('[data-test="craftable-count"] .craft-count').text()).toBe('8 of 250')
  })

  it('shows the count alone when planned equals possible, for non-applied rows, and never "0 of"', () => {
    const rows = [
      withBook(applied({ plannedCount: 250 }), { craftableCount: 250 }),
      withBook({ state: 'NOT_NEEDED' }, { craftableCount: 12 }),
      withBook(applied({ plannedCount: 0, stopReason: 'MARKET' }), { craftableCount: 0 })
    ]
    const cells = table(rows).findAll('[data-test="craftable-count"] .craft-count').map((c) => c.text())
    expect(cells).toEqual(['250', '12', '0'])
  })

  it('shows the loss row\'s count and its stop reason', () => {
    const row = withBook(applied({ plannedCount: 40, possibleCount: 40, totalProfitCopper: -300, lossPoint: 1 }),
      { craftableCount: 40 })
    expect(table([row]).find('[data-test="craftable-count"] .craft-count').text()).toBe('40')
    expect(detail(row).find('[data-test="order-book-stop-reason"]').text())
      .toBe('Craft 1 already loses money at order-book prices.')
  })
})

describe('order-book labels (AC-OB-UI-2)', () => {
  it('labels the three totals "order book" for an APPLIED row only', () => {
    const labels = detail(withBook(applied({}))).findAll('[data-test="detail-order-book-label"]')
    expect(labels).toHaveLength(3)
    expect(labels.every((l) => l.text() === 'order book')).toBe(true)
    expect(detail(withBook({ state: 'NOT_NEEDED' })).find('[data-test="detail-order-book-label"]').exists()).toBe(false)
  })
})

describe('stop reason (AC-OB-UI-3)', () => {
  it('words LOSS, NO_GAIN, MARKET with item and quantity, and BUDGET', () => {
    const market = withBook(applied({ plannedCount: 85, stopReason: 'MARKET', limitingItemId: 19700 }), {
      missingToBuy: [{ itemId: 19700, itemName: 'Mithril Ore', quantity: 1, price: null, iconUrl: null,
        purchaseUnitPriceCopper: null, totalPurchaseCostCopper: null }]
    })
    expect(stopReasonText(withBook(applied({})))).toBe('Craft 9 would lower the total profit.')
    expect(stopReasonText(withBook(applied({ stopReason: 'NO_GAIN' })))).toBe('More crafts add no profit.')
    expect(stopReasonText(market)).toBe('The market covers only 85: Mithril Ore.')
    expect(stopReasonText(withBook(applied({ stopReason: 'BUDGET' })))).toBe('Max buy reached at order-book prices.')
    expect(stopReasonText(withBook(applied({ plannedCount: 250, stopReason: 'PLAN' })))).toBeNull()
  })
})

describe('loading and unavailable (AC-OB-UI-4)', () => {
  it('reserves the marker in every row and fills it only for LOADING', () => {
    const w = table([withBook({ state: 'LOADING' }), withBook({ state: 'NOT_NEEDED' }, { recipeId: 2 })])
    const markers = w.findAll('[data-test="order-book-loading"]')
    expect(markers).toHaveLength(2)
    expect(markers[0]?.text()).toBe('checking order book')
    expect(markers[1]?.text()).toBe('')
  })

  it('says the order book is unavailable in the selected result', () => {
    expect(detail(withBook({ state: 'UNAVAILABLE' })).find('[data-test="order-book-unavailable"]').text())
      .toBe('order book unavailable, best price only')
  })
})
