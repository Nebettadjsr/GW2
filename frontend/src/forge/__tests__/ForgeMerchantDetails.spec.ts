import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import ForgeMerchantDetails from '../ForgeMerchantDetails.vue'
import type { ForgeCurrency, ForgeShoppingLine } from '@/api/types'

const MIYANI = 20797
const TACTICIAN = 19925
const SCHOLAR = 79418
const currencies = [
  { currencyId: 1, name: 'Karma', iconUrl: 'https://i/k.png', wikiUrl: 'https://wiki/Karma', needed: 1, owned: 1, missing: 0 }
] as ForgeCurrency[]
const line = (over: Partial<ForgeShoppingLine>): ForgeShoppingLine => ({
  item: { itemId: MIYANI } as never, needed: 1, fromOwned: 0, toAcquire: 1, unitCopper: null, knownCopper: null,
  source: 'VENDOR', purchases: 1, currencyCosts: [], hint: null, ...over
})
const mnt = (props: Record<string, unknown>) =>
  mount(ForgeMerchantDetails, { props: { itemId: MIYANI, currencies, ...props } })

afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals() })

describe('ForgeMerchantDetails', () => {
  it('shows the merchant, its waypoint and chat code for a known vendor item', () => {
    const w = mnt({})
    expect(w.text()).toContain('Miyani')
    expect(w.text()).toContain('[&BBAEAAA=]')
    expect(w.find('.merchant-name a').attributes('href')).toContain('Miyani')
  })

  it('falls back to a generic Merchant label and no waypoint for an unknown item', () => {
    const w = mnt({ itemId: 1 })
    expect(w.text()).toBe('Merchant')
    expect(w.find('.chat-code').exists()).toBe(false)
  })

  it('names a catalogue vendor, or links Various vendors to the item wiki page, instead of Merchant', () => {
    const v = (name: string) => ({ kind: 'VENDOR', name, link: `https://wiki/${name}` }) as never
    const many = mnt({ itemId: 1, vendors: [v('A'), v('B')], wikiUrl: 'https://wiki/Item' })
    expect(many.text()).toBe('Various vendors')
    expect(many.get('.merchant-name a').attributes('href')).toBe('https://wiki/Item')
    expect(mnt({ itemId: 1, vendors: [v('A'), v('B')] }).text()).toBe('Various vendors')
    const one = mnt({ itemId: 1, vendors: [v('Solo')], wikiUrl: 'https://wiki/Item' })
    expect(one.text()).toBe('Solo')
    expect(one.get('.merchant-name a').attributes('href')).toBe('https://wiki/Solo')
    expect(mnt({ itemId: 1, vendors: [] }).text()).toBe('Merchant')
  })

  it('keeps a verified merchant even when catalogue vendors are known', () => {
    const w = mnt({ vendors: [{ kind: 'VENDOR', name: 'A', link: 'x' }, { kind: 'VENDOR', name: 'B', link: 'y' }] })
    expect(w.text()).toContain('Miyani')
    expect(w.text()).not.toContain('Various vendors')
  })

  it('shows the merchant condition in full mode and only as a tooltip in compact mode', () => {
    expect(mnt({ itemId: SCHOLAR }).text()).toContain('Scholar of Secrets mastery')
    const compact = mnt({ itemId: TACTICIAN, compact: true })
    expect(compact.text()).not.toContain('Temple secured')
    expect(compact.find('.merchant-name a').attributes('title')).toBe('Temple secured')
    expect(compact.classes()).toContain('merchant-details--compact')
  })

  it('shows gold and currency costs, linking a currency that has a wiki page', () => {
    const w = mnt({ purchase: line({ knownCopper: 12345, currencyCosts: [{ currencyId: 1, name: 'Karma', count: 1500 }] }) })
    expect(w.find('.gold-cost').text()).not.toBe('')
    expect(w.find('.currency-cost').text()).toContain('Karma')
    expect(w.find('.currency-cost a').attributes('href')).toBe('https://wiki/Karma')
  })

  it('names an unlisted currency without a link, using its id when the name is missing', () => {
    const w = mnt({ purchase: line({ currencyCosts: [{ currencyId: 99, name: null, count: 3 }, { currencyId: 98, name: 'Gift', count: 1 }] }) })
    expect(w.find('.gold-cost').exists()).toBe(false)
    expect(w.findAll('.currency-cost a')).toHaveLength(0)
    expect(w.text()).toContain('Currency 99')
    expect(w.text()).toContain('Gift')
  })

  it('shows no cost block without a purchase or with a purchase that has no costs', () => {
    expect(mnt({}).find('.merchant-cost').exists()).toBe(false)
    expect(mnt({ purchase: line({}) }).find('.merchant-cost').exists()).toBe(false)
  })

  it('copies the waypoint chat code, announces Copied and clears the notice after 2 seconds', async () => {
    vi.useFakeTimers()
    const writeText = vi.fn(async () => undefined)
    vi.stubGlobal('navigator', { clipboard: { writeText } })
    const w = mnt({})
    await w.find('.chat-code').trigger('click')
    await vi.advanceTimersByTimeAsync(0)
    expect(writeText).toHaveBeenCalledWith('[&BBAEAAA=]')
    expect(w.find('[role=status]').text()).toBe('Copied')
    await vi.advanceTimersByTimeAsync(2000)
    expect(w.find('[role=status]').exists()).toBe(false)
  })

  it('announces that copying failed when the clipboard rejects', async () => {
    vi.stubGlobal('navigator', { clipboard: { writeText: vi.fn(async () => { throw new Error('denied') }) } })
    const w = mnt({})
    await w.find('.chat-code').trigger('click')
    await vi.waitFor(() => expect(w.find('[role=status]').text()).toBe('Could not copy'))
  })

  it('does not leave a pending notice timer after unmount', async () => {
    vi.useFakeTimers()
    vi.stubGlobal('navigator', { clipboard: { writeText: vi.fn(async () => undefined) } })
    const w = mnt({})
    await w.find('.chat-code').trigger('click')
    await vi.advanceTimersByTimeAsync(0)
    w.unmount()
    expect(vi.getTimerCount()).toBe(0)
  })
})
