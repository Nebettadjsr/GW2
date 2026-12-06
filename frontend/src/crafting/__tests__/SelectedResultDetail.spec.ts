import { mount, type DOMWrapper } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import type { CraftingProfitResolutionResponse, CraftingRow, EffectiveSettings } from '@/api/types'
import SelectedResultDetail from '../SelectedResultDetail.vue'
import type { SelectionHiddenReason } from '../useProfitTableView'
import type { ResolutionPhase } from '../useResolutionDetail'
import {
  DEFAULT_SETTINGS,
  budgetBlockedRow,
  lessProfitableRow,
  lossRow,
  movedReasonRows,
  noResultRow,
  noneCraftableRow,
  priceUnavailableRow,
  profitableRow,
  resolutionResponse,
  unnamedRow
} from './fixtures'

/** The resolution props of a panel whose detail has not been asked for; the default for most tests. */
const NO_RESOLUTION = {
  resolutionPhase: 'idle' as ResolutionPhase,
  resolutionDetail: null,
  resolutionFailure: null,
  resolutionRecipeId: null
}

function detailOf(
  row: CraftingRow | null,
  hiddenReason: SelectionHiddenReason = null,
  settings: EffectiveSettings | null = null
) {
  return mount(SelectedResultDetail, {
    props: { row, hiddenReason, settings, placeholder: 'Choose a recipe.', ...NO_RESOLUTION }
  })
}

function withPurchaseDetails(
  row: CraftingRow,
  prices: Record<number, { unit: number | null; total: number | null }>
): CraftingRow {
  return {
    ...row,
    missingToBuy: row.missingToBuy?.map((item) => ({
      ...item,
      purchaseUnitPriceCopper: prices[item.itemId]?.unit ?? null,
      totalPurchaseCostCopper: prices[item.itemId]?.total ?? null
    })) as CraftingRow['missingToBuy']
  } as CraftingRow
}

function selectedResultNormalText(detail: ReturnType<typeof detailOf>): string {
  const copy = detail.find('[data-test="selected-detail"]').element.cloneNode(true) as HTMLElement
  copy.querySelector('[data-test="detail-diagnostics"]')?.remove()
  return copy.textContent ?? ''
}

function detailWithResolution(
  row: CraftingRow,
  resolutionPhase: ResolutionPhase,
  resolutionDetail: CraftingProfitResolutionResponse | null = null,
  resolutionFailure: string | null = null
) {
  return mount(SelectedResultDetail, {
    props: {
      row,
      hiddenReason: null,
      settings: null,
      placeholder: 'Choose a recipe.',
      resolutionPhase,
      resolutionDetail,
      resolutionFailure,
      resolutionRecipeId: row.recipeId
    }
  })
}

/** A response for `recipeId`, echoing the inputs the default fixtures use. */
function responseFor(recipeId: number, overrides: Partial<CraftingProfitResolutionResponse> = {}) {
  return resolutionResponse({ recipeId, calculation: {} }, overrides)
}

