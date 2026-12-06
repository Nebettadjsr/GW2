import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ResolutionTreeNode from '../ResolutionTreeNode.vue'
import { node } from './fixtures'

function render(states: string[]) {
  return mount(ResolutionTreeNode, {
    props: {
      node: node({ itemName: 'Ley Line Spark', requestedQuantity: 8, inventoryQuantity: 8, states, effectiveCostCopper: 800 }),
      path: '0'
    }
  })
}

describe('ResolutionTreeNode unvalued material', () => {
  it('showsWarningAfterTheNameAndQuestionMarksForBothValues', () => {
    const wrapper = render(['UNVALUED_NONTRADEABLE'])
    expect(wrapper.find('[data-test="node-unvalued"]').text()).toBe('⚠')
    expect(wrapper.find('[data-test="node-wiki"] [data-test="node-unvalued"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="node-unit-value"]').text()).toBe('Value per item: ?')
    expect(wrapper.find('[data-test="node-total-value"]').text()).toBe('Total value for 8 items: ?')
  })

  it('leavesOtherNodesUnchanged', () => {
    const wrapper = render([])
    expect(wrapper.find('[data-test="node-unvalued"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="node-unit-value"]').text()).not.toContain('?')
    expect(wrapper.find('[data-test="node-total-value"]').text()).not.toContain('?')
  })
})
