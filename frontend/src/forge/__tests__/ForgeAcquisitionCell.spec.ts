import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ForgeRecipeTable from '../ForgeRecipeTable.vue'
import type { ForgeAcquisition, ForgeItem, ForgeRecipePart } from '@/api/types'

// Expected behavior (UI_SPEC 8.1): a leaf with acquisition entries shows them in one cell spanning the empty columns to its
// right; display only, so quantities, progress and the other cells stay as without entries.
const wiki = (n: string) => `https://wiki.guildwars2.com/wiki/${n}`
const item = (id: number, name: string): ForgeItem => ({ itemId: id, name, iconUrl: null, wikiUrl: wiki(name) })
const part = (it: ForgeItem, children: ForgeRecipePart[] = [], acquisition: ForgeAcquisition[] = []): ForgeRecipePart => ({
  item: it, quantity: 3, children, currencies: [], copper: null, attempts: null, approximate: false, cutoff: null,
  acquired: 1, progressPercent: 33, coveredByParent: false, acquisition
})
const entry = (kind: ForgeAcquisition['kind'], o: Partial<ForgeAcquisition> = {}): ForgeAcquisition => ({
  kind, name: 'Name', link: wiki('Name'), icon: null, category: null, requirements: [], prerequisite: null, cost: [],
  disciplines: [], level: null, ...o
})
const achievement = entry('ACHIEVEMENT', {
  name: 'Spark', link: wiki('Spark'), category: { name: 'Legendary', link: wiki('Legendary'), icon: 'https://w/cat.png' },
  requirements: [{ itemId: 5, name: 'Mystic Coin', count: 2, link: wiki('Mystic_Coin'), icon: 'https://w/coin.png' }],
  prerequisite: { name: 'Before', link: wiki('Before'), icon: 'https://w/pre.png' }
})
const vendor = entry('VENDOR', { cost: [{ count: 200, name: 'Spirit Shard', link: wiki('Spirit_Shard'), icon: 'https://w/ss.png' }] })
const crafting = entry('CRAFTING', { disciplines: [{ name: 'Artificer', icon: 'https://w/a.png' }, { name: 'Weaponsmith', icon: null }], level: 500 })
const other = entry('OTHER', { name: 'Wiki page', link: wiki('Wiki_page') })

const mountTable = (tree: ForgeRecipePart, showProgress = true) => mount(ForgeRecipeTable, { props: { tree, showProgress } })
const leafAsPrimary = (acq: ForgeAcquisition[]) => part(item(1, 'Root'), [part(item(2, 'Gift'), [part(item(3, 'Leaf'), [], acq)])])

