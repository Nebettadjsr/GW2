import type { DiscoveryScopeRequest, SelectorOptions } from '@/api/types'
import type { ScopeParts } from './scopeOptions'

/**
 * Crafting Discovery's character/discipline selector, built from selector facts alone
 * (`DOMAIN_SPEC.md` 2.2.2).
 *
 * Discovery is individual-character only (`DOMAIN_SPEC.md` 2.2): there is no All entry,
 * no generic-discipline entry and no default scope, because the route has none to fall back on. Each
 * entry carries the rating the backend reported for that character's discipline — never a rating
 * invented here, and never one carried over from another entry — because that value drives the
 * backend's `recipe.minRating <= rating` filter.
 *
 * Nothing here applies an eligibility rule. `characterOptions` is the service's own list in the
 * repository's own order; the `active` flag it also reports is only carried for display (dimming), never
 * used to narrow what the backend offered.
 */
export interface DiscoveryScopeOption {
  /** Stable identity of this entry, used as the `<select>` value and to re-find it after a reload. */
  id: string
  label: string
  /** The facts the shared selector lays out as columns. */
  parts: ScopeParts
  request: DiscoveryScopeRequest
}

/** One entry per synced character discipline, in the order the selector route reported them. */
export function buildDiscoveryScopeOptions(options: SelectorOptions): DiscoveryScopeOption[] {
  return options.characterOptions.map((option) => ({
    id: discoveryScopeOptionId(option.discipline, option.rating, option.characterName),
    // The same wording Crafting Profit's character entries use, so one character discipline is named
    // the same way everywhere in the application.
    label: `${option.discipline} lvl ${option.rating} — ${option.characterName}`,
    parts: { discipline: option.discipline, rating: option.rating, characterName: option.characterName, active: option.active },
    request: {
      discipline: option.discipline,
      characterName: option.characterName,
      rating: option.rating
    }
  }))
}

export function discoveryScopeOptionId(
  discipline: string,
  rating: number,
  characterName: string
): string {
  return `${discipline}|${rating}|${characterName}`
}
