import { inject, type InjectionKey } from 'vue'
import type { ForgeItem, ForgeRecipeRow } from '@/api/types'
import { forgeItemName } from './forgeItemName'

/** Names an ingredient line; the Forge screen provides the one that tells a same-name ingredient apart from the output. */
export type ForgeIngredientNamer = (item: { itemId: number | null; name: string | null; rarity?: string | null }) => string
export const FORGE_INGREDIENT_NAMER: InjectionKey<ForgeIngredientNamer> = Symbol('forgeIngredientNamer')

/** The injected namer, or the plain item name where no Forge screen provides one. */
export function useForgeIngredientName(): ForgeIngredientNamer {
  return inject(FORGE_INGREDIENT_NAMER, (item) => forgeItemName(item.name))
}

/** The page title's trailing "(…)", the distinguishing suffix of a catalogue page ("Ring (Infused)"); recipe fragments and subpages of the source page are ignored. */
function pageSuffix(sourcePage: string | null | undefined): string | null {
  const title = sourcePage?.split(/[#/]/)[0]
  return title?.match(/\(([^()]+)\)\s*$/)?.[1] ?? null
}

/**
 * An ingredient whose name equals the output's name shows its rarity in parentheses; with equal rarities
 * it shows the suffix of the catalogue page that makes this ingredient, else the line stays unchanged.
 * The same item id (the output itself) always stays unchanged.
 */
export function forgeIngredientNamer(output: ForgeItem | null, rows: readonly ForgeRecipeRow[]): ForgeIngredientNamer {
  return (item) => {
    const name = forgeItemName(item.name)
    if (output === null || item.itemId === output.itemId || item.name === null || item.name !== output.name) return name
    if (item.rarity && item.rarity !== output.rarity) return `${name} (${item.rarity})`
    const suffix = pageSuffix(rows.find(row => row.outputItemId === item.itemId)?.sourcePage)
    return suffix ? `${name} (${suffix})` : name
  }
}
