import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { INFO_DESTINATIONS, destinationForHash, isInfoDestination } from './destinations'
import { missingOperatorFacts, readOperatorFacts } from './operatorFacts'
import { installAccountSession, resetAccountSession } from '@/api/accountSession'

describe('info destinations', () => {
  it('resolves the three footer paths and distinguishes them from app areas', () => {
    expect(INFO_DESTINATIONS.map(d => d.path)).toEqual(['#/legal', '#/privacy', '#/storage'])
    expect(isInfoDestination(destinationForHash('#/privacy'))).toBe(true)
    expect(isInfoDestination(destinationForHash('#/bank'))).toBe(false)
    expect(destinationForHash('#/unknown').id).toBe('home')
  })
})

describe('operator facts', () => {
  it('reports every unset fact and treats blanks as unset', () => {
    const facts = readOperatorFacts({ VITE_OPERATOR_COUNTRY: ' ' , VITE_HOSTING_REGION: 'X' })
    expect(facts.operatorCountry).toBeNull()
    expect(facts.hostingRegion).toBe('X')
    expect(missingOperatorFacts(facts)).toHaveLength(5)
  })
})

describe('application with a public information page', () => {
  const fetchSpy = vi.fn()
  // Compile the shell before the assertion budget, as in App.spec.ts on cold Windows runs.
  beforeAll(async () => { await import('../App.vue') }, 30_000)
  beforeEach(() => {
    // Exercise an incomplete build independently of any local Vite operator configuration.
    for (const field of [
      'VITE_OPERATOR_NAME', 'VITE_OPERATOR_ADDRESS', 'VITE_OPERATOR_COUNTRY',
      'VITE_HOSTING_REGION', 'VITE_PUBLIC_DOMAIN', 'VITE_CONTACT_EMAIL'
    ]) vi.stubEnv(field, '')
    fetchSpy.mockReset()
    fetchSpy.mockImplementation(async () => new Response('{}', { status: 200 }))
    vi.stubGlobal('fetch', fetchSpy)
    window.sessionStorage.clear()
    resetAccountSession()
    installAccountSession()
    window.sessionStorage.setItem('gw2.apiKey', 'retained-test-key')
  })
  afterEach(() => {
    vi.unstubAllEnvs()
    vi.unstubAllGlobals()
    window.sessionStorage.clear()
    window.location.hash = ''
  })

  it('renders the page, title, footer and incomplete notice with no request', async () => {
    window.location.hash = '#/privacy'
    const App = (await import('../App.vue')).default
    const wrapper = mount(App, { attachTo: document.body })
    await flushPromises()
    expect(wrapper.find('[data-test="page-heading"]').text()).toBe('Privacy')
    expect(document.title).toContain('Privacy')
    expect(wrapper.find('[data-test="preview-incomplete"]').exists()).toBe(true)
    expect(wrapper.findAll('[data-test^="footer-link-"]').map(a => a.text())).toEqual([
      'Legal notice', 'Privacy', 'Cookies & browser storage'
    ])
    expect(wrapper.find('[data-test="footer-link-privacy"]').attributes('aria-current')).toBe('page')
    expect(fetchSpy).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('names feedback storage, the 90 days and the in-game name consent on the privacy page', async () => {
    window.location.hash = '#/privacy'
    const App = (await import('../App.vue')).default
    const wrapper = mount(App, { attachTo: document.body })
    await flushPromises()
    const text = wrapper.text()
    expect(text).toContain('If you send feedback:')
    expect(text).toContain('stored with your account ID for 90 days')
    expect(text).toContain('only the operator reads them')
    expect(text).toContain('account name is shown to the operator only when you ask for a reply in game')
    expect(text).toContain('browser and system name')
    expect(text).toContain('Delete cached data removes them at once')
    wrapper.unmount()
  })

  it('names every storage key the site writes on the storage page', async () => {
    window.location.hash = '#/storage'
    const App = (await import('../App.vue')).default
    const wrapper = mount(App, { attachTo: document.body })
    await flushPromises()
    const text = wrapper.text()
    for (const key of [
      'gw2.apiKey', 'gw2.accountName', 'gw2.materialProtection.v1', 'gw2.mysticForge.settings.v1',
      'gw2.mysticForge.favorites.v1', 'gw2.profitColours.v1', 'gw2.ownerLayout', 'gw2.accountDataDeleted.signal'
    ]) expect(text).toContain(key)
    expect(text).toContain(
      "Delete cached data clears this account's saved selections, Mystic Forge settings and favourites in this browser."
    )
    wrapper.unmount()
  })

  it('shows the footer on a disconnected app destination and navigates by click', async () => {
    window.sessionStorage.clear()
    window.location.hash = '#/bank'
    const App = (await import('../App.vue')).default
    const wrapper = mount(App, { attachTo: document.body })
    await flushPromises()
    expect(wrapper.find('[data-test="site-footer"]').exists()).toBe(true)
    await wrapper.find('[data-test="footer-link-legal"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="page-heading"]').text()).toBe('Legal notice')
    expect(window.location.hash).toBe('#/legal')
    wrapper.unmount()
  })
})
