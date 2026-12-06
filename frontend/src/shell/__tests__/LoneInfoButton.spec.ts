import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import InfoHint from '../InfoHint.vue'
import StockSaleBlock from '../../crafting/StockSaleBlock.vue'
import MaterialProtectionControl from '../../crafting/MaterialProtectionControl.vue'

/** Every lone (i) (no text beside the glyph) shares one class: gold ⓘ, no border, no background. */
function expectLone(button: { classes: () => string[]; text: () => string; get: (s: string) => { attributes: (n: string) => string | undefined } }): void {
  expect(button.classes()).toContain('button--info-lone')
  expect(button.classes()).not.toContain('button--info')
  expect(button.text()).toBe('ⓘ')
  expect(button.get('span').attributes('aria-hidden')).toBe('true')
}

describe('lone (i) buttons', () => {
  it('InfoHint uses the shared lone look', () => {
    const w = mount(InfoHint, { props: { label: 'About x', text: 'Text', dataTest: 'hint' } })
    expectLone(w.get('[data-test="hint-button"]'))
  })

  it('StockSaleBlock uses the shared lone look', () => {
    const w = mount(StockSaleBlock, { props: { stock: { totalCopper: 100, items: [] } as never } })
    expectLone(w.get('[data-test="stock-sale-info-trigger"]'))
  })

  it('MaterialProtectionControl source declares the shared lone class', async () => {
    // The control renders only with loaded account state; the template wiring is checked on the source.
    const source = (await import('../../crafting/MaterialProtectionControl.vue?raw')).default
    expect(source).toMatch(/class="button--info-lone"[\s\S]*?data-test="protection-info-button"/)
    expect(source).toContain('<span aria-hidden="true">ⓘ</span>')
    expect(MaterialProtectionControl).toBeDefined()
  })
})
