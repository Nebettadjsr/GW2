/**
 * App screenshots for the "How to use this app" tab, captured from a real account on a local stack
 * (compressed WebP, a 960px variant for wide pictures). A position without a picture would show a
 * reserved, labelled frame of the planned size, so adding a new position never moves the layout.
 */
import profitQuickGold from './images/howto-profit-quick-gold.webp?no-inline'
import profitQuickGold960 from './images/howto-profit-quick-gold-960.webp?no-inline'
import profitDetail from './images/howto-profit-detail.webp?no-inline'
import profitDetail960 from './images/howto-profit-detail-960.webp?no-inline'
import materialsMenu from './images/howto-materials-menu.webp?no-inline'
import profitOwnMaterials from './images/howto-profit-own-materials.webp?no-inline'
import profitOwnMaterials960 from './images/howto-profit-own-materials-960.webp?no-inline'
import forgeSearch from './images/howto-forge-search.webp?no-inline'
import forgeSearch960 from './images/howto-forge-search-960.webp?no-inline'
import forgeProject from './images/howto-forge-project.webp?no-inline'
import forgeProject960 from './images/howto-forge-project-960.webp?no-inline'
import bankProtect from './images/howto-bank-protect.webp?no-inline'
import profitRespect from './images/howto-profit-respect.webp?no-inline'
import ectoResult from './images/howto-ecto-result.webp?no-inline'
import ectoResult960 from './images/howto-ecto-result-960.webp?no-inline'
import discoveryList from './images/howto-discovery-list.webp?no-inline'
import discoveryList960 from './images/howto-discovery-list-960.webp?no-inline'

export type HowToScreenshotId = 'profit-quick-gold' | 'profit-detail' | 'materials-menu' | 'profit-own-materials' | 'forge-search' | 'forge-project' | 'bank-protect' | 'profit-respect' | 'ecto-result' | 'discovery-list'

export interface HowToScreenshot {
  src: string
  srcset?: string
  width: number
  height: number
  alt: string
}

/** What each picture shows and its size; used for the reserved frame while a picture is missing. */
export const howToShotPlans: Record<HowToScreenshotId, { what: string; width: number; height: number }> = {
  'profit-quick-gold': { what: 'Crafting Profit with Use own materials off, Allow buying on and Max buy 50 gold, sorted by Total profit', width: 1425, height: 720 },
  'profit-detail': { what: 'Crafting Profit with the top recipe selected: calculation, Trading Post prices and crafting resolution', width: 1425, height: 820 },
  'materials-menu': { what: 'Right-click menu on a Materials stack with Reserve quantity and Open Crafting Profit', width: 700, height: 340 },
  'profit-own-materials': { what: 'Crafting Profit opened from Materials: the search holds the material, Use own materials on, Allow buying off', width: 1425, height: 640 },
  'forge-search': { what: 'Mystic Forge searched for Gift of Battle, listing the legendaries that need it', width: 1425, height: 560 },
  'forge-project': { what: 'Mystic Forge project for the legendary Bolt with Use own materials set to Yes', width: 1425, height: 1115 },
  'bank-protect': { what: 'Bank tab with protected stacks and their keep notes', width: 980, height: 420 },
  'profit-respect': { what: 'Crafting Profit with Respect excluded items switched on and its saved selection info', width: 900, height: 420 },
  'ecto-result': { what: 'Ecto Salvage: salvage kits, Ecto and Dust prices, the result with Cost per 1,000 Luck, and the next Magic Find steps', width: 1425, height: 1150 },
  'discovery-list': { what: 'Crafting Discovery for one character and discipline with the list of discoverable recipes', width: 1425, height: 720 }
}

export const howToScreenshots: Partial<Record<HowToScreenshotId, HowToScreenshot>> = {
  'profit-quick-gold': { src: profitQuickGold, srcset: `${profitQuickGold960} 960w, ${profitQuickGold} 1425w`, width: 1425, height: 720, alt: 'Crafting Profit with Use own materials off, Allow buying on and Max buy 50 gold, sorted by Total profit' },
  'profit-detail': { src: profitDetail, srcset: `${profitDetail960} 960w, ${profitDetail} 1425w`, width: 1425, height: 820, alt: 'Crafting Profit with the top recipe selected: calculation, Trading Post prices and crafting resolution' },
  'materials-menu': { src: materialsMenu, width: 700, height: 340, alt: 'Right-click menu on a Materials stack with Reserve quantity and Open Crafting Profit' },
  'profit-own-materials': { src: profitOwnMaterials, srcset: `${profitOwnMaterials960} 960w, ${profitOwnMaterials} 1425w`, width: 1425, height: 640, alt: 'Crafting Profit opened from Materials: the search holds the material, Use own materials on, Allow buying off' },
  'forge-search': { src: forgeSearch, srcset: `${forgeSearch960} 960w, ${forgeSearch} 1425w`, width: 1425, height: 560, alt: 'Mystic Forge searched for Gift of Battle, listing the legendaries that need it' },
  'forge-project': { src: forgeProject, srcset: `${forgeProject960} 960w, ${forgeProject} 1425w`, width: 1425, height: 1115, alt: 'Mystic Forge project for the legendary Bolt with Use own materials set to Yes' },
  'bank-protect': { src: bankProtect, width: 980, height: 420, alt: 'Bank tab with protected stacks and their keep notes' },
  'profit-respect': { src: profitRespect, width: 900, height: 420, alt: 'Crafting Profit with Respect excluded items switched on and its saved selection info' },
  'ecto-result': { src: ectoResult, srcset: `${ectoResult960} 960w, ${ectoResult} 1425w`, width: 1425, height: 1150, alt: 'Ecto Salvage: salvage kits, Ecto and Dust prices, the result with Cost per 1,000 Luck, and the next Magic Find steps' },
  'discovery-list': { src: discoveryList, srcset: `${discoveryList960} 960w, ${discoveryList} 1425w`, width: 1425, height: 720, alt: 'Crafting Discovery for one character and discipline with the list of discoverable recipes' }
}
