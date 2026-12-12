import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import source from './StaleDataStatus.vue?raw'
import StaleDataStatus from './StaleDataStatus.vue'

const make = (props: Record<string, unknown>) =>
  mount(StaleDataStatus, { props: { hasData: true, ...props } as never })

describe('StaleDataStatus', () => {
  it('idle: no label, reserved place and enabled button', () => {
    const w = make({ state: 'idle' })
    expect(w.find('[data-test="stale-data-indicator"]').exists()).toBe(false)
    expect(w.find('[data-test="stale-status-failed"]').exists()).toBe(false)
    expect(w.find('[data-test="stale-status"] .stale-status__line').exists()).toBe(true)
    expect(w.get('[data-test="stale-refresh"]').attributes('disabled')).toBeUndefined()
  })
  it('refreshing: shows the label and disables the button', () => {
    const w = make({ state: 'refreshing' })
    expect(w.get('[data-test="stale-data-indicator"]').text()).toBe('↻ Stale data – refreshing…')
    expect(w.get('[data-test="stale-refresh"]').attributes('disabled')).toBeDefined()
  })
  it('loading: gold label in the same reserved place, never together with the refreshing label, button disabled', () => {
    const w = make({ state: 'loading' })
    expect(w.get('[data-test="stale-loading"]').text()).toBe('Loading…')
    expect(w.find('[data-test="stale-data-indicator"]').exists()).toBe(false)
    expect(w.find('.stale-status__line [data-test="stale-loading"]').exists()).toBe(true)
    expect(w.get('[data-test="stale-refresh"]').attributes('disabled')).toBeDefined()
  })
  it('the button always reads exactly Refresh', () => {
    for (const state of ['idle', 'refreshing', 'loading', 'failed']) {
      expect(make({ state }).get('[data-test="stale-refresh"]').text()).toBe('Refresh')
    }
  })
  it('a busy page disables the button without showing the label', () => {
    const w = make({ state: 'idle', disabled: true })
    expect(w.find('[data-test="stale-data-indicator"]').exists()).toBe(false)
    expect(w.get('[data-test="stale-refresh"]').attributes('disabled')).toBeDefined()
  })
  it('failed with and without data keeps text and System Status link', () => {
    const withData = make({ state: 'failed' })
    expect(withData.get('[data-test="stale-status-failed"]').text()).toContain('Update failed — showing saved data.')
    expect(withData.get('a').attributes('href')).toBe('#/synchronization')
    const without = make({ state: 'failed', hasData: false })
    expect(without.get('[data-test="stale-status-failed"]').text()).toContain('Could not load data.')
  })
  it('button emits refresh once per click and is absent but the place stays reserved without a refresh', async () => {
    const w = make({ state: 'idle' })
    await w.get('[data-test="stale-refresh"]').trigger('click')
    expect(w.emitted('refresh')).toHaveLength(1)
    const none = make({ state: 'idle', canRefresh: false })
    expect(none.find('[data-test="stale-refresh"]').exists()).toBe(false)
    expect(none.find('.stale-status__line').exists()).toBe(true)
  })
  it('keeps the label place and the button position in every state, green label, gold button, reduced motion', () => {
    expect(source).toMatch(/\.stale-status__line \{[^}]*min-height: 2\.25rem/)
    expect(source).toMatch(/min-width: 700px\)[\s\S]*\.stale-status__line \{ width: 19rem/)
    expect(source).not.toMatch(/#[0-9a-fA-F]{3,6}\b|rgb\(/)
    expect(source).toMatch(/\.stale-status__chip \{[^}]*color: var\(--color-success\)/)
    expect(source).toContain('class="button--refresh"')
    expect(source).toMatch(/prefers-reduced-motion: reduce\) \{ \.stale-status__chip, \.stale-status__loading \{ animation: none/)
    expect(source).toMatch(/\.stale-status__loading \{[^}]*color: var\(--color-stale\)/)
  })
  it('always renders the fixed ⓘ box; the ⓘ trigger and the details dialog appear only with the details slot', () => {
    const none = make({ state: 'idle' })
    expect(none.find('.stale-status__line .stale-status__details').exists()).toBe(true)
    expect(none.find('[data-test="stale-details-trigger"]').exists()).toBe(false)
    const withDetails = mount(StaleDataStatus, {
      props: { hasData: true, state: 'failed' } as never,
      slots: { details: '<p data-test="body">More</p>' }
    })
    expect(withDetails.find('.stale-status__line .stale-status__details').exists()).toBe(true)
    expect(withDetails.get('[data-test="stale-details-trigger"]').classes()).toContain('button--info-lone')
    expect(withDetails.get('[data-test="stale-details-dialog"] [data-test="body"]').text()).toBe('More')
    expect(source).toMatch(/\.stale-status__details \{[^}]*width: 1\.75rem/)
  })
  it('loading label has the same 2px rim, padding, radius and pulse as the refreshing label', () => {
    const rule = (name: string) => source.match(new RegExp(`\\.stale-status__${name} \\{([^}]*)\\}`))![1]!
    const loading = rule('loading')
    expect(loading).toContain('border: 2px solid currentColor')
    expect(loading).toContain('padding: var(--space-1) var(--space-2)')
    expect(loading).toContain('border-radius: var(--radius-control)')
    expect(loading).toContain('animation: stale-pulse 1.5s ease-in-out infinite')
  })
})
