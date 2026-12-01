import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import HowToUse from './HowToUse.vue'

describe('How-to Keep chapter', () => {
  it('speaks only of keeping with the owner wording', () => {
    const text = mount(HowToUse).get('#howto-protect').text()
    expect(text).toContain('Right-click → “Keep a quantity…”')
    expect(text).toContain('tick “Leave kept items alone”')
    expect(text).toContain('A yellow frame marks kept stacks')
    expect(text).not.toMatch(/Protect|Reserve quantity|Respect excluded|protected/)
  })
})
