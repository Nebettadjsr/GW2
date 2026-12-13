import { describe, expect, it } from 'vitest'
import { renderHome } from '../../src/prerender'
import { externalizeInlineStyles, injectPrerender } from '../prerenderHome.mjs'

describe('externalizeInlineStyles', () => {
  it('turns a style attribute into a class with an !important rule', () => {
    const { markup, css } = externalizeInlineStyles('<div id="a" style="display:none;">x</div>')
    const name = /class="(prerender-[0-9a-f]{8})"/.exec(markup)[1]
    expect(markup).toBe(`<div class="${name}" id="a">x</div>`)
    expect(css).toBe(`.${name}{display:none !important}\n`)
  })

  it('appends to an existing class and shares one rule between equal styles', () => {
    const { markup, css } = externalizeInlineStyles(
      '<p class="a" style="max-width:5px;">1</p><p style="max-width:5px;" class="b">2</p>')
    expect(markup).not.toContain('style=')
    expect(markup).toMatch(/<p class="a (prerender-[0-9a-f]+)">1<\/p><p class="b \1">2<\/p>/)
    expect(css.trim().split('\n')).toHaveLength(1)
  })

  it('drops an empty style attribute and leaves text that only mentions style alone', () => {
    const { markup, css } = externalizeInlineStyles('<a style="">style="x"</a>')
    expect(markup).toBe('<a>style="x"</a>')
    expect(css).toBe('\n')
  })

  it('keeps several declarations and commas in values', () => {
    const { css } = externalizeInlineStyles('<i style="max-width:9px;aspect-ratio:1 / 2;width:min(1rem, 2px)">')
    expect(css).toContain('{max-width:9px !important;aspect-ratio:1 / 2 !important;width:min(1rem, 2px) !important}')
  })
})

describe('the rendered Home page', () => {
  it('leaves no style attribute once inline styles are moved into the generated stylesheet', async () => {
    const raw = await renderHome()
    expect(raw).toContain('style="display:none;"')
    const { markup, css } = externalizeInlineStyles(raw)
    expect(markup).not.toMatch(/\sstyle=/)
    expect(css).toContain('display:none !important')
    expect(css).toMatch(/max-width:\d+px !important/)
  })
})

describe('injectPrerender', () => {
  const welcome = '<html><head></head><body><div id="app"></div></body></html>'

  it('fills #app and links the stylesheet', () => {
    const html = injectPrerender(welcome, '<main>x</main>', '/assets/p.css')
    expect(html).toContain('<div id="app"><main>x</main></div>')
    expect(html).toContain('<link rel="stylesheet" crossorigin href="/assets/p.css">')
  })

  it('fails loudly when #app is not empty or missing', () => {
    expect(() => injectPrerender('<div id="app">x</div>', '', '/a.css')).toThrow(/empty #app/)
  })
})
