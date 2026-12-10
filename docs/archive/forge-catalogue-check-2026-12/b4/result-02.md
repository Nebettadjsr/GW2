# Batch 4 chunk 02 results

| page | data | page | one-line reason |
|---|---|---|---|
| Attuned Cirque of Arah (Infused)#recipe1 | ok | issue | P5: COMPACT vs identical Kole unit COMPACT_WITH_STEP (sub-recipe Cirque of Arah (Infused) is UNKNOWN_QUANTITY) |
| Attuned Cirque of Arah (Infused)#recipe2 | ok | ok | FIXED 1; 1 Attuned Cirque of Arah, 1 Shard, 3 Glob, 5 Vial of Mists Essence = wiki |
| Nyr Hrammr#recipe1 | ok | issue | P1: 3 recipes differ only in helm weight, same label; weight irrelevant per wiki |
| Nyr Hrammr#recipe2 | ok | issue | P1: 3 recipes differ only in helm weight, same label; weight irrelevant per wiki |
| Nyr Hrammr#recipe3 | ok | issue | P1: 3 recipes differ only in helm weight, same label; weight irrelevant per wiki |
| Nyr Hrammr#recipe4 | fixed | issue | Missing 4 mix-and-match combos (wiki); P1 helm-weight siblings indistinguishable |
| Bowyer's Delight#recipe1 | ok | ok | FIXED 1; 1 Vial, 240 Philosopher's Stone, 50 Glob of Ectoplasm, 250 Vicious Fang = wiki |
| Bowyer's Delight#recipe2 | ok | ok | FIXED 1; 250 Pile of Bloodstone Dust, 240 Philosopher's Stone, 50 Ecto, 250 Vicious Fang = wiki |
| Ghostly Infusion#infusion table 1 row 4 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Ghostly Infusion#infusion table 1 row 8 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Ghostly Infusion#infusion table 1 row 5 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Ghostly Infusion#infusion table 1 row 6 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Ghostly Infusion#infusion table 1 row 2 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Ghostly Infusion#infusion table 1 row 7 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Ghostly Infusion#infusion table 1 row 3 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Ghostly Infusion#infusion table 1 row 1 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 6 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 8 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 7 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 5 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 4 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 2 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 1 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Phospholuminescent Infusion#infusion table 1 row 3 | ok | issue | P1: no label, stat not shown; P6: category ingredient price |
| Corrupted Shard#recipe1 | ok | ok | FIXED 1; 2 Corrupted Fragment, 1 Bottle of Elonian Wine, 1 Pile of Luminous Dust, 1 Mystic Crystal = wiki (Promotion) |
| Corrupted Shard#recipe2 | ok | ok | FIXED 3 (wiki 'quantity = 3'); 6 Corrupted Fragment, 1 Mystic Binding Agent, 1 Luminous Dust, 1 Mystic Crystal = wiki |
| Attuned Kole's Tormented Eye (Infused)#recipe1 | ok | ok | FIXED 1; 1 Kole's Tormented Eye (Infused), 1 Agonized Essence, 1 +1 Agony Infusion, 1 Philosopher's Stone = wiki |
| Attuned Kole's Tormented Eye (Infused)#recipe2 | ok | ok | FIXED 1; 1 Attuned Kole's Tormented Eye, 1 Shard, 3 Glob, 5 Vial = wiki |
| Shield Generator Blueprint#recipe1 | ok | ok | FIXED 600 (wiki 'quantity = 600'); 1 Shield Generator Blueprint + 3 Pile of Recycled Siege Equipment = wiki (three separate ingredient slots) |
| Shield Generator Blueprint#recipe2 | ok | ok | FIXED 200 (wiki 'quantity = 200'); 3 Shield Generator Blueprint + 1 Pile = wiki |

Counts: 30 recipes; data {'ok': 29, 'fixed': 1}; page {'issue': 21, 'ok': 9}.
Requests: wiki 15 (8 unit pages + 7 ingredient pages, >=4 s apart), GW2 API 1.

Hard parts: Nyr Hrammr's mix-and-match note is prose, not a recipe template, so the catalogue missed 4 combos; the infusion stat rows are correct data but unlabeled on the page; the Cirque/Kole layout mismatch comes from a sub-recipe outside this chunk.
