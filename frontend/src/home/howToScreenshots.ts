/**
 * App screenshots for the "How to use this app" tab. A position without an entry shows a
 * reserved, labelled frame in this draft so the layout can be judged before the pictures exist.
 */
export type HowToScreenshotId =
  | 'profit-quick-gold' | 'profit-detail'
  | 'materials-menu' | 'profit-own-materials'
  | 'forge-search' | 'forge-project'
  | 'bank-protect' | 'profit-respect'
  | 'ecto-result' | 'ecto-luck'
  | 'discovery-list'

export interface HowToScreenshot {
  src: string
  srcset?: string
  width: number
  height: number
  alt: string
}

/** What each picture must show; the placeholder text and the capture script use the same words. */
export const howToShotPlans: Record<HowToScreenshotId, { what: string; width: number; height: number }> = {
  'profit-quick-gold': { what: 'Crafting Profit: Use own materials off, Allow buying on, Max buy set, table sorted by Total profit', width: 1400, height: 700 },
  'profit-detail': { what: 'Crafting Profit: the selected recipe with its shopping list and crafting steps', width: 1400, height: 800 },
  'materials-menu': { what: 'Materials: right-click menu on a full stack with “Open Crafting Profit”', width: 900, height: 500 },
  'profit-own-materials': { what: 'Crafting Profit: Use own materials on, Allow buying off, the search filled with one material', width: 1400, height: 700 },
  'forge-search': { what: 'Mystic Forge: the recipe list searched for a legendary or a gift', width: 1400, height: 650 },
  'forge-project': { what: 'Mystic Forge: an open project with Use own materials = Yes and the progress bars', width: 1400, height: 900 },
  'bank-protect': { what: 'Bank: protected stacks with the yellow frame and a “Keep 250” note', width: 1000, height: 450 },
  'profit-respect': { what: 'Crafting Profit: “Respect excluded items/ mats” switched on with its (i) list', width: 900, height: 420 },
  'ecto-result': { what: 'Ecto Salvage: kit table and the Effective cost / Cost per 1,000 Luck result', width: 1400, height: 800 },
  'ecto-luck': { what: 'Ecto Salvage: Your Luck & Magic Find with the next +1% and +5% rows', width: 700, height: 500 },
  'discovery-list': { what: 'Crafting Discovery: one character and discipline selected, the list of discoverable recipes', width: 1400, height: 700 }
}

// Filled as the app screenshots are captured (compressed WebP in ./images/howto-*.webp).
export const howToScreenshots: Partial<Record<HowToScreenshotId, HowToScreenshot>> = {}
