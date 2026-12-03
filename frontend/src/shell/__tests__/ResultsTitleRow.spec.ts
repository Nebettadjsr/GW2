import { h } from 'vue'
import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ResultsTitleRow from '../ResultsTitleRow.vue'
import PageHeader from '../PageHeader.vue'
import StaleDataStatus from '../StaleDataStatus.vue'

describe('ResultsTitleRow', () => {
  // Changed: Back, Refresh and info buttons moved to the page title row (PageHeader); this row keeps title and controls.
  it('holds the box title and its own controls, but no page buttons', () => {
    const wrapper = mount(ResultsTitleRow, { slots: { title: '<h2>Title</h2>', default: '<div data-test="ctl">c</div>' } })
    expect(wrapper.get('h2').text()).toBe('Title')
    expect(wrapper.find('[data-test="ctl"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="results-title-actions"]').exists()).toBe(false)
  })
})

describe('PageHeader title row', () => {
  const info = '<button data-test="b-info" class="button--info">About</button>'

  it('puts the buttons in the heading row, ordered label, Back, Refresh, then the fixed info place', () => {
    const wrapper = mount(PageHeader, {
      props: { heading: 'Bank' },
      slots: {
        buttons: () => h(StaleDataStatus, { state: 'refreshing', hasData: true }, () => h('button', { 'data-test': 'b-back' }, 'Back')),
        info
      }
    })
    const row = wrapper.get('[data-test="page-buttons"]')
    const order = [...row.element.querySelectorAll('[data-test="stale-data-indicator"], [data-test="b-back"], [data-test="stale-refresh"], [data-test="b-info"]')]
      .map((e) => e.getAttribute('data-test'))
    expect(order).toEqual(['stale-data-indicator', 'b-back', 'stale-refresh', 'b-info'])
    expect(wrapper.find('[data-test="page-info"] [data-test="b-info"]').exists()).toBe(true)
  })

  it('reserves the info place (same wrapper, fixed width class) even when a page has no info button', () => {
    const withInfo = mount(PageHeader, { props: { heading: 'A' }, slots: { buttons: '<button data-test="stale-refresh">R</button>', info } })
    const without = mount(PageHeader, { props: { heading: 'B' }, slots: { buttons: '<button data-test="stale-refresh">R</button>' } })
    for (const w of [withInfo, without]) {
      const place = w.get('[data-test="page-info"]')
      expect(place.classes()).toContain('page-head__info')
      // Refresh is directly followed by the info place: its position depends only on that fixed place.
      expect(w.get('[data-test="page-buttons"]').element.lastElementChild).toBe(place.element)
    }
    expect(without.get('[data-test="page-info"]').element.children).toHaveLength(0)
  })

  it('renders no button row for a page without buttons', () => {
    expect(mount(PageHeader, { props: { heading: 'System Status' } }).find('[data-test="page-buttons"]').exists()).toBe(false)
  })
})
