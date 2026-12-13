import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import CraftingDiscoveryScreen from '../CraftingDiscoveryScreen.vue'
import CraftingProfitScreen from '../CraftingProfitScreen.vue'
import { ApiRequestError } from '@/api/http'
import { chooseScope, scopeValue } from './chooseScope'
import { FakeCraftingApi, echoedDiscoveryResponse, echoedProfitResponse } from './fixtures'

// STORY-WEB-490: while the bootstrap waits, the controls panel already has its final size.
describe('crafting bootstrap placeholder controls', () => {
  it('profitWaitingShowsBothSettingsAreasAndDisabledCalculateWithoutRequest', async () => {
    const api = new FakeCraftingApi()
    const w = mount(CraftingProfitScreen, { props: { api, waiting: true } })
    await flushPromises()

    expect(w.findAll('[data-test="settings-form"]')).toHaveLength(2)
    const button = w.get('[data-test="profit-calculate"]').element as HTMLButtonElement
    expect(button.disabled).toBe(true)
    expect(w.get('.controls-panel').attributes('inert')).toBeDefined()
    expect(api.profitRequests).toHaveLength(0)

    await w.setProps({ waiting: false })
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)
    expect(w.get('.controls-panel').attributes('inert')).toBeUndefined()
  })

  it('discoveryWaitingShowsSettingsFormWithoutRequest', async () => {
    const api = new FakeCraftingApi()
    const w = mount(CraftingDiscoveryScreen, { props: { api, waiting: true } })
    await flushPromises()

    expect(w.find('[data-test="discovery-settings-form"]').exists()).toBe(true)
    expect(w.get('.controls-panel').attributes('inert')).toBeDefined()
    expect(api.discoveryRequests ?? []).toHaveLength(0)
  })

  // A failed first calculation leaves the settings null; the selector must stay usable to recover.
  it('profitFirstCalculationFailsThenSelectorStaysUsable', async () => {
    const api = new FakeCraftingApi()
    api.profitHandler = (_request, callIndex) =>
      callIndex === 0
        ? Promise.reject(new ApiRequestError('The data store is unavailable.', 'DATA_STORE_UNAVAILABLE', 503))
        : Promise.resolve(echoedProfitResponse(_request))
    const w = mount(CraftingProfitScreen, { props: { api, waiting: true } })
    await w.setProps({ waiting: false })
    await flushPromises()

    expect(api.profitRequests).toHaveLength(1)
    expect(w.get('.controls-panel').attributes('inert')).toBeUndefined()
    // Profit never calculated on a scope change (only Calculate does), so the selector just takes the choice.
    await chooseScope(w, 'scope-selector', 'CHARACTER_DISCIPLINE|Armorsmith|500|Nbt Anch')
    expect(scopeValue(w, 'scope-selector')).toBe('CHARACTER_DISCIPLINE|Armorsmith|500|Nbt Anch')
    expect(api.profitRequests).toHaveLength(1)
  })

  it('discoveryFirstCalculationFailsThenScopeChangeSendsOneRequest', async () => {
    const api = new FakeCraftingApi()
    api.discoveryHandler = (request, callIndex) =>
      callIndex === 0
        ? Promise.reject(new ApiRequestError('The data store is unavailable.', 'DATA_STORE_UNAVAILABLE', 503))
        : Promise.resolve(echoedDiscoveryResponse(request))
    const w = mount(CraftingDiscoveryScreen, { props: { api, waiting: true } })
    await w.setProps({ waiting: false })
    await flushPromises()

    expect(api.discoveryRequests).toHaveLength(1)
    expect(w.get('.controls-panel').attributes('inert')).toBeUndefined()
    await chooseScope(w, 'discovery-scope-selector', 'Chef|400|Sat Anat')
    await flushPromises()
    expect(api.discoveryRequests).toHaveLength(2)
  })
})

// Rework: a bootstrap that failed and is retried must load the screen again, once.
describe('crafting screens after a bootstrap retry', () => {
  it('profitReloadsOnceWhenRetryBootstrapSucceeds', async () => {
    const api = new FakeCraftingApi()
    const w = mount(CraftingProfitScreen, { props: { api, waiting: false } }) // failed bootstrap: screen is open
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)

    await w.setProps({ waiting: true }) // Try again
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)
    await w.setProps({ waiting: false }) // waiting alone (navigation, activation) never reloads
    await flushPromises()
    expect(api.profitRequests).toHaveLength(1)
    await w.setProps({ reloadKey: 1 }) // the workspace signals the successful retry
    await flushPromises()
    expect(api.profitRequests).toHaveLength(2)
  })

  it('discoveryReloadsOnceWhenRetryBootstrapSucceeds', async () => {
    const api = new FakeCraftingApi()
    const w = mount(CraftingDiscoveryScreen, { props: { api, waiting: false } })
    await flushPromises()
    expect(api.discoveryRequests).toHaveLength(1)

    await w.setProps({ waiting: true })
    await flushPromises()
    await w.setProps({ waiting: false })
    await flushPromises()
    expect(api.discoveryRequests).toHaveLength(1)
    await w.setProps({ reloadKey: 1 })
    await flushPromises()
    expect(api.discoveryRequests).toHaveLength(2)
  })
})
