# Forge human review: owner notes (2026-12-09)

Review set: pilot 1 (10) + pilot 2 (5 ok, 5 not ok). Order: catalogue content first, then UI.

## Accepted
- Pilot 1, recipes 1-10: ok overall.

## UI, after the catalogue content is right
1. **Rework the "Costs & comparison" box.** Example: Charm of Brilliance. The possible-outputs list squeezes the names to one word per line. The box also shows "Value ? Wiki", "0c partial" and "Guaranteed output: 250".
2. **Drop "Acquisition needed"** from the UI (Shopping). A missing price already says it.
3. **Recipe-path dropdown labels must mean something.** "Recipe 1 → 1 each" … "Recipe 8" says nothing.
   - Ethereal Sea-Life Infusion: 8 rows, 8 different output items (stat variants). They differ only in the third ingredient (Leaf Fossil, Venom Sac, Elaborate Totem …). The label should name the variant: its stat and/or that ingredient.
   - Check this on every UI story.

## Catalogue, agent runs
4. **Every item without a value or origin gets an agent check** (wiki, vendors incl. karma).
   - Salvage kits are sold for a few silver or for karma.
   - Mystic Forge Stone has no simple answer.
5. **Merge duplicate random recipes.** Recipe: Major Rune of the Mad King has 3 entries (outputs 36045/36047/36049): same ingredients, random output. The dropdown switches nothing. It should be one RANDOM_ITEM recipe with all 12 outputs (wiki). Same pattern: the toy tonics.
6. Open question: Sea-Life base recipe shows "1 Ethereal Sea-Life Infusion (any)" with "?". Check against the wiki.

7. **Dropdown rule for the review:** wherever a recipe-path dropdown exists, check closely what it switches and what it says.
8. **FULL layout with a gap** (Endless Toy Soldier Tonic). The full material list (`forge-tree`) shows only for FIXED outcomes (`!batchTarget`). A FULL recipe with a random, range or unknown outcome therefore loses it, and Crafting steps stand alone, bottom right. The ingredients per batch are known anyway. Proposal: show the material list for every FULL recipe.
   - Cause: the rule dates from #379 (2026-11-21), when every amount was a desired output. With a variable yield the inputs were not exact, so the list was hidden. UI_SPEC §8: "Where the material list is shown (outcome `FIXED`, full detail only…)".
   - Since STORY-WEB-465, UNKNOWN and RANDOM enter batches, so the inputs are exact. EXPECTED computes from the mean ≈.
