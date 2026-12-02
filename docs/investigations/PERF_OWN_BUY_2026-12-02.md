# Crafting Profit speed with own materials + buying (STORY-PERF-416)

Investigation only: no production code changed. Date 2026-12-02.

## Facts, inferences, recommendations

Facts come from the supervisor's production timings (given in the issue), from reading the code, and from the
measurement below. Inferences and recommendations are labelled.

## 1. Measurement (acceptance criterion 1)

Tool: `backend/src/test/java/craft/OwnBuyPerfMeasurement.java`. Its name does not end in `Test`, so the default suite never runs it.

```
cd backend
./mvnw -o test -Dtest=OwnBuyPerfMeasurement -Dsurefire.failIfNoSpecifiedTests=false \
  -Dperf.recipes=12000 -Dperf.runs=3 -Dperf.threads=2
```

Data: synthetic and seeded (Random 416), no production data and no account key. 12,000 recipes (40 % intermediates over
400 raw materials, the rest final items with 2-4 ingredients), about 12,400 priced items, about 920 owned stacks,
two crafters. Planning ran in a `ForkJoinPool` of 2 threads, like the 2-core server (parallel streams in the planner run
in it). The depth replay runs sequentially, like `CraftingProfitService.applyDepth` (a plain loop over the eligible rows); a parallel variant is measured separately and is an option, not production behavior. Medians of 3 runs after a warm-up, on a CI runner (not the production host).

| Stage (12,000 recipes, 2 threads) | Default (own, no buy, 1g) | Own + buy (50g) |
|---|---|---|
| Per-recipe planning, `evaluateAllCoordinated` (candidates a + b when both flags are set) | 236 ms | 1,450 ms |
| Rows eligible for order-book depth (profit > 0) | 72 | 491 |
| Depth step 1: `captureAcceptedCoordinated` re-simulation | 9 ms | 97 ms |
| Depth step 2, production (sequential): `OrderBookDepthPlanner.plan` + `evaluateLimitedCoordinated` replay | 36 ms | 319 ms |
| Domain total (production, sequential depth) | about 281 ms | about 1,866 ms |
| Option only: depth step 2 in parallel on 2 threads | 32 ms | 279 ms |

Timings vary by about 20 % between runs on the shared CI runner (an earlier run gave planning 1,172 ms); read them as orders of magnitude. Depth is about 22 % of the own + buy domain time (capture + replay 416 of 1,866 ms), planning about 78 %.

Same measurement with 1 thread (earlier run, before the sequential-depth correction; planning only is comparable): planning 282 ms / 1,420 ms, so the
second core buys only about 1.2x on this data.

Candidate split (sequential, one thread, own + buy, same data): (a) per-craft cheapest 676 ms, (b) owned-first
620 ms. So (b) costs about 48 % of the own + buy planning. (b) displaced (a) for 1 of 12,000 recipes; for 1,654 recipes
that craft at all, (a) and (b) had the identical total profit; 10,342 recipes craft nothing under either candidate.
Smaller run (3,000 recipes): planning 31 ms vs 358 ms, (a) 128 ms, (b) 121 ms, (b) wins 0.

Not measured, and why:
- **Input loading** (inventory, wallet, characters, prices, items, graph through `CraftingGraphCache`, order books) and
  **mapping/JSON serialization** need a populated PostgreSQL and the mapper; the harness is domain-only. Both are
  the same for default and own + buy except the row count and order-book rows, so they are not the source of the
  extra 7 to 14 s. The supervisor's default timing of 1.8 s on production is the upper bound for everything except
  own + buy planning and depth (inference). Measuring them needs the owner's machine or a fixture-filled database
  and is a follow-up if wanted.
- Synthetic data are lighter than production: production default takes 1.8 s in total, here planning is 0.2 s. The
  ratio own + buy / default is 6.6x here; production shows about 5x to 9x (9 to 16 s vs 1.8 s), so the shape matches but
  absolute numbers do not transfer. A real-data profile on the owner's data set remains the decisive check.
- The data set has little owned-stock/purchase interplay (b wins 1 of 12,000), so the share of rows where (b) matters
  on real accounts is unknown. This is the key unknown for option 1.

## 2. Why three POSTs, and what can be reused (acceptance criterion 2)

Facts from the code:
- Every control in `ProfitSettingsForm.vue` emits `apply` on change; `CraftingProfitScreen.vue` calls
  `profit.applySettings`, which calls `requestProfit(currentRequest())`: one `POST /api/crafting/profit` per
  change. There is no debounce, so each edit of own materials, buying, or a Max buy gold/silver/copper field sends one POST.
- `requestProfit` drops the answer of a superseded request (`newestRequestId`), but nothing cancels the HTTP request
  (no `AbortController` on the profit path), so the backend still finishes every superseded calculation.
- When an answer is provisional (stale inputs), `runRecovery` recalculates after the advertised refresh task; and
  when a selected detail was calculated for newer inputs than the list, the page calls `retryRefresh`
  (`runRecovery(true)`), which resubmits the same request. Those are the follow-up POSTs without a settings change.

Inference: the three POSTs the supervisor saw are the settings change, the Max buy change (a separate event from the
same form), and a follow-up resubmission by recovery or by the newer-detail refresh. I did not reproduce the exact trigger of the third
in a browser; that needs the owner's setup or a browser journey.

