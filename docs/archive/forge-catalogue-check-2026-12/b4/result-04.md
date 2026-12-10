# Batch 4, chunk 04 (8 units, 19 recipes)

| page | data | page | one-line reason |
|---|---|---|---|
| Primordus Right Eye Infusion#infusion table 1 row 1..8 (8 rows) | ok | issue | all 8 stat rows match wiki + API stats; P1 labels null ("Recipe N") hide stat; the creation recipe (Pristine Dragon's Right Eye + 250 Ecto + 50 Destroyer Lodestone + Amalgamated Draconic Lodestone) is missing from the catalogue, so the page only offers re-stats of an infusion you already own |
| Elder Wood Log#recipe1 | ok | ok | 40-200, mean 86.34 (wiki) |
| Attuned Dunkoro's Treasure (Infused)#recipe1 | ok | ok | matches (wiki flags it as an "educated guess"); gap: Agonized Essence vendor INFUZ-5959, 24 silver |
| Attuned Dunkoro's Treasure (Infused)#recipe2 | ok | ok | matches; Mists essences are material storage -> COMPACT_WITH_STEP fits |
| Endless Toy Golem Tonic#recipe2 | ok | ok | known toy-tonic case; Artificer 400 sheet is a certain non-Forge route |
| Destroyer Fragment#recipe1 | ok | ok | matches, 1 each |
| Destroyer Fragment#recipe2 | ok | ok | matches, 4 each |
| Recipe: Satchel of Carrion Masquerade Armor (Rare)#recipe1 | ok | issue | P1 two identical-named sheets, labels null; needs level 65 coat, coat shown without level |
| Recipe: Satchel of Carrion Masquerade Armor (Rare) (level 65)#recipe1 | ok | issue | same; needs level 80 coat despite "(level 65)" title |
| Pile of Shimmering Dust#recipe1 | recheck | issue | mean 120 is a MIDPOINT; wiki has no dust average (18.51 fine-tier figure impossible for 40-200); 86.34 fits the shape |
| Claw of the Khan-Ur#recipe1 | ok | ok | matches; label "Gift of Maguuma Mastery" |
| Claw of the Khan-Ur#recipe2 | ok | ok | matches; label "Gift of Desert Mastery" |

Counts: 19 recipes in 8 units. Data: 18 ok, 1 recheck, 0 fixed. Page: 9 ok, 10 issue.

Proposed labels: Primordus rows "Concentration · 150 Leaf Fossil", "Condition Damage · 25 Powerful Venom Sac", "Expertise · 150 Barbed Thorn", "Healing Power · 25 Elaborate Totem", "Power · 25 Vial of Powerful Blood", "Precision · 25 Vicious Claw", "Toughness · 25 Armored Scale", "Vitality · 25 Ancient Bone"; satchels "Level 65 coat · ..." / "Level 80 coat · ..."; Dunkoro "Attune · 1 Dunkoro's Treasure (Infused)" / "Infuse · 1 Attuned Dunkoro's Treasure"; Destroyer "1 each · Bottle of Elonian Wine" / "4 each · Mystic Binding Agent"; Claw "Maguuma · ..." / "Desert · ...".

Acquisition gaps: Agonized Essence (73381) - INFUZ-5959, Mistlock Observatory, 24 silver coin.

Requests: 16 wiki (9 recipe pages, 4 ingredient pages, Material Promotion twice because the first got a 503, 1 prop=text vendor table), all at least 4 s apart. GW2 API 1 (one batched items call).

Hard: the Primordus page has a creation recipe without an item id next to an 8-row stat table, and only the table reached the catalogue. The dust average needs judgement, because the wiki's fine-material figure contradicts the recipe's own range.
