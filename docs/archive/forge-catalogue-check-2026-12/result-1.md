# Forge catalogue hand check: pilot 1

All 10 wiki revisions are the same as the catalogue `revision`. Every ingredient id and count matches the wiki.

| page | verdict | reason |
|---|---|---|
| Arcane Sliver#recipe1 | fixed | The wiki says `quantity = 11`, a fixed amount. The catalogue and production say UNKNOWN_QUANTITY. The item is discontinued. |
| Arcane Orb#recipe1 | ok | Fixed 11, and the ingredients match. The item is discontinued. |
| Plastic Fangs#recipe1 | fixed | The Crude kit recipe gives a fixed 2. The wiki says only "kits above Basic … may produce a random quantity". The catalogue and production say UNKNOWN_QUANTITY. |
| Nougat Center#recipe1 | fixed | Same as Plastic Fangs: a fixed 2, not unknown. |
| Platinum Ore#recipe1 | fixed | The mean should be 86.34 (wiki Material Promotion, "tiers 1-4"), not the midpoint 110. Production also serves **no ingredients** (ingredientIds is empty). |
| Prototype Fractal Capacitor (Ascended)#recipe1 | fixed | The output is not random. "The item retains the attribute bonuses" of the capacitor you put in. The catalogue also pairs the Soldier input (37050) with the Berserker output (37029). 3 more input/output pairs need their own entries. |
| Antonina#recipe1 | ok | Matches the wiki, including "Ascended scepter" ×1. |
| Healing 9 Agony Infusion#recipe1 | ok | Matches the wiki (Mighty +9 input). The page has 7 recipe variants. |
| King Toad's Greatsword Skin#recipe1 | ok | Matches the wiki. The ingredients come from Super Adventure Box, which is seasonal. |
| Blade Shard#recipe1 | recheck | The wiki says "10, upper 16 (small chance of 50)" but gives no average. Production shows unknown even though the range is known. We need to decide how to show it. |

Cross-cutting observations:
- Production `ingredientIds` often lists the whole ingredient tree (sub-ingredients too), not only the direct ingredients. For Platinum Ore it is empty.
- Production `pathLabel` shows a broken × sign (mojibake).

Requests: 40 wiki API requests (all POST, about 1.2 s apart) and 1 GW2 API request.

What made the work hard:
- `{{Sold by}}` and similar templates are queries that only show up in the rendered HTML. Vendor costs needed `prop=text` and HTML stripping.
- The catalogue page key differs from the wiki title in two cases:
  - "Healing 9 Agony Infusion" is shown on the wiki as "Healing +9 …".
  - "Prototype Fractal Capacitor (Ascended)" is a different page from the exotic one.
- The promotion average is only on a separate page, and it is pooled across tiers.
