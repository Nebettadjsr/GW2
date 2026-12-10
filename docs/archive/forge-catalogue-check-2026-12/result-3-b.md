# Batch 3, agent b

| page | data | page | one-line reason |
|---|---|---|---|
| Armored Scale#recipe1 | ok | ok | 5-12, mean 6.91; all matches |
| Recipe: Box of Giver's Gladiator Armor#recipe1 | ok | issue | P1 level-65 sibling differs (output, counts, chestplate) but both labels null; P5 FULL though nothing needs crafting |
| Marriner's Compass (Infused)#recipe1 | fixed | issue | UNKNOWN_QUANTITY wrong (stat-preserving, 1); input ring discontinued since 2013, page doesn't say |
| Snaff's Gyre (Infused)#recipe1 | fixed | issue | same as Marriner's Compass |
| Saffron Condensed Ley-Line Essence#recipe3 | ok | issue | P5 FULL expands Emerald essence into a circular Forge step (Emerald made from Saffron); Emerald has no source |
| Chattering Skull#recipe4 | ok | issue | Fine Salvage Kit no vendor (wiki 2s 88c / 252 karma) -> "?"; nominal 8 shown as unknown; full-charge requirement missing |
| Endless Mushroom Emperor Tonic#recipe1 | ok | issue | 3 account-bound tonics without source -> "?" |
| Attuned Plague Signet (Infused)#recipe1 | ok | issue | Agonized Essence no vendor (wiki INFUZ-5959, 24 silver) -> "?" |
| Ethereal Sea-Life Infusion#infusion table 1 row 3 | ok | issue | P1 8 stat siblings unlabeled; "(any)" infusion unpriced |
| Silver Ingot#recipe2 | ok | ok | 40-190, mean 86.34; refining ore is the certain route (noted) |
| Recipe: Satchel of Vigorous Student Armor (Master)#recipe1 (recheck) | ok | issue | P5 FULL though all ingredients are bought |
| Mistforged Glorious Hero's Pauldrons#recipe1 (recheck) | ok | issue | ascended -> legendary with identical name, tile lacks "(legendary)"; ascended input unpriced (wiki PvP vendor cost) |
| Chest of Legendary Shards#recipe6 (recheck) | ok | ok | labels tell shard; all priced |
| Recipe: Box of Carrion Barbaric Armor (Rare)#recipe1 (recheck) | ok | issue | P5 FULL though all ingredients are bought |
| Jormag Right Eye Infusion#infusion table 1 row 1 (recheck) | ok | issue | P1 stat siblings unlabeled; P2 "same ingredients" are separate infusions (category ingredient differs), not a split random |

Counts: data ok 13, fixed 2, recheck 0. Page ok 3, issue 12.

Requests: wiki 19 (10 recipe pages, 7 ingredient/sibling pages as wikitext, 2 prop=text for vendors: Fine Salvage Kit, Agonized Essence), all spaced at least 4 s. GW2 API 2 (one batch of 53 ids + one of 7 follow-up ids).

What made it hard:
- Vendor data sits only in SMW output (prop=text), so every vendor gap costs a heavy request. "contained in" for the Mushroom tonics was not resolved at all.
- The discontinued marker sits on the input ring's page, not on the recipe. You only see it by fetching the ingredient page.
- The infused rings list two output ids (37108/49396, 37113/49411). The API puts the "Infused" flag only on the second id, so which id the Forge gives is unclear.
- `sameIngredientsElsewhere` ignores categoryIngredients, so the infusion rows look like duplicates when they are not.
- The FULL layout is chosen for armor-box recipes with no craftable ingredient. The rule behind it is not visible from the served data.
