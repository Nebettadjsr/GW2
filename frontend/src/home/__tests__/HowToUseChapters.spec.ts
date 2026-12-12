import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import HowToUse from '../HowToUse.vue'

// Owner rework of 2026-12-12: three chapters, no intro text, chapter 01 reads Crafting Profit from two marked screenshots.
describe('How to use this app', () => {
  it('offers only the three chapters under the short heading', () => {
    const w = mount(HowToUse)
    expect(w.get('#howto-heading').text()).toBe('Pick your problem')
    const chapters = w.findAll('.howto__chapters button').map(b => b.text().replace(/^0\d\s*/, ''))
    expect(chapters).toEqual(['I need gold now', 'My storage is full', 'Exclude what I’m saving'])
    expect(w.text()).not.toContain('Before the first visit')
    expect(w.find('#howto-legendary').exists()).toBe(false)
    expect(w.find('#howto-luck').exists()).toBe(false)
    expect(w.find('#howto-discovery').exists()).toBe(false)
  })

  it('explains the calculation and the sorting beside marked example screenshots', () => {
    const w = mount(HowToUse)
    expect(w.get('#howto-gold-title').text()).toBe('Buy, craft, sell: how to read Crafting Profit')
    const calc = w.get('[data-test="howto-calculation"]')
    expect(calc.text()).toContain('Example in the app')
    expect(calc.findAll('.howto-calc__mark')).toHaveLength(3)
    expect(calc.findAll('.howto-calc__step h4').map(h => h.text())).toEqual(['What you get', 'What you put in', 'What you gain'])
    expect(calc.text()).toContain('The gold you see on the TP when you sell these 4 Rods.')
    expect(calc.text()).toContain('What the materials in these Rods are worth: your own ones and the ones you buy.')
    expect(calc.text()).toContain('The profit that is left after the 15% TP fees.')
    const list = w.get('[data-test="howto-list"]')
    expect(list.text()).toContain('Example in the app · sorted by Profit')
    expect(list.findAll('.howto-calc__mark')).toHaveLength(1)
    expect(list.findAll('dt').map(d => d.text())).toEqual(['Sell value', 'Profit', 'ROI'])
    // The old steps and notes are gone.
    expect(w.get('#howto-gold').text()).not.toMatch(/Only your materials|Only buying|Coming soon|Expert mode/)
  })
})
