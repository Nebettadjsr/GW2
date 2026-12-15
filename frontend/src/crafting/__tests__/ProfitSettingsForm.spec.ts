import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { EffectiveSettings } from '@/api/types'
import ProfitSettingsForm from '../ProfitSettingsForm.vue'

/** The editable Profit settings: each control emits the full settings with exactly one value changed. */
const settings: EffectiveSettings = {
  useOwnMats: true,
  allowBuying: false,
  maxBuyCopper: 12 * 10000 + 34 * 100 + 56,
  listingSell: false,
  listingBuy: true,
  allowDailyCrafts: false
}

function form(props: { settings: EffectiveSettings | null; layoutPart?: 'values' | 'checks' | 'all' } = { settings }) {
  return mount(ProfitSettingsForm, { props })
}

async function type(wrapper: ReturnType<typeof form>, test: string, value: string) {
  const input = wrapper.find(`[data-test="${test}"]`)
  ;(input.element as HTMLInputElement).value = value
  await input.trigger('change')
}

function applied(wrapper: ReturnType<typeof form>): EffectiveSettings[] {
  return (wrapper.emitted('apply') ?? []).map((args) => args[0] as EffectiveSettings)
}

describe('rendering', () => {
  it('shows nothing without settings and ignores any change', () => {
    const wrapper = form({ settings: null })
    expect(wrapper.find('[data-test="settings-form"]').exists()).toBe(false)
    expect(applied(wrapper)).toEqual([])
  })

  it('shows the stored values split into gold, silver and copper and the current modes', () => {
    const wrapper = form()
    expect((wrapper.find('[data-test="setting-maxBuyGold"]').element as HTMLInputElement).value).toBe('12')
    expect((wrapper.find('[data-test="setting-maxBuySilver"]').element as HTMLInputElement).value).toBe('34')
    expect((wrapper.find('[data-test="setting-maxBuyCopper"]').element as HTMLInputElement).value).toBe('56')
    expect((wrapper.find('[data-test="setting-listingSell"]').element as HTMLSelectElement).value).toBe('instant')
    expect((wrapper.find('[data-test="setting-listingBuy"]').element as HTMLSelectElement).value).toBe('listing')
    expect((wrapper.find('[data-test="setting-useOwnMats"]').element as HTMLInputElement).checked).toBe(true)
    expect((wrapper.find('[data-test="setting-allowBuying"]').element as HTMLInputElement).checked).toBe(false)
  })

  it('can show only the values or only the checks', () => {
    const values = form({ settings, layoutPart: 'values' })
    expect(values.find('[data-test="setting-maxBuyGold"]').exists()).toBe(true)
    expect(values.find('[data-test="setting-useOwnMats"]').exists()).toBe(false)
    const checks = form({ settings, layoutPart: 'checks' })
    expect(checks.find('[data-test="setting-maxBuyGold"]').exists()).toBe(false)
    expect(checks.find('[data-test="setting-useOwnMats"]').exists()).toBe(true)
  })
})

describe('changes', () => {
  it('emits each checkbox change with the other settings kept', async () => {
    const wrapper = form()
    await wrapper.find('[data-test="setting-useOwnMats"]').setValue(false)
    await wrapper.find('[data-test="setting-allowBuying"]').setValue(true)
    await wrapper.find('[data-test="setting-allowDailyCrafts"]').setValue(true)
    expect(applied(wrapper)).toEqual([
      { ...settings, useOwnMats: false },
      { ...settings, allowBuying: true },
      { ...settings, allowDailyCrafts: true }
    ])
  })

  it('has no Mystic Forge checkbox (Forge left Crafting Profit)', () => {
    expect(form().find('[data-test="setting-allowMysticForge"]').exists()).toBe(false)
  })

  it('emits listing and instant choices for sell and buy prices', async () => {
    const wrapper = form()
    await wrapper.find('[data-test="setting-listingSell"]').setValue('listing')
    await wrapper.find('[data-test="setting-listingBuy"]').setValue('instant')
    expect(applied(wrapper)).toEqual([
      { ...settings, listingSell: true },
      { ...settings, listingBuy: false }
    ])
  })

  it('recomposes the max buy price when one coin part changes', async () => {
    const wrapper = form()
    await type(wrapper, 'setting-maxBuyGold', '20')
    await type(wrapper, 'setting-maxBuySilver', '5')
    await type(wrapper, 'setting-maxBuyCopper', '7')
    expect(applied(wrapper).map((s) => s.maxBuyCopper)).toEqual([
      20 * 10000 + 34 * 100 + 56,
      12 * 10000 + 5 * 100 + 56,
      12 * 10000 + 34 * 100 + 7
    ])
  })

  it('clamps silver and copper to 0-99, gold to non-negative, and drops fractions', async () => {
    const wrapper = form()
    await type(wrapper, 'setting-maxBuySilver', '250')
    await type(wrapper, 'setting-maxBuyCopper', '-4')
    await type(wrapper, 'setting-maxBuyGold', '-3')
    await type(wrapper, 'setting-maxBuyGold', '7.9')
    expect(applied(wrapper).map((s) => s.maxBuyCopper)).toEqual([
      12 * 10000 + 99 * 100 + 56,
      12 * 10000 + 34 * 100,
      34 * 100 + 56,
      7 * 10000 + 34 * 100 + 56
    ])
  })

  it('shows zero coin parts when the max buy price is zero', () => {
    const wrapper = form({ settings: { ...settings, maxBuyCopper: 0 } })
    for (const part of ['Gold', 'Silver', 'Copper']) {
      expect((wrapper.find(`[data-test="setting-maxBuy${part}"]`).element as HTMLInputElement).value).toBe('0')
    }
  })
})

