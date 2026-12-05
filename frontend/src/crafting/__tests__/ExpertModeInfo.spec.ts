import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ExpertModeInfo from '../ExpertModeInfo.vue'

describe('ExpertModeInfo popup', () => {
  const wrapper = mount(ExpertModeInfo)
  const row = (test: string) => wrapper.find(`[data-test="${test}"]`)

  it('carries the intro, the example figures and the closing text', () => {
    const text = wrapper.find('[data-test="expert-mode-dialog"]').text()
    expect(text).toContain('Sometimes your materials are worth more on the Trading Post than the part you would craft from them.')
    expect(text).toContain('Example: you need 10 Elder Wood Planks')
    expect(row('expert-mode-sell').text()).toContain('+10s 20c')
    expect(row('expert-mode-buy').text()).toContain('−8s 0c')
    expect(row('expert-mode-total').text()).toContain('+2s 20c')
    expect(text).toContain('The detail lists which materials to sell. The calculation takes a few seconds longer.')
  })

  it('colors the rows: muted comparison, green gain, red cost, bold green result', () => {
    expect(row('expert-mode-craft').classes()).toContain('expert-info__muted')
    expect(row('expert-mode-buy-only').classes()).toContain('expert-info__muted')
    expect(row('expert-mode-sell').classes()).toContain('expert-info__gain')
    expect(row('expert-mode-buy').classes()).toContain('expert-info__loss')
    expect(row('expert-mode-total').classes()).toEqual(expect.arrayContaining(['expert-info__gain', 'expert-info__total']))
    expect(wrapper.find('.expert-info__bridge').text()).toBe('Sell your logs, buy the planks')
  })
})
