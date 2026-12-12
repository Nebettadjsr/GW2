import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { PROFIT_COLOURS_KEY } from '@/profitColours'
import ProfitColourSwitch from '../ProfitColourSwitch.vue'

afterEach(() => {
  localStorage.clear()
  delete document.documentElement.dataset.profitColours
})

describe('ProfitColourSwitch', () => {
  it('offers two radio buttons in a group named Profit colors, with no other text', () => {
    const w = mount(ProfitColourSwitch)
    const group = w.get('[role="radiogroup"]')
    expect(group.text()).toBe('Profit colorsRed | GreenRed | Blue')
    const labels = w.findAll('label').map((label) => label.text())
    expect(labels).toEqual(['Red | Green', 'Red | Blue'])
    expect(w.findAll('input[type="radio"][name="profit-colours"]')).toHaveLength(2)
    expect(w.get('[data-test="profit-colours-red-green"]').element).toHaveProperty('checked', true)
  })

  it('stores red-blue and sets the palette when Red | Blue is chosen', async () => {
    const w = mount(ProfitColourSwitch)
    await w.get('[data-test="profit-colours-red-blue"]').setValue(true)
    expect(localStorage.getItem(PROFIT_COLOURS_KEY)).toBe('red-blue')
    expect(document.documentElement.dataset.profitColours).toBe('red-blue')
    await w.get('[data-test="profit-colours-red-green"]').setValue(true)
    expect(localStorage.getItem(PROFIT_COLOURS_KEY)).toBe('red-green')
    expect(document.documentElement.dataset.profitColours).toBeUndefined()
  })

  it('starts with the stored choice selected', () => {
    localStorage.setItem(PROFIT_COLOURS_KEY, 'red-blue')
    const w = mount(ProfitColourSwitch)
    expect(w.get('[data-test="profit-colours-red-blue"]').element).toHaveProperty('checked', true)
  })
})
