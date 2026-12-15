import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ListLimitControls from '../ListLimitControls.vue'

const testIds = { limit: 'limit', max: 'max', showAll: 'all', rejected: 'rejected', summary: 'summary' }

function render(overrides: Record<string, unknown> = {}) {
  return mount(ListLimitControls, {
    props: {
      maxDisplayed: 250,
      showAll: false,
      maximumRejected: false,
      matchingCount: 451,
      calculatedCount: 3616,
      summaryVisible: true,
      testIds,
      ...overrides
    }
  })
}

describe('ListLimitControls', () => {
  it('statesMatchingOfCalculatedWithThousandsSeparator', () => {
    expect(render().get('[data-test="summary"]').text()).toBe('451 of 3,616 recipes match the filters')
  })

  it('usesTheSingularForOneMatchingRecipe', () => {
    const wrapper = render({ matchingCount: 1, calculatedCount: 1 })
    expect(wrapper.get('[data-test="summary"]').text()).toBe('1 of 1 recipe matches the filters')
  })

  it('keepsTheSummaryLineButHidesItsTextWhileTheCountsAreUnknown', () => {
    const wrapper = render({ summaryVisible: false })
    expect(wrapper.find('[data-test="summary"]').exists()).toBe(false)
    expect(wrapper.find('.list-limit__summary').exists()).toBe(true)
    expect(wrapper.get('.list-limit__summary').text().trim()).toBe('')
  })

  it('marksTheCountsUpdatingOnlyWhileTheShownListIsUpdated', () => {
    const updating = render({ summaryUpdating: true })
    expect(updating.get('[data-test="summary"]').classes()).toContain('list-limit__summary--updating')
    expect(updating.get('[data-test="summary"]').text()).toBe('451 of 3,616 recipes match the filters')
    expect(render().get('[data-test="summary"]').classes()).not.toContain('list-limit__summary--updating')
  })

  it('labelsTheMaximumShowAndDisablesItWhileShowAllIsOn', () => {
    const wrapper = render({ showAll: true })
    expect(wrapper.get('label').text()).toBe('Show')
    expect((wrapper.get('[data-test="max"]').element as HTMLInputElement).disabled).toBe(true)
  })

  it('keepsUncommittedTextInTheShowBoxWhenThePropsChange', async () => {
    const wrapper = render()
    const input = wrapper.get('[data-test="max"]')
    ;(input.element as HTMLInputElement).value = '77'
    await input.trigger('input')
    await wrapper.setProps({ matchingCount: 400 })
    expect((input.element as HTMLInputElement).value).toBe('77')
    await input.trigger('blur')
    expect((input.element as HTMLInputElement).value).toBe('250')
  })
})
