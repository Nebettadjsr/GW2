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

describe('AboutTradingPostPrices Ecto example', () => {
  it('shows the Ecto example and the given notes', () => {
    const wrapper = mount(AboutTradingPostPrices, { props: { example: 'ecto', notes: ['Book missing.'] } })
    const text = wrapper.find('[data-test="tp-about-example"]').text().replace(/\s+/g, '')
    expect(text).toContain('500×30s=150g')
    expect(text).toContain('200×30s+300×32s=156g')
    expect(text).not.toContain('SilkScraps')
    expect(wrapper.find('[data-test="tp-about-note"]').text()).toBe('Book missing.')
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

  it('closes a hover-opened hint on Escape at document level', async () => {
    const wrapper = mount(ResultDisplayControls, {
      attachTo: document.body,
      props: { hideZeroCraftable: false, hideNotAllowed: false, hideNonPositiveProfit: false }
    })
    const panel = wrapper.find('[data-test="not-allowed-info-panel"]')
    await wrapper.find('[data-test="not-allowed-info"]').trigger('mouseenter')
    expect(panel.attributes('style') ?? '').not.toContain('display: none')
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await wrapper.vm.$nextTick()
    expect(panel.attributes('style')).toContain('display: none')
    wrapper.unmount()
  })

  it('keeps the filter unchanged when the open panel is clicked', async () => {
    const wrapper = mount(ResultDisplayControls, {
      props: { hideZeroCraftable: false, hideNotAllowed: false, hideNonPositiveProfit: false }
    })
    await wrapper.find('[data-test="not-allowed-info"]').trigger('mouseenter')
    await wrapper.find('[data-test="not-allowed-info-panel"]').trigger('click')
    expect(wrapper.find('[data-test="not-allowed-info"]').element.closest('label')).toBeNull()
    expect(Object.keys(wrapper.emitted()).filter((name) => name !== 'click')).toEqual([])
  })
})