describe('SelectedResultDetail', () => {
  it('saysWhyNothingIsShownWhenNoResultIsSelected', () => {
    const detail = detailOf(null)

    expect(detail.find('[data-test="detail-placeholder"]').text()).toBe('Choose a recipe.')
    expect(detail.find('[data-test="detail-per-craft"]').exists()).toBe(false)
  })

  it('labelsTheCalculatedItemsAndSuppliedEconomicTotals', () => {
    const detail = detailOf({ ...profitableRow, averageSellUnitCopper: 380 })

    const calculation = detail.find('[data-test="detail-calculation"]').text()
    expect(calculation).toContain('Average sell')
    expect(calculation).toContain('3s 80c')
    expect(calculation).toContain('Items')
    expect(calculation).toContain('5')
    expect(calculation).toContain('Bought materials')
    expect(detail.find('[data-test="detail-buy-cost"]').text()).toBe('2s 50c')
    expect(detail.find('[data-test="detail-total-profit"]').text()).toBe('+9s 0c')
    expect(detail.text()).toContain('For all 5 crafts counted')
    expect(detail.text()).not.toContain('For one craft')
  })

  it('splitsTheSuppliedMaterialsIntoOwnAndBoughtForAllCrafts', () => {
    const detail = detailOf(profitableRow)

    // Owned 600 + bought 250 = the table's Materials 850, each as the backend supplied it.
    expect(detail.find('[data-test="detail-own-material-cost"]').text()).toBe('6s 0c')
    expect(detail.find('[data-test="detail-buy-cost"]').text()).toBe('2s 50c')
    expect(detail.find('[data-test="detail-materials"]').text()).toBe('8s 50c')
    expect(detailOf(noResultRow).find('[data-test="detail-materials"]').text()).toBe('—')
  })

  it('rendersTheSuppliedTotalRatherThanCountTimesPerCraftProfit', () => {
    // 5 crafts at 100 copper each would be 5s 0c; the backend supplied 900, and 900 is what shows.
    const detail = detailOf(profitableRow)

    expect(detail.find('[data-test="detail-total-profit"]').text()).toBe('+9s 0c')
    expect(detail.find('[data-test="detail-total-profit"]').text()).not.toBe('+5s 0c')
  })

  it('rendersTheSuppliedTotalSellValueRatherThanRevenueTimesCount', () => {
    // 5 crafts at 380 copper of revenue each would be 19s 0c; the backend supplied 2222.
    const detail = detailOf(profitableRow)

    expect(detail.find('[data-test="detail-total-sell-value"]').text()).toBe('22s 22c')
    expect(detail.find('[data-test="detail-total-sell-value"]').text()).not.toBe('19s 0c')
    expect(detail.find('[data-test="detail-calculation"]').text()).toContain('Total sell value')
  })

  it('marksOnlyTheProfitFiguresAsBeingAfterTradingPostFees', () => {
    const detail = detailOf(profitableRow)

    // Total profit carries the fee note; this compact view does not repeat per-craft profit.
    expect(detail.find('[data-test="detail-total-profit-fee-note"]').text()).toBe('after 15% TP fees')
    expect(detail.findAll('[data-test="detail-total-profit-fee-note"]')).toHaveLength(1)

    // The gross values keep their own labels with no note: output revenue, the total sell value and
    // the market quotes are the backend's gross figures and are never described as net of a fee.
    expect(detail.find('[data-test="detail-total-sell-value"]').text()).toBe('22s 22c')
    expect(detail.find('[data-test="detail-calculation"]').text()).not.toContain('Profit before TP fees after')

    // The profits themselves are still the supplied values; the note describes them, it does not
    // license this component to deduct anything of its own.
    expect(detail.find('[data-test="detail-total-profit"]').text()).toBe('+9s 0c')
  })

  it('keepsAZeroTotalSellValueApartFromAnUnsuppliedOne', () => {
    expect(detailOf(noneCraftableRow).find('[data-test="detail-total-sell-value"]').text()).toBe('0c')
    expect(detailOf(noResultRow).find('[data-test="detail-total-sell-value"]').text()).toBe('—')
    expect(detailOf(priceUnavailableRow).find('[data-test="detail-total-sell-value"]').text()).toBe('—')
  })

  it('displaysOutputItemsRatherThanRecipeExecutionsForMultiOutputRecipes', () => {
    const detail = detailOf({ ...profitableRow, craftableCount: 41, outputCount: 2 })

    expect(detail.find('[data-test="detail-calculation"]').text()).toContain('Items 82')
  })

  it('keepsGenericRowStateExplanationsOutOfTheNormalSelectedResult', () => {
    const rows = [
      ...movedReasonRows,
      profitableRow,
      noneCraftableRow,
      budgetBlockedRow,
      priceUnavailableRow,
      noResultRow,
      { ...profitableRow, blockedReason: null },
      { ...profitableRow, blockedReason: 'SOME_STATE_ADDED_LATER' }
    ]

    for (const row of rows) {
      const detail = detailOf(row, null, DEFAULT_SETTINGS)
      expect(detail.find('[data-test="detail-status"]').exists()).toBe(false)
      expect(detail.find('[data-test="detail-status-explanation"]').exists()).toBe(false)
      expect(detail.find('[data-test="detail-budget-context"]').exists()).toBe(false)
      expect(detail.find('[data-test="detail-affected-item"]').exists()).toBe(false)
    }
  })

  it('keepsRawKnownUnknownAndMissingRowStatesOutOfTheVisibleDetail', () => {
    for (const [row, raw] of [
      [priceUnavailableRow, 'PRICE_UNAVAILABLE'],
      [{ ...profitableRow, blockedReason: 'SOME_STATE_ADDED_LATER' }, 'SOME_STATE_ADDED_LATER'],
      [{ ...profitableRow, blockedReason: null }, '—']
    ] as const) {
      // A supplied before-fee profit keeps the row's own "—" for an unknown value out of this raw-state check.
      const detail = detailOf({ ...row, totalProfitBeforeFeeCopper: 1_000, averageSellUnitCopper: 444 } as CraftingRow)
      expect(detail.find('[data-test="detail-state-code"]').exists()).toBe(false)
      expect(detail.find('[data-test="detail-diagnostics"]').exists()).toBe(false)
      expect(selectedResultNormalText(detail)).not.toContain(raw)
    }
  })

  it('marksALossBySignAndToneTogether', () => {
    const detail = detailOf(lossRow)

    const total = detail.find('[data-test="detail-total-profit"]')
    expect(total.text()).toBe('-10s 0c')
    expect(total.classes()).toContain('money--loss')
  })

  it('keepsNullApartFromZeroOnAnUnavailableResult', () => {
    const detail = detailOf(noResultRow)

    expect(detail.find('[data-test="detail-total-profit"]').text()).toBe('—')
    expect(detail.find('[data-test="detail-buy-cost"]').text()).toBe('—')
    expect(detail.find('[data-test="detail-total-profit"]').classes()).toContain('money--none')
    expect(detail.find('[data-test="detail-state-code"]').exists()).toBe(false)
    expect(detail.find('[data-test="detail-output-unavailable"]').text()).toContain('—')
  })

  it('keepsMaterialPriceInformationWhileRowStateIsTechnicalOnly', () => {
    const detail = detailOf(priceUnavailableRow)

    expect(detail.find('[data-test="detail-state-code"]').exists()).toBe(false)
    expect(detail.find('[data-test="detail-diagnostics"]').exists()).toBe(false)

    expect(detail.find('[data-test="missing-item"]').text()).toContain('Charged Core')
    expect(detail.find('[data-test="missing-item"]').text()).toContain('Price / item: Unavailable')
  })

  it('showsOnlyTheSelectedPurchasePriceAndAuthoritativePurchaseTotal', () => {
    const detail = detailOf(withPurchaseDetails(lossRow, {
      55: { unit: 24, total: 192 },
      56: { unit: null, total: null }
    }))

    const forAll = detail.findAll('[data-test="missing-item"]').map((item) => item.text())
    expect(forAll).toHaveLength(2)
    expect(forAll[0]).toContain('Silver Ore')
    expect(forAll[0]).toContain('8')
    expect(forAll[0]).toContain('Price / item: 24c')
    expect(forAll[0]).toContain('Total: 1s 92c')
    expect(forAll[0]).not.toContain('20c')
    expect(forAll[0]).not.toContain('Instant buy')
    expect(forAll[0]).not.toContain('Instant sell')
    // No name supplied for this material: its id identifies it, and nothing is invented.
    expect(forAll[1]).toContain('Item #56')
    expect(forAll[1]).toContain('Price / item: Unavailable')
    expect(forAll[1]).toContain('Total: Unavailable')

    // The list is under the basis the contract gives it; purchase totals come from the backend.
    expect(detail.text()).toContain('For all 4 crafts counted')

    // DOMAIN_SPEC 2.1.1 removes the separate one-further-craft section. The row still supplies
    // `missingToBuyOne` (2 × Silver Ore here), and none of it reaches the screen.
    expect(detail.find('[data-test="missing-one"]').exists()).toBe(false)
    expect(detail.find('[data-test="missing-one-item"]').exists()).toBe(false)
    expect(detail.find('[data-test="missing-one-none"]').exists()).toBe(false)
    expect(detail.text()).not.toContain('For one further craft')
    // The one-further-craft quantity of the same material was 2; only the counted-craft 8 is shown.
    expect(forAll[0]).not.toContain('\u00d72')
  })

  it('rendersShoppingListQuantitiesAsStacks', () => {
    const row = {
      ...lossRow,
      missingToBuy: lossRow.missingToBuy?.map((item, index) =>
        index === 0 ? { ...item, quantity: 265 } : item
      ) ?? null
    }
    const detail = detailOf(row)
    expect(detail.find('[data-test="missing-item"] .material-quantity').text())
      .toBe('1 \u00d7 250 + 15')
  })

  it('rendersTheBackendSelectedPriceForInstantAndListingAcquisitionModes', () => {
    const instant = detailOf(withPurchaseDetails(lossRow, {
      55: { unit: 24, total: 192 }
    }), null, { ...DEFAULT_SETTINGS, listingBuy: false })
    const listing = detailOf(withPurchaseDetails(lossRow, {
      55: { unit: 20, total: 160 }
    }), null, { ...DEFAULT_SETTINGS, listingBuy: true })

    expect(instant.find('[data-test="missing-item"]').text()).toContain('Price / item: 24c')
    expect(instant.find('[data-test="missing-item"]').text()).toContain('Total: 1s 92c')
    expect(listing.find('[data-test="missing-item"]').text()).toContain('Price / item: 20c')
    expect(listing.find('[data-test="missing-item"]').text()).toContain('Total: 1s 60c')
  })

  it('keepsZeroPurchasePriceDistinctFromMissingPrice', () => {
    const zeroPriceRow = withPurchaseDetails(lossRow, {
      55: { unit: 0, total: 0 }
    })
    const unknownPriceRow = withPurchaseDetails(lossRow, {
      55: { unit: null, total: null }
    })

    expect(detailOf(zeroPriceRow).find('[data-test="missing-item"]').text())
      .toContain('Price / item: 0c')
    expect(detailOf(zeroPriceRow).find('[data-test="missing-item"]').text())
      .toContain('Total: 0c')
    expect(detailOf(unknownPriceRow).find('[data-test="missing-item"]').text())
      .toContain('Price / item: Unavailable')
    expect(detailOf(unknownPriceRow).find('[data-test="missing-item"]').text())
      .toContain('Total: Unavailable')
  })

  it('keepsAnEmptyMaterialListApartFromAnUnsuppliedOne', () => {
    expect(detailOf(profitableRow).find('[data-test="missing-all-none"]').text()).toBe(
      'Nothing needs to be bought.'
    )
    expect(detailOf(noResultRow).find('[data-test="missing-all-none"]').text()).toBe(
      'Not supplied for this recipe.'
    )
    // A row the field is absent from altogether is that same third answer, not an empty list.
    const withoutTheField = { ...lossRow } as Partial<CraftingRow>
    delete withoutTheField.missingToBuy
    expect(
      detailOf(withoutTheField as CraftingRow).find('[data-test="missing-all-none"]').text()
    ).toBe('Not supplied for this recipe.')

    // A blocked row still lists the purchase the backend reported for the crafts it counted.
    const blocked = detailOf(priceUnavailableRow)
    expect(blocked.findAll('[data-test="missing-item"]')).toHaveLength(1)
    expect(blocked.find('[data-test="missing-item"]').text()).toContain('Charged Core')
    expect(blocked.find('[data-test="missing-item"]').text()).toContain('Price / item: Unavailable')
  })

  it('identifiesARecipeWithNoSuppliedNameByItsItemId', () => {
    expect(detailOf(unnamedRow).find('[data-test="detail-name"]').text()).toBe('Item #2303')
  })

  it('emphasizesBuyCostAsACostRatherThanAnOutcome', () => {
    const buyCost = detailOf(profitableRow).find('[data-test="detail-buy-cost"]')

    // The word "cost" is on the label, so the treatment is never the only thing saying so.
    expect(detailOf(profitableRow).find('[data-test="detail-calculation"]').text()).toContain(
      'Bought materials'
    )
    expect(buyCost.classes()).toContain('calc-negative')
    // A cost is not a gain or a loss: it uses the expense treatment, not profit's money tone.
    expect(buyCost.classes()).not.toContain('money--gain')
    expect(buyCost.classes()).not.toContain('money--loss')
    expect(buyCost.text()).toBe('2s 50c')
  })

  it('showsTheCalculationRowsInOrderWithBoldTotalsAndNoTradingPostSection', () => {
    const detail = detailOf(lessProfitableRow, null, DEFAULT_SETTINGS)
    const calculation = detail.find('[data-test="detail-calculation"]')

    // The first label's dialog text is not a label: only its visible text and the lone (i) are compared.
    const labelText = (label: DOMWrapper<Element>) => {
      const copy = label.element.cloneNode(true) as Element
      const hasInfo = copy.querySelector('.info-dialog') !== null
      copy.querySelector('.info-dialog')?.remove()
      return copy.textContent!.replace(/\s+/g, ' ').trim() + (hasInfo ? ' ⓘ' : '')
    }
    expect(calculation.findAll('dt').map(labelText)).toEqual([
      'Average instant sell ⓘ',
      'No. craftable Items',
      'Total sell value',
      'Own materials',
      'Bought materials',
      'All materials',
      'Profit before TP fees',
      'Profit after 15% TP fees'
    ])
    const boldLabels = calculation.findAll('dt.calculation__strong').map((label) => label.text().replace(/\s+/g, ' '))
    expect(boldLabels).toEqual(['Total sell value', 'All materials', 'Profit after 15% TP fees'])
    expect(calculation.findAll('dd.calculation__strong')).toHaveLength(3)
    expect(detail.text()).not.toContain('Trading Post price / item')
    expect(detail.find('[data-test="detail-output-quote"]').exists()).toBe(false)
    expect(detail.find('[data-test="detail-quote-heading"]').exists()).toBe(false)
    expect(detail.find('[data-test="detail-output-unavailable"]').exists()).toBe(false)
  })

  it('showsADashInTheProfitBeforeFeesRowUntilTheBackendSuppliesIt', () => {
    // Expert-mode story: the row is always there, grey, and never computed in the browser.
    const detail = detailOf({ ...profitableRow, totalSellValueCopper: 63_226, totalMaterialsCopper: 32_260 })
    expect(detail.find('[data-test="detail-profit-before-fee"]').text()).toBe('—')
    expect(detail.find('[data-test="detail-profit-before-fee"]').classes()).toContain('calculation__quiet')
  })

  it('showsADashAndTheWikiLinkInThePriceRowOfAnUntradeableOutput', () => {
    const detail = detailOf(priceUnavailableRow)
    const price = detail.find('[data-test="detail-output-unavailable"]')

    expect(price.text()).toContain('—')
    expect(price.text()).toContain('Not available on TP')
    expect(price.find('a').attributes('href')).toContain('Mystic%20Curio')
  })

  it('linksToTheWikiOnlyWhenTheBackendNamedTheItem', () => {
    const named = detailOf(profitableRow).find('[data-test="detail-wiki"]')
    expect(named.attributes('href')).toBe('https://wiki.guildwars2.com/wiki/Iron%20Ingot')
    expect(named.attributes('rel')).toBe('noopener noreferrer')

    // No name, no reliable target: the link is omitted rather than guessed from the item id.
    const unnamed = detailOf(unnamedRow)
    expect(unnamed.find('[data-test="detail-wiki"]').exists()).toBe(false)
    expect(unnamed.find('[data-test="detail-wiki-absent"]').text()).toContain(
      'the backend supplied no name for this item'
    )
  })

  it('keepsTheTableCalculationApartFromTheFreshExplanation', () => {
    const fresh = responseFor(profitableRow.recipeId, {
      row: { ...profitableRow, totalProfitCopper: 1_500, craftableCount: 7, buyCostCopper: 4_000 }
    })
    const detail = detailWithResolution(profitableRow, 'ready', fresh)

    // The table's own values are what the detail shows, and the fresh answer does not replace them
    // — nor does it print a second set beside them any more (`DOMAIN_SPEC.md` 2.1.1).
    expect(detail.find('[data-test="detail-total-profit"]').text()).toBe('+9s 0c')
    expect(detail.find('[data-test="detail-buy-cost"]').text()).toBe('2s 50c')
    expect(detail.find('[data-test="resolution-total-profit"]').exists()).toBe(false)
    expect(detail.find('[data-test="resolution-buy-cost"]').exists()).toBe(false)
    expect(detail.text()).not.toContain('For all 7 crafts this fresh calculation counted')

    // Its resolution represents the full selected-result quantity, without repeating a basis note.
    expect(detail.find('[data-test="resolution-tree"]').exists()).toBe(true)
    expect(detail.find('[data-test="resolution-basis"]').exists()).toBe(false)
  })

  it('doesNotRenderBackendResolutionDiagnostics', () => {
    const detail = detailWithResolution(profitableRow, 'ready', responseFor(profitableRow.recipeId))

    expect(detail.find('[data-test="detail-consistency"]').exists()).toBe(false)
    expect(detail.find('[data-test="detail-tree-basis"]').exists()).toBe(false)
    expect(detail.find('[data-test="detail-tree-status"]').exists()).toBe(false)
    expect(detail.find('[data-test="detail-diagnostics"]').exists()).toBe(false)
  })

  it('namesTheDisplayControlThatKeepsTheSelectedRecipeOutOfTheList', () => {
    expect(detailOf(profitableRow, null).find('[data-test="detail-hidden"]').exists()).toBe(false)

    const filtered = detailOf(profitableRow, 'filtered').find('[data-test="detail-hidden"]').text()
    expect(filtered).toContain('not in the displayed list')
    expect(filtered).toContain('search or display filters')

    const limited = detailOf(profitableRow, 'limited').find('[data-test="detail-hidden"]').text()
    expect(limited).toContain('not in the displayed list')
    expect(limited).toContain('Show all')

    // Either way the recipe keeps its identity and its own values rather than being cleared.
    expect(detailOf(profitableRow, 'limited').find('[data-test="detail-name"]').text()).toBe(
      profitableRow.outputName
    )
  })
})

