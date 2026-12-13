import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import CraftingDiscoveryScreen from '../CraftingDiscoveryScreen.vue'
import CraftingProfitScreen from '../CraftingProfitScreen.vue'
import { FakeCraftingApi } from './fixtures'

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
})
