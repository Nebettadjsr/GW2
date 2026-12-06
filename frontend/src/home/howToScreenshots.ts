/**
 * App screenshots for the "How to use this app" tab, captured from a real account on a local stack
 * (compressed WebP, a 960px variant for wide pictures). A position without a picture would show a
 * reserved, labelled frame of the planned size, so adding a new position never moves the layout.
 */
import materialsMenu from './images/howto-materials-menu.webp?no-inline'
import profitOwnMaterials from './images/howto-profit-own-materials.webp?no-inline'
import profitOwnMaterials960 from './images/howto-profit-own-materials-960.webp?no-inline'
import ectoResult from './images/howto-ecto-result.webp?no-inline'
import ectoResult960 from './images/howto-ecto-result-960.webp?no-inline'
import discoveryList from './images/howto-discovery-list.webp?no-inline'
import discoveryList960 from './images/howto-discovery-list-960.webp?no-inline'
import forgeBoxes from './images/howto-forge-boxes.webp?no-inline'
import forgeBoxes960 from './images/howto-forge-boxes-960.webp?no-inline'
import forgeSteps from './images/howto-forge-steps.webp?no-inline'
import forgeSteps960 from './images/howto-forge-steps-960.webp?no-inline'
import setAside from './images/howto-materials-set-aside.webp?no-inline'
import setAside960 from './images/howto-materials-set-aside-960.webp?no-inline'
import excludeHover from './images/howto-profit-exclude-hover.webp?no-inline'
import profitSettings from './images/howto-profit-settings.webp?no-inline'
import goldNow from './images/howto-profit-gold-now.webp?no-inline'
import goldNow960 from './images/howto-profit-gold-now-960.webp?no-inline'
import expertOff from './images/howto-profit-expert-off.webp?no-inline'
import expertOff960 from './images/howto-profit-expert-off-960.webp?no-inline'
import expertOn from './images/howto-profit-expert-on.webp?no-inline'
import expertOn960 from './images/howto-profit-expert-on-960.webp?no-inline'

export type HowToScreenshotId = 'materials-menu' | 'profit-own-materials' | 'ecto-result' | 'discovery-list' | 'profit-gold-now' | 'profit-expert-off' | 'profit-expert-on' | 'profit-settings' | 'forge-boxes' | 'forge-steps' | 'materials-set-aside' | 'profit-exclude-hover'

export interface HowToScreenshot {
  src: string
  srcset?: string
  width: number
  height: number
  alt: string
}

/** What each picture shows and its size; used for the reserved frame while a picture is missing. */
export const howToShotPlans: Record<HowToScreenshotId, { what: string; width: number; height: number }> = {
  'materials-menu': { what: 'Right-click menu on a Materials stack with Set aside… and Open Crafting Profit', width: 652, height: 371 },
  'profit-own-materials': { what: 'Crafting Profit opened from Materials: the search holds the material, Use own materials on, Allow buying off', width: 1425, height: 851 },
  'ecto-result': { what: 'Ecto Salvage: salvage kits, Ecto and Dust prices, the result with Cost per 1,000 Luck, and the next Magic Find steps', width: 1425, height: 1150 },
  'discovery-list': { what: 'Crafting Discovery for one character and discipline with the list of discoverable recipes', width: 1425, height: 716 },
  'profit-gold-now': { what: 'Crafting Profit with default settings, sorted by Profit, top recipe open', width: 1425, height: 546 },
  'profit-expert-off': { what: 'Crafting Profit, Noble Boots, Expert mode off', width: 1425, height: 856 },
  'profit-expert-on': { what: 'Crafting Profit, Noble Boots, Expert mode on', width: 1425, height: 960 },
  'profit-settings': { what: 'Crafting Profit calculation settings', width: 691, height: 282 },
  'forge-boxes': { what: 'Mystic Forge project The Predator: costs, using from your account, shopping', width: 1425, height: 625 },
  'forge-steps': { what: 'Mystic Forge project The Predator: full material list with progress and the first crafting steps', width: 1425, height: 516 },
  'materials-set-aside': { what: 'Materials with T6 and clovers, coins, ecto & obsidian set aside, 250 Crystalline Dust set aside and the right-click menu on Potent Venom Sac', width: 1200, height: 933 },
  'profit-exclude-hover': { what: 'Crafting Profit checkboxes with Exclude set-aside items ticked and its (i) open', width: 403, height: 185 }
}

export const howToScreenshots: Partial<Record<HowToScreenshotId, HowToScreenshot>> = {
  'materials-menu': { src: materialsMenu, width: 652, height: 371, alt: 'Right-click menu on a Materials stack with Set aside… and Open Crafting Profit' },
  'profit-own-materials': { src: profitOwnMaterials, srcset: `${profitOwnMaterials960} 960w, ${profitOwnMaterials} 1425w`, width: 1425, height: 851, alt: 'Crafting Profit opened from Materials: the search holds the material, Use own materials on, Allow buying off' },
  'ecto-result': { src: ectoResult, srcset: `${ectoResult960} 960w, ${ectoResult} 1425w`, width: 1425, height: 1150, alt: 'Ecto Salvage: salvage kits, Ecto and Dust prices, the result with Cost per 1,000 Luck, and the next Magic Find steps' },
  'discovery-list': { src: discoveryList, srcset: `${discoveryList960} 960w, ${discoveryList} 1425w`, width: 1425, height: 716, alt: 'Crafting Discovery for one character and discipline with the list of discoverable recipes' },
  'profit-gold-now': { src: goldNow, srcset: `${goldNow960} 960w, ${goldNow} 1425w`, width: 1425, height: 546, alt: 'Crafting Profit with default settings, sorted by Profit, the top recipe opened with its calculation' },
  'profit-expert-off': { src: expertOff, srcset: `${expertOff960} 960w, ${expertOff} 1425w`, width: 1425, height: 856, alt: 'Crafting Profit searched for noble boots with Expert mode off: few profitable recipes' },
  'profit-expert-on': { src: expertOn, srcset: `${expertOn960} 960w, ${expertOn} 1425w`, width: 1425, height: 960, alt: 'Crafting Profit searched for noble boots with Expert mode on: more profitable recipes and the materials to sell' },
  'profit-settings': { src: profitSettings, width: 691, height: 282, alt: 'Crafting Profit calculation settings: Use own materials, Allow buying and Max buy' },
  'forge-boxes': { src: forgeBoxes, srcset: `${forgeBoxes960} 960w, ${forgeBoxes} 1425w`, width: 1425, height: 625, alt: 'Mystic Forge project The Predator: costs and comparison, materials used from your account and the shopping list' },
  'forge-steps': { src: forgeSteps, srcset: `${forgeSteps960} 960w, ${forgeSteps} 1425w`, width: 1425, height: 516, alt: 'Mystic Forge project The Predator: full material list with green progress bars and percentages, and the first crafting steps' },
  'materials-set-aside': { src: setAside, srcset: `${setAside960} 960w, ${setAside} 1200w`, width: 1200, height: 933, alt: 'Materials: T6 materials and clovers, coins, ecto and obsidian set aside, 250 Pile of Crystalline Dust set aside, the right-click menu on Potent Venom Sac with Set aside selected, and the list of set-aside items on the right' },
  'profit-exclude-hover': { src: excludeHover, width: 403, height: 185, alt: 'Crafting Profit: Exclude set-aside items ticked, its (i) shows 12 items set aside and a link to Materials' }
}
