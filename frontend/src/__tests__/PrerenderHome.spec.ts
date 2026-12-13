import { describe, expect, it } from 'vitest'
import { renderHome } from '../prerender'

describe('prerendered Home', () => {
  it('carries the hero, the tab names and the text of every panel, including the last beginner tip', async () => {
    const html = await renderHome()
    for (const text of [
      'Nebet’s GW2 Crafting Tool', 'About this tool', 'How to use this app', 'GW2 beginner tips', 'Gold tips for Guild Wars 2',
      'How it all started', 'Upcoming Gem Store sale.',
      'Pick your problem', 'Buy, craft, sell: how to read Crafting Profit',
      'Making gold from unidentified gear', 'TP sell, 13 Dec 2026. Just from Laurels.'
    ]) expect(html).toContain(text)
  })

  it('keeps the hero image eager with its size and srcset, and links Home targets', async () => {
    const html = await renderHome()
    const hero = /<img class="home__hero-art"[^>]*>/.exec(html)![0]
    expect(hero).toContain('width="1774"')
    expect(hero).toContain('height="887"')
    expect(hero).toContain('srcset=')
    expect(hero).not.toContain('loading=')
    expect(html).toContain('href="/#/crafting"')
  })
})
