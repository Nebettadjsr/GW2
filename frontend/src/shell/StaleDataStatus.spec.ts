import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import source from './StaleDataStatus.vue?raw'
import StaleDataStatus from './StaleDataStatus.vue'

const make = (props: Record<string, unknown>, slot?: string) =>
  mount(StaleDataStatus, { props: { hasData: true, ...props } as never, slots: slot ? { default: slot } : {} })

describe('StaleDataStatus', () => {
  it('idle: no indicator, reserved box and enabled button', () => {
    const w = make({ state: 'idle' })
    expect(w.find('[data-test="stale-data-indicator"]').exists()).toBe(false)
    expect(w.find('[data-test="stale-status-failed"]').exists()).toBe(false)
    expect(w.find('[data-test="stale-status"] .stale-status__bar').exists()).toBe(true)
    expect(w.get('[data-test="stale-refresh"]').attributes('disabled')).toBeUndefined()
  })
  it('refreshing: shows the chip and disables the button', () => {
    const w = make({ state: 'refreshing' })
    expect(w.get('[data-test="stale-data-indicator"]').text()).toBe('↻ Stale data – refreshing…')
    expect(w.get('[data-test="stale-refresh"]').attributes('disabled')).toBeDefined()
  })
  it('failed with and without data keeps text and System Status link', () => {
    const withData = make({ state: 'failed' })
    expect(withData.get('[data-test="stale-status-failed"]').text()).toContain('Update failed — showing saved data.')
    expect(withData.get('a').attributes('href')).toBe('#/synchronization')
    const without = make({ state: 'failed', hasData: false })
    expect(without.get('[data-test="stale-status-failed"]').text()).toContain('Could not load data.')
  })
  it('pending: page-supplied detail appears only through the slot', () => {
    expect(make({ state: 'refreshing' }).find('[data-test="detail"]').exists()).toBe(false)
    expect(make({ state: 'refreshing' }, '<p data-test="detail">x</p>').find('[data-test="detail"]').exists()).toBe(true)
  })
  it('button emits refresh once per click and is absent but space stays reserved without a refresh', async () => {
    const w = make({ state: 'idle' })
    await w.get('[data-test="stale-refresh"]').trigger('click')
    expect(w.emitted('refresh')).toHaveLength(1)
    const none = make({ state: 'idle', canRefresh: false })
    expect(none.find('[data-test="stale-refresh"]').exists()).toBe(false)
    expect(none.find('.stale-status__bar').exists()).toBe(true)
  })
  it('reserves the same box in every state and uses only --color-stale, with reduced motion', () => {
    expect(source).toMatch(/\.stale-status__bar \{[^}]*min-height: 4\.5rem/)
    expect(source).toMatch(/min-width: 700px\) \{ \.stale-status__bar \{ min-height: 3rem/)
    expect(source).not.toMatch(/#[0-9a-fA-F]{3,6}\b|rgb\(/)
    expect(source).toContain('var(--color-stale)')
    expect(source).toMatch(/prefers-reduced-motion: reduce\) \{ \.stale-status__chip \{ animation: none/)
  })
})
