/**
 * The application is English only, so every browser context the smoke and journey scripts create is pinned to one
 * locale and timezone. Without this the page formats numbers with the machine's browser locale (a German system
 * prints `36,84`) and the journeys give a different result on every machine.
 */
export const BROWSER_LOCALE = 'en-US'
export const BROWSER_TIMEZONE = 'UTC'

/** Context options with the fixed locale and timezone; the fixed values win over any caller-supplied ones. */
export function withBrowserLocale(options = {}) {
  return { ...options, locale: BROWSER_LOCALE, timezoneId: BROWSER_TIMEZONE }
}

export function newLocalePage(browser, options) { return browser.newPage(withBrowserLocale(options)) }
export function newLocaleContext(browser, options) { return browser.newContext(withBrowserLocale(options)) }
