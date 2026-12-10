# Forge catalogue hand check: pilot 2 (30 recipes, 3 agents × 10)

You verify Mystic Forge recipes **by reading the Guild Wars 2 wiki**, one recipe at a time. You compare the wiki with our catalogue and with what our local site serves. Do **not** trust the catalogue generator's rules. The point of this check is careful reading.

## Inputs (read-only)

- **Catalogue:** `C:\Users\Administrator\IdeaProjects\GW2\target\supervision\catalog-pilot\backend\src\main\resources\mystic-forge\catalog.json`, UTF-8. Always open it with `encoding='utf-8'`; apparent mojibake means you read it wrongly.
  - `recipes[]` is keyed by `page`. `forgeId` = the API's `-recipeId`.
  - `items{id}` holds name, icon, rarity, type and `acquisition[]` (`kind` VENDOR | CRAFTING | ACHIEVEMENT | OTHER; VENDOR has `cost[]` with coin or currency names and counts).
- **What the local site serves:** `pilot/local-recipes-2.json` (`recipes[]`, key `sourcePage`). Field meanings:
  - `outcome`: FIXED | EXPECTED (range with mean) | UNKNOWN_QUANTITY | RANDOM_ITEM | REFERENCE_RANDOM
  - `outputCount`: the fixed count, or the range minimum
  - `expectedMean`, `expectedMax`
  - `ingredientIds`: **the whole search tree, not the direct ingredients**. Do not report it as wrong.
  - `detailLayout`: COMPACT | COMPACT_WITH_STEP | FULL
  - `pathLabel`
- **Wiki:** only through the MediaWiki API, by **POST** to `https://wiki.guildwars2.com/api.php`; normal page GETs return 403. Example:

  `curl -s -X POST https://wiki.guildwars2.com/api.php -A gw2-catalogue-check --data-urlencode action=parse --data-urlencode page="Arcane Sliver" --data-urlencode prop=wikitext --data-urlencode format=json --data-urlencode formatversion=2`

  Send **at most one request every 3 seconds**, because three agents share the limit. Use the User-Agent `gw2-catalogue-check` and never include personal data.
- **GW2 API (public):** `https://api.guildwars2.com/v2/items?ids=...` for item facts, including `flags` such as `AccountBound` and `NoSell`.

## Per recipe, check and record

1. The wiki page and its current revision. Is it the same as the catalogue `revision`?
2. The output item (name and id).
3. **The output amount**, as one of these:
   - fixed n
   - a range min–max, with the wiki's stated average if any (quote it)
   - **stat-preserving**: the input's stats decide the output's stats. List every input→output id pair. One wiki recipe becomes one catalogue entry per pair.
   - a truly random item from a list (list the ids)
   - unknown (say why)
4. **Ingredients:** every item id and count, plus category ingredients with their count.
5. **For each ingredient without its own recipe:** how it is obtained per the wiki.
   - Trading Post tradeable? Use the API flags.
   - Vendors: name, and the cost with coin or currency. Say whether our catalogue `acquisition` has them.
   - Achievement or other.
   - **Flag** any ingredient whose catalogue acquisition is empty or a placeholder while the wiki names a vendor. Example: salvage kits sold by merchants.
6. **Discontinued:** does the wiki mark the output, or the recipe, as historical, discontinued or no longer obtainable? Quote the marker, for example `{{historical}}` or "no longer available".
7. **What the local site serves** for this page: outcome, outputCount, expectedMean/Max, categoryIngredients, possibleOutputs, detailLayout. Is anything "?" or unknown where the wiki has the number? Is an ingredient missing or extra?

## Verdicts

- `ok`: everything matches.
- `fixed`: you are certain from the wiki text. Quote the decisive wiki line, and give the **full** corrected catalogue recipe object(s). For stat pairs, give all of the entries, not just one.
- `recheck`: the wiki is unclear or contradictory, or you are not certain. Say exactly what is unclear.

## Output

Write `pilot/result-2-<letter>.json`: a list with one object per recipe:

`{"page", "verdict", "wikiRevision", "findings": [short strings], "correctedEntries": [...] | null, "acquisitionGaps": [{"itemId","name","wiki":"vendor X, 32 copper"}], "discontinued": null | "quote", "statVariants": null | [[inId,outId],...], "notes"}`

Also write `pilot/result-2-<letter>.md`: a table (page | verdict | one-line reason). At the end, give the wiki and API request counts and anything that made the work hard.

Edit no repository file. Write only into the `pilot/` folder. Do not start, stop or change any Docker container or server.
