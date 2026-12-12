/**
 * App screenshots for the "How to use this app" tab, captured from a real account on a local stack
 * (compressed WebP, a 960px variant for wide pictures). A position without a picture would show a
 * reserved, labelled frame of the planned size, so adding a new position never moves the layout.
 */
import materialsMenu from './images/howto-materials-menu.webp?no-inline'
import profitOwnMaterials from './images/howto-profit-own-materials.webp?no-inline'
import profitOwnMaterials960 from './images/howto-profit-own-materials-960.webp?no-inline'
import setAside from './images/howto-materials-set-aside.webp?no-inline'
import setAside960 from './images/howto-materials-set-aside-960.webp?no-inline'
import excludeHover from './images/howto-profit-exclude-hover.webp?no-inline'
import profitCalculation from './images/howto-profit-calculation.webp?no-inline'
import profitList from './images/howto-profit-list.webp?no-inline'
import profitList960 from './images/howto-profit-list-960.webp?no-inline'

export type HowToScreenshotId = 'profit-calculation' | 'profit-list' | 'materials-menu' | 'profit-own-materials' | 'materials-set-aside' | 'profit-exclude-hover'

export interface HowToScreenshot {
  src: string
  srcset?: string
  width: number
  height: number
  alt: string
}

/** What each picture shows and its size; used for the reserved frame while a picture is missing. */
export const howToShotPlans: Record<HowToScreenshotId, { what: string; width: number; height: number }> = {
  'profit-calculation': { what: 'Crafting Profit Calculation box of a Celestial Pearl Rod, Allow buying up to 10 gold', width: 624, height: 690 },
  'profit-list': { what: 'Crafting Profit list sorted by Profit', width: 1489, height: 1239 },
  'materials-menu': { what: 'Right-click menu on a Materials stack with Set aside… and Open Crafting Profit', width: 652, height: 371 },
  'profit-own-materials': { what: 'Crafting Profit opened from Materials: the search holds the material, Use own materials on, Allow buying off', width: 1425, height: 851 },
  'materials-set-aside': { what: 'Materials with T6 and clovers, coins, ecto & obsidian set aside, 250 Crystalline Dust set aside and the right-click menu on Potent Venom Sac', width: 1200, height: 933 },
  'profit-exclude-hover': { what: 'Crafting Profit checkboxes with Exclude set-aside items ticked and its (i) open', width: 403, height: 185 }
}

export const howToScreenshots: Partial<Record<HowToScreenshotId, HowToScreenshot>> = {
  'profit-calculation': { src: profitCalculation, width: 624, height: 690, alt: 'Crafting Profit Calculation box of a Celestial Pearl Rod: average instant sell, 4 craftable, total sell value, own and bought materials, profit before and after the 15% TP fees' },
  'profit-list': { src: profitList, srcset: `${profitList960} 960w, ${profitList} 1489w`, width: 1489, height: 1239, alt: 'Crafting Profit list sorted by Profit, with disciplines, craftable crafts, materials, sell value, profit and ROI per recipe' },
  'materials-menu': { src: materialsMenu, width: 652, height: 371, alt: 'Right-click menu on a Materials stack with Set aside… and Open Crafting Profit' },
  'profit-own-materials': { src: profitOwnMaterials, srcset: `${profitOwnMaterials960} 960w, ${profitOwnMaterials} 1425w`, width: 1425, height: 851, alt: 'Crafting Profit opened from Materials: the search holds the material, Use own materials on, Allow buying off' },
  'materials-set-aside': { src: setAside, srcset: `${setAside960} 960w, ${setAside} 1200w`, width: 1200, height: 933, alt: 'Materials: T6 materials and clovers, coins, ecto and obsidian set aside, 250 Pile of Crystalline Dust set aside, the right-click menu on Potent Venom Sac with Set aside selected, and the list of set-aside items on the right' },
  'profit-exclude-hover': { src: excludeHover, width: 403, height: 185, alt: 'Crafting Profit: Exclude set-aside items ticked, its (i) shows 12 items set aside and a link to Materials' }
}
