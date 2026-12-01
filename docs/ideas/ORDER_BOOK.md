# Order Book depth

Status: requirements agreed 2026-12-01 (step 2 of the [idea-to-theme process](../../agent/DEVELOPMENT_WORKFLOW.md#0-from-idea-to-theme-the-owners-part)); questions below wait for the owner.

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

Asked 2026-11-30, answered by the owner on 2026-12-01.

1. **Where does depth apply?** (a) every list row or (b) only the selected recipe.
   **Answer: (b), with an honest list.** The owner's view: depth matters only when it changes the
   picture ("+10s is different from +3g; +9g or +10g is not decisive"). The list therefore stays on the
   best price, but makes visible how many crafts the best price really covers, and can optionally be
   limited to them; the full order book is calculated on request in the detail.
2. **Which sides?** **Answer: both** (ingredient buy cost and instant-sell proceeds).
3. **Freshness.** **Answer: reuse for ten minutes**, like quotes.
4. **Market cannot fill the quantity.** **Answer: cap the planned crafts** to what the market can supply.
5. **What the player sees.** **Answer: unit prices stay the best price as today.** Whether totals at
   depth next to best unit prices confuse is decided by the owner after working with it.
6. **Performance baseline.** **Answer: a rough one only.** With the owner's key and fresh data (inside
   the ten-minute window), open Crafting Profit and measure the time until the list is shown; repeat
   after implementation. +1 s is fine, +10 s means improve or drop.

## Requirements

R1. **Best-price coverage in the list.** *(Premise corrected by the measurement below; owner to re-decide R1/R2.)* Every Crafting Profit row shows how many of its possible crafts
    the best price covers, e.g. "12 / 50", when that is fewer than all; otherwise the craft count as
    today. Coverage uses the quantities offered at the best price that are already stored with each
    quote (`tp_prices.buy_quantity` / `sell_quantity`) for every item the plan buys and for the sold
    output. No order-book download for the list.
R2. **List option "Only crafts the best price covers"** in Displayed results (checkbox, saved like the
    other settings, default off). On: each row's crafts, totals and sort use only the covered crafts. Off:
    as today, all crafts at the best price. The coverage of R1 is shown in both states.
R3. **Detail option "Calculate with full order book"** in the selected result (checkbox, saved like the
    other settings). When on and the best price does not cover all crafts, the detail fetches
    `/v2/commerce/listings` for exactly the items the plan buys or sells (bought ingredients, bought
    intermediates, the output; owned materials are not priced from the order book) and recalculates
    totals at depth. When the best price covers everything it says so and fetches nothing.
R4. **Cap to the market (answer 4).** At depth, the planned crafts are capped to what the listed
    quantities can supply or absorb; the detail states the cap and its reason (which item limits it).
R5. **Loss point.** If at depth further crafts lose money, the detail shows where it turns
    ("from craft 41 each craft loses; best total at 40"); it does not cap automatically to that point.
    *(Recommendation accepted with the approach on 2026-12-01; revisit after use.)*
R6. **Unit prices stay best prices** (answer 5); totals at depth are labelled as order-book totals.
R7. **List rows are not overwritten** by a detail calculated at depth; the list keeps one basis for sorting.
R8. **Freshness and load:** depth is reused for ten minutes per item (answer 3); fetched only on request
    for the opened recipe. Rough performance check before and after (answer 6).
R9. Discovery's selected target follows R3-R6 for its one discovery craft quantity; Mystic Forge is
    out of scope (see Non-goals).

## Affected recipes (measured 2026-12-01, owner's account, production list + public order book)

Method: the production Crafting Profit list (3,616 recipes, all disciplines) in three settings; for every
row profitable at the best price, the bought items (`missingToBuy`) and the sold output were priced at
order-book depth (`/v2/commerce/listings`, instant buy/sell, 15% fee on sales), capped to what the
market can take. Approximation: bought quantities scale linearly with crafts.

**Correction to R1's premise:** the quantity in `/v2/commerce/prices` (stored as `buy_quantity` /
`sell_quantity`) is the **total** quantity over all price levels, not the quantity at the best price
(Glob of Ectoplasm: 606,830 units in demand across all levels). It tells how many crafts the market can
take at all (useful for the cap, answer 4), but not how many the best price covers. Coverage at the best
price needs the order book.

| Setting | Profitable at best price | Best price covers fewer than all crafts | Real total < 0 when crafting all | Difference best-price total vs real total |
|---|---|---|---|---|
| Own materials, no buying, max 1 g (default) | 205 | 80 | 12 | 57 under 10 s, 20 10 s–1 g, 3 1–5 g, 0 over 5 g |
| No own materials, buying, max 50 g | 109 | 108 | 80 | 7 under 10 s, 19 10 s–1 g, 47 1–5 g, 35 over 5 g |
| Own materials and buying, max 50 g | 181 | 160 | 92 | 35 under 10 s, 34 10 s–1 g, 49 1–5 g, 42 over 5 g |

Examples (buying, max 50 g): Major Sigil of Bursting +62 g at the best price, +2.7 g for all 50 crafts,
best +6.2 g at 5 crafts; Strong Noble Boots +37 g → -11 g for 250 crafts, best +1.2 g at 8; Slice of
Allspice Cake +12 g → -219 g (market takes 85 of 136), best +0.66 g at 12.

Findings:

- With own materials only, the best price is mostly good enough (owner's "+9 or +10 g" view holds):
  57 of 80 affected rows differ by less than 10 s.
- With buying, almost every profitable row is affected and three in four turn into a loss when all
  crafts are made; the list's total profit and its sort order are mostly not real there. The profitable
  quantity is usually small (the "best k").
- Depth can only lower a profit, so rows unprofitable at the best price never need the order book. The
  order book for the profitable rows only is 205-363 items per setting (all three: 453 items, 17.8 MB,
  3.9 s download from the GW2 API), shared by all accounts and reusable for ten minutes.

**Performance baseline (answer 6):** production, owner's key, fresh data, Crafting Profit reload until
the first row is shown: 4.0 s, 1.9 s, 2.6 s.

## Technical analysis

Measurements above; the rest after the answers (step 3).

## Non-goals

- Mixed buy/craft optimization inside one node.
- Depth for Mystic Forge projects.
- Placing or simulating buy and sell orders.
