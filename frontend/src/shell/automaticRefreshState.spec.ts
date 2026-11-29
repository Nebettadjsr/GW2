import { describe, expect, it } from 'vitest'
import { automaticRefreshState } from './automaticRefreshState'

describe('automaticRefreshState', () => {
  it('maps updating, failed and neither', () => {
    expect(automaticRefreshState(true, false)).toBe('refreshing')
    expect(automaticRefreshState(true, true)).toBe('refreshing')
    expect(automaticRefreshState(false, true)).toBe('failed')
    expect(automaticRefreshState(false, false)).toBe('idle')
  })
})