9. **Toy tonics = random recipe** (wiki: "chance to produce an Endless Gift Dolyak Tonic, an Endless Toymaker's Tonic or the fifth tonic you didn't use"). The catalogue has 9 UNKNOWN entries (4× toy #recipe2 + 5× Gift Dolyak). The Toymaker's Tonic 38115 is missing. Correct: 5 combinations (any 4 of 5 tonics + wine, bloodstone, Snow Diamond), each RANDOM_ITEM with 3 outputs.
   - Wiki check 2026-12-09 (Endless Toy Soldier Tonic wikitext): wine 20 + bloodstone dust 100 + Snow Diamond 1 is the **certain** route. It is an Artificer 400 recipe from a recipe sheet, not a Forge recipe, and gives exactly that tonic. Only the Forge recipe (4 tonics) is random.
   - Open with the owner: layout (rule b says FULL, the owner leans compact) and how the page states that the Forge route is a gamble.

   - **Decided 2026-12-09:** toy tonic = FULL. **FULL always shows the material list** (every outcome; ≈ for EXPECTED).
10. **Amalgamated Gemstone: two tiles.** Other has 25 FIXED dust+crest/orb recipes. Materials has 25 EXPECTED recipes. **Decided:** an exception, the source goes into the name, e.g. "Amalgamated Gemstone (from Ectos)" / "(from Dust)". Content: ok for now.
    - **Remind the owner later about profit on this recipe.** Related: the wiki says "10 or 25 (rare chance)", so the midpoint 17.5 is no true mean.
    - Noticed: the 25 Materials rows serve empty ingredientNames/Ids (like the Mystic Clover). Check this.
11. **Mystic Clover:** ok. Proposal agreed by me: a line "Various vendors" with the wiki link (same pattern as the vendor rule), no price.

## Review progress (2026-12-09)
- Done: #1-20. Open item from the owner: the Clover vendor line confirmation.

## Lessons from batches 1+2 (applied in batch 3, pilot/INSTRUCTIONS-3.md)
- The agents checked each recipe on its own against the wiki. Nobody judged the page the player sees, so they missed siblings, dropdowns, layout gaps, wrong wiki links and "?" cells. **Fix:** two verdicts, data and page. Page checks P1-P8 run with a precomputed context: dropdown siblings, the same ingredient set elsewhere, the wiki link target, tiles with the same name.
- One random recipe is spread across sibling pages. Now the agents must read the sibling pages.
- Discrete alternatives ("10 or 25") are a separate class, not a range.
- A certain non-Forge route (Artificer, vendor) is checked; the Forge route can be a gamble.
- Every leaf ingredient's origin is checked, karma vendors included.

## Catalogue-wide lint 2026-12-09 (script pilot/lint.py, local data only)
- **8 ingredient sets appear more than once, 22 recipes in all** (corrected; the first count of 50 ignored category ingredients). They are: Mad King runes/sigils (6 entries, 12 outputs per the wiki), 5 toy tonic pairs, the Steam minis (3), and the Eggnog Helmet heavy/light/medium (3). The last two are not checked yet.
- **271 dropdown groups**: 95 with no label at all, 104 with different output items behind them.
- **84 wiki links open a wrong page**: the suffix is dropped, "(level N)" 51×, plus (infused), (heavy/light/medium), (weapon), (Ascended) and more. Fix: build the link from the catalogue page title, not the item name. The other 66 mismatches are spelling only ("+9").
- **113 rows with empty ingredientIds**: all 111 EXPECTED plus the 2 Clover references. Effect: the ingredient search does not find them. This is a backend bug.
- 358 rows have the output itself as an "(any)" ingredient (infusion tables). Plausibly correct (stat change); batch 3 checks it.
- Only one name with two tiles: Amalgamated Gemstone.

## Batch 3 results (60 checks = 40 new + 20 rechecks from batch 2; pilot/result-3-{a..d}.*)
- **Data:** 54 ok, 6 fixed, 0 recheck. **Page:** 22 ok, 38 issue. Only 22 of 60 are fully ok.
- **Data fixes:**
  - Amalgamated Gemstone: all 50 recipes have discrete amounts. The dust ones give "1 or 5 (rare chance)", but the catalogue says a fixed 1. The ecto ones give "10 or 25", but the catalogue has a midpoint. A new DISCRETE yield kind is needed. The wiki also allows mixed gems.
  - Superior Rune of the Mad King: the same random recipe, 12 outputs.
  - Marriner's Compass and Snaff's Gyre (Infused): stat-preserving, 1 ring, not UNKNOWN. The input rings are discontinued since 2013, and the page does not say so.
- **Pile of Luminous Dust:** "~120" is only the midpoint of 40-200. The wiki average for the same range in a common promotion is 86.34.
- **Page issues by frequency:**
  - P6 "?" without an origin: 40
  - P1 dropdown without meaning: 21
  - P3 wiki link: 11
  - P4 tiles: 7
- **Missing origins:** 33 items. Examples:
  - Fine/Master's Salvage Kit (2s 88c / 252 or 5,600 karma)
  - Agonized Essence (INFUZ-5959, 24s)
  - Mystic Clover (5 pages)
  - Obsidian Shard
  - Certificates of Honor/Heroics
  - Gift of Battle
  - Water of Rhand
  - Gift of Family
  - Preserved Queen Bee
  - Agaleus
  - Fractal Harpoon
  - Celestial Infusion Chest
- **Dropdowns:** infusion stat variants never name the stat. Queen Bee has 16 entries and mixes a first craft with a stat swap. Proposed label: "Precision · 25 Vicious Claw".
- **Tiles with the same name for input and output:** Mistforged Glorious Hero's Pauldrons, Triumphant Hero's Raiment (ascended in, legendary out). Proposal: a "(legendary)" suffix.
- **A/B case for the owner:** 6 armor box/satchel recipe sheets are FULL. All their ingredients are bought, but the TP coat has a crafting recipe, so variant B counts it as not basic. All agents say COMPACT fits, which is variant A.
- **Circular paths make FULL** (Vital +9 ↔ Resilient +9; Saffron ↔ Emerald Ley-Line Essence). The depth calculation should ignore cycles through other recipes.
- **Bogus vendors:** "Skirmish Chest" and "Black Lion Statuette" (Mini Sesame Shiba Inu), besides the earlier Black Lion Commemorative Sprocket.
- Not yet checked: duplicate ingredients for the Steam minis and the Eggnog helmets.

## Decided 2026-12-10: layout variant C (replaces B)
- Only Mystic Forge steps make a recipe FULL. Ordinary crafting (API recipes with a discipline, `RecipeSource.ORDINARY`) counts as basic.
- Acquisition text: "Craft with <discipline>" (unlocked, from /v2/account/recipes), "Discover with <discipline>" (not unlocked), "Recipe sheet needed" (LearnedFromItem).
- Cycles through other recipes are ignored.
- Material-storage items stay basic even when they have a Forge promotion (batch 4 finding). Counts (rulec.py): 1,827 COMPACT / 214 COMPACT_WITH_STEP / 503 FULL.
- The toy tonic is now COMPACT; this replaces the decision of 2026-12-09. "FULL always with the material list" stays.

## Batch 4 running notes (pilot/b4/)
- New pattern **alternative ingredients** ("mix & match": Nyr Hrammr, Timepiece or Remnant, any-weight helm). The catalogue has 4 of 8 combinations, plus 3 weight variants with the same label. This needs a kind of ingredient "one of these items" (like a category ingredient).
- Same-name recipe sheets/items in one dropdown (Satchel levels 35/50, Triforge exotic/ascended): the label must name the level or rarity.
- Possible wiki id swap in the Cleric's satchel pair (coat 11793/12038): recheck.
- Cirque of Arah (Infused)#recipe1: UNKNOWN_QUANTITY, but infusing gives exactly 1. This is probably the same class as Marriner's Compass.
- The wiki recipe template carries `status = discontinued` / `historical` (Attuned Circle of Light). The generator can read it, so the "discontinued" display needs no hand list.
- Different items with the same name in one tile (Vigorous Noble Armor sheet 10189 lvl 35 / 10205 lvl 50): either 2 tiles or a level label.
- **Missing creation recipes** (Primordus Right Eye, earlier Jormag Right Eye): only the 8 stat-change rows are in the catalogue. The creation recipe (Pristine Dragon's Right Eye + 250 Ecto + 50 lodestone + Amalgamated Draconic Lodestone) is dropped without notice. The generator excludes these "Eye pages' plain rows", which breaks "never drop silently". Fix: add the recipes as corrections.
- **MIDPOINT means are suspicious:** Pile of Shimmering Dust 120 and Luminous Dust 120 (40-200). The likely value is the common-material mean 86.34. Check all `meanSource: MIDPOINT` rows together.
- 2026-12-10, chunks 10-29 are reduced: units of pure infusion tables or satchel/box sheets (FIXED) are left out. These patterns are systemic and get fixed by the labels. 190 units / 420 recipes remain (instead of 253/764).
- Cycle rule: drop a route that reaches the output **transitively**, not only directly. The colour swap Crimson ← Azure ← Emerald/Saffron ← … makes the ley-line essences FULL today. The story must check this transitively.
- **(Infused) ring recipes** (Circle of Light, Cirque of Arah, Marriner's, Snaff's): UNKNOWN, but they give 1 and keep the stats. Fix them as a class: stat-preserving.
- **Halloween salvage-kit recipes** (Chattering Skull, Plastic Fangs, Nougat): Crude/Basic give fixed 2/3, but 3 are UNKNOWN. Fine to Mystic and Research Kit are random, but the wiki names typical amounts (≈7/8/18/45). The owner should decide whether these count as a "≈" mean. No page says the kit must be fully charged.
- Small Wintersday Gift: the wiki has 5 ids (38310-38314, one per frame), but the catalogue gives all 5 recipes 38310. It is fixed 1, but the page shows "?". The frames are discontinued (seasonal vendor).
- Platinum Ore#recipe2 (Gold Ore → 40-200) uses the tier 1-4 mean 86.34, which the wiki gives for tiers 1-4 only. Gold is tier 5, so this has no source. Check it together with the MIDPOINT batch.
- Steam minis: one random recipe (Steamrider/Steam Hulk/Steam Minotaur), split into 3 UNKNOWN entries. The merged entry is in b4/result-17.json.
- Decisive Evidence: the two ingredients have the same name but different items (99142 ring, 98126 accessory). Rename the item to "Aetherblade Signet Ring (accessory)", as the wiki does.
- Attuned Lonai's Signet Ring (Infused): the wiki calls the recipe "an educated guess". Show it as uncertain?
- Eggnog Helmet: one recipe; the armor weight (heavy/light/medium) depends on the class of the character at the Forge. The catalogue has 3 entries with no label. Proposal: one tile, with the note "weight follows your character class".
- Obsidian Shard#recipe1: 3/5/15 at 85/12/3% (wiki), so the mean is ≈3.6, not the midpoint 9. DISCRETE needs optional chances, from which the mean follows.
- Symbol of Control tile: actually a random symbol (Control/Enhancement/Pain); per the wiki you more likely get one you did not put in. Proposal: name it "Random Symbol" plus a one-line note on the odds.
- Eternity#recipe2 (Memory of Sunrise + Twilight): the Memories exist only once Sunrise/Twilight is in the Legendary Armory. This output cannot be sold, so value and profit are wrong for this path. This concerns the cost box and profit later: **show no sale value for unsellable outputs**.

## Decided 2026-12-10 (owner)
- DISCRETE without odds (Gemstone "10 or 25 (rare)"): calculate with the normal amount (10) and show "or 25 (rare)". With wiki odds (Obsidian Shard 3/5/15 at 85/12/3%): the true mean (≈3.6).
- Halloween salvage kits (Fine to Mystic, Research Kit): take the wiki's typical amount as "≈" and calculate with it. Crude/Basic stay fixed 2/3.

## Delivered 2026-12-10 (production 061511b5)
- #835 vendor tables (255 → 456 items with a vendor); #837 92 corrections + DISCRETE/TYPICAL; #838 layout variant C (1907/218/419); #839 row wiki links, search ids, stat labels; #846 recipeTree for batch targets; #848 rarity + outputAcquisition; #845 amounts/craft line/no "Acquisition needed"; #847 look-alike names.
## Follow-ups (not yet stories)
- Search ranking: searching "Mystic Clover"/"Obsidian Shard" lists hundreds of recipes using it as an ingredient first; the item's own tile sits behind "Show more". Exact name match should come first.
- Amalgamated Gemstone is now ONE Materials tile (all 50 recipes DISCRETE) → the owner's "(from Ectos)" name is moot; the dropdown tells ecto/dust apart. Confirm with the owner.
- No FULL recipe has a non-fixed outcome under variant C → the always-on material list has no live case yet.
- Decisive Evidence duplicate inputs (99142/98126), Nyr Hrammr equipment label hides the helm weight, Eggnog helmet weight-by-class, Symbol of Control "Random Symbol" name, Small Wintersday Gift ids, MIDPOINT dust means, dragon-eye creation recipes, "educated guess" ring recipes, discontinued markers, infusion/CatalogVendors id overlap (latent).
- Cost & comparison box rework (owner, after catalogue); Gemstone profit reminder; unsellable outputs (Eternity) get no sale value.

## Delivered 2026-12-10 (afternoon) — production 4176fcdd
- #854/#857 STORY-CRAFT-456: verified-acquisition.json (193 notes, 18 discontinued), loader keeps noted OTHER entries.
- #855/#856 STORY-WEB-470: origin note instead of "?", "No longer available" (muted, note as title); shopping + material list. Local browser check OK (Tournament Ticket, Frostfang).
- Follow-up: 41 Trading Post items all carry NoSell and have TP prices, yet no price in Forge plan — trace price-id selection / NoSell handling (story candidate).
