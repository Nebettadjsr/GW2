# Forge catalogue hand check: batch 3 (4 agents × 10 new + 5 rechecks)

You check Mystic Forge recipes by reading the Guild Wars 2 wiki, and you judge **what a player sees on our page**.

The owner reviewed batches 1 and 2 and found problems that the earlier checks had passed as "ok". In those checks each recipe was compared with the wiki on its own. Nobody asked whether the page makes sense to a player. **This batch fixes that.** A recipe whose data matches the wiki but whose page misleads a player is **not ok**.

## Inputs (read-only)

- **Your picks:** `pilot/picks-3-<letter>.json`.
  - `newRecipes` (10): do the full check.
  - `recheckRecipes` (5): their data was already checked against the wiki in batch 2. Do only the **page checks P1-P8** below. Fetch a wiki page only if a page check needs it.
  - Each entry carries a precomputed context:
    - `served`: what our local site serves
    - `dropdownSiblings`: the other recipes in the same recipe-path dropdown
    - `sameIngredientsElsewhere`: other catalogue recipes with the identical ingredient set
    - `wikiLinkTarget` / `wikiLinkMatchesPage`: where our "Wiki" link goes
    - `otherTilesSameName`: other tiles with the same item name
    - `ingredientIdsEmpty`
- **Catalogue:** `C:\Users\Administrator\IdeaProjects\GW2\target\supervision\catalog-pilot\backend\src\main\resources\mystic-forge\catalog.json`. Read it as UTF-8.
  - `recipes[]` are keyed by `page`; an ingredient is `[itemId, count]`.
  - `items{id}` give name and `acquisition[]`.
- **Wiki:** use only POST to `https://wiki.guildwars2.com/api.php` with User-Agent `gw2-catalogue-check`.
  - **Send at most one request every 4 seconds**, because four agents share the limit.
  - Example: `curl -s -X POST https://wiki.guildwars2.com/api.php -A gw2-catalogue-check --data-urlencode action=parse --data-urlencode page="X" --data-urlencode prop=wikitext --data-urlencode format=json --data-urlencode formatversion=2`
  - Vendor tables (`{{Sold by}}`) are SMW queries and do not appear in the wikitext. Use `prop=text` only when you need a vendor, and only for that ingredient.
- **GW2 API (public):** `https://api.guildwars2.com/v2/items?ids=...`. Use its `flags` (AccountBound, NoSell) to decide TP-tradeable. Batch all your ids into one call.

## Data checks (new recipes only)

D1. **Wiki revision** against the catalogue `revision`.

D2. **Output item and amount.** Classify the amount as one of these:
- fixed n
- a range min–max with the wiki's stated average
- **discrete alternatives**, such as "10 or 25 (rare chance)". This is *not* a range, and a midpoint is wrong.
- stat-preserving: list every input→output pair
- random item from a list: list the ids. Read the **sibling pages** too, because one random recipe is often spread across several pages, one per possible output.
- unknown: say why.

D3. **Ingredients:** every item id and count, plus category ingredients.
- If an ingredient is "(any)" of the output itself, as in the infusion tables, quote the wiki line that shows the recipe really needs one.

D4. **Origin of every leaf ingredient** (an ingredient with no recipe of its own in our catalogue):
- TP-tradeable per the API flags, or
- vendor: name, cost and currency (coin, karma or other), or
- achievement or other.

Flag each one whose catalogue acquisition is empty, or a placeholder, while the wiki gives a source. **Karma and coin vendors are both relevant.** Salvage kits were missed before.

D5. **Discontinued.** Quote the wiki marker if there is one.

D6. **A certain non-Forge route.** Is the output also made by an ordinary crafting discipline, for example Artificer 400 from a recipe sheet, or sold by a vendor? If so, and our Forge recipe is random, say so: a player should not think the Forge is the way to get exactly this item.

## Page checks (all 15 recipes)

P1. **Recipe-path dropdown.** If `dropdownSiblings` is not empty:
- Say what actually differs between the siblings: output item, stats, an ingredient, or nothing.
- Say whether the label (`pathLabel`, else "Recipe N → x each") would tell a player that difference.
- If the siblings differ in **nothing** but the output, the entries are probably **one random recipe split into several**. Verify on the wiki.

P2. **The same ingredient set elsewhere.** If `sameIngredientsElsewhere` is not empty, is it one random recipe that the catalogue split into several entries? Quote the wiki.

P3. **Wiki link.** Does `wikiLinkTarget` open the right page? If `wikiLinkMatchesPage` is false, say whether it is just a spelling variant (same page) or a different page. Example: a dropped "(level 35)" opens the wrong recipe. Use one wiki request only if you are unsure.

P4. **Tiles.** If `otherTilesSameName` is not empty, can a player tell the tiles apart? Propose a short distinguishing name suffix.

P5. **Layout.** Does `detailLayout` fit what a player must do?
- COMPACT: throw basic things in.
- COMPACT_WITH_STEP: one ingredient needs one preparation step.
- FULL: several ingredients need their own crafting.

Say "fits" or why not. Do not repeat this known issue: FULL pages currently hide the material list for non-FIXED outcomes.

P6. **"?" on the page.** Would the page show "?" or an empty price where the wiki knows the number or the source? Examples: an unknown amount the wiki states, a category ingredient, a leaf without an origin.

P7. **Empty ingredient ids.** `ingredientIdsEmpty` is true for every EXPECTED and REFERENCE row. This is known, so just confirm it and do not investigate.

P8. **A player's view in one sentence.** Would a player reading this page get a correct picture: what goes in, what comes out, and whether it is certain? If not, say what is misleading.

## Verdicts

Give two verdicts per recipe.
- `dataVerdict`: `ok` | `fixed` | `recheck`
  - `fixed` needs the decisive wiki quote and the **full** corrected catalogue entries: all stat pairs, all merged random outputs.
- `pageVerdict`: `ok` | `issue`. A recipe is only fully ok when both are ok.

## Output

Write `pilot/result-3-<letter>.json`, a list with one object per recipe, with these fields:
- `page`
- `kind`: `new` | `recheck`
- `dataVerdict`
- `pageVerdict`
- `wikiRevision`
- `findings`: short strings
- `pageIssues`: short strings, tagged P1-P8
- `correctedEntries`
- `acquisitionGaps`: `[{itemId, name, wiki}]`
- `discontinued`
- `statVariants`
- `nonForgeRoute`
- `notes`

Also write `pilot/result-3-<letter>.md`: a table with the columns page | data | page | one-line reason, then the counts of wiki and API requests, and what made the work hard.

Edit no repository file. Write only into `pilot/`. Do not touch Docker or any server.
