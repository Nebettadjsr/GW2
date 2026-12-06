# Mystic Forge catalogue

Status: specified (this PR). The owner's merge approves the theme: [DOMAIN_SPEC Mystic Forge recipes](../DOMAIN_SPEC.md#mystic-forge-recipes)
(Forge catalogue coverage) and [UI_SPEC section 8](../UI_SPEC.md#8-mystic-forge-destination) (AC-FC-UI-1 to 5).

## Player question

"I have this Gift of Conquering in my bank. What can I make from it in the Mystic Forge?" Today the search finds
nothing, although the GW2 Wiki lists Conflux and Warbringer. Searching and finding nothing without a reason
destroys trust (owner, 2026-11-30 and 2026-12-06).

## Today

- `catalog.json` is generated offline from the GW2 Wiki (Semantic MediaWiki rows plus the `{{recipe}}` templates
  of each page, captured 2026-11-19). Of 2,569 wiki rows, 1,560 are included and 1,009 are dropped
  (`coverage.excludedByReason`). Almost none of them are recipes that no longer exist.
- Analysis of the 1,009 dropped rows (supervisor, 2026-12-06, offline rebuild of the generator):

| Rows | Cause | Kind of problem |
|---|---|---|
| 339 | "Recipe: Box/Satchel of ... Armor" pages: the template writes ingredient 4 as `{{#ask:[[Has game id::N]]}}` instead of a name, so the template match fails. The SMW row has every id. | parser limit |
| 372 | cosmetic infusions (Chak, Queen Bee, Liquid Aurillium, Polyluminescent ...): `{{Infusion craft table}}` builds up to 16 stat variants; the SMW rows have no ids | own template |
| 75 | other pages without ids (Chromatic Bubbles, Echo of the Dragonvoid, Mini Terrier Pups, ...) | own templates |
| 172 | "the page mentions random somewhere": about 120 truly random (Lucky Lanterns, Chests of Legendary Shards, Tonics, Wintersday Gifts, Chattering Skull), about 50 fixed recipes wrongly dropped (Conflux, Warbringer, Aetheric Anchor, Endless Summer, Wages of Stars, Legendary Relic, Verdarach, The Shining Blade, Mistforged armor, Attuned/Infused rings, Mystic Salvage Kit, Pile of Bloodstone Dust) | page-wide check too coarse |
| 32 | random quantity without a verified mean (Amalgamated Gemstone, Piles of Dust) | rule: no mean, no recipe |
| 13 | an ingredient is a category ("1 Ascended scepter": Antonina, Sikandar, Boneskinner's Spine, Charms, Symbols) | category ingredient |
| 4 | Mystic Clover, Blade Shard: random output | random output |
| 2 | Prototype Fractal Capacitor: one template, several output ids | random item |

- 14 "Gift of ..." ingredients appear in no included recipe (Gift of Conquering, of the World, of Insight, of the
  Elders, of the People, of the Survivors, of Rays, of the Hylek, of Reality, of the Tenebral Ward, of Relics,
  of Verdarach, of the Blade, of Castoran Mastery), all because of the page-wide random check.
- Existing display kinds: `FIXED`, `EXPECTED` (verified Material Promotion mean with min/max) and
  `REFERENCE_RANDOM` (Mystic Clover, about 31%).

## Idea (owner, 2026-12-06)

- Never drop a recipe silently. Show every recipe the wiki lists, as well as we can.
- In the Forge, naming the ingredients and currencies matters more than pricing them: nobody goes to the Forge
  to make a profit.
- Random output quantity: calculate with a mean and add a small ⚠; the detail shows the range ("1-7").
- No numbers for the range: calculate with "?" and add a link to the wiki page.
- Every recipe that uses an ingredient is found when searching for that ingredient.

## Questions and answers

- 2026-12-06, owner "ja alles so machen" to the supervisor's proposals:
  - A. Random item (one of several outputs): "One of several items ⚠"; the detail lists the possible items with
    their chance when the wiki has it; otherwise the value is "?" with a wiki link.
  - B. Category ingredient: "1 Ascended scepter (any)" with a wiki link, price "?", every owned item of that kind
    counts.
  - C. Infusion stat variants: show them all.
  - D. Re-capture the wiki data (state of 2026-11-19).
  - Order: wrong drops and recipe boxes first, then random quantity, random item, category ingredients,
    infusion variants.

## Approaches

The owner picked "show everything, mark what is uncertain" over the earlier "strictly verified subset". A recipe
we cannot read completely is shown with what we know and a wiki link, never dropped.

## Requirements

- **REQ-FC-1 Nothing dropped silently.** Every Mystic Forge recipe the wiki lists appears in the catalogue. Only a
  row that names no output at all can be left out; such rows are counted, and the generator lists them by page.
- **REQ-FC-2 Ingredient search finds every use.** Searching for an ingredient (name or item ID) lists every recipe
  that uses it, including random, category and infusion recipes.
- **REQ-FC-3 Random quantity with a range.** The output count is the mean (the wiki's mean when it gives one,
  otherwise the middle of the range), with a small ⚠ after it (hover "Random output quantity"). The detail
  shows the range, for example "1-7". Only the guaranteed minimum counts as stock in a project.
- **REQ-FC-4 Random quantity without numbers.** Count and value are "?", with a link to the wiki page.
- **REQ-FC-5 Random item.** The output reads "One of several items ⚠". The detail lists the possible items, with
  their chance when the wiki gives one. The value is calculated only when every chance is known; otherwise "?"
  with a wiki link.
- **REQ-FC-6 Category ingredient.** An ingredient such as "1 Ascended scepter (any)" is named with a wiki link and
  the price "?". Any owned item of that kind counts toward it.
- **REQ-FC-7 Infusion variants.** Every stat variant of a cosmetic infusion is its own recipe.
- **REQ-FC-8 Ingredients before prices.** Every ingredient and currency is named, even when it has no price; a
  missing price never hides an ingredient or a recipe.
- **REQ-FC-9 Current data.** The wiki data is re-captured; the capture date stays visible in the catalogue source.

## Technical analysis

- **Per-recipe instead of per-page randomness.** The page-wide `randomMentioned` flag is replaced by a per-template
  classification: several output ids in `output item id` = random item; `upper quantity` = random quantity with a
  range; the word random/chance in the template or in the prose of the same page section (between two headings)
  = random quantity without numbers; otherwise fixed. A wrongly classified recipe is still shown (with ⚠ and
  "?"), so a wrong guess costs little. Check on 2026-12-06: Warbringer mentions "random" only in an acquisition
  table far from its recipe; Chattering Skull says "may produce a random quantity" in its own Recipes section.
- **`{{#ask:...Has game id::N}}` ingredients** are matched by id instead of name (the SMW row has the id).
- **Infusion variants and other pages without SMW ids:** the generator parses `{{Infusion craft table}}` and
  resolves each variant's item id through an SMW query on its canonical name; no id is guessed. A variant whose
  id cannot be resolved is counted and listed (REQ-FC-1).
- **Category ingredients:** the generator keeps the category text (for example "Ascended scepter") and the wiki
  link; the backend matches owned items by item type and rarity (weapon type for weapons). No price.
- **Catalogue schema 2:** per recipe an output kind (`FIXED`, `RANDOM_QUANTITY` with min, max, mean and mean
  source `WIKI` or `MIDPOINT`, `UNKNOWN_QUANTITY`, `RANDOM_ITEM` with outputs and optional chances) and
  ingredient kinds (item, category). Every recipe keeps its wiki page for the link.
- **Owner decision overriding the old rule** "a range midpoint is never a mean": the midpoint is used as the
  displayed and calculated mean, always marked with ⚠. Stock and project guarantees keep using the minimum.
- **Load:** a refresh reads about 1,900 wiki pages in batches of 50 with a pause (about 40 requests plus a few SMW
  queries), offline, by hand; nothing runs at server start. Catalogue size grows from about 280 KB to an estimated
  500 KB; no runtime wiki calls.
- **Threat model:** no new endpoint, upload or key use. The wiki is read only by the offline generator.

## Stories (order)

1. Generator: per-template classification, `{{#ask}}` ingredients, wiki re-capture. Only fixed recipes are added;
   the other kinds stay counted until their stories (REQ-FC-1, 2, 9).
2. Backend: schema 2, `RANDOM_QUANTITY` and `UNKNOWN_QUANTITY` (REQ-FC-3, 4, 8).
3. Frontend: ⚠, range and "?" with wiki link (AC-FC-UI-1, 2).
4. Backend: `RANDOM_ITEM` (REQ-FC-5).
5. Frontend: random item (AC-FC-UI-3).
6. Backend: category ingredients (REQ-FC-6).
7. Frontend: category ingredients (AC-FC-UI-4).
8. Generator: infusion variants and the other pages without ids (REQ-FC-7).
9. Clean-up story.

## Non-goals

- No profit optimisation for the Forge; prices are shown where they exist.
- No odds that the wiki does not state; no guessed item ids.
- No runtime calls to the wiki.
