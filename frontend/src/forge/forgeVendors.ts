import type { ForgeAcquisition, ForgeRecipePart } from '@/api/types'

const COINS = new Set(['Copper coin', 'Silver coin', 'Gold coin'])

/** The VENDOR entries of an acquisition list, in the backend's order. */
export function vendorEntries(entries: ForgeAcquisition[]): ForgeAcquisition[] {
  return entries.filter(entry => entry.kind === 'VENDOR')
}

/** The entry whose cost is shown: the first coin-only one (the backend prices that one), else the first. */
export function costVendor(vendors: ForgeAcquisition[]): ForgeAcquisition | undefined {
  return vendors.find(v => v.cost.length > 0 && v.cost.every(c => COINS.has(c.name))) ?? vendors[0]
}

/** itemId → VENDOR entries of every leaf in the recipe tree that has any. */
export function vendorEntriesByItem(tree: ForgeRecipePart | null | undefined): Map<number, ForgeAcquisition[]> {
  const result = new Map<number, ForgeAcquisition[]>()
  function visit(part: ForgeRecipePart): void {
    const vendors = vendorEntries(part.acquisition ?? [])
    if (vendors.length && !result.has(part.item.itemId)) result.set(part.item.itemId, vendors)
    part.children.forEach(visit)
  }
  if (tree) visit(tree)
  return result
}
