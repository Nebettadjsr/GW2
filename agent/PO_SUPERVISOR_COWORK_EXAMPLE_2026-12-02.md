# Product Owner and supervisor co-work: an example (2026-12-01 to 2026-12-02)

How the Product Owner (PO) and the supervisor took three topics from idea to production in two days:
the **Order Book** theme, a **second coder** in the workflow, and **Crafting Profit load times**. It shows
who decided what, when the supervisor asked and when the owner had already said enough, and what came
out. Times are UTC, taken from the session log and `git log`.

## 1. Starting point (2026-12-01, morning)

| | State |
|---|---|
| Workflow | One coder run at a time. Story → coder → Codex review → CI → merge gate → supervisor deploys. Idea-to-production process written down the day before ([Development workflow](DEVELOPMENT_WORKFLOW.md), steps 1-7). |
| Product | Crafting Profit priced every recipe at the best Trading Post price only, as if any quantity were available at that price. A red "TP price" warning stood in for the missing depth. |
| Crafting Profit load (default settings, page reload until the first row, owner's account) | 4.0 s / 1.9 s / 2.6 s |
| Own materials + buying | Not measured. Every settings click started its own calculation (no debounce, no cancel, no cache). |

## 2. The assignments

The owner gave three assignments, each short and with the goal already stated:

1. **Order Book** (2026-11-30 idea, 2026-12-01 06:02 "dann mal her mit den questions fürs order book"): calculate with the
   real order book instead of the best price only, and show the player where it changes a result.
2. **Second coder** (2026-12-02 06:09): "can we have more than one coder, technically, and does it make sense?"
   Then, after the answer, "track 1 vs 2 coders so YOU can choose how many agents you send, with clean rules".
3. **Load times** (2026-12-02 05:01 investigate "if you have nothing to do today"; 13:30 "der Reihe nach
   abarbeiten, bis wir da sinnvoll sauber sind und keinen Quatsch im Code haben, der uns Performance kostet").

Standing instructions the owner had given beforehand, so they did not need a question:
deploy without asking; use the owner's read-only GW2 key for tests; the local database is a throwaway
copy; minimal UI text; no layout shift; the performance check method for Order Book (owner's key, fresh
data, time until the list shows, 2026-12-01 06:13); "+1 s is not a KPI, it is a number I want to know"
(10:20); "rows we can craft at a loss must still appear" (11:32).

## 3. The path

### Order Book (2026-12-01)

| Time | Who | What |
|---|---|---|
| 06:02-06:28 | supervisor asks, owner answers | **Question round 1**: one batch of 6 questions (scope, which prices, refresh interval, what to limit, which price to display, how to measure). Owner: "so übernehmen, Arbeit starten". |
| 06:28-08:31 | supervisor | Technical analysis with measurements on real data (order book size 17.8 MB, 3.9 s download, 205-363 items per setting, only profitable rows need depth). |
| 08:31-10:42 | supervisor asks, owner answers | **Question round 2**: proposal "limit the planned crafts to the best count" (owner: yes, "no use crafting 50 if the 13th loses money") and decisions D1-D4. Owner: "vergiss die Pause, mergen tust du". |
| 11:59 | supervisor | Idea, requirements and specification merged (#550, then #562 after the owner's loss-row note). |
| 12:37-15:50 | coder ×7 stories, supervisor reviews and deploys | Theme #558 implemented: table, shared ten-minute refresh, depth function, profit rows, UI, How-to text, performance check. |
| 16:57-17:59 | owner tests on production | Owner review (step 7): "I don't know what to look for." Wording, a too-quiet note, an "About TP prices" popup with an example, the stale-detail text, a "hidden by filters" button. **Question round 3**: the supervisor asked whether owned materials are valued after the 15 % TP fee (owner: yes; the planner chooses the cheaper route itself). |
| 19:00-23:23 | supervisor specs, coder ×7 stories | Owner findings as specs (#569, #572) and stories (#570-#589), deployed the same evening. |
| 12-02 05:01 | owner | "Order book sieht gut aus." Theme accepted. |

### Second coder (2026-12-02)

| Time | Who | What |
|---|---|---|
| 06:09-06:18 | owner asks, supervisor proposes | Supervisor answer: yes, when the stories touch disjoint files; rules, a log to compare 1 vs 2 coders, one report section per coder. Owner: "ja genau, so machen wir das". No question from the supervisor was needed. |
| 07:34 | supervisor | Harness change #598: coder runs per issue, an `in-progress` mark, [Parallel coders](PARALLEL_CODERS.md) with rules and a log. |
| 07:48-23:06 | supervisor | Four parallel pairs run and logged (UI round 2 twice, load times twice). |

### Load times (2026-12-02)

| Time | Who | What |
|---|---|---|
| 11:38 | coder (investigation story) | Report: where the time goes on synthetic data; three POSTs per settings change; no result reuse. |
| 12:55 | supervisor decides | Starts the two safe fixes in parallel without asking: debounce + cancel (frontend, #613) and a 60 s result cache (backend, #614). |
| 13:30 | owner | **The only question round on this topic** (bigger options as stories?). Answer: work through it until clean. |
| 14:51-17:31 | supervisor + coders | Measure first: Server-Timing per stage (#617) shows real data differs from the synthetic report (depth 4-5 s, not 1.9 s). Depth reuse (#624: 4.5 → 1.3 s). Plan split (#626). |
| 17:31 | supervisor decides | Skip rule for the second plan variant in **shadow mode** (#628): it never changes a result, it only counts. Real data: only 23 of 12,829 recipes skippable, 0 violations, so **not switched on**. |
| 18:00-23:06 | supervisor profiles, coders fix | Java Flight Recorder profile on a local copy with the owner's key, one story per hotspot, each measured on real data **before** merging: recipe index rebuilt per row (#630), double stock check and full state copy (#633), boxed maps → primitive maps (#635), cached owner check (#637), last lookups and copies (#639). |
| 23:06 | supervisor decides | Stop: the profile now shows real planning work. Further gain needs an algorithm change, which is the owner's decision. |

Workflow problems the supervisor fixed on the way, in its own PRs:
the flaky container smoke (root cause: `mvnw -q` hid a dependency download error; #619 retry with pauses, #622);
the story selector missing fresh issues (#631 reads the requested issue directly); `cross-spawn` alert (#623).
One stays with the owner: commits the coder pushes with the bot token sometimes start no CI, until
`GW2_AUTOMATION_TOKEN` gets Contents: Read and write.

## 4. What the supervisor decided on its own

- Cut each theme into stories, the order, and which two run in parallel.
- Measure before optimizing (Server-Timing first), and measure each fix on the owner's real data before merge,
  because synthetic numbers hid the real hotspots twice.
- "Results identical" as a hard criterion for every performance story, proven by equivalence tests whose recorded
  digests were never changed.
- Shadow mode for the one risky rule, and the decision not to switch it on.
- Accepting deferred criteria with a written reason, rather than another rework run.
- Declining a Codex finding that would have collided with the parallel story.
- When to stop, and to recommend not doing the algorithm change now.

## 5. Results

### Product

| When | Coders | Order Book | Default settings | Own materials + buying (50g) |
|---|---|---|---|---|
| 2026-12-01 morning | 1 | no | 4.0 / 1.9 / 2.6 s (page) | not measured; one calculation per click |
| 2026-12-01 evening | 1 | **live** | about 3.0 s (page) | 8-17 s (owner) |
| 2026-12-02 noon | 1 or 2 | live | | 12.6-16 s **per calculation**, three calculations per settings change |
| 2026-12-02 23:06 | 1 or 2 | live | about 2.9 s (server) | **about 5.3 s, one calculation**; the same request within 60 s: 0.5 s |

Measurement note: the morning values are page time until the first row; the evening values from 2026-12-02 are the
server's own `Server-Timing` total. The own + buy values are the same method before and after
(production, owner's account, fresh prices).

The own + buy calculation in stages (production, 50g):

| Stage | Noon 2026-12-02 | 23:06 |
|---|---|---|
| Load data | 0.4 s | 0.4 s |
| Plan | 8-10 s | 4.1 s |
| Order book depth | 4-5 s | 0.7 s |
| Total | 12.6-16 s | 5.3 s |

What the player has now: Crafting Profit counts the real order book (a recipe that only pays for the first
12 crafts shows 12, with the reason), plain wording and an "About TP prices" popup with an example, and a page that
answers about **3x faster** with own materials and buying, sending one calculation instead of three.

### Workflow

| | 2026-12-01 | 2026-12-02 |
|---|---|---|
| Coders at the same time | 1 | up to 2 |
| Coder PRs merged | 15 | 21 |
| Supervisor PRs merged (specs, harness, docs) | 6 | 7 |
| Wall time of the 4 parallel pairs | | 4 h 40 min instead of about 7 h 25 min serial (−37 %), no merge conflict |

Two days, 39 stories, 36 coder PRs, 13 supervisor PRs, every one deployed the same day.

### Owner time

Four question rounds in two days, each one batch: three for Order Book, one for load times, none for the second coder.
The rest of the owner's input was the production review after Order Book went live, and the UI review decisions,
a separate topic.

## 6. What made it work

- **The owner states the goal and the finish line, not the steps.** "Until it is clean and nothing costs
  performance for nothing" was enough to run nine hours without a question.
- **Standing permissions are written down once** (deploys, key, throwaway database), so they never block a run.
- **Questions come in batches**, only for real product choices.
- **The owner reviews on production**, and each finding becomes a story the same evening.
- **Every claim has a number from real data**, and the number is checked before merge, not after.
