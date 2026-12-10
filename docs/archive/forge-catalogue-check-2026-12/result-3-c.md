# Batch 3, agent c

| page | data | page | one-line reason |
|---|---|---|---|
| Amalgamated Gemstone/Recipes#recipe35 | fixed | issue | Wiki "10 or 25 (rare chance)"; catalogue mean 17.5 (MIDPOINT) is wrong. Second tile for the same item in another category; mix-and-match of stacks not shown |
| Amalgamated Gemstone/Recipes#recipe16 | fixed | issue | Wiki "1 or 5 (rare chance)"; catalogue plain fixed 1. Same two-tile and mix-and-match problem |
| Conflux#recipe2 | ok | issue | Many account-bound leaves without origin (Certificates, Spirit Energy, Gift of Battle, Clover...); sibling recipe3 needs a no-longer-obtainable ring and does not say so |
| Small Venom Sac#recipe1 | ok | ok | 7-40, mean 18.51 matches Material Promotion "tiers 1-4" |
| Orichalcum Ore#recipe1 | ok | ok | 10-40, mean 18.92 matches "Promotion of tier 5" |
| Selachimorpha Container#recipe1 | ok | issue | Agaleus has no origin (wiki: Agaleus Container); Obsidian Shard vendors missing |
| Rusttooth#recipe1 | ok | ok | Matches; all leaves priced |
| Gold Fractal Harpoon#recipe1 | ok | issue | Fractal Harpoon (account bound) has no origin; wiki: Fractal Weapon Crate (choice) |
| Heavy Bone#recipe1 | ok | ok | 7-40, mean 18.51 matches |
| Celestial Infusion (Red)#infusion table 1 row 6 | ok | issue | Stat is never named: dropdown "Recipe N", in and out both "Celestial Infusion (Red)"; "(any)" input shows "?" |
| Gift of the Homesteader#recipe1 (recheck) | - | issue | 38 Mystic Clover and Refined Homestead materials without origin |
| Attuned Lunaria, Circle of the Moon (Infused)#recipe1 (recheck) | - | issue | Agonized Essence still OTHER; Master's Salvage Kit missing its karma vendors (5,600 karma) |
| Perfected Envoy Pants#recipe1 (recheck) | - | issue | Mystic Clover without origin |
| Gift of Mighty Prosperity#recipe1 (recheck) | - | issue | Mystic Clover and Hydrocatalytic Reagent without origin |
| Triumphant Hero's Raiment#recipe1 (recheck) | - | issue | Ascended input and legendary output have the same name; many WvW leaves without origin |

P7 confirmed: ingredientIdsEmpty is true for the EXPECTED rows (recipe35, Small Venom Sac, Orichalcum Ore, Heavy Bone) and false for every FIXED row.

## Requests

- Wiki: 19 (10 parse wikitext, 1 revisions query, 1 missing-title miss, 1 x 503 plus 1 retry, 3 prop=text for acquisition and vendors, 2 extra parses for Agaleus and Fractal Harpoon). All spaced 4 s or more.
- GW2 API: 3 item calls.

## What made the work hard

- The Amalgamated Gemstone recipe blocks have no amount for the single recipes. The amount is only in the generic table and the section heading ("output of 1 ..., and rarely 5").
- To check origins on the FULL pages I had to walk the catalogue tree. Most gaps are account-bound leaves several levels down (WvW certificates, Mystic Clover). Those leaves do not show up when you look only at the recipe's direct ingredients.
- The material-promotion averages are on "Mystic Forge/Material Promotion", not on the item page, and that page's title is case-sensitive.
- Vendor and "contained in" data are SMW queries, so they needed prop=text. Currency icons are lost when the HTML is stripped, so the Obsidian Shard currencies stay unknown.
