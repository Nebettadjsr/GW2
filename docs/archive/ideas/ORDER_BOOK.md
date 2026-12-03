# Order Book depth

Status: done (theme issue #558 closed 2026-12-02 after owner review; archived 2026-12-03): [DOMAIN_SPEC section 20.1](../../DOMAIN_SPEC.md#201-order-book-depth-crafting-profit) and [UI_SPEC section 9](../../UI_SPEC.md#9-crafting-profit-order-book); the owner's merge approves the theme.

## Player question

"If I craft this 50 times, what does buying the materials really cost, and what do I really get when I
sell the results, not just for the first unit?" This is the money-making scenario in
[Player and page purpose](../../PLAYER_AND_PAGE_PURPOSE.md): buy for about 10 gold, craft, sell for about
50 gold, repeat. How much the market can absorb limits it.

## Today

- Prices come from `/v2/commerce/prices`: one best buy and one best sell quote per item (`tp_prices`,
  one row per item; transport `api/tp/TpPriceApi.java`). Every unit of a planned quantity is priced at
  that best quote.
- Quotes are fetched on demand for feature-relevant items, batched, and reused for ten minutes
  ([Architecture](../../ARCHITECTURE.md), Trading Post row of the freshness table).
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

Revised 2026-12-01 after the measurement below; the owner chose "the list calculates for real, for the
profitable rows only" over the earlier two-checkbox approach ("no use crafting 50 if I lose money from
the 13th"). The earlier R1-R9 of the same day (coverage "12 / 50", list and detail checkboxes) are dropped.

REQ-OB-1. **Real totals in the list.** Every Crafting Profit row that is profitable at the best price is
    recalculated at order-book depth: ingredients bought instantly are priced across the sell listings,
    the output sold instantly across the buy orders (15% fee as today).
REQ-OB-2. **Best quantity.** The row plans the craft count with the highest real total profit (the smallest
    such count on a tie) and shows it against the possible count, e.g. "8 of 250". Its totals, the
    shopping list and the sort by total profit use that count. More crafts are never planned when they
    would lower the total.
REQ-OB-3. **Cap to the market** (answer 4): the planned count never exceeds what the listings can supply or
    the buy orders absorb; the detail names the limiting item.
REQ-OB-4. **Loss point in the detail:** "from craft 9 on each craft loses money" when that is why the count
    stops; the reason (loss, market, budget, materials) is shown.
REQ-OB-5. **Unit prices stay best prices** (answer 5); totals at depth are labelled as order-book totals.
REQ-OB-6. **Only where it can matter:** rows not profitable at the best price are never priced at depth
    (depth only lowers profit), and owned materials are never priced from the order book.
REQ-OB-7. **Freshness and load:** the order book is reused for ten minutes per item (answer 3), shared by all
    accounts; rough performance check before and after (answer 6).
REQ-OB-8. **Trading Post warning:** pages that calculate with the order book replace the red "TP price
    warning" with a short note that totals use the order book; pages that still use only the best price
    keep the warning. The How-to says it too.
REQ-OB-9. Mystic Forge, Ecto Salvage and Discovery stay on the best price in this theme (see Technical
    analysis, decision D3).

## Affected recipes (measured 2026-12-01, owner's account, production list + public order book)

Method: the production Crafting Profit list (3,616 recipes, all disciplines) in three settings; for every
row profitable at the best price, the bought items (`missingToBuy`) and the sold output were priced at
order-book depth (`/v2/commerce/listings`, instant buy/sell, 15% fee on sales), capped to what the
market can take. Approximation: bought quantities scale linearly with crafts.

**Correction to the earlier R1's premise:** the quantity in `/v2/commerce/prices` (stored as `buy_quantity` /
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

Step 3, 2026-12-01. Facts from the code, then the decisions I propose (owner may veto).

### Facts

- The planner simulates a recipe craft by craft (`craft/RecipeSimulator`, up to 250 crafts); each
  accepted craft knows what it bought (`ResolvedNeed.accumulateBoughtItems`). The simulator can already
  keep every accepted craft (`captureAcceptedCrafts`, used by the detail explainer). So the real cost
  of the first k crafts can be summed exactly, with owned materials used first, as the plan does.
- Price modes: "instant buy" pays the lowest sell listing, "listing buy" places a buy order at the best
  buy price; "instant sell" sells into the best buy order, "listing sell" lists at the lowest sell price.
- Crafting Profit is stale-while-revalidate (`application/CachedCraftingProfitService`): it calculates
  from one database snapshot and only afterwards admits refresh work; it never waits for the GW2 API.
  Quotes live in `tp_prices` (shared, ten minutes) and their coverage is part of the calculation identity.
- The red "TP price warning" (`items/TradingPostPriceDisclaimer.vue`) is on Crafting Profit, Discovery,
  Mystic Forge and Ecto Salvage; the How-to's Crafting Profit card has the side note "Prices are the best
  offer only".

### Design

1. **Storage:** new shared table `tp_order_book` (item id, buy and sell levels as cumulative
   price/quantity arrays, fetched at), written by a new transport for `/v2/commerce/listings`
   (batches of 200). About 120,000 levels for the ~450 items in question, roughly 1 MB; no cut needed.
2. **Refresh like quotes:** missing or older than ten minutes, read from the same snapshot, admitted
   after the calculation through the existing Trading Post refresh path; the order-book coverage joins
   the calculation identity so a cached result is recalculated when it arrives.
3. **Calculation (domain, no I/O):** after the ordinary run, rows with a positive total are re-simulated
   with accepted crafts kept. A pure function walks k = 1..n: cumulative bought units per item priced
   at depth, cumulative output priced at depth, fee, owned-material and note costs as today. It returns
   the best k, its totals, the market cap with its limiting item, the loss point, and the reason the count
   stops. The max-buy budget is checked again at depth (real cost is higher).
4. **API:** each row gets an order-book block (state: not needed / applied / loading / unavailable; best
   count; totals; cap; loss point; reason). Sorting by total profit uses the applied total.
5. **UI:** the craft count reads "8 of 250"; total columns show the order-book totals with a small
   marker; the detail's shopping list and steps are for the planned count; a note explains the stop
   reason. The red warning on Crafting Profit becomes a neutral one-line note.

### Decisions I propose (owner veto)

- **D1 Listing modes keep the best price.** A buy order or a sell listing is your own order at one price;
  the order book does not price it. Only instant buy and instant sell are priced at depth. The market cap
  still applies to instant sides only.
- **D2 While the order book loads** (first open after ten minutes, ~2-4 s), the list shows best-price
  values marked "checking order book" and updates when it arrives (same as prices today). The marker
  reserves its space, so nothing jumps; the sort order can change once.
- **D3 Discovery, Forge and Ecto Salvage later.** Discovery plans one craft, where depth rarely matters;
  Forge is a non-goal; Ecto Salvage buys Ectos in quantity and is a good second step. They keep the red
  warning until then.
- **D4 Performance:** the second simulation runs only for profitable rows (205-363 in the measured
  settings). The time after implementation is reported to the owner, who decides from it; it is not a
  fixed limit (owner, 2026-12-01). Capturing the accepted crafts in the first run is the known fallback.

Owner 2026-12-01: D1 accepted (depth for instant buy and instant sell only), D2 accepted, D3 accepted (Ecto Salvage later), D4 as written above.

### Stories (draft, in order)

1. Backend: `tp_order_book` table, listings transport, shared ten-minute refresh and coverage in the
   calculation identity.
2. Domain: depth pricing and best-count function with unit tests (examples from the measurement).
3. Backend: Crafting Profit rows and detail carry the order-book block; sort uses it.
4. Frontend: list and detail display, loading marker, note instead of the red warning on Crafting Profit;
   How-to text; UI spec.
5. Performance check against the baseline (4.0 / 1.9 / 2.6 s) and the affected-recipe report.

## Non-goals

- Mixed buy/craft optimization inside one node.
- Depth for Mystic Forge projects.
- Placing or simulating buy and sell orders.
