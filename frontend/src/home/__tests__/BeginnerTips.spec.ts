import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import BeginnerTips from '../BeginnerTips.vue'
import { guideScreenshots, guideShotPlans } from '../guideScreenshots'

const LABELS = ['Unidentified gear & salvaging', 'Volatile Magic & Crafting Materials', 'Wizard’s Vault', 'Mounts, fights & fun']

function tips() {
  return mount(BeginnerTips)
}

describe('beginner tips chapters', () => {
  it('offers exactly four chapters with the owner labels', () => {
    const buttons = tips().findAll('.beginner__chapters button')
    expect(buttons.map(b => b.get('strong').text())).toEqual(LABELS)
    expect(tips().findAll('select option').map(o => o.text())).toEqual(LABELS.map((l, i) => `${i + 1}. ${l}`))
    expect(tips().findAll('article')).toHaveLength(4)
  })

  it('cycles Next through "n of 4" and back to the start', async () => {
    window.HTMLElement.prototype.scrollIntoView = vi.fn()
    const wrapper = tips()
    const counter = () => wrapper.get('.beginner__next > span').text()
    const next = () => wrapper.get('.beginner__next button')
    expect(counter()).toBe('1 of 4')
    expect(next().text()).toContain(`Next: ${LABELS[1]}`)
    for (const [i, label] of [[2, LABELS[1]], [3, LABELS[2]], [4, LABELS[3]]] as const) {
      await next().trigger('click')
      expect(counter()).toBe(`${i} of 4`)
      expect(wrapper.findAll('article').filter(a => a.isVisible()).map(a => a.attributes('id'))).toHaveLength(1)
      expect(wrapper.get('.beginner__chapters button[aria-pressed="true"]').text()).toContain(label)
    }
    expect(next().text()).toContain('Back to gold from loot')
    await next().trigger('click')
    expect(counter()).toBe('1 of 4')
  })

  it('shows the exact heading and steps of chapter 3 and 4', () => {
    const wrapper = tips()
    const vault = wrapper.get('#beginner-vault')
    expect(vault.get('h3').text()).toBe('Wizard’s Vault: Astral Acclaim is almost gold')
    expect(vault.findAll('.beginner__gear-steps li').map(li => li.text())).toEqual([
      'Pick your game modes.', 'Do the weeklies.', 'Spend the Acclaim before the season ends.'])
    expect(vault.findAll('h4').map(h => h.text())).toEqual(['What a season is worth in gold', 'Laurels: the same trick as Volatile Magic'])
    expect(vault.findAll('thead th').map(h => h.text())).toEqual(['Reward', 'Acclaim each', 'Limit', 'About'])
    expect(vault.findAll('tbody tr')).toHaveLength(5)
    expect(vault.text()).toContain('About 270 gold for under 3,000 Acclaim. That is two to three weeks of objectives.')
    expect(vault.findAll('.beginner__sources a').map(a => a.text())).toEqual(['Wizard’s Vault ↗', 'Laurel Merchant ↗', 'Heavy Crafting Bag ↗'])

    const fun = wrapper.get('#beginner-fun')
    expect(fun.get('h3').text()).toBe('Have fun. That is the best money tip I have.')
    expect(fun.findAll('.beginner__gear-steps li').map(li => li.text())).toEqual([
      'Give every mount its own key.', 'Join the meta events.', 'Stay alive first, damage later.'])
    expect(fun.findAll('.beginner__gear-notes li')).toHaveLength(5)
    expect(fun.findAll('.beginner__sources a').map(a => a.text())).toEqual(['Mount ↗', 'Meta event ↗', 'Chat command ↗'])
  })

  it('renders every missing picture as a labelled frame of its planned size', () => {
    const wrapper = tips()
    const frames = wrapper.findAll('[data-test="guide-shot-planned"]')
    expect(frames).toHaveLength(5)
    const ids = ['vault-objectives', 'vault-rewards', 'laurel-merchant', 'mount-keybinds', 'meta-reward'] as const
    for (const id of ids) {
      expect(guideScreenshots[id]).toBeUndefined()
      const plan = guideShotPlans[id]!
      expect(plan.width).toBe(960)
      expect(plan.height).toBe(540)
      const frame = frames.find(f => f.text().includes(plan.what))
      expect(frame, id).toBeDefined()
      expect(frame!.text()).toContain('Screenshot')
      expect(frame!.attributes('style')).toContain('max-width: 960px')
      expect(frame!.attributes('style')).toContain('aspect-ratio: 960 / 540')
    }
  })

  it('keeps chapters 1 and 2 on their real images', () => {
    const wrapper = tips()
    expect(wrapper.get('#beginner-loot').findAll('img').length).toBeGreaterThan(0)
    expect(wrapper.get('#beginner-loot').find('[data-test="guide-shot-planned"]').exists()).toBe(false)
    expect(wrapper.get('#beginner-gathering').find('[data-test="guide-shot-planned"]').exists()).toBe(false)
  })
})
