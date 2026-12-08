import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ForgeAcquisition from '../ForgeAcquisition.vue'
import type { ForgeAcquisition as Entry } from '@/api/types'

const coin = (n: number) => [{ count: n, name: 'Copper coin', link: 'https://wiki/Copper_coin', icon: null }]
const vendor = (name: string, cost = coin(16)): Entry => ({
  kind: 'VENDOR', name, link: `https://wiki/${name}`, icon: null, category: null, requirements: [], prerequisite: null,
  cost, disciplines: [], level: null
})
const achievement: Entry = { ...vendor('Spark'), kind: 'ACHIEVEMENT' }
const WIKI = 'https://wiki/Stein'

describe('ForgeAcquisition vendors', () => {
  it('renders several vendors as one line with the item wiki link and only the first entry cost', () => {
    const w = mount(ForgeAcquisition, { props: { entries: [vendor('A', coin(16)), vendor('B', coin(20)), vendor('C', coin(30))], wikiUrl: WIKI } })
    expect(w.findAll('.acquisition-entry')).toHaveLength(1)
    expect(w.text()).toBe('Various vendors16Copper coin')
    expect(w.get('a').attributes('href')).toBe(WIKI)
  })

  it('shows Various vendors as plain text without a wiki url', () => {
    const w = mount(ForgeAcquisition, { props: { entries: [vendor('A'), vendor('B')] } })
    expect(w.text()).toContain('Various vendors')
    expect(w.findAll('a').map(a => a.text())).toEqual(['Copper coin'])
  })

  it('renders a single vendor as its name link and its cost', () => {
    const w = mount(ForgeAcquisition, { props: { entries: [vendor('Miyani')], wikiUrl: WIKI } })
    expect(w.text()).toBe('Miyani16Copper coin')
    expect(w.get('a').attributes('href')).toBe('https://wiki/Miyani')
  })

  it('keeps an achievement next to the vendors and puts the vendor line at the first vendor position', () => {
    const w = mount(ForgeAcquisition, { props: { entries: [achievement, vendor('A'), vendor('B')], wikiUrl: WIKI } })
    const entries = w.findAll('.acquisition-entry')
    expect(entries.map(e => e.attributes('data-kind'))).toEqual(['ACHIEVEMENT', 'VENDOR'])
    expect(entries[0]!.text()).toContain('Spark')
  })

  it('shows the cost of the first coin-only vendor', () => {
    const karma = [{ count: 5, name: 'Karma', link: 'https://wiki/Karma', icon: null }]
    const w = mount(ForgeAcquisition, { props: { entries: [vendor('A', karma), vendor('B', coin(7))], wikiUrl: WIKI } })
    expect(w.text()).toBe('Various vendors7Copper coin')
  })
})
