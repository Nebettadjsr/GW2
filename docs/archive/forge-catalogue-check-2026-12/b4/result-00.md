# Batch 4, chunk 00

| page | data | page | one-line reason |
|---|---|---|---|
| Mithril Ingot#recipe2 | ok | ok | matches wiki, page fits |
| Mithril Ingot#recipe3 | ok | ok | matches wiki, page fits |
| Recipe: Satchel of Hearty Noble Armor (Rare) (level 50)#recipe1 | ok | issue | P1 siblings differ in output item (two different recipe sheets with the same name and icon) and in the coat level; labels are null -> 'Recipe N', so a player ca |
| Recipe: Satchel of Hearty Noble Armor (Rare)#recipe1 | ok | issue | P1 siblings differ in output item (two different recipe sheets with the same name and icon) and in the coat level; labels are null -> 'Recipe N', so a player ca |
| Quiver of Swift Flight#recipe1 | ok | issue | P5 COMPACT but Vial of Condensed Mists Essence is account bound and made in the Forge -> under variant C this needs COMPACT_WITH_STEP |
| Quiver of Swift Flight#recipe2 | ok | ok | matches wiki, page fits |
| Empowered Boneskinner's Spine#recipe1 | ok | issue | P5 FULL, but only one Forge step (Boneskinner's Spine; lodestone TP-tradeable, Gift of Bones crafted/vendor) -> variant C should give COMPACT_WITH_STEP |
| Empowered Boneskinner's Spine#recipe2 | ok | ok | matches wiki, page fits |
| Large Claw#recipe1 | ok | ok | matches wiki, page fits |
| Triforge Pendant#recipe1 | ok | issue | P1 siblings differ in output item (exotic 23095 vs ascended 39341), same name; labels null -> 'Recipe N' do not say exotic/ascended |
| Triforge Pendant (ascended)#recipe1 | ok | issue | P8 the ingredient 'Triforge Pendant' has the same name as the output; without 'exotic' a player reads it as a circular recipe |
| Recipe: Satchel of Valkyrie Noble Armor (Rare) (level 65)#recipe1 | ok | issue | P1 siblings differ in output item (two different recipe sheets with the same name and icon) and in the coat level; labels are null -> 'Recipe N', so a player ca |
| Recipe: Satchel of Valkyrie Noble Armor (Rare)#recipe1 | ok | issue | P1 siblings differ in output item (two different recipe sheets with the same name and icon) and in the coat level; labels are null -> 'Recipe N', so a player ca |
| Recipe: Satchel of Cleric's Noble Armor (Rare)#recipe1 | recheck | issue | wiki coat ids look swapped vs sheet level; P1 siblings differ in output item (two different recipe sheets with the same name and icon) and in the coat level; la |
| Recipe: Satchel of Cleric's Noble Armor (Rare) (level 65)#recipe1 | recheck | issue | wiki coat ids look swapped vs sheet level; P1 siblings differ in output item (two different recipe sheets with the same name and icon) and in the coat level; la |

Counts: 15 recipes in 8 units. Data: 13 ok, 2 recheck, 0 fixed. Page: 5 ok, 10 issue.

Requests: 15 wiki (12 recipe pages, 2 ingredient pages, 1 prop=text vendor table), 1 GW2 API.

Hard: the satchel sheets and their coats share names across levels, so the only way to tell the paths apart is item ids plus API levels. The Cleric's pair on the wiki pairs the coat levels the other way round from Hearty and Valkyrie, which cannot be settled from the wiki alone.
