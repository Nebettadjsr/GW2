import { shallowRef } from 'vue'
import { mysticForgeApi } from '@/api/mysticForgeApi'

/** Item ids that occur in a Mystic Forge recipe / an ordinary crafting recipe; null until loaded (never hide by mistake). */
export const menuItemSets = shallowRef<{ forge: Set<number>; crafting: Set<number> } | null>(null)
let loading: Promise<void> | null = null

/** Loads the public sets once per session; a failure leaves them unknown (both entries shown) and the next open retries. */
export function ensureMenuItemSets(): Promise<void> {
  if (menuItemSets.value !== null) return Promise.resolve()
  loading ??= (mysticForgeApi.loadMenuItems?.() ?? Promise.reject(new Error('unsupported'))).then(
    sets => { menuItemSets.value = { forge: new Set(sets.forgeItemIds), crafting: new Set(sets.craftingItemIds) } },
    () => undefined
  ).finally(() => { loading = null })
  return loading
}

export function resetMenuItemSets(): void {
  menuItemSets.value = null
  loading = null
}
