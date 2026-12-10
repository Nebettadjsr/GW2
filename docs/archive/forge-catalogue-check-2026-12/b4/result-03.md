# Batch 4, chunk 03: 8 units, 28 recipes

| page | data | page | one-line reason |
|---|---|---|---|
| Attuned Circle of Light (Infused)#recipe1 | ok | issue | P5: COMPACT, but the identical Bagh Nakh recipe is COMPACT_WITH_STEP (the infused ring has a Forge recipe). P8: wiki says "status = discontinued", the page does not |
| Attuned Circle of Light (Infused)#recipe2 | ok | issue | P8: discontinued is not shown |
| Ballista Blueprint#recipe1 | ok | ok | 600 matches the wiki; the Ballista Blueprint input has no origin (gap: Guild Commendation, Laurel and WvW vendors) |
| Ballista Blueprint#recipe2 | ok | ok | 200 matches the wiki; same gap |
| Vicious Claw#recipe1 | ok | ok | 5-12, mean 6.91 (wiki); COMPACT fits |
| Mystic Infusion (8 rows) | ok | issue | All 8 stat ids are right. P1: the labels read "Recipe N" and do not show the stat; the dropdown is not in stat order |
| Bloodstone Infusion (8 rows) | ok | issue | Same as Mystic Infusion. P2: the shared ingredient set is not a split random recipe, because each row needs the infusion itself |
| Recipe: Satchel of Vigorous Noble Armor (Rare) (level 35)#recipe1 | ok | issue | P1/P4: one tile mixes the level 35 sheet and the level 50 sheet |
| Recipe: Satchel of Vigorous Noble Armor (Rare)#recipe1 | ok | issue | Same; it needs a "(level 50)" suffix or its own tile |
| Mini Dolyak Calf#recipe1-3 | ok | ok | Each label already names its wool item |
| Attuned Bagh Nakh (Infused)#recipe1 | ok | ok | COMPACT_WITH_STEP fits; gap: Agonized Essence |
| Attuned Bagh Nakh (Infused)#recipe2 | ok | ok | Fits |

Counts: data 28 ok / 0 fixed / 0 recheck; page 6 ok / 22 issue.

Acquisition gaps:
- Agonized Essence (73381): sold by INFUZ-5959 for 24 silver; needs Agony Channeler.
- Ballista Blueprint (42003): sold by many vendors for Guild Commendations, Laurels or WvW currencies.

Requests: wiki 13 (11 wikitext, 2 vendor tables), GW2 API 1.

What made the work hard:
- The wiki "Sold by" tables only show the currency as an image alt text, so the vendor rows needed extra parsing.
- The catalogue link for Vigorous Noble Coat leads to a wiki page that does not exist; only level-suffixed pages are real.