Reuse on the backend: `CraftingGraphCache` caches only the immutable recipe graph. In `CachedCraftingProfitService.profit`
every call opens a snapshot session and runs `reload(choice, settings)` end to end (planning, then `applyDepth`);
I found no cache of plans or results keyed by inputs. So an identical POST (same settings, same input generation)
repeats the full cost. Inside one POST the depth step re-simulates: `captureAcceptedCoordinated` runs the full
candidate pair (a)+(b) again for each eligible row (new `RecipeSimulator(..., 0, true)` with both flags set), and
`evaluateLimitedCoordinated` runs the selected plan again plus a replay (`replaySelectedRoute`). Per eligible row
that is roughly 2 + 2 + 2 simulations instead of 2.

## 3. Options (acceptance criterion 3)

Gains are for the own + buy request; they are estimates from the measurement above and the supervisor's production numbers.

| # | Option | Expected gain | Risk | Size |
|---|---|---|---|---|
| 1 | Skip candidate (b) when it cannot differ from (a): for example run (b) only if (a) consumed owned stock via a purchase, or when no ingredient of the tree is both owned and buyable. The cheap pre-test is "(a) already used owned-first order for every owned ingredient". | Up to about 48 % of planning here (620 of 1,296 ms sequential); on production perhaps 3 to 6 s of 9 to 16 s. Real gain depends on how often (b) differs on real accounts: unknown (1 of 12,000 here). | Medium: DOMAIN_SPEC section 22 requires the better of both; a wrong skip changes results silently. Needs an equivalence test (skip result == full result) over many generated trees. | M |
| 2 | Reuse the unit-quote plans in the depth step: keep the accepted crafts and the selected plan from the first simulation of eligible rows instead of `captureAcceptedCoordinated` + replay re-simulation (return crafts from `evaluateAllCoordinated`, or capture only for eligible rows in the same pass). | Depth stage 416 ms of 1,866 ms here (about 22 %); on production about 1 to 3 s. | Medium: crafts captured during planning cost memory for every row, and AC-OB-3 capture mismatches must still be detected. | M |
| 3 | Cache the result per input fingerprint (account, settings, input generation/markers, books version) for a short time, with single-flight for identical in-flight requests. | An identical follow-up POST costs about 0; the repeated POST in the three-POST sequence becomes free (one of three, about a third of the total). | Low to medium: the fingerprint must contain every input (snapshot generation, settings, protection, order-book version); memory per account; invalidate on refresh. A stale hit would show wrong profit. | M |
| 4 | Avoid duplicate UI requests: debounce Max buy edits and settings changes (for example 400 ms), abort superseded requests (`AbortController`), and send one request for a Max buy edit. | Removes up to 2 of 3 POSTs for the interaction (the user sees the final answer after one calculation instead of three, because the backend works on superseded requests today). | Low: frontend only; an aborted request must not leave the UI in a loading state; the superseded id logic exists already. | S |
| 5 | Parallelize the depth loop: `applyDepth` is sequential today; measured parallel replay on 2 threads saves 40 ms of 319 ms (about 12 %) of the depth step, about 2 % of the total. Planning already uses `parallelStream` and gains only about 1.2x from the second core. | Under 5 % of the request | Low, but contention with other requests on the 2-core host; not worth it alone. | S |
| 6 | Skip depth for unchanged books/inputs by reusing a row's earlier depth result per row fingerprint. | Depth stage only (about 22 %), subsumed by option 2/3. | Medium | M |

### Recommended order (recommendation)

1. **Option 4** first: smallest, lowest risk, removes the duplicate work the user actually waits for (superseded and repeated
   POSTs), independent of the domain rules.
2. **Option 3** with single-flight: makes the unavoidable repeats (recovery resubmission, order-book follow-up)
   free; moderate size, no domain-rule risk when the fingerprint is complete.
3. **Option 2**: removes the depth re-simulations without changing results (outputs must stay identical, which is testable
   against the current implementation).
4. **Option 1** last, and only after a real-data profile shows how often (b) differs: highest gain but changes domain behavior
   and needs an equivalence proof.

Before 1 and 2, one profile on realistic data (the owner's machine or a fixture-filled database) should confirm the split
into loading, planning, depth and serialization, since this investigation measured only the domain stages.

## Limits

Synthetic data, CI hardware, domain stages only; no browser journey for the third POST; no live API or production data was used.

## Real data (2026-12-02)

Production `Server-Timing` (STORY-PERF-417), owner's account, 2-core host (supervisor's readings, not reproduced here):

| Request | load | plan | depth | map | total |
|---|---|---|---|---|---|
| default | 0.3-0.6 s | 0.5-1.7 s | 0.9-1.3 s | < 0.2 s | |
| own materials + buying, Max buy 50g | 0.3-0.5 s | 8.3-10.1 s | 4.0-5.2 s | 0.1-0.5 s | 12.6-16 s |

On real data depth is about 30 % of the own + buy request (the synthetic measurement above showed 22 %).

What STORY-PERF-421 changed (option 2 above): the planning pass now keeps the accepted crafts and the selected plan
(route) of the depth-eligible rows only (`PlanCapture`), and the depth step uses them instead of
`captureAcceptedCoordinated` plus a replay that selects the plan again. Per eligible row only the depth-limited replay
runs. Results are unchanged (`DepthPlanReuseEquivalenceTest` compares row by row with the previous path). Same synthetic
data and seed, 12,000 recipes, 2 threads, own + buy 50g, medians of 3 CI runs: depth capture + plan + replay 77 + 206 =
283 ms before, 132 ms after (default request: 21 ms before, 26 ms after, within noise); planning is unchanged (about 1.13 s).
The request also reports how many recipes had both candidates evaluated and how many chose candidate (b) (INFO log
`candBWon`/`candEvaluated` and `Server-Timing` `candB;desc=<won>/<evaluated>`), the evidence for option 1.
