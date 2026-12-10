# Batch 4, chunk 05

| page | data | page | one-line reason |
|---|---|---|---|
| Book of Secrets#recipe1 | ok | ok | matches wiki, page fits |
| Book of Secrets#recipe2 | ok | ok | matches wiki, page fits |
| Endless Quiver#recipe1 | ok | ok | matches wiki, page fits |
| Endless Quiver#recipe2 | ok | ok | matches wiki, page fits |
| Mote of Darkness#infusion table 1 row 1 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Mote of Darkness#infusion table 1 row 2 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Mote of Darkness#infusion table 1 row 3 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Mote of Darkness#infusion table 1 row 4 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Mote of Darkness#infusion table 1 row 5 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Mote of Darkness#infusion table 1 row 6 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Mote of Darkness#infusion table 1 row 7 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Mote of Darkness#infusion table 1 row 8 | ok | issue | P1 8 siblings differ only in output stat and the stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Gold Ore#recipe1 | ok | ok | matches wiki, page fits |
| Large Fang#recipe1 | ok | ok | matches wiki, page fits |
| Attuned Nadijeh's Dynastic Signet (Infused)#recipe1 | ok | ok | matches wiki, page fits |
| Attuned Nadijeh's Dynastic Signet (Infused)#recipe2 | ok | ok | matches wiki, page fits |
| Emerald Condensed Ley-Line Essence#recipe1 | ok | issue | P5 FULL does not fit: the only Forge-made ingredient is Azure essence, whose Forge recipe is a colour-swap cycle (it is made from Emerald); under vari |
| Emerald Condensed Ley-Line Essence#recipe2 | ok | issue | P5 FULL does not fit: the only Forge-made ingredient is Crimson essence, whose Forge recipe is a colour-swap cycle (it is made from Emerald); under va |
| Emerald Condensed Ley-Line Essence#recipe3 | ok | issue | P5 FULL does not fit: the only Forge-made ingredient is Saffron essence, whose Forge recipe is a colour-swap cycle (it is made from Emerald); under va |
| Frost Legion Infusion#recipe1 | ok | issue | P5 COMPACT_WITH_STEP: under variant C two ingredients have Forge steps (Tonic of Icebrood Corruption and Amalgamated Draconic Lodestone, unless the lo |
| Frost Legion Infusion#infusion table 1 row 1 | ok | issue | P1 pathLabel lists ingredients but not the stat; same output (Concentration) as recipe1 |
| Frost Legion Infusion#infusion table 1 row 2 | ok | issue | P1 stat-change siblings differ only in output stat and stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Frost Legion Infusion#infusion table 1 row 3 | ok | issue | P1 stat-change siblings differ only in output stat and stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Frost Legion Infusion#infusion table 1 row 4 | ok | issue | P1 stat-change siblings differ only in output stat and stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Frost Legion Infusion#infusion table 1 row 5 | ok | issue | P1 stat-change siblings differ only in output stat and stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Frost Legion Infusion#infusion table 1 row 6 | ok | issue | P1 stat-change siblings differ only in output stat and stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Frost Legion Infusion#infusion table 1 row 7 | ok | issue | P1 stat-change siblings differ only in output stat and stat material; pathLabel null -> 'Recipe N' does not tell the stat |
| Frost Legion Infusion#infusion table 1 row 8 | ok | issue | P1 stat-change siblings differ only in output stat and stat material; pathLabel null -> 'Recipe N' does not tell the stat |

Counts: 28 recipes in 8 units. Data: 28 ok, 0 recheck, 0 fixed. Page: 8 ok, 20 issue.

Requests: 11 wiki (8 unit pages, 3 ingredient pages), 1 GW2 API.

Hard: the infusion units hold 8-9 recipes that differ only in stat; the stat is only visible via API attributes. Frost Legion's wiki intro says the Forge gives Power while the recipe box and API say Concentration. Whether Amalgamated Draconic Lodestone counts as basic (TP-tradeable, Forge-made, not material storage) decides FULL vs COMPACT_WITH_STEP for Frost Legion recipe1.
