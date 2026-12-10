| page | data | page | reason |
|---|---|---|---|
| Recipe: Satchel of Vigorous Outlaw Armor#recipe1 | ok | issue | FULL layout for 4 bought items; coat origin placeholder |
| Recipe: Satchel of Valkyrie Feathered Armor (Master)#recipe1 | ok | issue | same as above |
| Queen Bee Infusion#infusion table 1 row 6 | ok | issue | dropdown labels hide stat and first-craft vs stat-swap; Preserved Queen Bee category '?' |
| Recipe: Superior Rune of the Mad King#recipe1 | fixed | issue | 1 of 12 random recipe sheets split into 6 entries; UNKNOWN_QUANTITY '?' though qty is 1 |
| Gift of Chuka and Champawat#recipe1 | ok | issue | Gift of Family origin missing (achievement + vendor) |
| Mini Sesame Shiba Inu#recipe1 | ok | issue | non-vendor rows (Skirmish Chest, Black Lion Statuette) in vendor lists |
| The Anomaly#recipe1 | ok | ok | matches wiki, page fine |
| Recipe: Satchel of Berserker's Rascal Armor (Master)#recipe1 | ok | issue | FULL layout for 4 bought items; coat origin placeholder |
| Attuned Ring of Red Death (Infused)#recipe2 | ok | ok | matches; 'From ...' labels clear |
| Large Bone#recipe1 | ok | ok | 7-40, avg 18.51 matches |
| Poem on Short Bows#recipe1 | ok | ok | fine |
| Possession Infusion#infusion table 1 row 6 | ok | issue | 8 unlabeled stat-swap siblings; any-infusion ingredient '?' |
| Jotun Infusion#infusion table 1 row 5 | ok | issue | same as Possession |
| Transcendence#recipe1 | ok | ok | fine |
| Crystal Lodestone#recipe2 | ok | ok | fine |

Counts: data ok 14, fixed 1, recheck 0; page ok 6, issue 9.

Requests: wiki 22 (21 wikitext, 1 prop=text for Icy Runestone vendor; 3 were missing pages: the armor coats), GW2 API 1.

What made it hard: the satchel coats have no wiki page under their API names (wiki resolves them by game id), so their origin rests on API flags only; vendor costs in prop=text are images, so amounts could not be read as text; the Halloween random recipe is spread over 4 wiki pages x 3 discipline ids; dropdown problems only show when all siblings are viewed together.
