import { afterEach, describe, expect, it, vi } from 'vitest'
import { applyStoredProfitColours, PROFIT_COLOURS_KEY, setProfitColours } from './profitColours'

const palette = () => document.documentElement.dataset.profitColours

afterEach(() => {
  vi.restoreAllMocks()
  localStorage.clear()
  delete document.documentElement.dataset.profitColours
})

describe('profit colours', () => {
  it('uses the key gw2.profitColours.v1', () => {
    expect(PROFIT_COLOURS_KEY).toBe('gw2.profitColours.v1')
  })

  it('keeps the default red and green when nothing is stored', () => {
    applyStoredProfitColours()
    expect(palette()).toBeUndefined()
  })

  it('applies a stored red-blue choice at startup', () => {
    localStorage.setItem(PROFIT_COLOURS_KEY, 'red-blue')
    applyStoredProfitColours()
    expect(palette()).toBe('red-blue')
  })

  it('ignores an unknown stored value', () => {
    localStorage.setItem(PROFIT_COLOURS_KEY, 'purple')
    applyStoredProfitColours()
    expect(palette()).toBeUndefined()
  })

  it('stores a choice and sets or removes the palette', () => {
    setProfitColours('red-blue')
    expect(localStorage.getItem(PROFIT_COLOURS_KEY)).toBe('red-blue')
    expect(palette()).toBe('red-blue')
    setProfitColours('red-green')
    expect(localStorage.getItem(PROFIT_COLOURS_KEY)).toBe('red-green')
    expect(palette()).toBeUndefined()
  })

  it('falls back to the default when storage cannot be read', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => { throw new Error('denied') })
    expect(() => applyStoredProfitColours()).not.toThrow()
    expect(palette()).toBeUndefined()
  })

  it('still applies the choice when storage cannot be written', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('denied') })
    expect(() => setProfitColours('red-blue')).not.toThrow()
    expect(palette()).toBe('red-blue')
  })
})
