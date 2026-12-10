# Batch 4, chunk 09

| page | data | page | one-line reason |
|---|---|---|---|
| Recipe: Satchel of Berserker's Noble Armor (Rare) (level 65)#recipe1 | ok | issue | P1 siblings differ in output item (two sheets, same name and icon: level 65 vs level 80 satchel), coat level (65 vs 80) and amounts (3/35/15 vs 4/47/19); labels null -> ' |
| Recipe: Satchel of Berserker's Noble Armor (Rare)#recipe1 | ok | issue | P1 siblings differ in output item (two sheets, same name and icon: level 65 vs level 80 satchel), coat level (65 vs 80) and amounts (3/35/15 vs 4/47/19); labels null -> ' |
| Endless Toy Ventari Tonic#recipe2 | ok | ok | known toy tonic (UNKNOWN_QUANTITY vs wiki fixed 1); Artificer 400 route |
| Recipe: Satchel of Rampager's Noble Armor (Rare) (level 65)#recipe1 | ok | issue | P1 siblings differ in output item (two sheets, same name and icon: level 65 vs level 80 satchel), coat level (65 vs 80) and amounts (3/35/15 vs 4/47/19); labels null -> ' |
| Recipe: Satchel of Rampager's Noble Armor (Rare)#recipe1 | ok | issue | P1 siblings differ in output item (two sheets, same name and icon: level 65 vs level 80 satchel), coat level (65 vs 80) and amounts (3/35/15 vs 4/47/19); labels null -> ' |
| Attuned Druid's Circle (Infused)#recipe1 | ok | ok | matches wiki, page fits |
| Attuned Druid's Circle (Infused)#recipe2 | ok | ok | matches wiki, page fits |
| Recipe: Box of Rejuvenating Splint Armor (level 45)#recipe1 | ok | issue | P1 siblings differ in output item (Fine vs Masterwork sheet, same name), coat rarity/level (Fine 45 vs Masterwork 50) and amounts; labels null -> 'Recipe N' do not tell i |
| Recipe: Box of Rejuvenating Splint Armor#recipe1 | ok | issue | P1 siblings differ in output item (Fine vs Masterwork sheet, same name), coat rarity/level (Fine 45 vs Masterwork 50) and amounts; labels null -> 'Recipe N' do not tell i |
| Bolt of Cotton#recipe2 | ok | ok | matches wiki, page fits |
| Attuned Forgotten Band (Infused)#recipe1 | ok | ok | matches wiki, page fits |
| Attuned Forgotten Band (Infused)#recipe2 | ok | ok | matches wiki, page fits |
| Pile of Radiant Dust#recipe1 | recheck | issue | D2 range 40-200 (wiki quantity=40, upper quantity=200); catalogue mean 120 is MIDPOINT, not a wiki number; comparable promotions average 86.34 |

Counts: 13 recipes in 8 units. Data: 12 ok, 1 recheck, 0 fixed. Page: 6 ok, 7 issue. (Ventari counted ok: known toy tonic.)

Requests: 16 wiki (11 unit pages, 1 retry after a 503, 3 ingredient pages, 1 prop=text vendor table for Agonized Essence) - all spaced 4+ s; 1 GW2 API.

Hard: sheets and coats share names across levels/rarities, so only ids plus API levels tell the paths apart. Acquisition gaps: Agonized Essence (vendor INFUZ-5959, 24 silver, mastery-gated) and the three mists essences (fractal drops, no catalogue acquisition).
