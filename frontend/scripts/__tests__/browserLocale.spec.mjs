// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { BROWSER_LOCALE, BROWSER_TIMEZONE, newLocaleContext, newLocalePage, withBrowserLocale } from '../browserLocale.mjs'

describe('browser locale helper', () => {
  it('pins en-US and UTC', () => {
    expect(BROWSER_LOCALE).toBe('en-US')
    expect(BROWSER_TIMEZONE).toBe('UTC')
    expect(withBrowserLocale()).toEqual({ locale: 'en-US', timezoneId: 'UTC' })
  })

  it('keeps other options but overrides a caller locale', () => {
    expect(withBrowserLocale({ viewport: { width: 1, height: 2 }, locale: 'de-DE' }))
      .toEqual({ viewport: { width: 1, height: 2 }, locale: 'en-US', timezoneId: 'UTC' })
  })

  it('passes the locale to page and context creation', async () => {
    const seen = []
    const browser = { newPage: o => seen.push(['page', o]), newContext: o => seen.push(['context', o]) }
    await newLocalePage(browser, { viewport: { width: 1, height: 1 } })
    await newLocaleContext(browser)
    expect(seen).toEqual([
      ['page', { viewport: { width: 1, height: 1 }, locale: 'en-US', timezoneId: 'UTC' }],
      ['context', { locale: 'en-US', timezoneId: 'UTC' }]
    ])
  })
})
