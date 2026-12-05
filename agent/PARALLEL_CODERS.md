# One or several coders

Owner request 2026-12-02. The supervisor decides per dispatch how many coder runs work at the same time.
This file holds the rules and the evidence behind them. Update the log after every parallel round and
sharpen the rules when the log shows a pattern.

## Rules

1. **Default is one coder.** Use parallel runs only when every rule below holds.
2. **At most two at the same time** until the log shows at least five clean parallel rounds. Then a
   third run may be tried.
3. **No overlap.** The stories must not touch the same files or the same shared building blocks (for
   example `styles.css`, a shared component, a composable or a service that both use). Check the files
   named in each story's Facts. If you are unsure, run them one after the other.
4. **No dependency.** Neither story depends on the other, and neither depends on an open spec PR.
5. **At most one database migration story at a time.** Migration numbers would collide.
6. **Check review findings against the other run.** Before ordering a rework, make sure it does not reach into files the parallel story is changing; otherwise decline it or defer it.
7. **Dispatch with an explicit issue** (`-f issue=N`) for every parallel run. The auto-pick queue is for
   single runs.
8. **Supervision stays complete.** Each run gets its own watcher, and each PR is reviewed and merged
   separately. Merge one PR, update the other (`gh pr update-branch`) and wait for its checks again
   before merging it.
9. **Rework counts as a run.** A rework of story A does not start while story B touches A's files.

Good pairs: frontend and backend stories, documentation-only work beside code, stories in separate
pages or packages. Bad pairs: two stories on the same page, a story and its follow-up, two migrations.

## Experience with one coder (until 2026-12-02)

- **Time per story:** 20 to 45 minutes per run. With Codex review and one or two rework rounds, a story
  takes 1 to 3 hours from dispatch to merge. Wall time is the bottleneck, not cost.
- **Rework is common.** Most larger stories needed at least one rework round after Codex findings
  (examples: #578, #580, #582, and #583 with several rounds). Small UI stories usually pass in one run.
- **Turn limit.** A broad rework can hit the 40-turn limit (#585). Narrow the direction or split the
  story.
- **Selector slips.** The auto-pick took a new story instead of a pending rework once (#581 instead of
  #582). The explicit `issue` input fixes this.
- **Label handling.** Removing `needs-rework` too early let a PR merge without its rework (#588,
  follow-up #589). Remove it only after the rework commit is pushed.
- **Merge order.** Serial merges leave later PRs BEHIND master; each needs `gh pr update-branch` and a
  new check run before it can merge.
- **Process order.** Dispatching before the spec PR merged produced a run against a stale spec (#569).
  Wait for the spec merge.

## Parallel log

One row per parallel round. Outcome: clean, conflict (merge conflict or rework caused by the other run),
or slip (a supervision mistake caused by parallel work).

| Date | Stories | Why they fit | Wall time vs. serial estimate | Outcome | Lesson |
|---|---|---|---|---|---|
| 2026-12-02 | #597 (account icon, PR #600) ∥ #593 (popups, PR #601) | Nav/session/status vs. dialogs/info panels/screenshots; disjoint files | ~1h05 for both (06:36–07:45) vs. ~1h40 serial | clean (no conflict between them; 3 Codex reworks each, unrelated to parallelism; update-branch after the first merge, auto-merge) | Codex reworks, not merges, set the pace; overlapping reworks were easy to supervise one at a time |
| 2026-12-02 | #596 (title row, PR #604) ∥ #594 (set aside, PR #605) | Page title rows vs. set-aside wording/popup; Bank/Materials header was the touch point | ~1h vs. ~1h45 serial | clean, one near-conflict: Codex asked #604 to rebuild the Bank/Materials header that #605 was changing; declined by the supervisor | Check Codex findings against the parallel story's files before ordering a rework |
| 2026-12-02 | #613 (debounce/abort, PR #615) ∥ #614 (result cache, PR #616) | Frontend vs backend, disjoint files | ~1h35 for both (12:55–14:30) vs ~2h30 serial | clean (1 rework #615, 2 reworks #616, all inside own files; smoke flake on #615 rerun) | Frontend/backend split of one perf theme is a good pair |
| 2026-12-02 | #617 (Server-Timing, PR #621) ∥ #618 (smoke Dockerfile, PR #619) | Backend Java vs Dockerfile | ~1h for both vs ~1h30 serial | clean, no rework; #618 left the `.github/` part to the supervisor (coder scope) | Put `.github/` parts of a story into a supervisor PR from the start |
| 2026-12-05 | #687 (selector options once, PR #694) ∥ #691 (AC-OB-10 order-book status, PR #695) | Frontend API layer vs backend Profit service; disjoint files | ~25 min for both (08:23–08:48 incl. the stuck gate) vs ~40 min serial | slip: #694 merged first, #695 went BEHIND, the gate set `needs-rework` while the label was on and did not run again after the branch was already current; supervisor merged by hand (no Codex findings, CI green) | After the first merge, check the second PR at once: if the gate labelled it only for BEHIND, update it, remove the label and arm `gh pr merge --squash --auto` |
