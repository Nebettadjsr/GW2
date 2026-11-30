# Order Book depth

Status: idea (step 1 of the [idea-to-theme process](../../agent/DEVELOPMENT_WORKFLOW.md#0-from-idea-to-theme-the-owners-part)); questions below wait for the owner.

## Player question

"If I craft this 50 times, what does buying the materials really cost, and what do I really get when I
sell the results, not just for the first unit?" This is the money-making scenario in
[Player and page purpose](../PLAYER_AND_PAGE_PURPOSE.md): buy for about 10 gold, craft, sell for about
50 gold, repeat. How much the market can absorb limits it.

## Today

- Prices come from `/v2/commerce/prices`: one best buy and one best sell quote per item (`tp_prices`,
  one row per item; transport `api/tp/TpPriceApi.java`). Every unit of a planned quantity is priced at
  that best quote.
- Quotes are fetched on demand for feature-relevant items, batched, and reused for ten minutes
  ([Architecture](../ARCHITECTURE.md), Trading Post row of the freshness table).
- The Trading Post disclaimer already says the tool uses only the best quote and does not model
  quantities across price levels, and advises checking the Trading Post in game before large trades
  (STORY-WEB-360).

## Idea (agreed 2026-11-29, before this process existed)

- Fetch `/v2/commerce/listings` (price levels with quantities) only for items that matter for crafting.
- Store levels per side cut at a cumulative 2,500 units (matches the 2,500-unit material demand bound;
  250 crafts times the output count also fits), stored cumulatively so cost(q) is a short search.
- Crafting Profit and Discovery use it for buy cost and instant-sell proceeds at the planned quantity;
  listing-sell stays at the player's own price.
- Decide buy versus craft for a whole node at the real quantity price; no mixed buy/craft optimization.
- Mystic Forge does not need it.
- Comes after the performance baseline, so the extra load can be measured against it.

## Measurements (2026-11-30, public GW2 API)

| Fact | Value |
|---|---|
| Recipes | 13,213 |
| Distinct ingredient items / tradeable | 2,873 / 1,953 |
| Tradeable recipe outputs | 8,995 (union with ingredients 9,428; all tradeable items 28,009) |
| `/v2/commerce/listings` for 200 ingredient items | 4.76 MB (7,754 buy and 44,692 sell levels) |
| `/v2/commerce/prices` for the same 200 items | 0.038 MB |
| Levels needed to reach 2,500 units | buy side median 7.5 (max 276), sell side median 18.5 (max 205) |
| Items with at least 2,500 units for sale | 170 of 200 |

Consequence: storage after the 2,500-unit cut is small; the download is the cost. A full refresh of all
tradeable ingredients is about 10 calls and 46 MB; including outputs about 47 calls and 220 MB, on a
2-OCPU host whose quotes are refreshed every ten minutes on demand today.

## Questions and answers

Each question has the supervisor's recommendation; the owner answers or overrides.

1. **Where does depth apply?** (a) every row of the Crafting Profit list, or (b) only the selected recipe
   (detail, shopping list, quantities) and Discovery's selected target. *Recommendation: (b).* The list
   keeps best-price ranking; the selected recipe is fetched on demand for its own tree (tens of items,
   one call), which avoids the 46-220 MB refreshes entirely. The list could later show a hint when the
   best price covers only part of the quantity.
2. **Which sides?** Buy cost of ingredients, instant-sell proceeds of the output, or both.
   *Recommendation: both, for the selected recipe only* (cheap under answer 1b).
3. **Freshness of depth.** Same ten minutes as quotes, or fetched fresh each time a recipe is opened.
   *Recommendation: reuse for ten minutes, like quotes.*
4. **When the market cannot fill the quantity** (fewer than the needed units listed). Show the shortfall
   and price the rest as unknown, or cap the planned crafts to what the market can supply.
   *Recommendation: show the shortfall, never invent a price; no automatic cap.*
5. **What the player sees.** Average unit price at the planned quantity next to the best price, plus the
   highest price level reached ("up to 1g 12s"). *Recommendation: yes, both, in the detail and shopping list.*
6. **Order versus the performance baseline.** Under answer 1b the extra load is one small call per opened
   recipe. *Recommendation: the baseline is no longer a precondition; run it when convenient.*

## Requirements

Written after the answers (step 2).

## Technical analysis

Measurements above; the rest after the answers (step 3).

## Non-goals

- Mixed buy/craft optimization inside one node.
- Depth for Mystic Forge projects.
- Placing or simulating buy and sell orders.
