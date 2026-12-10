# Batch 4, chunk 24

| page | data | page | one-line reason |
|---|---|---|---|
| Corrupted Fragment#recipe1 | ok | ok | matches wiki, page fits |
| Corrupted Fragment#recipe2 | ok | ok | matches wiki, page fits |
| Crystal Fragment#recipe1 | ok | ok | matches wiki, page fits |
| Crystal Fragment#recipe2 | ok | ok | matches wiki, page fits |
| Tome of the Rubicon#recipe1 | ok | ok | matches wiki, page fits |
| Tome of the Rubicon#recipe2 | ok | ok | matches; Pile of Bloodstone Dust has no origin (acquisition gap) |
| Prototype Fractal Capacitor (Ascended)#recipe1 | fixed | issue | stats kept: only Soldier pair present, 3 pairs missing; wiki link opens exotic page; label null |
| Prototype Fractal Capacitor (Ascended)#recipe2 | fixed | issue | stat-preserving recipe stored as RANDOM_ITEM (Soldier in -> Berserker id as output); wiki link opens exotic page |
| Cured Hardened Leather Square#recipe2 | ok | ok | matches wiki, page fits |
| Vial of Thin Blood#recipe1 | ok | ok | matches wiki, page fits |
| Bone#recipe1 | ok | ok | matches wiki, page fits |
| Small Claw#recipe1 | ok | ok | matches wiki, page fits |
| Mini Steamrider#recipe1 | fixed | issue | known Steam minis random recipe (not re-reported) |
| Attuned Defender's Woven Band (Infused)#recipe1 | ok | ok | matches wiki, page fits |
| Attuned Defender's Woven Band (Infused)#recipe2 | ok | ok | matches wiki, page fits |

Counts: 15 recipes in 10 units. Data: 12 ok, 3 fixed (1 of them the known Steam minis), 0 recheck. Page: 12 ok, 3 issue.

Requests: 12 wiki (10 unit pages, exotic Prototype Fractal Capacitor for variant ids, Pile of Bloodstone Dust), 1 GW2 API.

Hard: the capacitor's stat pairs need the exotic page's variant table, because the catalogue lists only the Soldier exotic as ingredient.
