import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import HowToUse from '../HowToUse.vue'

describe('How-to Crafting Profit card (AC-OB-UI-6)', () => {
  // Owner decision 2026-12-06: the real-prices side note was dropped from the gold chapter; the best-offer note stays gone.
  it('never shows the old best-offer side note', () => {
    const text = mount(HowToUse).text().replace(/\s+/g, ' ')
    expect(text).not.toContain('Prices are the best offer only')
  })
})
