# Understanding the Crafting Calculation

This guide explains, in plain language, how **Crafting Profit** and **Crafting Discovery** decide
what you can craft, what it costs, and whether it is worth it. It is written for a reader who knows
Guild Wars 2 only casually and has never looked at this project's source code.

For glossary terms and short answers to common questions, see [GLOSSARY.md](GLOSSARY.md).

## What this guide is (and isn't)

This is a maintained, human-readable **summary** of the project's authoritative rules. It is
allowed to repeat information that also lives in the documents below — that duplication is an
explicit, intentional exception (`docs/ARCHITECTURE.md`), made specifically so a reader
does not have to open several technical documents to understand one calculation.

The authoritative sources remain:

- [`docs/DOMAIN_SPEC.md`](../DOMAIN_SPEC.md) — the normative rules this guide explains. Section
  numbers below (e.g. "§22") refer to this document.
- [`docs/ARCHITECTURE.md`](../ARCHITECTURE.md) §1 — why this guide exists and the
  policy for keeping it up to date.

If anything here ever disagrees with `DOMAIN_SPEC.md`, the spec wins — treat the disagreement as a
documentation bug in this guide, not as a new rule.

This guide covers **Crafting Profit** and **Crafting Discovery** in depth, since they share one
calculation engine. The separate **Ectoplasm Salvage** calculator is mentioned only where it helps
contrast a rule (for example, Trading Post fees); it is not covered end-to-end here.

## The three features at a glance

- **Crafting Profit** — "Of everything I could craft right now, what's actually worth crafting?"
  Scans recipes you (or your account) could use and reports how many times you could craft each
  one and what profit that would produce.
- **Crafting Discovery** — "Which recipes could this character discover, and what would one discovery attempt cost and return?" Discovery evaluates one attempt per recipe at market prices, independent of what you own; it is about *learning* recipes, not maximizing craft count or applying a cumulative buy budget.
- **Ectoplasm Salvage** — a separate, small calculator for the economics of salvaging Globs of
  Ectoplasm for Luck. Not part of the shared crafting engine described here.

## Recipes, disciplines and crafting rating

