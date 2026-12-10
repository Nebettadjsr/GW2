# Batch 4, chunk 07

| page | data | page | one-line reason |
|---|---|---|---|
| Recipe: Satchel of Giver's Noble Armor (level 65)#recipe1 | ok | issue | P1 siblings differ in output item (sheet 39457 teaches the level-65 satchel, 39458 the level-80 one; same name and icon), coat level (38275 L65 vs 38274 L80) an |
| Recipe: Satchel of Giver's Noble Armor#recipe1 | ok | issue | P1 siblings differ in output item (sheet 39457 teaches the level-65 satchel, 39458 the level-80 one; same name and icon), coat level (38275 L65 vs 38274 L80) an |
| Liquid Aurillium Infusion#infusion table 1 row 5 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 1 row 6 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 1 row 4 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 1 row 7 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 1 row 8 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 1 row 2 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 1 row 1 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 1 row 3 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 5 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 6 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 4 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 7 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 8 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 2 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 1 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Liquid Aurillium Infusion#infusion table 2 row 3 | ok | issue | P1 one dropdown of 16 paths: 8 create paths (differ only in the +9 Agony Infusion = output stat) and 8 stat-change paths (differ in the 25/150 material = output |
| Synergetic Tempered Spinal Blades (Infused)#recipe1 | ok | ok | matches wiki, page fits |
| Synergetic Tempered Spinal Blades (Infused)#recipe2 | ok | issue | P5 FULL, but only one Forge step (Tempered Spinal Blades (Infused)) -> variant C gives COMPACT_WITH_STEP |
| Synergetic Tempered Spinal Blades (Infused)#recipe3 | ok | ok | matches wiki, page fits |
| Pile of Filthy Essence#recipe1 | ok | ok | matches wiki, page fits |
| Pile of Filthy Essence#recipe2 | ok | ok | matches wiki, page fits |
| Tonic of Icebrood Corruption#recipe1 | ok | ok | matches wiki, page fits |
| Tonic of Icebrood Corruption#recipe2 | ok | ok | matches wiki, page fits |
| Claw#recipe1 | ok | ok | matches wiki, page fits |
| Sharur#recipe1 | ok | ok | matches wiki, page fits |
| Sharur#recipe2 | ok | ok | matches wiki, page fits |
| Empowered Boneskinner's Totem#recipe1 | ok | ok | matches wiki, page fits |
| Empowered Boneskinner's Totem#recipe2 | ok | ok | matches wiki, page fits |

Counts: 30 recipes in 8 units. Data: 30 ok, 0 recheck, 0 fixed. Page: 11 ok, 19 issue.

Requests: 12 wiki (9 recipe pages, 3 ingredient pages), 2 GW2 API.

Hard: the Liquid Aurillium unit puts 16 paths (8 create, 8 stat change) in one dropdown; the stat-change labels leave out the infusion itself, and sameIngredientsElsewhere flags the generic stat-change set used by 20 other infusions because it ignores the category ingredient.
