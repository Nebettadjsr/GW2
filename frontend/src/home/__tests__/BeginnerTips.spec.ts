import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import BeginnerTips from '../BeginnerTips.vue'
import { guideShotPlans } from '../guideScreenshots'

const LABELS = ['Unidentified gear & salvaging', 'Volatile Magic & Crafting Materials', 'Wizard’s Vault']

function tips() {
  return mount(BeginnerTips)
}

describe('beginner tips chapters', () => {
  it('offers exactly three chapters with the owner labels', () => {
    const buttons = tips().findAll('.beginner__chapters button')
    expect(buttons.map(b => b.get('strong').text())).toEqual(LABELS)
    expect(tips().findAll('select option').map(o => o.text())).toEqual(LABELS.map((l, i) => `${i + 1}. ${l}`))
    expect(tips().findAll('article')).toHaveLength(3)
  })

  it('cycles Next through "n of 3" and back to the start', async () => {
    window.HTMLElement.prototype.scrollIntoView = vi.fn()
    const wrapper = tips()
    const counter = () => wrapper.get('.beginner__next > span').text()
    const next = () => wrapper.get('.beginner__next button')
    expect(counter()).toBe('1 of 3')
    expect(next().text()).toContain(`Next: ${LABELS[1]}`)
    for (const [i, label] of [[2, LABELS[1]], [3, LABELS[2]]] as const) {
      await next().trigger('click')
      expect(counter()).toBe(`${i} of 3`)
      expect(wrapper.findAll('article').filter(a => a.isVisible()).map(a => a.attributes('id'))).toHaveLength(1)
      expect(wrapper.get('.beginner__chapters button[aria-pressed="true"]').text()).toContain(label)
    }
    expect(next().text()).toContain('Back to gold from loot')
    await next().trigger('click')
    expect(counter()).toBe('1 of 3')
  })

  it('shows the exact heading and layout of chapter 3', () => {
    const wrapper = tips()
    const vault = wrapper.get('#beginner-vault')
    expect(vault.get('h3').text()).toBe('Wizard’s Vault: Astral Acclaim is almost gold')
    // Owner 2026-12-13: no step list; the chapter follows "what do I spend Acclaim on to get gold".
    expect(vault.find('.beginner__gear-steps').exists()).toBe(false)
    expect(vault.findAll('.beginner__shot-notes h4').map(h => h.text())).toEqual(['Pick your modes', 'Laurels can become crafting materials'])
    // Owner 2026-12-13: the rewards show the gold they bring (sellable and crafting value), not the Acclaim they cost.
    expect(vault.findAll('.beginner__value-box h4').map(h => h.text())).toEqual(
      ['Sellable gold', 'Crafting value not sellable', 'Acclaim left over? These two never run out'])
    expect(vault.get('.beginner__value-total').text()).toBe('Value gained per season ≈ 550 gold')
    expect(vault.findAll('.beginner__sources a').map(a => a.text())).toEqual(['Wizard’s Vault ↗', 'Laurel Merchant ↗', 'Crafting Bags ↗'])
  })

  it('has no planned picture frames left (chapter 4 removed, owner 2026-12-13)', () => {
    expect(tips().findAll('[data-test="guide-shot-planned"]')).toHaveLength(0)
    expect(Object.keys(guideShotPlans)).toHaveLength(0)
  })

  it('keeps chapters 1 to 3 on their real images', () => {
    const wrapper = tips()
    expect(wrapper.get('#beginner-loot').findAll('img').length).toBeGreaterThan(0)
    expect(wrapper.get('#beginner-loot').find('[data-test="guide-shot-planned"]').exists()).toBe(false)
    expect(wrapper.get('#beginner-gathering').find('[data-test="guide-shot-planned"]').exists()).toBe(false)
    expect(wrapper.get('#beginner-vault').find('[data-test="guide-shot-planned"]').exists()).toBe(false)
  })
})
