import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { CraftingRow } from '@/api/types'
import CraftingProfitTable from '../CraftingProfitTable.vue'
import DiscoveryTable from '../DiscoveryTable.vue'
import CraftingResolution from '../CraftingResolution.vue'
import { lessProfitableRow, profitableRow } from './fixtures'

const unique: CraftingRow[] = [profitableRow, lessProfitableRow]
const twins: CraftingRow[] = [
  { ...profitableRow, recipeId: 501 },
  { ...profitableRow, recipeId: 502 }
]

function profit(rows: CraftingRow[]) {
  return mount(CraftingProfitTable, {
    props: { rows, sortKey: 'profit', sortDirection: 'desc', selectedRecipeId: null } as never
  })
}
function discovery(rows: CraftingRow[]) {
  return mount(DiscoveryTable, {
    props: { rows, sortKey: 'outputName', sortDirection: 'asc', selectedRecipeId: null }
  })
}

describe('recipe id visibility', () => {
  it.each([
    ['profit', profit],
    ['discovery', discovery]
  ])('showsNoRecipeIdForUniqueNames (%s)', (_n, mountTable) => {
    const wrapper = mountTable(unique)
    expect(wrapper.find('[data-test="recipe-id"]').exists()).toBe(false)
    expect(wrapper.text()).not.toMatch(/recipe \d/)
  })

  it.each([
    ['profit', profit],
    ['discovery', discovery]
  ])('showsIdsForRowsSharingAName (%s)', (_n, mountTable) => {
    const wrapper = mountTable(twins)
    expect(wrapper.findAll('[data-test="recipe-id"]').map((e) => e.text())).toEqual([
      'recipe 501',
      'recipe 502'
    ])
  })
})

describe('failure wording', () => {
  it('rendersThePlainSentenceWithoutTheRawText', () => {
    const wrapper = mount(CraftingResolution, {
      props: { phase: 'failed', failure: 'HTTP 500 internal detail' } as never
    })
    expect(wrapper.find('[data-test="resolution-failed"]').text()).toContain(
      'The explanation could not be loaded'
    )
    expect(wrapper.text()).not.toContain('Backend answer')
    expect(wrapper.text()).not.toContain('HTTP 500 internal detail')
  })
})
