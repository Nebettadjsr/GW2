# Hand check batch 3, agent a

| page | data | page | one-line reason |
|---|---|---|---|
| Sharp Claw#recipe1 | ok | ok | 7-40, mean 18.51 (wiki fine tiers 1-4); all inputs match |
| Vial of Powerful Blood#recipe1 | ok | ok | 5-12, mean 6.91 (wiki fine tier 5); all inputs match |
| Recipe: Feast of Spinach Burgers#recipe1 | ok | ok | fixed 1, inputs match, step layout fits |
| Vital 9 Agony Infusion#recipe4 | ok | issue | data right; dropdown label "Resilient +9 Agony Infusion" reads like an output; FULL tree is circular; vendor INFUZ-5959 not shown |
| Amalgamated Gemstone/Recipes#recipe5 | fixed | issue | wiki "1 or 5 (rare chance)", catalogue fixed 1; ecto siblings "10 or 25" wrongly as midpoint 17.5; two same-name tiles |
| Pile of Luminous Dust#recipe1 | ok | issue | midpoint "~120" shown; wiki gives 86.34 for the same 40-200 range in common promotion, so 120 likely overstates |
| Package of Rhand Blessed Plant Food#recipe1 | ok | issue | Water of Rhand and Pile of Bloodstone Dust show no origin; wiki names both |
| Vial of Thick Blood#recipe1 | ok | ok | 7-40, mean 18.51; inputs match |
| War Commendation#recipe1 | ok | ok | fixed 1, inputs match, FULL fits (Gift of Warfare tree) |
| Bolt of Gossamer#recipe2 | ok | ok | 10-40, mean 18.92; refinement route noted (item certain, amount random) |
| Mini Holographic Colossus#recipe1 (recheck) | ok | ok | COMPACT fits; unpriced minis have no buyable source |
| Gift of Recollector of Memories#recipe1 (recheck) | ok | ok | step layout fits |
| Recipe: Feast of Seaweed Salad#recipe1 (recheck) | ok | issue | FULL while the look-alike Spinach Burgers feast sheet is COMPACT_WITH_STEP |
| Gift of Aurene's Horn#recipe1 (recheck) | ok | issue | 100 Mystic Runestone origin is a placeholder (wiki: 1 gold vendors) |
| Sabetha's Assaulter Crucible (Infused)#recipe1 (recheck) | ok | ok | COMPACT fits by rule; inputs and certain output clear |

Counts: data ok 14, fixed 1, recheck 0; page ok 8, issue 7.

Requests: wiki 16 (10 recipe pages, Vital 9 Agony Infusion, Water of Rhand, a missed title "Material promotion", Mystic Forge/Material Promotion, Vital +9 vendor text, Pile of Bloodstone Dust), all at least 4 s apart. GW2 API 1 (one batched items call).

What made it hard:
- Amalgamated Gemstone/Recipes is a generic template page ("mix and match"), so the catalogue's 25 one-gem entries are examples, not the real rule; the discrete yield (1 or 5, 10 or 25) has no field in the catalogue.
- Dust promotion has no wiki average; the only comparable figure (86.34) is for common materials, and the fine-materials average (18.51) is listed above the dust table although it cannot apply to 40-200.
- Vendor tables are SMW and come out garbled in prop=text (Vital +9 vendor cost not readable exactly).
- Layout comes from catalogue depth (variant B), so two look-alike feast sheets get different layouts because of their Chef sub-recipes.
