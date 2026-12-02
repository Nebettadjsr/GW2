import { describe, expect, it } from 'vitest'
import { keepTargetNote } from '../resolutionPresentation'
import type { EffectiveSettings } from '@/api/types'

describe('set-aside wording (owner decision 2026-12-02)', () => {
  it('names the quantity and its source in the detail note', () => {
    const settings = { materialProtectionEnabled: true, protectedBankQuantities: { '1': 250 }, protectedMaterialQuantities: { '1': 40 } } as unknown as EffectiveSettings
    expect(keepTargetNote(settings, 1)).toBe('250 set aside in Bank · 40 set aside in Materials')
  })
})
