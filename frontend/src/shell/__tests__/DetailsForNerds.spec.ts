import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import DetailsForNerds from '../DetailsForNerds.vue'
import { nerdsTexts, type NerdsPage } from '../nerdsTexts'

const PAGES: NerdsPage[] = ['profit', 'discovery', 'forge', 'ecto']

describe('DetailsForNerds', () => {
  it.each(PAGES)('lists every keyword of %s with its bullets, in order', (page) => {
    const wrapper = mount(DetailsForNerds, { props: { page } })
    const entries = wrapper.findAll('.nerds__entry')
    expect(entries).toHaveLength(nerdsTexts[page].length)
    entries.forEach((entry, index) => {
      expect(entry.get('.nerds__keyword').text()).toBe(nerdsTexts[page][index]!.keyword)
      expect(entry.findAll('li').map((li) => li.text())).toEqual([...nerdsTexts[page][index]!.bullets])
    })
  })

  it('has an info trigger with the accessible name and a 686px dialog that never exceeds the window', () => {
    const wrapper = mount(DetailsForNerds, { props: { page: 'profit' } })
    const trigger = wrapper.get('[data-test="nerds-trigger"]')
    expect(trigger.classes()).toContain('button--info')
    expect(trigger.text()).toContain('Details for nerds')
    expect(wrapper.get('[data-test="nerds-dialog"]').attributes('style')).toContain('min(686px, calc(100% - 2 * var(--space-4)))')
  })

  it('opens with focus on the heading, not on the Close button at the bottom', async () => {
    const wrapper = mount(DetailsForNerds, { props: { page: 'ecto' }, attachTo: document.body })
    const dialog = wrapper.get('[data-test="nerds-dialog"]').element as HTMLDialogElement
    dialog.showModal = () => { dialog.setAttribute('open', '') }
    await wrapper.get('[data-test="nerds-trigger"]').trigger('click')
    expect(document.activeElement).toBe(wrapper.get('h2').element)
    expect(document.activeElement?.textContent).toBe('Details for nerds · Ecto Salvage')
    wrapper.unmount()
  })
})
