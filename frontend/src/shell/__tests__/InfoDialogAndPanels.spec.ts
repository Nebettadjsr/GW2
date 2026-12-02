import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import AboutTradingPostPrices from '@/items/AboutTradingPostPrices.vue'
import TradingPostPriceDisclaimer from '@/items/TradingPostPriceDisclaimer.vue'
import HowToShot from '@/home/HowToShot.vue'
import GuideScreenshot from '@/home/GuideScreenshot.vue'
import EquipmentStats from '@/characters/EquipmentStats.vue'
import InfoHint from '../InfoHint.vue'
import InfoDialog from '../InfoDialog.vue'

const proto = HTMLDialogElement.prototype
const saved = { showModal: proto.showModal, close: proto.close }

beforeEach(() => {
  // jsdom has no modal <dialog>; the browser supplies the native Escape (`cancel`) and top layer.
  proto.showModal = function (this: HTMLDialogElement) { this.setAttribute('open', '') }
  proto.close = function (this: HTMLDialogElement) {
    if (!this.hasAttribute('open')) return
    this.removeAttribute('open')
    this.dispatchEvent(new Event('close'))
  }
})
afterEach(() => {
  proto.showModal = saved.showModal
  proto.close = saved.close
  document.body.innerHTML = ''
})

const RECT = { left: 100, right: 500, top: 100, bottom: 400 }
/** jsdom has no layout: give the dialog a rectangle, then click at a point (default: far outside it). */
function clickAt(dialog: { element: Element; trigger: (e: string, o?: object) => Promise<void> }, x: number, y: number) {
  dialog.element.getBoundingClientRect = () => RECT as DOMRect
  return dialog.trigger('click', { clientX: x, clientY: y })
}

const escape = (target: Element | Document = document): void => {
  target.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
}

describe.each([
  ['InfoDialog', () => mount(InfoDialog, { attachTo: document.body, props: { testId: 'x', triggerLabel: 'About', heading: 'About' }, slots: { default: '<p data-test="inside">Text</p>' } }), 'x'],
  ['About TP prices', () => mount(AboutTradingPostPrices, { attachTo: document.body }), 'tp-about'],
  ['About TP prices (warning)', () => mount(TradingPostPriceDisclaimer, { attachTo: document.body }), 'tp-price-disclaimer']
])('%s dialog', (_name, make, id) => {
  async function opened() {
    const wrapper = make()
    const trigger = wrapper.get(`[data-test="${id}-trigger"]`)
    await trigger.trigger('click')
    const dialog = wrapper.get(`[data-test="${id}-dialog"]`)
    expect(dialog.attributes('open')).toBeDefined()
    return { wrapper, trigger, dialog }
  }

  it('uses the shared info button and exposes an accessible name', async () => {
    const { wrapper, trigger, dialog } = await opened()
    expect(trigger.classes()).toContain('button--info')
    expect(dialog.attributes('aria-labelledby')).toBeTruthy()
    wrapper.unmount()
  })

  it('closes on a click on the dimmed backdrop and returns focus to the trigger', async () => {
    const { wrapper, trigger, dialog } = await opened()
    await clickAt(dialog, 10, 10)
    expect(dialog.attributes('open')).toBeUndefined()
    expect(document.activeElement).toBe(trigger.element)
    wrapper.unmount()
  })

  it('closes on Escape and returns focus to the trigger', async () => {
    const { wrapper, trigger, dialog } = await opened()
    escape(dialog.element)
    expect(dialog.attributes('open')).toBeUndefined()
    expect(document.activeElement).toBe(trigger.element)
    wrapper.unmount()
  })

  it('stays open on a click inside the content', async () => {
    const { wrapper, dialog } = await opened()
    await dialog.get('p').trigger('click')
    await dialog.get('h2').trigger('click')
    await clickAt(dialog, 110, 110) // padding of the dialog: targets the element but lies inside its rectangle
    expect(dialog.attributes('open')).toBeDefined()
    wrapper.unmount()
  })
})

