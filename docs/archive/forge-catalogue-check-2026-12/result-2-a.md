# Forge catalogue hand check: pilot 2, agent a

All 9 catalogue revisions match the current wiki revisions. The Mystic Clover reference is pinned to 3201851; the wiki is now at 3223046, but the diff between them is empty. Every ingredient id and count matches the wiki.

| page | verdict | reason |
|---|---|---|
| Intricate Totem#recipe1 | ok | 7 to 40, mean 18.51 matches Material Promotion ("tiers 1-4 ... 18.51"). |
| Mini Holographic Colossus#recipe1 | ok | Fixed 1, the 4 minis match, and they come from Dragon Coffers. |
| Gift of Recollector of Memories#recipe1 | ok | Matches. The Bearkin memories are from achievements but the catalogue says OTHER (minor). |
| Recipe: Feast of Seaweed Salad#recipe1 | ok | Recipe matches. Acquisition gap: Mystic Coin vendors are missing. |
| Charm of Brilliance#recipe1 | ok | Random 1 of 3 charms from any 3 charms + Philosopher's Stone, as served. |
| Mystic Clover | recheck | Facts match the wiki. Locally both references serve empty ingredientIds/ingredientNames. The pinned revision is old but the text is unchanged. |
| Recipe: Major Rune of the Mad King#recipe2 | fixed | Wiki: "randomly creates 1 out of 12 possible recipe items", quantity 1. Should be RANDOM_ITEM with 12 outputs, not UNKNOWN_QUANTITY. There are 6 duplicate catalogue entries and 6 output ids are missing from items. |
| Chattering Skull#recipe7 | ok | The wiki gives 45 but says kits above Basic "may produce a random quantity", so UNKNOWN_QUANTITY 45 is right. |
| Endless Toy Soldier Tonic#recipe2 | fixed | The 4-tonic combination gives Gift Dolyak, Toymaker's, or the fifth tonic. Should be RANDOM_ITEM [38119, 38121, 38115]. Duplicate: Gift Dolyak#recipe2. 38115 is missing from items. |
| Gift of Aurene's Horn#recipe1 | ok | Recipe matches. Acquisition gap: Mystic Runestone is 1 gold from Mystic Forge vendors. |

## Acquisition gaps
- Mystic Coin 19976: the catalogue says OTHER. The wiki lists Manfred Njallson (10 Magnetite Shard), Super Adventure Box Weekly Trader (5 Bauble Bubble) and Wizard's Vault.
- Mystic Runestone 79418: the catalogue says OTHER. The wiki lists 1 gold coin from Miyani, Mystic Forge Attendant and Mystic Forge Keeper (or 1 Icy Runestone; all need Scholar of Secrets), and 1 gold from 4 heart vendors.

## Request counts
- Wiki API: 26 POST requests (10 recipe pages, 15 supporting pages including 1 retry after a 503, 1 revision compare), at least 3 s apart.
- GW2 API: 2 requests.

## What made it hard
- The catalogue does not show random-output recipes that are spread across several pages (Mad King/Night recipe sheets, toy tonics). They appear as separate UNKNOWN_QUANTITY entries with the same ingredients. You only find the true outcome by reading the sibling pages.
- `{{Sold by}}` is a semantic query, so wikitext shows nothing. Vendor checks need rendered HTML (prop=text), and those pages are 100 to 800 KB.
- Mystic Clover is not in catalog.json; it is hard-coded in ForgeReferenceRecipes.java.