describe('unvalued owned input (DOMAIN_SPEC.md 11.2)', () => {
  it('warns that the profit is not reliable when the backend flags an unvalued owned input', () => {
    const wrapper = detailOf({ ...profitableRow, unvaluedOwnedInput: true })
    expect(wrapper.find('[data-test="detail-unvalued-owned-input"]').text()).toBe('A material has no TP Price (⚠ below)')
  })

  it('shows no warning for an ordinary row', () => {
    const wrapper = detailOf(profitableRow)
    expect(wrapper.find('[data-test="detail-unvalued-owned-input"]').exists()).toBe(false)
  })
})

describe('currency costs (issue 372)', () => {
  const jade = {
    ...profitableRow,
    currencyCosts: {
      walletState: 'KNOWN',
      goldMarginIsConditional: true,
      economicsFromHypotheticalCraft: false,
      costs: [{ currencyId: 61, name: 'Research Note', perCraft: 30, total: 300 }]
    }
  }

  it('shows the backend currency total between Own materials and Bought materials', () => {
    const wrapper = detailOf(jade)
    const labels = wrapper.findAll('.calculation dt').map((dt) => dt.text())
    const own = labels.findIndex((t) => t.startsWith('Own materials'))
    const note = labels.findIndex((t) => t === 'Research Notes')
    const bought = labels.findIndex((t) => t.startsWith('Bought materials'))
    expect(own).toBeGreaterThanOrEqual(0)
    expect(note).toBe(own + 1)
    expect(bought).toBe(note + 1)
    expect(wrapper.find('[data-test="detail-currency-cost"]').text()).toBe('300')
    expect(wrapper.find('[data-test="detail-wallet-unknown"]').exists()).toBe(false)
  })

  it('replaces the explanation block with one short exclusion line and no break-even text', () => {
    const wrapper = detailOf(jade)
    expect(wrapper.find('[data-test="detail-currency-costs"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="detail-currency-exclusion"]').text()).toBe('Excluding costs for other currencies')
    expect(wrapper.text()).not.toMatch(/break-even|break even/i)
  })

  it('shows one craft quantity when the economics are a hypothetical craft', () => {
    const wrapper = detailOf({
      ...jade,
      currencyCosts: { ...jade.currencyCosts, walletState: 'UNKNOWN', economicsFromHypotheticalCraft: true,
        costs: [{ currencyId: 61, name: 'Research Note', perCraft: 30, total: 0 }] }
    })
    expect(wrapper.find('[data-test="detail-currency-cost"]').text()).toBe('30')
    expect(wrapper.find('[data-test="detail-wallet-unknown"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="detail-hypothetical"]').exists()).toBe(true)
  })

  it('keeps the quantity but drops the exclusion and wallet-unknown notes when crafted batches paid every unit', () => {
    const wrapper = detailOf({
      ...jade,
      currencyCosts: { ...jade.currencyCosts, walletState: 'UNKNOWN', goldMarginIsConditional: false }
    })
    expect(wrapper.find('[data-test="detail-currency-cost"]').text()).toBe('300')
    expect(wrapper.find('[data-test="detail-currency-exclusion"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="detail-wallet-unknown"]').exists()).toBe(false)
  })

  it('renders no currency row or exclusion for item-only rows', () => {
    const wrapper = detailOf(profitableRow)
    expect(wrapper.find('[data-test="detail-currency-cost"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="detail-currency-exclusion"]').exists()).toBe(false)
  })

  it('showsTheAverageSellPriceLabelPerSellModeAndOpensTheAboutTpPricesDialog', async () => {
    const row = { ...lessProfitableRow, averageSellUnitCopper: 930 + 13 }
    const first = (settings: EffectiveSettings | null) => {
      const detail = detailOf(row, null, settings)
      const dt = detail.find('[data-test="detail-calculation"] dt')
      return { detail, label: `${(dt.element.firstChild?.textContent ?? '').trim()} ⓘ`, value: detail.find('[data-test="detail-calculation"] dd').text() }
    }

    expect(first(DEFAULT_SETTINGS).label).toBe('Average instant sell ⓘ')
    expect(first({ ...DEFAULT_SETTINGS, listingSell: true }).label).toBe('Average listing sell ⓘ')
    expect(first(null).label).toBe('Average sell ⓘ')
    expect(first(DEFAULT_SETTINGS).value).toBe('9s 43c')
    expect(first(DEFAULT_SETTINGS).detail.find('[data-test="tp-about-trigger"]').exists()).toBe(false)

    const missing = detailOf({ ...lessProfitableRow, averageSellUnitCopper: null }, null, DEFAULT_SETTINGS)
    expect(missing.find('[data-test="detail-calculation"] dd').text()).toBe('—')

    const wrapper = mount(SelectedResultDetail, {
      attachTo: document.body,
      props: { row, hiddenReason: null, settings: DEFAULT_SETTINGS, placeholder: '', ...NO_RESOLUTION }
    })
    const trigger = wrapper.get('[data-test="detail-average-sell-info-trigger"]')
    expect(trigger.classes()).toContain('button--info-lone')
    expect(trigger.attributes('aria-label')).toBe('About TP prices')
    const dialog = wrapper.get('[data-test="detail-average-sell-info-dialog"]').element as HTMLDialogElement
    dialog.showModal = vi.fn()
    await trigger.trigger('click')
    expect(dialog.showModal).toHaveBeenCalled()
    expect(dialog.textContent).toContain('order book')
    wrapper.unmount()
  })
})
