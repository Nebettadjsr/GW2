# Hand check batch 4, chunk 01 (8 units, 10 recipes)

| page | data | page | one-line reason |
|---|---|---|---|
| Vial of Blood#recipe1 | ok | ok | 7-40, mean 18.51 (fine tiers 1-4); inputs match |
| Smooth Scale#recipe1 | ok | ok | 7-40, mean 18.51; inputs match |
| Wool Scrap#recipe1 | ok | ok | 40-200, mean 86.34 (common tiers 1-4); inputs match |
| Thick Leather Section#recipe1 | ok | ok | 40-200, mean 86.34 (tier 4 promotion); inputs match |
| Soft Wood Plank#recipe2 | ok | ok | 40-193 as the wiki states, mean 86.34; refinement route exists |
| Orichalcum Ingot#recipe2 | ok | ok | 10-40, mean 18.92 (tier 5); refinement route exists |
| Recipe: Satchel of Rejuvenating Masquerade Armor (Rare) (level 35)#recipe1 | ok | issue | dropdown can't tell the two sheets apart; coat shown without level (needs level 35) |
| Recipe: Satchel of Rejuvenating Masquerade Armor (Rare)#recipe1 | ok | issue | same; needs the level 50 coat |
| Recipe: Satchel of Carrion Noble Armor (Rare) (level 65)#recipe1 | ok | issue | same; needs the level 65 coat |
| Recipe: Satchel of Carrion Noble Armor (Rare)#recipe1 | ok | issue | same; needs the level 80 coat |

Counts: data ok 10, fixed 0, recheck 0; page ok 6, issue 4. Acquisition gaps: none new (Mystic Coin, Jute Scrap, coats are OTHER placeholders but TP-tradeable).

Proposed labels: "Level 35 · Rejuvenating Masquerade Raiments (level 35)" / "Level 50 · ... (level 50)"; "Level 65 · Carrion Noble Coat (level 65)" / "Level 80 · ... (level 80)". Single-recipe promotions: "Promotion · 250 <lower tier>".

Requests: wiki 13 (10 recipe pages, Mystic Forge/Material Promotion, 2 coat titles that do not exist as pages), all at least 4 s apart. GW2 API 1 (one batched items call).

What made it hard:
- The satchel sheets come in pairs with identical names; only the input coat's level (from the API, not the wiki text) tells them apart, and the untitled page's satchel level is only inferable.
- Variant C caution: promotion inputs (Thin Blood, Scale, Rugged Leather, Mithril Ingot) have their own Forge promotion recipes in the catalogue; if variant C counts those as steps, these simple pages would wrongly lose COMPACT.
