/** The name shown for a forge item: "?" while the catalogue has no (or an empty) name, never a made-up "Item 123". */
export function forgeItemName(name: string | null | undefined): string {
  return name ? name : '?'
}