describe('info hint panel', () => {
  const make = () => mount({
    components: { InfoHint },
    template: '<div><InfoHint label="About x" text="Explained" data-test="hint" /><button data-test="elsewhere">Elsewhere</button></div>'
  }, { attachTo: document.body })
  const shown = (w: ReturnType<typeof make>) => !(w.get('[data-test="hint-panel"]').attributes('style') ?? '').includes('display: none')

  it('closes on a press outside, stays open on a press inside', async () => {
    const w = make()
    await w.get('[data-test="hint"]').trigger('mouseenter')
    expect(shown(w)).toBe(true)
    await w.get('[data-test="hint-panel"]').trigger('pointerdown')
    expect(shown(w)).toBe(true)
    await w.get('[data-test="elsewhere"]').trigger('pointerdown')
    expect(shown(w)).toBe(false)
    w.unmount()
  })

  it('closes on Escape and returns focus to the (i) button', async () => {
    const w = make()
    const button = w.get('[data-test="hint-button"]')
    await button.trigger('focusin')
    expect(shown(w)).toBe(true)
    ;(w.get('[data-test="elsewhere"]').element as HTMLElement).focus()
    escape()
    await w.vm.$nextTick()
    expect(shown(w)).toBe(false)
    expect(document.activeElement).toBe(button.element)
    w.unmount()
  })
})

describe('equipment stats options panel', () => {
  const make = () => mount(EquipmentStats, { attachTo: document.body })
  const toggle = '.equipment-stats__settings'

  it('closes on a press outside and on Escape with focus on the button; a press inside keeps it open', async () => {
    const w = make()
    await w.get(toggle).trigger('click')
    expect(w.find('.equipment-stats__options').exists()).toBe(true)
    await w.get('.equipment-stats__options').trigger('pointerdown')
    expect(w.find('.equipment-stats__options').exists()).toBe(true)
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }))
    await w.vm.$nextTick()
    expect(w.find('.equipment-stats__options').exists()).toBe(false)

    await w.get(toggle).trigger('click')
    escape()
    await w.vm.$nextTick()
    expect(w.find('.equipment-stats__options').exists()).toBe(false)
    expect(document.activeElement).toBe(w.get(toggle).element)
    w.unmount()
  })

  it('closes when an attribute row is pressed', async () => {
    const w = make()
    await w.get(toggle).trigger('click')
    expect(w.find('.equipment-stats__options').exists()).toBe(true)
    await w.get('.equipment-stats__value').trigger('pointerdown')
    expect(w.find('.equipment-stats__options').exists()).toBe(false)
    w.unmount()
  })
})

describe('screenshot lightbox', () => {
  it.each([
    ['HowToShot', () => mount(HowToShot, { attachTo: document.body, props: { name: 'profit-quick-gold' } })],
    ['GuideScreenshot', () => mount(GuideScreenshot, { attachTo: document.body, props: { name: 'gold-crafting' } })]
  ])('%s opens an in-page dialog named by the alt text instead of a link to a new tab', async (_name, make) => {
    const w = make()
    expect(w.find('a[target="_blank"]').exists()).toBe(false)
    const alt = w.get('[data-test="screenshot-trigger"] img').attributes('alt')
    expect(w.find('[data-test="screenshot-large"]').exists()).toBe(false)
    await w.get('[data-test="screenshot-trigger"]').trigger('click')
    const dialog = w.get('[data-test="screenshot-dialog"]')
    expect(dialog.attributes('open')).toBeDefined()
    expect(w.get(`#${dialog.attributes('aria-labelledby')}`).text()).toBe(alt)
    expect(w.get('[data-test="screenshot-large"]').attributes('alt')).toBe(alt)
    await clickAt(dialog, 110, 110)
    expect(dialog.attributes('open')).toBeDefined()
    await clickAt(dialog, 10, 10)
    expect(dialog.attributes('open')).toBeUndefined()
    expect(document.activeElement).toBe(w.get('[data-test="screenshot-trigger"]').element)
    w.unmount()
  })
})
