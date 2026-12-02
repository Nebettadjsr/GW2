import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ResultDisplayControls from '@/crafting/ResultDisplayControls.vue'
import AboutTradingPostPrices from '../AboutTradingPostPrices.vue'

describe('AboutTradingPostPrices example', () => {
  it('shows whole silver without a zero copper part', () => {
    const text = mount(AboutTradingPostPrices).find('[data-test="tp-about-example"]').text().replace(/\s+/g, '')
    expect(text).toContain('10×1s=10s')
    expect(text).toContain('3×1s+7×2s=17s')
    expect(text).not.toMatch(/0c/)
  })
})

describe('Hide recipes not allowed hint', () => {
  it('carries the exact explanation behind an (i)', async () => {
    const wrapper = mount(ResultDisplayControls, {
      props: { hideZeroCraftable: false, hideNotAllowed: false, hideNonPositiveProfit: false }
    })
    const panel = wrapper.find('[data-test="not-allowed-info-panel"]')
    expect(panel.text()).toBe(
      "Recipes you can't craft yet: not learned, or no character has the discipline at the required level."
    )
    expect(panel.attributes('style')).toContain('display: none')
    await wrapper.find('[data-test="not-allowed-info-button"]').trigger('focusin')
    expect(panel.attributes('style') ?? '').not.toContain('display: none')
  })
})
