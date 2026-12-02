import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

/**
 * The shared page frame (UI_SPEC section 11): every destination screen is a `.screen` inside the one
 * `.page` container whose width is the single `--page-max` token, and no screen sets its own width.
 */
const screens = import.meta.glob<string>(
  [
    '../account/BankScreen.vue',
    '../account/MaterialsScreen.vue',
    '../characters/CharactersScreen.vue',
    '../sync/SyncScreen.vue',
    '../crafting/CraftingProfitScreen.vue',
    '../crafting/CraftingDiscoveryScreen.vue',
    '../forge/MysticForgeScreen.vue',
    '../ecto/EctoSalvageScreen.vue',
  ],
  { query: '?raw', import: 'default', eager: true },
)
const css = readFileSync('src/styles.css', 'utf8')

describe('page frame', () => {
  it('coversEveryDestinationScreen', () => {
    expect(Object.keys(screens)).toHaveLength(8)
  })

  it.each(Object.entries(screens))('%s usesTheSharedScreenContainerWithoutOwnWidth', (_name, source) => {
    const template = source.slice(source.indexOf('<template>'))
    const root = /<(?:div|section)\s[^>]*class="([^"]*)"/.exec(template)
    expect(root?.[1]?.split(/\s+/)).toContain('screen')
    const style = source.slice(source.indexOf('<style'))
    // Only the Bank/Materials item grids keep a natural width, on their own `.screen__grids` wrapper.
    const widthOnScreen = /\.(?:screen|system-status-page|forge|characters)\s*\{[^}]*(?<![-\w])(?:max-)?width\s*:/.test(style)
    expect(widthOnScreen).toBe(false)
  })

  it('definesOnePageWidthTokenUsedByThePageContainer', () => {
    expect(css).toMatch(/--page-max:\s*1600px/)
    expect(css).toMatch(/\.page\s*\{[^}]*max-width:\s*var\(--page-max\)/)
  })
})
