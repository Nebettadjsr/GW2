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
    props: { rows, sortKey: 'totalProfitCopper', sortDirection: 'desc', selectedRecipeId: null }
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

  it('shows the loss row\'s count in the list and in the detail, never "0 of"', () => {
    const row = withBook(applied({ plannedCount: 40, possibleCount: 100, totalProfitCopper: -300, lossPoint: 1 }),
      { craftableCount: 40 })
    expect(table([row]).find('[data-test="craftable-count"] .craft-count').text()).toBe('40 of 100')
    const loss = withBook(applied({ plannedCount: 0, possibleCount: 100, totalProfitCopper: -300 }), { craftableCount: 0 })
    expect(detail(loss).find('[data-test="detail-calculation"]').text()).not.toContain('0 of')
  })
})

describe('count and reason in the selected result (AC-OB-UI-3)', () => {
  it('reads "70 of 250" in items with an output count above 1 and puts the reason directly below', () => {
    const row = withBook(applied({ plannedCount: 14, possibleCount: 50 }), { craftableCount: 14, outputCount: 5 })
    const w = detail(row)
    const calc = w.find('[data-test="detail-calculation"]')
    expect(calc.text()).toContain('No. craftable Items 70 of 250')
    const reason = w.find('[data-test="order-book-stop-reason"]')
    expect(reason.element.previousElementSibling?.tagName).toBe('DD')
    expect(reason.element.previousElementSibling?.textContent).toContain('70 of 250')
    expect(reason.element.parentElement).toBe(calc.element)
    expect(reason.element.closest('a,button')).toBeNull()
    expect(reason.text()).toBe('Craft 9 would lower the total profit')
  })

  it('shows no order-book label on the three totals', () => {
    const w = detail(withBook(applied({})))
    expect(w.find('[data-test="detail-order-book-label"]').exists()).toBe(false)
    // The closed About TP prices dialog (reached from the average sell (i)) explains the order book; it is not a label.
    w.findAll('dialog').forEach((dialog) => dialog.element.remove())
    expect(w.text().toLowerCase()).not.toContain('order book')
  })

  it('words each stop reason, with the item for MARKET, and nothing for a loss row', () => {
    const market = withBook(applied({ plannedCount: 85, stopReason: 'MARKET', limitingItemId: 19700 }), {
      missingToBuy: [{ itemId: 19700, itemName: 'Mithril Ore', quantity: 1, price: null, iconUrl: null,
        purchaseUnitPriceCopper: null, totalPurchaseCostCopper: null }]
    })
    expect(stopReasonText(withBook(applied({})))).toBe('Craft 9 would lower the total profit')
    expect(stopReasonText(withBook(applied({ stopReason: 'NO_GAIN' })))).toBe('More crafts add no profit')
    expect(stopReasonText(market)).toBe('Trading Post runs out of Mithril Ore')
    expect(stopReasonText(withBook(applied({ stopReason: 'BUDGET' })))).toBe('Max buy reached')
    expect(stopReasonText(withBook(applied({ plannedCount: 250, stopReason: 'PLAN' })))).toBeNull()
    expect(stopReasonText(withBook(applied({ totalProfitCopper: -300 })))).toBeNull()
    expect(stopReasonText(withBook(applied({ totalProfitCopper: 0 })))).toBeNull()
    expect(detail(withBook(applied({ totalProfitCopper: -300 }))).find('[data-test="order-book-stop-reason"]').exists())
      .toBe(false)
  })
})

describe('loading and unavailable (AC-OB-UI-4)', () => {
  it('reserves the marker in every row and fills it only for LOADING', () => {
    const w = table([withBook({ state: 'LOADING' }), withBook({ state: 'NOT_NEEDED' }, { recipeId: 2 })])
    const markers = w.findAll('[data-test="order-book-loading"]')
    expect(markers).toHaveLength(2)
    expect(markers[0]?.text()).toBe('checking prices')
    expect(markers[1]?.text()).toBe('')
  })

  it('says only the best offer is used in the selected result', () => {
    expect(detail(withBook({ state: 'UNAVAILABLE' })).find('[data-test="order-book-unavailable"]').text())
      .toBe('best offer only')
  })
})