describe('forge acquisition cell', () => {
  it('renders an achievement with category, requirement and prerequisite as linked icons and text', () => {
    const cell = mountTable(leafAsPrimary([achievement])).get('[data-test="forge-acquisition-cell"]')
    const links = cell.findAll('a').map(a => [a.text(), a.attributes('href'), a.attributes('target')])
    expect(links).toEqual([['Legendary', wiki('Legendary'), '_blank'], ['Spark', wiki('Spark'), '_blank'],
      ['Mystic Coin', wiki('Mystic_Coin'), '_blank'], ['Before', wiki('Before'), '_blank']])
    expect(cell.text()).toContain('Requires')
    expect(cell.text()).toContain('2')
    expect(cell.text()).toContain('Unlocked after completing')
    expect(cell.findAll('img').map(i => i.attributes('src'))).toEqual(['https://w/cat.png', 'https://w/coin.png', 'https://w/pre.png'])
  })

  it('renders a vendor price with icon, count and linked currency', () => {
    const cell = mountTable(leafAsPrimary([vendor])).get('[data-test="forge-acquisition-cell"]')
    // A single vendor entry now shows the vendor's name link before its cost (STORY-WEB-467).
    expect(cell.text()).toBe('Name200Spirit Shard')
    expect(cell.findAll('a').map(a => a.attributes('href'))).toEqual([wiki('Name'), wiki('Spirit_Shard')])
    expect(cell.get('img').attributes('src')).toBe('https://w/ss.png')
  })

  it('renders crafting disciplines with the level, an empty fixed box for a missing icon', () => {
    const cell = mountTable(leafAsPrimary([crafting])).get('[data-test="forge-acquisition-cell"]')
    expect(cell.text()).toBe('500 crafting')
    expect(cell.findAll('[data-test="acquisition-icon"]')).toHaveLength(2)
    expect(cell.findAll('img')).toHaveLength(1)
  })

  it('renders OTHER as "?" with the wiki link', () => {
    const cell = mountTable(leafAsPrimary([other])).get('[data-test="forge-acquisition-cell"]')
    expect(cell.text()).toBe('?Wiki page')
    expect(cell.get('a').attributes('href')).toBe(wiki('Wiki_page'))
  })

  it('loads icons lazily at a fixed size and drops a failed icon to the empty box', async () => {
    const w = mountTable(leafAsPrimary([vendor]))
    const img = w.get('img')
    expect(img.attributes('loading')).toBe('lazy')
    expect([img.attributes('width'), img.attributes('height')]).toEqual(['20', '20'])
    await img.trigger('error')
    expect(w.find('img').exists()).toBe(false)
    expect(w.find('[data-test="acquisition-icon"]').exists()).toBe(true)
  })

  it('stacks several entries in the one cell in the given order', () => {
    const cell = mountTable(leafAsPrimary([vendor, crafting])).get('[data-test="forge-acquisition-cell"]')
    expect(cell.findAll('li').map(li => li.attributes('data-kind'))).toEqual(['VENDOR', 'CRAFTING'])
  })

  it('spans the materials column for a leaf primary and both columns for a leaf group', () => {
    const primary = mountTable(leafAsPrimary([vendor]))
    expect(primary.get('[data-test="forge-acquisition-cell"]').attributes('colspan')).toBeUndefined()
    expect(primary.findAll('tr')[0]!.findAll('td')).toHaveLength(3)
    expect(primary.find('.recipe-materials').exists()).toBe(false)

    const group = mountTable(part(item(1, 'Root'), [part(item(2, 'Leaf'), [], [vendor])]))
    const cell = group.get('[data-test="forge-acquisition-cell"]')
    expect(cell.attributes('colspan')).toBe('2')
    expect(group.findAll('tr')[0]!.findAll('td')).toHaveLength(2)
  })

  it('keeps progress in the leaf cell and changes no quantity, text or cell count other than the acquisition cell', () => {
    const without = mountTable(leafAsPrimary([]))
    const withEntries = mountTable(leafAsPrimary([vendor]))
    expect(without.find('[data-test="forge-acquisition-cell"]').exists()).toBe(false)
    const progress = (w: typeof without) => w.findAll('[data-test="forge-recipe-progress"]').map(p => p.text())
    expect(progress(withEntries)).toEqual(progress(without))
    expect(progress(withEntries)).toContain('1 / 3 · 33%')
    expect(withEntries.findAll('tr')).toHaveLength(without.findAll('tr').length)
    expect(withEntries.findAll('.recipe-quantity').map(n => n.text())).toEqual(without.findAll('.recipe-quantity').map(n => n.text()))
  })

  it('shows no acquisition cell for a leaf without entries or a node with children', () => {
    expect(mountTable(leafAsPrimary([])).find('[data-test="forge-acquisition-cell"]').exists()).toBe(false)
    const parent = part(item(1, 'Root'), [part(item(2, 'Gift'), [part(item(3, 'Leaf'))], [vendor])])
    expect(mountTable(parent).find('[data-test="forge-acquisition-cell"]').exists()).toBe(false)
  })

  it('keeps the category ingredients of the last row instead of merging the acquisition cell over them', () => {
    const category = { name: 'Ghostly Infusion', needed: 1, perBatch: 1, wikiUrl: wiki('Ghostly_Infusion'), priceCopper: null, owned: 0, missing: 1, consumed: [] }
    const leaf = part(item(1200077274, 'Mystic Coin'), [], [other])
    const asGroup = mount(ForgeRecipeTable, { props: { tree: part(item(1, 'Root'), [leaf]), showProgress: true, categories: [category] } })
    expect(asGroup.find('[data-test="forge-acquisition-cell"]').exists()).toBe(false)
    expect(asGroup.find('.recipe-materials').text()).toContain('Ghostly Infusion')
    const asPrimary = mount(ForgeRecipeTable, { props: { tree: leafAsPrimary([vendor]), showProgress: true, categories: [category] } })
    expect(asPrimary.find('[data-test="forge-acquisition-cell"]').exists()).toBe(false)
    expect(asPrimary.find('.recipe-materials').text()).toContain('Ghostly Infusion')
  })

  it('shows "Trading Post" and the unit price for a leaf without entries that has a price, nothing without one', () => {
    const tree = leafAsPrimary([])
    const priced = mount(ForgeRecipeTable, { props: { tree, showProgress: true, tradingPostPrices: new Map([[3, 12345]]) } })
    expect(priced.get('[data-test="forge-acquisition-cell"]').text()).toBe('Trading Post 1g 23s 45c')
    expect(priced.findAll('tr')[0]!.findAll('td')).toHaveLength(3)
    const asGroup = mount(ForgeRecipeTable, { props: { tree: part(item(1, 'Root'), [part(item(2, 'Leaf'))]), showProgress: true, tradingPostPrices: new Map([[2, 100]]) } })
    expect(asGroup.get('[data-test="forge-acquisition-cell"]').attributes('colspan')).toBe('2')
    const unpriced = mount(ForgeRecipeTable, { props: { tree, showProgress: true, tradingPostPrices: new Map([[9, 5]]) } })
    expect(unpriced.find('[data-test="forge-acquisition-cell"]').exists()).toBe(false)
    expect(unpriced.find('.recipe-materials').text()).toBe('')
  })

  it('shows the entries, not the Trading Post price, when the leaf has acquisition entries', () => {
    const w = mount(ForgeRecipeTable, { props: { tree: leafAsPrimary([other]), showProgress: true, tradingPostPrices: new Map([[3, 100]]) } })
    expect(w.get('[data-test="forge-acquisition-cell"]').text()).toBe('?Wiki page')
  })
})