A **recipe** turns some ingredients into an output item (possibly more than one copy of it — see
[Craft count, produced quantity and requested quantity](#craft-count-produced-quantity-and-requested-quantity)).
The same item can have more than one recipe that produces it (`DOMAIN_SPEC.md` §5).

Every recipe belongs to one or more **crafting disciplines** (Armorsmith, Chef, Weaponsmith, and so
on) and has a minimum **crafting rating** a character must have reached in that discipline to use
it (§7–§8). These are Guild Wars 2 mechanics, not project choices: a recipe simply cannot be used by
a character who lacks the discipline or hasn't reached the required rating yet.

### Choosing between multiple recipes for the same item

When an ingredient itself has more than one valid recipe, the tool has to pick one. This priority
order is a **project decision** (§30, decision DQ-003), not a Guild Wars 2 rule — the game doesn't
tell you which recipe is "best":

1. Prefer a recipe usable by the same crafting discipline as the recipe that needed the ingredient
   (avoids pointless discipline switching).
2. Among same-discipline candidates, prefer the one with the lowest total effective cost (see
   [Opportunity cost](#opportunity-cost-of-owned-materials)).
3. Otherwise, prefer the cheapest valid recipe from whatever remains.

## Recipe unlocks and recipe knowledge

A recipe existing in Guild Wars 2 doesn't mean it's usable yet. The tool distinguishes (§6):

- recipes that exist globally in the game,
- recipes your **account** has unlocked (`/v2/account/recipes`; Crafting Profit treats these as
  known for every character, §34),
- recipes a **specific character** can currently use (needs the right discipline and rating too),
- recipes nobody has discovered yet.

Crafting Profit only offers recipes your account already knows. Crafting Discovery is specifically
about the last category — see [Recipe discovery](#recipe-discovery) below.

## Who can craft what: Profit scope vs. Discovery character

Crafting Profit and Crafting Discovery pick their working set of characters differently (this is a
project decision recorded in `DOMAIN_SPEC.md` §2.2.1, so it applies consistently across both views):

- **Crafting Profit** has one scope selector (its former separate character selector was removed).
  It offers:
  - **`All`** (the default) — coordinate a plan across every synced character.
  - **A specific discipline** (e.g. "Chef") — coordinate a plan across every synced character who
    has that discipline.
  - **A specific character + discipline** (e.g. "Armorsmith lvl 500 — Nbt Anch") — restrict the
    plan to exactly that one character and discipline.
- **Crafting Discovery** uses one **Character / discipline** selector. That character determines eligibility and supplies the inventory context; another character cannot supply materials for the selected character discovery attempt.

### Coordinated crafting and transferable intermediates

When Crafting Profit's scope includes more than one character (`All` or a discipline), it does not
require the whole crafting tree to be craftable by a single character. Instead it builds **one
coordinated plan** and assigns each crafting step to whichever eligible character can perform it
(§2.2.1). For example: Character A crafts an intermediate part, Character B crafts a second
intermediate part, and Character C combines both into the final item — as long as intermediates are
freely tradeable/transferable between characters (not soulbound), this is a valid, intentional
result, not a bug.

Every step is still checked individually for discipline and rating eligibility — "the plan as a
whole is possible" never overrides "this specific character can actually perform this specific
step."

## Account-bound and soulbound materials

Guild Wars 2 has real binding rules, and the tool respects them (§11.1):

- **Account-bound** materials can be used by *any* character on the account.
- **Soulbound** materials can only be used by the *one* character they are bound to. A copy
  soulbound to Character A can never be used to satisfy Character B's step, even in a coordinated
  `All`-scope plan — and two characters each holding one soulbound copy can't be pooled together to
  satisfy a step that needs two.
- Neither account-bound nor soulbound materials can be sold on the Trading Post, so consuming them
  never has a Trading-Post-based opportunity cost (see below).

This is why coordinated crafting assigns steps to specific characters instead of treating all
account materials as one interchangeable pile: bound materials genuinely aren't interchangeable.

## The owned-material pool: bank, storage and characters

For economic analysis, "materials you own" means the combined total of (§9, decision DQ-006):

```text
owned_quantity(item) = material_storage(item) + bank(item) + all character_inventories(item)
```

This is an intentional project modeling choice for *economic* analysis, not a claim about what
Guild Wars 2's in-game crafting station can physically reach at a given moment. If 500 Wood sits in
one character's bags and the bank is otherwise empty, the tool still counts 500 Wood as "owned" —
even though in-game you'd need to move it to a shared location before crafting with it there. Which
character(s) can actually *use* a given owned unit still depends on binding (above): unbound and
account-bound materials are shared across the whole roster; soulbound materials stay scoped to
their owner.

Within one crafting calculation, an owned unit is only ever counted once. If two different
ingredients in the same plan both need Wood, the simulation consumes owned Wood for the first need
before considering the second — it does not let the same 10 Wood "satisfy" two separate 8-Wood and
5-Wood requirements simultaneously (§10).

### Setting aside materials

Bank, Materials and the character inventories let you set aside stock for other goals (§9.1).
Changes save immediately in this browser for the verified account. Turn on **Exclude set-aside
items** in Crafting Profit to apply them; Discovery and Ecto do not use set-aside stock.

- Click a Materials tile to set aside all of that item in material storage. Bank stack clicks
  instead set aside or release that particular current stack; the saved total follows the item
  if you rearrange or split stacks later.
- Right-click and choose **Set aside…** to set aside a fixed amount. With 300 Ectos and a
  target of 250, the remaining 50 stay usable. If stock later falls to 200, all 200 stay set
  aside without reducing the saved target. Four Bank stacks of 250 with a target of 300 initially
  set aside one full stack and 50 from the next.
- Bank, Materials and each character are independent; character stacks can be set aside too
  (per stack, like Bank). Setting aside Bank stock does not also set aside the same item in
  material storage.

Set-aside stock is unavailable as an owned input, including through recursive crafting. The
item itself is still allowed in recipes: the normal crafting rules apply, and **Allow buying**
can permit replacement purchases. A yellow border and notes beside the grid identify finite
targets. The same right-click menu offers **Open Crafting Profit**, which searches the current
recipe results for that material and its possible direct/indirect uses without adding a new
calculation mode.

## Opportunity cost of owned materials

Owned materials are not economically free just because using them costs no cash. If a material
could otherwise be sold on the Trading Post, consuming it sacrifices that sale — its
**opportunity cost** (§11):

```text
opportunity_cost = owned_quantity_consumed × sell_value_per_unit
```

**Worked example** (illustrative numbers, not a real application run): you own 10 units of an
item worth 1 silver each on the Trading Post. Crafting with all 10 costs you 0 copper in cash, but
its opportunity cost is 10 silver — the amount you gave up not selling them. "Cash spent = 0" does
**not** mean "economic cost = 0." Bound materials (above) are the one exception: since they can't
be sold at all, they carry no Trading Post opportunity cost.

That does not make bound materials free (§11.2). The tool recursively values their crafting
ingredients where a recipe exists, even if the account has not unlocked it for actual use.
If a crafting value cannot be established, vendor sell value is the next fallback. Only when
neither provides a value does it use zero with an explicit unvalued-nontradeable diagnostic.
This is a valuation of stock consumed, not permission to buy or recraft it, and a parent's
inclusive cost must not add the same ingredients twice.

## Buying missing materials and budgets

If "use own materials" leaves a shortfall, you can allow the tool to fill the gap by buying on the
Trading Post (§18):

- **Buying disabled**: an unmet requirement is simply reported as blocked — the tool never invents
  a purchase to make a result look complete.
- **Buying enabled**: missing tradable materials may be bought at the selected buy price (see price
  modes below), and that cost is added to the plan's total.

You can also cap how much cash the plan is allowed to spend on purchases (§19). Zero means no
limit; a negative value is rejected. When a positive budget is set, a craft whose purchases would exceed it is
first retried once choosing the lowest immediate cash at each step; it is blocked as over budget
only when that retry still exceeds the budget.

## Materials unavailable on the Trading Post

Crafting Profit uses the normal acquisition paths for every ingredient. It may consume
usable owned material, craft it through an allowed recipe, or buy it when buying is
enabled and a usable Trading Post quote exists. If none of those paths can satisfy a
requirement, the parent craft is unavailable. An item ID absent from the synchronized
Trading Post price ID list is not rejected for that reason alone. A missing quote does
not provide a free purchase; the normal unavailable-price behavior applies.

The former "Allow non-Trading-Post materials" checkbox was intentionally removed.
Its enabled behavior is now the only behavior.

## Choosing between crafting and buying an ingredient

When an ingredient could be either crafted or bought, the tool picks whichever path has the lower
**total effective cost** (except in the cheaper-cash retry under a positive budget, which compares immediate cash first) — cash cost plus opportunity cost — not whichever path spends less cash
right now (§22, decision DQ-002). This matters because owned materials are never treated as "free"
just because using them requires no new purchase.

**Worked example** (from `DOMAIN_SPEC.md` §22, illustrative numbers):

| Option | Cash cost | Opportunity cost | Effective cost |
|---|---|---|---|
| A — craft the intermediate from owned materials | 0 copper | 80 copper | 80 copper |
| B — buy the intermediate instead | 60 copper | 0 copper | 60 copper |

Even though Option A spends no cash, the tool chooses **Option B**, because 60 copper of total
economic cost is lower than 80. The cash figure (60 copper) is still tracked and shown separately,
since it's what you'd actually need to spend.

## Trading Post price modes: instant vs. listing

The Guild Wars 2 Trading Post exposes two prices, and which one applies depends on the transaction
(§20):

| Action | Mode | Price used |
|---|---|---|
| Buying | **Instant buy** — accept an existing sell listing | the *sell* listing price |
| Buying | **Listing buy** — place/match a buy order and wait | the *buy* order price |
| Selling | **Instant sell** — accept an existing buy order | the *buy* order price |
| Selling | **Listing sell** — list the item and wait for a buyer | the *sell* listing price |

These terms are kept explicit throughout the tool (and this guide) because "buy price" and "sell
price" are genuinely ambiguous without saying whose side of the trade you mean.

## Selling fees: the 15% deducted from profit

Guild Wars 2 charges a 15% Trading Post fee on sales, and the tool applies it as a flat 15% of the
sale value (§25, decision UD-011). It is a **profitability** model, not a transaction model: the
game's real fee is two separately rounded components each with a 1-copper minimum, and those
copper-level differences are deliberately not modelled here.

Crafting Profit and Discovery deduct the fee **once in the backend**, when valuing profit;
their displayed market quotes and gross output values are unchanged. Ecto applies its
separate browser calculation described below:

- **Crafting Profit** subtracts it from output revenue when computing profit:
  `profit_per_craft = output_revenue - 15% of output_revenue - purchased_material_cost - opportunity_cost`.
  Profit is after the fee.
- The Crafting Profit table shows **Materials | Sell value | Profit | ROI**, all for every craft the row
  counts. **Materials** is what the crafts really use: your owned materials at the value Profit
  charges for them plus the materials you buy (the detail shows the two parts). **ROI** is Profit
  divided by Materials in whole percent, so it tells which craft makes the best use of your gold;
  it shows "—" when Materials is 0 or something is unknown.
- Every **displayed price stays gross** — the item sell price, Output Revenue, Total Sell Value and
  the Instant Buy / Instant Sell quotes are the raw Trading Post numbers, with nothing deducted. So
  Sell value minus Materials will not equal Profit; the difference is the fee.
- **Ectoplasm Salvage** deducts the same 15% once, from the **expected gross value of the Crystalline
  Dust one ecto recovers**, before computing net cost per ecto and cost per 1000 Luck (§46–§47):
  `expected_gross_recovered = selected gross Dust price × expected Dust per ecto`, then
  `15%` off that one amount. The expected yield is a fraction and is never rounded up into whole Dust
  sales first, and the fee touches only the recovered-material sale side, never the ecto acquisition
  cost or the Luck amount. Its calculation shows **Dust value after TP fees**, consumed Ecto
  value and salvage-tool cost separately. The Dust unit quotes stay gross. Effective Luck
  cost includes the tool's coin usage; any Gem usage remains a separate additional cost.
  **Cost per 1,000 Luck** and Magic Find targets use the selected tool, yields and price modes.

In the Crafting Profit and Discovery calculation details, Profit and Total Profit carry a small
"after 15% TP fees" note for exactly this reason.

## Unavailable prices and blocked results

A missing Trading Post price is never treated as "free" (§21). If a required purchase has no usable
quote, or a quote of zero or less, the requirement becomes **price unavailable** rather than a
silently-completed calculation. The same principle extends to every reason a crafting path can fail
— the tool keeps the *reason* rather than just showing or hiding a row (§42):

| Status | Meaning |
|---|---|
| `NO_RECIPE` | No valid recipe is available for this item under the current settings. |
| `BUYING_DISABLED` | A shortfall exists and buying is turned off, so it can't be filled. |
| `DAILY_LIMIT` | This daily/time-gated craft is not performed because daily crafts are off. |
| `CYCLE_DETECTED` | Resolving this item's ingredients looped back on itself; that path stops rather than recursing forever (§15). |
| `PRICE_UNAVAILABLE` | A required purchase has no usable Trading Post price. |
| `RECIPE_NOT_ALLOWED` | The only recipe(s) found aren't allowed in this analysis (wrong discipline/character/context, §29). |
| `INSUFFICIENT_BUDGET` | Completing the plan would exceed the purchase budget. |
| `MATERIAL_LIMIT` | The plan would require more than 2,500 units of one material item ID. |
| `VALUE_RANGE` | Quantity or money arithmetic would exceed the calculation's supported range. |
| `WORK_LIMIT` | The calculation spent its work budget before every alternative was checked; the result is a limited prefix, not a proven maximum. |
| `WALLET_UNAVAILABLE` | The recipe consumes a currency (for example Research Notes) and the account's balance is unknown. Unknown is neither zero nor unlimited. |
| `INSUFFICIENT_CURRENCY` | The known wallet balance, with any verified production source, cannot pay the recipe's currency requirement. |

These are backend diagnostic reasons, not a normal table's Status column. The comparison
tables and selected-result panels show no row-state label at all, neither for a missing result, an
unreported state, an unrecognized code nor any reason above. Both tables keep only the recipe
label's "Incomplete" hint for `WORK_LIMIT` and the "≈ est." hint for an estimated yield, and show
the explicit "not supplied" marker for a missing value. The resolution tree keeps
item-specific sourcing quantities and uses **Not craftable** or **Not available on TP** only
where the corresponding facts are known. A failed path alone does not prove that no crafting
path exists. Missing values remain distinct from zero. In Profit, a reason can explain why the
*next* craft stopped after valid earlier crafts; it does not invalidate those completed crafts.
The question of feasibility remains separate from profitability (§41).

## Daily-limited crafting

Some Guild Wars 2 recipes can only be crafted a limited number of times per day — a real game
mechanic. The tool intentionally does **not** track whether you've already used today's allowance
on a given item (§31, decision DQ-005): daily craft state simply isn't part of what gets
synchronized from the account.

The `allowDailyCrafts` setting controls only daily crafting. When on, the planner crafts
daily/time-gated outputs as often as the other settings allow, with no per-plan limit, and continues
crafting their parents. When off, those recipes are not
executed. Owned daily items remain usable when `useOwnMats` is on, and Trading Post purchases
remain controlled solely by `allowBuying`; daily-craft selection never turns buying on. See
[`DOMAIN_SPEC.md` §32–§33](../DOMAIN_SPEC.md#32-daily-craft-strategy).

## Recipe discovery

Crafting Discovery answers a different question from Crafting Profit: not "what's profitable" but
"what can this character discover next." A recipe qualifies as a discovery candidate only when all
of the following hold at once (§34–§35):

```text
recipe is discoverable through normal ingredient discovery
AND recipe is not unlocked for the account
AND the selected character does not already know the recipe
AND the selected character has the recipe's crafting discipline
AND recipe.minimum_rating <= character.current_rating
```

Recipes learned some other way (for example, vendor-sold recipe scrolls) are not eligible for the
Discovery system and are not presented as discovery candidates (§34). Discovery works per character (§34,
§35, owner decision 2026-12-03): a recipe known only by another character is still a candidate for
the selected character, as in the game.

Discovery also shows a market-based comparison: the output's value minus the market value of all
ingredients (**Materials**) in one price mode, the **Prices** setting ("Worst case – instant" or
"Best case – listing"). It does not depend on your inventory, so it has no "use own materials" or
"allow buying" setting. An ingredient that cannot be traded counts at its crafting cost; an output
with no Trading Post price shows "—"; an output that cannot be listed (account-bound or soulbound)
shows "?" (unknown value, not a loss). **ROI** is profit divided by Materials in whole percent. The
**Only with owned materials** checkbox only hides recipes you could not discover from owned
materials without buying; the selected result's detail keeps the personal view (owned, missing, to
buy). But a negative discovery profit does **not** make a discovery a bad idea — discovering a recipe has
real value beyond immediate profit (crafting rating progress), so profit here is informational,
not an eligibility filter (§37).

## The 250-craft simulation cap

To keep calculations bounded, the simulation intentionally stops evaluating further crafts of the
same recipe once it reaches **250 crafts**, even if materials would allow more (§28, resolved
decision UD-003). This is a deliberate project/performance limit, not a Guild Wars 2 rule, and
there is currently no separate visible "this was capped" indicator beyond the number itself.

**Worked example** (illustrative, not a measured result): suppose you own enough materials to
craft a recipe 300 times, each craft producing 5 copper of profit. The displayed craftable count
will be **250**, not 300, and total profit will be `250 × 5 = 1,250 copper` (12 silver 50 copper) —
not the 1,500 copper that would be mathematically available. The un-simulated 50 crafts are not
reported as "unprofitable"; they simply were never evaluated.

### The separate material and numeric bounds

A candidate recipe plan can require at most **2,500 units of each material item ID** (§42).
Count repeated ingredient requirements, nested requirements and all accepted batches together,
whether their units come from stock, crafting, purchases or reused surplus. This is ten ordinary
250-item stacks of demand for one material, not ten stacks total across every material, and it
does not cap the quantity you may set aside in Bank or Materials.

An attempt that crosses this bound stops before expanding the excessive requirement and rolls
back. Profit retains earlier complete batches; Discovery's single attempt is unavailable if it
cannot fit. Alternative eligible recipes or a direct purchase can still work if they fit the
same rules. Speculative paths that lose do not consume the winning path's allowance.

Quantity and money calculations are also checked for range errors. A large multiplication must
never wrap into a negative purchase cost or a fabricated enormous profit. Such an attempt has
the `VALUE_RANGE` diagnostic instead. These bounds limit work and arithmetic; they are distinct
from both the 250-craft cap and the default **Show 250** displayed-result setting.

## Craft count, produced quantity and requested quantity

A single recipe execution ("one craft") can produce more than one copy of its output item, so the
tool distinguishes three different numbers (§16):

- **Craft operations** — how many times the recipe is actually executed.
- **Produced quantity** — total output items that results in.
- **Requested quantity** — how many output items were actually needed.

**Worked example**: a recipe produces 3 items per craft, and 5 are needed.
`craft operations = ceil(5 / 3) = 2`, so `produced quantity = 6`, leaving `1` excess beyond the
`5` requested. That leftover unit is not wasted — it stays available for reuse within the same
simulation (for another branch needing the same item, or a later repeat of the same recipe) before
any additional copies are obtained (§17). Only once the entire requested plan finishes does any
still-unused surplus stop receiving further credit — it is not retroactively turned into extra
profit.

## Profit per craft, profit per output item and total profit

These are three related but distinct numbers, and the tool keeps them separate rather than
collapsing them into one figure (§24–§27):

```text
trading_post_fee = 15% of output_revenue
profit_per_craft = output_revenue - trading_post_fee - purchased_material_cost - owned_material_opportunity_cost
total_profit = total_gross_output_value - total_fees - total_purchase_cost - total_owned_material_value
```

where `output_revenue = selected_output_sell_price × recipe_output_count` (i.e. revenue for *one*
craft, which may cover more than one output item if the recipe has an output count above 1).
Total costs come from every accepted batch in the simulation. Stock can run out and the
acquisition path can change, so the first craft's profit is not generally multiplied by the
craft count. Multiplication works in the example below because every batch has identical costs.

**Worked example** (illustrative, not a measured result): a recipe produces 2 Potions per craft.
Each Potion sells (instant sell, at the gross price the tool displays — see
[Selling fees](#selling-fees-the-15-deducted-from-profit)) for 20 copper, and each craft
needs 2 Herbs bought at 10 copper each, with nothing owned:

```text
output_revenue per craft = 2 Potions × 20 copper = 40 copper   (gross, as displayed)
trading_post_fee per craft = 15% of 40 copper = 6 copper
purchased_material_cost per craft = 2 Herbs × 10 copper = 20 copper
opportunity_cost per craft = 0 (nothing owned)

profit_per_craft      = 40 - 6 - 20 - 0 = 14 copper
profit per output item = 14 copper / 2 Potions = 7 copper per Potion
```

If the simulation reaches the 250-craft cap for this recipe, `total_profit = 250 × 14 copper =
3,500 copper` (35 silver) — again, capped at 250 crafts regardless of how many more might otherwise
be possible. Total Sell Value for those crafts stays gross at `250 × 40 = 10,000 copper`.

## Assumptions and data freshness

Two kinds of "how fresh is this" matter, and both are worth remembering when reading a result
(§39–§40):

- **Account data** (inventory, bank, recipes known) reflects the last time the account was
  synchronized from the Guild Wars 2 API, which can lag behind actions just taken in-game.
- **Trading Post prices** reflect the last price refresh, not a live, guaranteed future transaction
  price — actual prices can move between analysis and any real purchase/sale.

A result is never withheld while those inputs are being brought up to date. When either kind has
expired, the Crafting Profit page (and Discovery) shows the ordinary result calculated from whatever synchronized
last — the mathematics in this guide, applied to older inputs — and marks it **"Stale data –
refreshing…"** while the refresh runs. The two kinds stay reported separately, because they are
refreshed by two different mechanisms. The results are replaced automatically once the refresh has
finished and the recalculation has come back, and until then the search, filters, sorting and the
selected recipe stay as they were. If the refresh cannot finish, the displayed results remain and
the page says so with a retry instead of waiting indefinitely. When no account data has ever
synchronized, no result is shown at all: nothing is assumed about an account the application has
not yet read.

Every number in this guide's worked examples is illustrative only. It demonstrates how the rules
combine, not an actual measured application result.

## Current limitations and follow-up

The calculator uses synchronized snapshots, not live guaranteed transactions. Crafting Profit
prices instant buy and instant sell at order-book depth for rows that show a profit
([§20.1](../DOMAIN_SPEC.md#201-order-book-depth-crafting-profit)). Discovery, the listing modes and
rows without a profit use the unit TP quote, which does not establish that the whole requested
quantity can trade at that price (§20). Daily cooldown usage is not observed, and both simulation
bounds above are intentional project limits.

Turning off both owned materials and buying does not bypass recursive crafting. The former
direct-ingredient worthiness shortcut has been removed; the normal recursive simulation decides
whether any permitted path remains.

[`docs/KNOWN_PROBLEMS.md`](../KNOWN_PROBLEMS.md) is the maintained register of remaining defects
and optimization candidates. If a result disagrees with this guide, check that register and the
normative specification rather than relying on historical gap lists.

## Where to go next

- [GLOSSARY.md](GLOSSARY.md) — terms and frequently asked questions.
- [`docs/DOMAIN_SPEC.md`](../DOMAIN_SPEC.md) — the full authoritative rule set this guide summarizes.
- [`docs/ARCHITECTURE.md`](../ARCHITECTURE.md) §1 — why this guide exists and how it
  is meant to be kept up to date.
- [`docs/KNOWN_PROBLEMS.md`](../KNOWN_PROBLEMS.md) — current defects, risks and technical debt.
