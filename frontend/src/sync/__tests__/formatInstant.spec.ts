import { describe, expect, it } from 'vitest'
import { formatInstant } from '../formatInstant'

const ZONE = { locale: 'en-GB', timeZone: 'UTC' }

describe('formatInstant', () => {
  it('formatsAUtcValueAsLocalDateAndTime', () => {
    expect(formatInstant('2026-11-28T07:12:03Z', ZONE)).toBe('28 Nov 2026, 07:12:03')
  })

  it('appliesTheOffsetOfAValueThatCarriesOne', () => {
    expect(formatInstant('2026-11-28T09:12:03+02:00', ZONE)).toBe('28 Nov 2026, 07:12:03')
  })

  it('canShowShortTimeForTheAccountDates', () => {
    expect(formatInstant('2026-11-28T07:12:03Z', { ...ZONE, timeStyle: 'short' })).toBe('28 Nov 2026, 07:12')
  })

  it('returnsAnUnparsableValueUnchangedOrADashOnRequest', () => {
    expect(formatInstant('not a time', ZONE)).toBe('not a time')
    expect(formatInstant('not a time', { ...ZONE, unparsable: 'dash' })).toBe('—')
  })

  it('showsADashForNullUndefinedAndEmpty', () => {
    expect(formatInstant(null)).toBe('—')
    expect(formatInstant(undefined)).toBe('—')
    expect(formatInstant('')).toBe('—')
  })
})
