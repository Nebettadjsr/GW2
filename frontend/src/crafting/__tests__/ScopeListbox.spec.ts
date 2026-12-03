import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ScopeListbox, { type ScopeListboxOption } from '../ScopeListbox.vue'

const OPTIONS: ScopeListboxOption[] = [
  { id: 'ALL', label: 'All' },
  { id: 'DISCIPLINE|Chef', label: 'Chef' },
  { id: 'A', label: 'Armorsmith lvl 500 — Nbt Anch', parts: { discipline: 'Armorsmith', rating: 500, characterName: 'Nbt Anch', active: true } },
  { id: 'C', label: 'Chef lvl 400 — Sat Anat', parts: { discipline: 'Chef', rating: 400, characterName: 'Sat Anat', active: false } }
]

function open(selectedId: string | null = 'ALL') {
  const wrapper = mount(ScopeListbox, {
    props: { label: 'Discipline', testId: 'sel', options: OPTIONS, selectedId },
    attachTo: document.body
  })
  return wrapper
}

const list = (w: ReturnType<typeof open>) => w.get('[data-test="sel-list"]')

describe('ScopeListbox', () => {
  it('laysOutCharacterEntriesAsColumnsAndLeavesAllAndDisciplineEntriesPlain', async () => {
    const w = open()
    await w.get('[data-test="sel"]').trigger('click')
    const rows = list(w).findAll('[role="option"]')
    expect(rows[0]!.find('.scope-plain').text()).toBe('All')
    expect(rows[1]!.find('.scope-plain').text()).toBe('Chef')
    expect(rows[2]!.findAll('.scope-row > span').map((c) => c.text())).toEqual(['Armorsmith', 'lvl 500', 'Nbt Anch', '(active)'])
    expect(rows[3]!.findAll('.scope-row > span').map((c) => c.text())).toEqual(['Chef', 'lvl 400', 'Sat Anat', ''])
    w.unmount()
  })

  it('dimsInactiveDisciplinesButKeepsThemSelectableAndNamesTheStateAccessibly', async () => {
    const w = open()
    await w.get('[data-test="sel"]').trigger('click')
    const rows = list(w).findAll('[role="option"]')
    expect(rows[2]!.classes()).not.toContain('scope-option--inactive')
    expect(rows[3]!.classes()).toContain('scope-option--inactive')
    expect(rows[2]!.attributes('aria-label')).toBe('Armorsmith level 500, Nbt Anch, active')
    expect(rows[3]!.attributes('aria-label')).toBe('Chef level 400, Sat Anat, inactive')
    await rows[3]!.trigger('click')
    expect(w.emitted('select')).toEqual([['C']])
    w.unmount()
  })

  it('emitsTheEntryIdAndClosesWhenAnEntryIsClicked', async () => {
    const w = open()
    await w.get('[data-test="sel"]').trigger('click')
    await list(w).get('[data-scope-option-id="DISCIPLINE|Chef"]').trigger('click')
    expect(w.emitted('select')).toEqual([['DISCIPLINE|Chef']])
    expect(w.find('[data-test="sel-list"]').exists()).toBe(false)
    w.unmount()
  })

  it('supportsArrowsEnterEscapeAndTypeAheadAndReturnsFocusToTheTrigger', async () => {
    const w = open()
    const trigger = w.get('[data-test="sel"]')
    await trigger.trigger('keydown', { key: 'ArrowDown' })
    expect(list(w).attributes('aria-activedescendant')).toBe(list(w).findAll('[role="option"]')[0]!.attributes('id'))
    expect(document.activeElement).toBe(list(w).element)
    await list(w).trigger('keydown', { key: 'ArrowDown' })
    await list(w).trigger('keydown', { key: 'ArrowDown' })
    await list(w).trigger('keydown', { key: 'Enter' })
    expect(w.emitted('select')).toEqual([['A']])
    expect(document.activeElement).toBe(trigger.element)

    await trigger.trigger('keydown', { key: 'Enter' })
    await list(w).trigger('keydown', { key: 'Escape' })
    expect(w.find('[data-test="sel-list"]').exists()).toBe(false)
    expect(document.activeElement).toBe(trigger.element)
    expect(w.emitted('select')).toHaveLength(1)

    await trigger.trigger('keydown', { key: 'ArrowDown' })
    await list(w).trigger('keydown', { key: 'c' })
    await list(w).trigger('keydown', { key: 'Enter' })
    expect(w.emitted('select')?.[1]).toEqual(['DISCIPLINE|Chef'])
    w.unmount()
  })

  it('closesOnAnOutsideClickAndReturnsFocusButNotOnAnInsideClick', async () => {
    const w = open()
    await w.get('[data-test="sel"]').trigger('click')
    await w.get('.scope').trigger('mousedown')
    expect(w.find('[data-test="sel-list"]').exists()).toBe(true)
    document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }))
    await w.vm.$nextTick()
    await w.vm.$nextTick()
    expect(w.find('[data-test="sel-list"]').exists()).toBe(false)
    expect(document.activeElement).toBe(w.get('[data-test="sel"]').element)
    expect(w.emitted('select')).toBeUndefined()
    w.unmount()
  })

  it('isDisabledWithoutEntries', () => {
    const w = mount(ScopeListbox, { props: { label: 'x', testId: 'sel', options: [], selectedId: null } })
    expect(w.get('[data-test="sel"]').attributes('disabled')).toBeDefined()
  })

  it('exposesTheSelectedEntryOnTheClosedTriggerAndTitlesNames', async () => {
    const w = open('C')
    const trigger = w.get('[data-test="sel"]')
    const ids = trigger.attributes('aria-labelledby')!.split(' ')
    const text = ids.map((id) => document.getElementById(id)!.textContent!.replace(/\s+/g, ' ').trim()).join(' ')
    expect(text).toContain('Discipline')
    expect(text).toContain('Chef')
    expect(text).toContain('Sat Anat')
    expect(trigger.attributes('title')).toBe('Chef level 400, Sat Anat, inactive')
    expect(trigger.find('[title="Sat Anat"]').exists()).toBe(true)
    await trigger.trigger('click')
    expect(list(w).find('[title="Nbt Anch"]').exists()).toBe(true)
    w.unmount()
  })

  it('scrollsTheSelectedEntryOfALongListIntoViewWhenOpeningWithoutChangingTheSelection', async () => {
    const many: ScopeListboxOption[] = Array.from({ length: 40 }, (_, n) => ({
      id: `O${n}`,
      label: `Entry ${n}`,
      parts: { discipline: 'Chef', rating: 400, characterName: `Char ${n}`, active: n % 2 === 0 }
    }))
    const scrolled: string[] = []
    const original = Element.prototype.scrollIntoView
    Element.prototype.scrollIntoView = function (this: Element) { scrolled.push(this.id) }
    try {
      const w = mount(ScopeListbox, {
        props: { label: 'Discipline', testId: 'sel', options: many, selectedId: 'O37' },
        attachTo: document.body
      })
      await w.get('[data-test="sel"]').trigger('click')
      const rows = list(w).findAll('[role="option"]')
      expect(scrolled).toEqual([rows[37]!.attributes('id')])
      expect(list(w).attributes('aria-activedescendant')).toBe(rows[37]!.attributes('id'))
      expect(w.emitted('select')).toBeUndefined()
      w.unmount()
    } finally {
      Element.prototype.scrollIntoView = original
    }
  })
})
