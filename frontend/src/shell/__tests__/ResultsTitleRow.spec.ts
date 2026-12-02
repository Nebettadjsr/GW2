import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ResultsTitleRow from '../ResultsTitleRow.vue'

const slots = {
  title: '<h2>Title</h2>',
  back: '<button data-test="b-back" class="button--refresh">Back</button>',
  refresh: '<button data-test="b-refresh" class="button--refresh">Refresh</button>',
  info: '<button data-test="b-info" class="button--info">About TP prices</button>'
}

function order(wrapper: ReturnType<typeof mount>): string[] {
  return [...wrapper.element.querySelectorAll('[data-test^="b-"]')].map((e) => e.getAttribute('data-test')!)
}

describe('ResultsTitleRow', () => {
  it('orders Back, Refresh, then the info buttons after a gap container', () => {
    const wrapper = mount(ResultsTitleRow, { slots })
    expect(order(wrapper)).toEqual(['b-back', 'b-refresh', 'b-info'])
    expect(wrapper.find('[data-test="results-title-info"] .button--info').exists()).toBe(true)
    expect(wrapper.findAll('.button--refresh')).toHaveLength(2)
  })

  it('leaves no hole for missing buttons', () => {
    const noBack = { title: slots.title, refresh: slots.refresh, info: slots.info }
    expect(order(mount(ResultsTitleRow, { slots: noBack }))).toEqual(['b-refresh', 'b-info'])
    const noInfo = { title: slots.title, back: slots.back, refresh: slots.refresh }
    const w = mount(ResultsTitleRow, { slots: noInfo })
    expect(order(w)).toEqual(['b-back', 'b-refresh'])
    expect(w.find('[data-test="results-title-info"]').exists()).toBe(false)
  })
})
