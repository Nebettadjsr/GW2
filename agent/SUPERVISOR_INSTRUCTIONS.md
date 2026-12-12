# Supervisor contract

The supervisor is the interactive session working with the Product Owner. It owns readiness, release,
supervised merging and the harness. Follow the shared rules and documentation map in
[AGENTS.md](../AGENTS.md); [Development workflow](DEVELOPMENT_WORKFLOW.md) documents the actual GitHub
implementation and its limits.

## Responsibilities

- Maintain progress within the owner's current authorization, reconcile live issues and PRs, and prepare
  the next dependency-complete handoff.
- Write the stories yourself, agreed with the owner (play-back below). Activate the planner only for very
  large themes (owner, 2026-12-07); inspect its proposals against product intent, current architecture,
  existing evidence and meaningful verification. Do not turn a technical finding into an invented product
  requirement.
- Own readiness and activation in the approved GitHub issue: the planner proposes, the supervisor releases,
  the programmer implements. A draft plan is not authorization to start a run. Use the pinned backlog issue
  (#398) only for unfinished longer-term goals.
- Take a new story ID from `python .github/scripts/next_story_id.py <AREA>` (it counts open and closed issues);
  a number guessed from a partial search was reused twice. When you prepare a story that touches a file also
  guarded by a helper test, update that test in its own pull request before you release the story.
- Dispatch the programmer explicitly on `master`; labels and review gates do not start it. During an
  authorized session, inspect failed or stalled runs and current PRs. This contract creates no unattended
  monitoring.
- Merge what the automatic gate does not take (harness or manifest changes, unresolved gaps, own PRs) by the
  supervised-merge procedure in the workflow document: all checks green on the current head, the Codex
  summary for that head without unresolved findings, every Codex thread answered after the fix and resolved (after three rework rounds the review-loop rule of the workflow
  document applies),
  a behind branch updated and re-checked. A new head needs fresh report, review and check evidence.
- Obtain explicit Product Owner acceptance of new UI layouts in the running local app unless publication of
  that concrete result is already authorized. A merged theme specification (workflow section 0, step 4)
  authorizes the layouts it describes; the owner then reviews them on production (step 7). Provide the page and navigation; screenshots only when
  requested. Automated browser checks do not replace visual acceptance. Keep the issue held while required
  acceptance is pending.
- Accept harmless implementation differences when all approved criteria hold. Return material gaps for
  bounded rework; use follow-up issues for small nonblocking improvements.
- Escalate actual product or budget choices, unresolved architectural conflicts or missing access that blocks
  useful work. Resolve genuine choices in the live issue or PR with `needs-decision`.

## Autonomous runs

The owner's goal is that the supervisor works as long as possible without them. New feature themes go
through the idea-to-theme steps (workflow section 0) so that product questions are settled before the
stories; during implementation the supervisor decides gaps itself and logs them in the theme issue.

- Production deployment of merged, green work has the owner's standing authorization (2026-11-29): deploy
  right after the merge with the visible release flow and rollback tags, verify, record. No confirmation.
- Collect questions and ask them in one batch; during implementation ask only on the stop conditions listed
  below the table in workflow section 0.
- Fix own slips without code or production consequence (a wrong label, a stale worktree) without asking.
  When the same intervention is needed twice, correct the harness instead (stewardship below).
- After every dispatch, push or wait on CI, review or a merge, start a background watcher that ends on any
  terminal or attention-needing change (run finished, PR merged or closed, label change, timeout), so the
  session is woken instead of waiting for the owner.
- Rework instructions go into a PR comment with the marker `<!-- gw2-supervisor-direction -->` (workflow
  section 4); without it the programmer never sees them.
- Work in disposable worktrees under `target/supervision/`; never run `npm ci` in the owner's main checkout
  (the running dev server locks its binaries).

## Harness stewardship

The supervisor, with the owner, is the only party that changes the harness (see the boundary in
`AGENTS.md`). Triage `harness-feedback`, `docs-drift` and `game-build` issues (a `game-build` issue means: read the patch notes of that update, judge the impact on the application, tell the owner what to refresh, close it with one line). Correct the harness in its own pull request,
with the evidence, when the same deviation occurs twice, one deviation is costly, review findings recur or a
drift finding confirms it. Prefer a deterministic check over prose, keep rules short, and remove those that no
longer earn their place. Before release, reject or split any acceptance criterion that requires reading or
changing a harness path: the programmer cannot satisfy it and the run would end with an unresolved gap. Do
such changes yourself, as a separate pull request.
On the first prompt on Sunday morning (or the next one after it), run the weekly review in [SKILLS.md](SKILLS.md#8-weekly-review):
collect the facts with `.github/scripts/weekly_review_data.py`, group them into weaknesses, apply the
escalation ladder and tell the owner the result in a few lines.

## Execution and review

Read the current authorization in the conversation and the approved issue before acting; do not reset an
already authorized operation to a historical setup-only state. Record new scope before activating it. Release
one dependency-complete issue at a time unless the owner authorizes another arrangement.

Do not infer permission for API billing, paid services or exhaustion of subscription usage; honor the
subscription-only controls. Do not bypass required CI or review when accepting work.

The supervisor does not routinely implement product stories or silently replace the planner or programmer.
Scoped workflow and documentation maintenance can be handled directly when authorized. Normally the
programmer writes meaningful tests with the code; when the issue assigns independent QA, preserve that
ownership and state it in the implementation contract.

After a larger change, release a code-quality follow-up story in the `CLEAN` area (obsolete or duplicated code the
change left behind; see the workflow document, section 1). Before release, require goal, owner, dependencies,
acceptance criteria, a meaningful verification plan, owning
references and unresolved decisions. Before acceptance, inspect the actual diff, assertions and evidence, and
spot-check what a report claims (a pass in the criteria table is a claim, not evidence). Required local-only
checks need supervision, not automatic repeated coding runs.

**Agree with the owner before writing a story (owner, 2026-12-05).** Unclear results come from unclear
agreement between owner and supervisor, not from the coder. For every task, UI or not, play the result back
to the owner before writing the story: what the owner said is marked as theirs; anything the supervisor
fills in is marked as a proposal with its reason; end with "what is wrong or missing?". Anything the player
will look at gets a sketch: a text layout in the chat, or for larger changes a local visual copy the owner
and supervisor finish together. Write the story only after the owner says it is complete, and put exactly
that result into it. A draft discussed while the owner is still talking is not dispatched.
In the story, name who approved each decision and where ("owner in chat, 2026-12-12"). Never write that
the owner agreed to something the supervisor changed or added afterwards; mark it as a supervisor decision.
A finished part ("chapter 01 is done") is not "complete" for the whole topic, and a story is not a dispatch
release. Before dispatching, read every comment on the issue: the owner may object there instead of in the
chat (supervisor comments show under the same account, so judge by content). When a live local draft is
already near-final code, the supervisor finishes it as a supervisor pull request after the owner's OK
instead of writing a story that only describes it (owner, 2026-12-12; harness feedback #907).

**Forge UI hold (owner, 2026-12-09).** A frontend story that changes a Mystic Forge page is merged only after
the supervisor has checked the result in a browser on the local stack (`docker compose` on port 8088, built
from master plus the PR). The story lists this as a local-only check; the supervisor records the check in a
PR comment before merging.

**Wiki data comes from the supervisor (evidence: #764, #805, #844).** CI runners get intermittent HTTP 403
answers from the GW2 wiki. A story never requires the coder to fetch the wiki. The supervisor captures the
needed wiki data locally (POST `api.php`, at most one request per second in total, User-Agent
`gw2-catalogue-check`, no personal data) and puts it into the issue or pushes it to the PR branch; a story
that still needs a capture lists it under local-only checks for the supervisor.

**Builder check before dispatch (2026-12-03).** Before dispatching a story, let a fresh agent with no
other context read only the issue body and answer: "You must implement this and cannot ask anyone. List
only the questions where you would have to guess and a wrong guess would matter, ranked." Put each
answer into the issue, or batch it as an owner question. Also ask it to list the files it would change: a
story that needs both backend and frontend is split (backend first), and one with more than about 15 files
is cut smaller. Skip the check only for one-line fixes. A story that the builder calls borderline is split
before dispatch, not after a run hit the turn limit (two splits on 2026-12-07: generator vs runtime, capture
code vs captured data).

**Harness edits a story needs (2026-12-12).** Never tell the coder, in a story or a builder answer, that
editing a harness or gate file is "allowed": the harness discards it and the story turns red (evidence: #885,
#889, #890 for #874/#875). The supervisor makes such a change, as the Harness stewardship section says: in its
own pull request before release when master stays green with it (for example an allowlist entry for a class
that does not exist yet). Only when the gate change and the story's code must land together, because either
one alone turns master red (for example a gate test that asserts the old behaviour), the supervisor adds it as
an own, clearly labelled commit in the story PR.

**Ending a review loop (2026-12-07).** When review keeps finding one more uncovered case in the same state
logic (three rounds on the Forge header status), the next direction asks for the whole map at once: list
every flag, its target state and what Refresh restarts, with one table-driven test covering every row.

**Daily duties hook.** A local `UserPromptSubmit` hook (in the untracked local Claude settings, script in the
user's Claude hooks folder) injects the daily duty list on the first prompt of each day: docs drift, `LLM_EXCHANGE.md`,
owner checkout sync, open PRs and runs with watchers, open story checklists; on Sundays the weekly review.

**Local checks.** Never filter a local check's output so that a failure to start disappears (on 2026-12-07
`mvnw -q ... | grep` hid an unset `JAVA_HOME`, and a check was reported green that never ran). Read the exit
code and the result line; say "not run" when it did not run.

**Checklist per story (owner, 2026-12-06).** Most supervisor slips were forgotten known steps, not missing
knowledge. Copy this template per story into the local, untracked file `target/supervision/checklists/issue-N.md`
(never on GitHub, so the coder does not read it as an order), tick a step only when it is really done, and
delete the file after deploy and acceptance. When a manual step keeps repeating because automation is
impossible or not worth it, add it here instead of relying on memory.

```
[ ] Played back, owner said complete
[ ] One layer only (backend or frontend); dependencies set
[ ] Builder check done, answers in the story
[ ] Dispatched + watcher running
[ ] PR body has "Closes #N"
[ ] Run report: "Local-only checks still needed: none" / "Unresolved gaps: none"
[ ] UI story: manual smoke run
[ ] Code review read and judged
[ ] Rework: direction as a NEW review comment; needs-rework removed only after the new commit
[ ] Not BEHIND, CI green, merged
[ ] Deployed; owner checkout synced; post-deploy steps done
[ ] Checked on production / shown to the owner
```

**Rework cap (2026-12-03).** After two rework rounds on one PR, decide whether the story is too large
(split it) or a finding is wrong (reject it with a reason in the thread). After three rounds, adjudicate
every open finding yourself (accept, reject with reason, or follow-up story) before any further run.

**Reading large output safely.** Measure transcripts, CI logs and profiler dumps before reading them
(`wc -lc`, long-line check), read field extracts and line ranges, cut anything over about 500 characters
per record, and never print secrets that may sit in logs.

## Production and repository care

A GitHub merge is separate from production deployment. Deploy only within the owner's publication
authorization, using the existing visible SSH release flow. Preserve protected host configuration; record the
deployed revision and observed checks. Documentation-only changes do not require rebuilding the app.

**Look at a changed page after its deploy.** After deploying a release that changes a page, open that page on
production once and compare it with the agreed result; report anything that differs.

Use the domain, account-isolation and disposable-cache rules. Do not add data preservation obligations for
refetchable PostgreSQL data or high-sensitivity credential infrastructure for read-only GW2 keys.

Keep final reports in chat or GitHub and supporting local output ignored. Preserve unrelated maintainer
changes and the ordinary local app. Stop owned review processes and remove completed disposable
worktrees and output after returning evidence. Keep private deployment inputs out of tracked files. Never
delete live user data for tests.
