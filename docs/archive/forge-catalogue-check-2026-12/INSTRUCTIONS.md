# Forge catalogue hand check: pilot 1 (10 recipes)

You verify Mystic Forge recipes **by reading the Guild Wars 2 wiki**, one recipe at a time. Compare the wiki with our catalogue and with what our site serves. Do **not** use or trust the catalogue generator's rules; the point of this check is to replace them with careful reading.

## Inputs (read-only)
- Catalogue: `C:\Users\Administrator\IdeaProjects\GW2\backend\src\main\resources\mystic-forge\catalog.json` (`recipes[]`, keyed by `page`; `items{}` by id).
- What production serves: `pilot/prod-recipes.json` in this folder (`recipes[]`; key `sourcePage`).
- Wiki: ONLY the MediaWiki API by **POST** to `https://wiki.guildwars2.com/api.php` (normal page GETs return 403). Example: `curl -s -X POST https://wiki.guildwars2.com/api.php --data-urlencode action=parse --data-urlencode page="Arcane Sliver" --data-urlencode prop=wikitext --data-urlencode format=json --data-urlencode formatversion=2`. Send at most 1 request per second. Use a generic User-Agent (`gw2-catalogue-check`), and never include personal data.
- GW2 API (public, no key) for item facts: `https://api.guildwars2.com/v2/items?ids=...`.

## Recipes (page keys)
1. Arcane Sliver#recipe1
2. Arcane Orb#recipe1
3. Plastic Fangs#recipe1
4. Nougat Center#recipe1
5. Platinum Ore#recipe1
6. Prototype Fractal Capacitor (Ascended)#recipe1
7. Antonina#recipe1
8. Healing 9 Agony Infusion#recipe1
9. King Toad's Greatsword Skin#recipe1
10. Blade Shard#recipe1

## Per recipe, check
1. Does the recipe still exist on the wiki? Record the page and the current revision. Is it the same revision as `revision` in the catalogue?
2. The output item: name and id.
3. The output amount: fixed n; a range min–max (with the wiki's stated average if any, and where the average comes from); a random item from a list (list the ids); or truly unknown (say why).
4. Ingredients: every item id and count. Category ingredients (for example "any 3 charms") with their count.
5. Item facts of the output: name, icon, rarity, type (from the API; for items the API lacks, from the wiki).
6. For each ingredient with no recipe of its own: how it is obtained per the wiki (achievement, vendor with cost, crafting, other).
7. What production serves (`prod-recipes.json`): outcome, outputCount, expectedMean/Max, ingredientIds, categoryIngredients, possibleOutputs. Is anything shown as unknown or "?" where the wiki has the number? Are any ingredients missing or extra?

## Output
Write `pilot/result-1.json`: a list with one object per recipe:
`{"page", "verdict": "ok" | "fixed" | "recheck", "wikiRevision", "findings": [short strings], "correctedEntry": <the full corrected catalogue recipe object, only when verdict is fixed>, "notes"}`.
- `fixed`: you are certain from the wiki text. Quote the decisive wiki line in `findings`.
- `recheck`: the wiki is unclear or contradictory, or you are not certain. Say exactly what is unclear.
Also write `pilot/result-1.md`: a short table (page | verdict | one-line reason). At the end of it, record how many wiki and API requests you made and anything that made the work hard.

Edit no repository file. Write only into the `pilot/` folder.
