# Batch 4, chunk 08

| page | data | page | one-line reason |
|---|---|---|---|
| Static Tempered Spinal Blades (Infused)#recipe1 | ok | ok | matches wiki, page fits |
| Static Tempered Spinal Blades (Infused)#recipe2 | ok | ok | matches wiki, page fits |
| Static Tempered Spinal Blades (Infused)#recipe3 | ok | ok | matches wiki, page fits |
| Recipe: Satchel of Hunter's Noble Armor (Rare) (level 35)#recipe1 | ok | issue | P1 siblings differ in output item (sheet 10185 vs 10201, same name and icon) and in coat level (35 vs 50); labels null -> 'Recipe N' do not tell this |
| Recipe: Satchel of Hunter's Noble Armor (Rare)#recipe1 | ok | issue | P1 siblings differ in output item (sheet 10201 vs 10185, same name and icon) and in coat level (50 vs 35); labels null -> 'Recipe N' do not tell this |
| Recipe: Box of Assassin's Gladiator Armor (Rare) (level 65)#recipe1 | ok | issue | P1 siblings differ in output item (sheet 10130 vs 10140, same name and icon) and in coat level (65 vs 80); labels null -> 'Recipe N' do not tell this |
| Recipe: Box of Assassin's Gladiator Armor (Rare)#recipe1 | ok | issue | P1 siblings differ in output item (sheet 10140 vs 10130, same name and icon) and in coat level (80 vs 65); labels null -> 'Recipe N' do not tell this |
| Recipe: Satchel of Strong Noble Armor (Rare) (level 35)#recipe1 | ok | issue | P1 siblings differ in output item (sheet 10187 vs 10203, same name and icon) and in coat level (35 vs 50); labels null -> 'Recipe N' do not tell this |
| Recipe: Satchel of Strong Noble Armor (Rare)#recipe1 | ok | issue | P1 siblings differ in output item (sheet 10203 vs 10187, same name and icon) and in coat level (50 vs 35); labels null -> 'Recipe N' do not tell this |
| Fang#recipe1 | ok | ok | matches wiki, page fits |
| Hardened Leather Section#recipe1 | ok | ok | matches wiki, page fits |
| Siege Golem Blueprint#recipe1 | ok | ok | matches wiki, page fits |
| Siege Golem Blueprint#recipe2 | ok | ok | matches wiki, page fits |
| Jormag Left Eye Infusion#infusion table 1 row 5 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |
| Jormag Left Eye Infusion#infusion table 1 row 1 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |
| Jormag Left Eye Infusion#infusion table 1 row 8 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |
| Jormag Left Eye Infusion#infusion table 1 row 4 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |
| Jormag Left Eye Infusion#infusion table 1 row 2 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |
| Jormag Left Eye Infusion#infusion table 1 row 7 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |
| Jormag Left Eye Infusion#infusion table 1 row 3 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |
| Jormag Left Eye Infusion#infusion table 1 row 6 | ok | issue | P1 8 siblings differ in output stat and in the stat ingredient; labels null -> 'Recipe N' do not tell which stat comes out |

Counts: 21 recipes in 8 units. Data: 21 ok, 0 recheck, 0 fixed. Page: 7 ok, 14 issue.

Most important: Jormag Left Eye Infusion's base recipe (Pristine Dragon's Left Eye + 250 Glob of Ectoplasm + 50 Corrupted Lodestone + 1 Amalgamated Draconic Lodestone) is missing from the catalogue; only the 8 stat-change rows are there. Also: the 6 recipe-sheet pages are FULL with no Forge-made ingredient (variant C -> COMPACT).

Acquisition gap: Siege Golem Blueprint (21259) has no acquisition; wiki: guild storage, chests, sold by Caster and guild vendors.

Requests: 12 wiki (11 wikitext recipe pages, 1 prop=text vendor table for Siege Golem Blueprint), 1 GW2 API.

Hard: the vendor table text loses the currency icons, so the Siege Golem Blueprint costs could not be read; infusion rows only make sense with the wiki item-id/stat table side by side.
