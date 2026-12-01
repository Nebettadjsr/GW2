import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import HowToUse from '../HowToUse.vue'

describe('How-to Crafting Profit card (AC-OB-UI-6)', () => {
  it('replaces the best-offer side note with the order-book text', () => {
    const text = mount(HowToUse).text().replace(/\s+/g, ' ')
    expect(text).toContain('Totals use the real order book: Crafting Profit plans only as many crafts as stay profitable and the market can take.')
    expect(text).not.toContain('Prices are the best offer only')
  })
})
