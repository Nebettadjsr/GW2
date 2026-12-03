import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ReservationNotes from '../ReservationNotes.vue'

describe('ReservationNotes', () => {
  it('shows "all" for whole items and the number for partial amounts, under a "<section> · Set aside" heading', () => {
    const wrapper = mount(ReservationNotes, { props: { heading: 'Bank tab 1', notes: [
      { itemId: 1, name: 'Copper Ore', target: 250, all: true },
      { itemId: 2, name: 'Iron Ore', target: 1250 },
      { itemId: 3, name: null, target: 5 }] } })
    expect(wrapper.get('[data-test="reservation-notes-heading"]').text()).toBe('Bank tab 1 · Set aside')
    expect(wrapper.findAll('[data-test="reservation-note-quantity"]').map(q => q.text())).toEqual(['all', '1,250', '5'])
    expect(wrapper.findAll('[data-test="reservation-note-name"]').map(n => n.text())).toEqual(['Copper Ore', 'Iron Ore', 'Item #3'])
  })
  it('renders nothing for a section without set-aside items', () => {
    const wrapper = mount(ReservationNotes, { props: { heading: 'Bank tab 2', notes: [] } })
    expect(wrapper.find('[data-test="reservation-notes"]').exists()).toBe(false)
  })
})
