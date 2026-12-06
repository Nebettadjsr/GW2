import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import HowToUse from './HowToUse.vue'

describe('How-to Set aside chapter', () => {
  it('speaks only of setting aside with the owner wording of 2026-12-06', () => {
    const w = mount(HowToUse)
    const text = w.get('#howto-protect').text()
    expect(w.get('#howto-protect-title').text()).toBe('Set aside what I’m saving')
    expect(text).toContain('Right-click → “Set aside…”')
    expect(text).toContain('tick “Exclude set-aside items”')
    // Owner wording 2026-12-06: full and partial set-asides are told apart.
    expect(text).toContain('A blue frame marks full set-aside stacks.')
    expect(text).toContain('A yellow frame marks partially set-aside stacks.')
    expect(text).not.toMatch(/\bkeep|\bkept|Protect|Reserve|Respect excluded|protected/i)
  })
})
