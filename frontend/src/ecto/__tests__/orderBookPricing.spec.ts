import { describe, expect, it } from 'vitest'
import { depthState, priceAlongLevels } from '../orderBookPricing'

const level = (unitPrice: number, cumulativeQuantity: number) => ({ unitPrice, cumulativeQuantity })

describe('priceAlongLevels', () => {
  it('prices 500 Ectos over three listing levels, cheapest first', () => {
    const sells = [level(40, 200), level(41, 350), level(45, 1000)]
    // 200 x 40 + 150 x 41 + 150 x 45
    expect(priceAlongLevels(sells, 500, 40)).toEqual({ total: 8000 + 6150 + 6750, uncovered: 0 })
  })

  it('prices Dust over two buy-order levels, highest first, fractional amounts included', () => {
    const buys = [level(10, 100), level(8, 300)]
    // 185 Dust: 100 x 10 + 85 x 8; then the 15% fee as the screen applies it
    const priced = priceAlongLevels(buys, 185, 10)
    expect(priced).toEqual({ total: 1680, uncovered: 0 })
    expect(Math.floor(priced.total! * 0.85)).toBe(1428)
  })

  it('prices the part a shorter book does not cover at the unit quote', () => {
    expect(priceAlongLevels([level(10, 100)], 150, 9)).toEqual({ total: 1000 + 450, uncovered: 50 })
  })

  it('has no total when the uncovered part has no unit quote, and none needed when covered', () => {
    expect(priceAlongLevels([level(10, 100)], 150, null)).toEqual({ total: null, uncovered: 50 })
    expect(priceAlongLevels([level(10, 100)], 100, null)).toEqual({ total: 1000, uncovered: 0 })
  })

  it('prices an empty book and a zero amount', () => {
    expect(priceAlongLevels([], 7, 3)).toEqual({ total: 21, uncovered: 7 })
    expect(priceAlongLevels([level(10, 5)], 0, null)).toEqual({ total: 0, uncovered: 0 })
  })

  it('classifies the depth state', () => {
    expect(depthState([], 5)).toBe('unit')
    expect(depthState([level(1, 1)], 2)).toBe('partial')
    expect(depthState([level(1, 5)], 0)).toBe('depth')
  })
})