describe('Expert mode checkbox', () => {
  const box = (wrapper: ReturnType<typeof form>) => wrapper.find('[data-test="setting-expertMode"]')

  it('is disabled and unticked unless both own materials and buying are on, keeping the stored choice', () => {
    const stored = { ...settings, expertMode: true }
    for (const off of [{ useOwnMats: false }, { allowBuying: false }]) {
      const wrapper = form({ settings: { ...stored, allowBuying: true, ...off } })
      expect((box(wrapper).element as HTMLInputElement).disabled).toBe(true)
      expect((box(wrapper).element as HTMLInputElement).checked).toBe(false)
    }
  })

  it('is enabled, off by default, and emits expertMode when both are on', async () => {
    const wrapper = form({ settings: { ...settings, allowBuying: true } })
    expect((box(wrapper).element as HTMLInputElement).disabled).toBe(false)
    expect((box(wrapper).element as HTMLInputElement).checked).toBe(false)
    await box(wrapper).setValue(true)
    expect(applied(wrapper)).toEqual([{ ...settings, allowBuying: true, expertMode: true }])
  })

  it('is labelled exactly "Expert mode" and is followed by an (i) button', () => {
    const wrapper = form({ settings })
    const row = box(wrapper).element.closest('span.check-row') as HTMLElement
    expect(row.querySelector('label')?.textContent?.trim()).toBe('Expert mode')
    expect(wrapper.find('[data-test="expert-mode-trigger"]').attributes('aria-label')).toBe('About Expert mode')
  })
})

describe('time-gated items checkbox', () => {
  it('has the exact label and an (i) hint outside the label', () => {
    const wrapper = form({ settings })
    const row = wrapper.find('[data-test="setting-allowDailyCrafts"]').element.closest('span.check-row') as HTMLElement
    expect(row.querySelector('label')?.textContent?.trim()).toBe('Craft time-gated items')
    const hint = wrapper.find('[data-test="daily-craft-info"]')
    expect(row.contains(hint.element)).toBe(true)
    expect(row.querySelector('label')?.contains(hint.element)).toBe(false)
    expect(hint.find('button').attributes('aria-label')).toBe('About time-gated items')
    expect(hint.text()).toContain(
      'Some materials can be crafted only once a day. Ticked: they are crafted as often as needed.'
    )
  })
})

describe('checkbox order', () => {
  it('renders Use own materials, Allow buying, the slot, Craft time-gated items, Expert mode in that order', () => {
    const wrapper = mount(ProfitSettingsForm, {
      props: { settings, layoutPart: 'checks' },
      slots: { 'after-allow-buying': '<span data-test="slot-row">Exclude set-aside items</span>' }
    })
    const order = Array.from((wrapper.element as HTMLElement).querySelectorAll<HTMLElement>('[data-test]'))
      .map((el) => el.getAttribute('data-test'))
      .filter((t: string | null) => t !== 'settings-form' && t !== null && !t.startsWith('expert-mode-') && !t.startsWith('daily-craft-info'))
    expect(order).toEqual([
      'setting-useOwnMats',
      'setting-allowBuying',
      'slot-row',
      'setting-allowDailyCrafts',
      'setting-expertMode'
    ])
  })
})

describe('typed text survives a settings replacement', () => {
  it.each([
    ['setting-maxBuyGold', '1234', '12'],
    ['setting-maxBuySilver', '7', '34'],
    ['setting-maxBuyCopper', '8', '56']
  ])('%s keeps uncommitted text when an equal settings object arrives', async (test, typed, stored) => {
    const wrapper = form()
    const input = wrapper.find(`[data-test="${test}"]`)
    ;(input.element as HTMLInputElement).value = typed
    await input.trigger('input')
    await wrapper.setProps({ settings: { ...settings } })
    expect((input.element as HTMLInputElement).value).toBe(typed)
    await input.trigger('blur')
    expect((input.element as HTMLInputElement).value).toBe(stored)
  })

  it('shows the clamped value again after a committed entry', async () => {
    const wrapper = form()
    const input = wrapper.find('[data-test="setting-maxBuySilver"]')
    ;(input.element as HTMLInputElement).value = '250'
    await input.trigger('input')
    await input.trigger('change')
    expect((input.element as HTMLInputElement).value).toBe('34')
    await wrapper.setProps({ settings: { ...settings, maxBuyCopper: 12 * 10000 + 99 * 100 + 56 } })
    expect((input.element as HTMLInputElement).value).toBe('99')
  })

  it('Enter commits the typed text and asks to calculate', async () => {
    const wrapper = form()
    const input = wrapper.find('[data-test="setting-maxBuyGold"]')
    ;(input.element as HTMLInputElement).value = '5'
    await input.trigger('input')
    await input.trigger('keydown.enter')
    expect(applied(wrapper).at(-1)?.maxBuyCopper).toBe(5 * 10000 + 34 * 100 + 56)
    expect(wrapper.emitted('calculate')).toHaveLength(1)
  })
})
