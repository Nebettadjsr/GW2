# Agent development workflow

How a change travels from an owner's idea to a merged and released result. GitHub issues,
pull requests and Actions hold plans, execution state and evidence; no background planner or
supervisor service exists. [AGENTS.md](../AGENTS.md) has the binding shared rules,
[README](README.md) the roles, and [VIDEO_COMPARISON](VIDEO_COMPARISON.md) how this process relates to
the reference workflow it was modelled on.

```text
idea conversation ─► requirements ─► technical analysis ─► spec PR (owner merge = approval) ─► theme issue
                                                                                                │
owner request ─► supervisor plays back, owner agrees ─► supervisor writes story ─► builder check ─► dispatch
                                                                              │
   merge (auto or supervised) ◄─ CI + Codex review + merge gate ◄─ PR with report ◄─ programmer run
        │                                                                     ▲
        └─ release (standing authorization) ─► owner review on production  rework ┘ (CI/review findings)
```

## 0. From idea to theme (the owner's part)

The aim of this process is the longest possible autonomous run: the owner brings an idea, takes part in one
conversation about it and one question batch, approves one specification PR, and then reviews the result on
production. Everything between the approval and the review is the supervisor's job. Product questions are
settled before the stories exist, so implementation does not stop for them. A new feature theme always
goes through steps 1 to 4; small fixes and follow-ups inside an approved theme start at section 1.

| Step | Who | Result |
|---|---|---|
| 1. Idea conversation | owner and supervisor | `docs/ideas/<THEME>.md`: the player question, what exists today, the idea, open questions. The supervisor checks the idea critically against [Player and page purpose](../docs/PLAYER_AND_PAGE_PURPOSE.md) and the domain, and asks its questions in one batch, not one by one. It plays its understanding back in short sections (200-300 words): what the owner said as the owner's, what it filled in marked as its proposal with the reason, each section ending with "What is wrong or missing?"; anything visible gets a text sketch. It names 2-3 approaches with their trade-offs for the owner to pick, and says the size: *small change* (straight to a story) or *theme* (all steps). |
| 2. Business requirements | supervisor, owner answers | Numbered requirements `REQ-<THEME>-<n>` in the idea document: what the player can do and see, in game terms, without technical design. |
| 3. Technical analysis | supervisor | Current code, data and API facts, small measurements where a number decides something (load, sizes, call counts), risks and the choices that are left. A **threat model** for every theme that adds an endpoint, a data source, an upload or key use: who could misuse it, what could leak or be abused (for example a public endpoint as a proxy to the upstream API), which check prevents it. At most one more question batch to the owner. |
| 4. Specification PR | supervisor writes, owner merges | `DOMAIN_SPEC` and `UI_SPEC` changes with acceptance criteria ids, linked to the REQ ids. **The owner's merge is the approval** of behavior and layout for the whole theme. |
| 5. Theme issue | supervisor | One issue `THEME: <name>` with the ordered list of stories (backend before UI, a `CLEAN` story after larger changes) and a `## Decisions` section. Each story is a normal story (section 1) that cites its REQ and AC ids. |
| 6. Autonomous implementation | supervisor, programmer | Sections 1 to 4 and 8, story after story, including deployment (standing authorization, see the supervisor contract). A gap the spec does not settle is decided by the supervisor in the spirit of the requirements and logged in the theme issue under `## Decisions` (date, question, decision, reason). The owner can veto a decision; a veto becomes a follow-up story. |
| 7. Owner review | owner | The owner uses the theme on production and reports what is wrong or missing; each finding becomes a story in the theme or a new idea. The supervisor closes the theme issue when the owner is content, and in the same step moves the idea document to `docs/archive/ideas/` (status `done`, links updated). |

The supervisor stops the autonomous run and asks only for a genuine product choice the approved spec and the
requirements do not answer and that cannot be reversed cheaply, for paid services or budget, for missing
access, and for irreversible harm to production data. Everything else it decides, logs and continues.

**Keep the documents lean.** A document that has served its purpose (a finished theme's idea document, an investigation or review whose items are all decided or done) moves to `docs/archive/` in the next supervisor PR, with its links repaired. Delete only what has no historical value. The maintained documents carry the rules; the archive keeps the story of how they came about.

**Idea document template** (`docs/ideas/<THEME>.md`):

```md
# <Theme>
Status: idea | requirements | analysed | specified (PR #n) | theme issue #n | done
## Player question      — the question a player asks that this answers, in their words
## Today                — what the application does now (facts, with code or page references)
## Idea                 — what should change, as the owner described it
## Questions and answers — batched; each answer dated
## Approaches           — 2-3 ways, their trade-offs, the owner's pick and why
## Requirements         — REQ-<THEME>-1 ... (step 2)
## Technical analysis   — facts, measurements, risks, threat model, remaining choices (step 3)
## Non-goals            — what this theme deliberately does not do
```

## 1. Prepare and release work

The supervisor checks the owner's request, existing issues and the relevant source and documents
before releasing one bounded, dependency-complete issue. A story states goal, constraints,
dependencies, acceptance criteria and a meaningful verification plan. Genuine product or budget choices
use `needs-decision`. A draft proposal does not authorize implementation.

**A story is the result owner and supervisor agreed on (owner, 2026-12-05).** Before writing a story,
the supervisor plays the result back to the owner (see the supervisor contract) until the owner says it is
complete. The story then has a `## Change` section naming exactly that result. A `## Must stay unchanged`
section is added only for a risk named in that conversation. A reference page ("like Crafting Profit") is
cited for one property only, never as a template for the whole layout. Stories are cut per page group so
one run can finish (a run that touched seven pages hit the 40-turn limit on 2026-12-03), and a story never
changes backend and frontend together (owner, 2026-12-05): the backend story comes first, the frontend story
builds on what it merged.

**Who writes the stories (owner, 2026-12-07).** The supervisor writes the stories itself, in the conversation
with the owner (play-back until the owner says it is complete). That direct agreement gives the better result
and is the normal way. The planner is activated only for very large themes, when an approved specification
has to be cut into many stories at once; the supervisor then plays the planner's proposals back to the owner
like its own.

**Long data jobs (2026-12-07).** A workflow step stops after 30 minutes. A story whose work includes a long
live capture (for example a wiki or API crawl over thousands of pages) is split: the story builds and tests the
capture code on small committed fixtures and does not run the full capture; the supervisor then runs the
capture locally and commits the pinned snapshot in its own PR; a follow-up story uses the data.

The selector (`select_claude_story.py`) requires a title such as `STORY-WEB-123: Describe the outcome`.
List prerequisite story IDs under `## Dependencies`; keep unrelated prose under another heading. A bare
`#123` link is not a dependency. The legacy `Migration status: ... Dependencies: ...` format is also read.

| Label | Effect |
| --- | --- |
| `auto` | Eligible for an explicit implementation dispatch and conditional automatic merge. |
| `pairing`, `needs-decision`, `blocked` | Hold selection, automatic merge and automatic requeue. |
| `needs-rework` | Continue the existing eligible PR before selecting new work; blocks merge. |
| `harness-feedback` | A proposal about the harness from a run; the supervisor triages it. Never an `auto` story. |
| `docs-drift` | Findings of the nightly documentation check (section 6). Never an `auto` story. |
| `game-build` | A new game build was seen (section 6): the supervisor reads the patch notes. Never an `auto` story. |
| `backlog` | The pinned standing list of unfinished owner goals. Not a story. |

Selection reads issue holds; merge and requeue also check PR holds. Draft PRs are held. Dependencies
must be closed as completed with their PR merged into this repository's `master`. The selector rejects
ambiguous PR matches, forks and other bases, and chooses rework first, then the lowest issue number.

Acceptance criteria describe application behavior only. A criterion that requires reading or changing a
harness path cannot be satisfied by the programmer and is rejected or split by the supervisor.

**Quality review after larger changes.** When a change is larger (a shared component or helper that replaces
several implementations, a change across many pages or packages, a story that deletes or moves code), the
supervisor releases a follow-up story in the `CLEAN` area that depends on it. It looks for obsolete or duplicated
code the change left behind and simplifies it without changing behavior: findings with evidence first, only what
is proven unused is removed, other candidates are reported, not changed. It is a separate story, not part of the
change itself, so that the restructuring stays reviewable; release it right after the change merges.

## 2. The programmer run

Start it with **Actions → Run next ready story with Claude → Run workflow** on `master`, or an authorized
equivalent:

```sh
gh workflow run claude.yml --repo Nebettadjsr/GW2 --ref master            # next ready story
gh workflow run claude.yml --repo Nebettadjsr/GW2 --ref master -f issue=N # exactly story #N
```

Only an explicit dispatch starts implementation; labels, comments, merges and pushes do not. The workflow
requires actor `Nebettadjsr` and `refs/heads/master`, has a 30-minute timeout and a turn limit
(`CLAUDE_MAX_TURNS`, default 60, range 1 to 100). One dispatch makes one attempt. Runs for the same
requested issue (or all runs without an issue) queue one after another; runs for different requested issues
may run in parallel. A run labels its story `in-progress` while it works, and the selector skips such
stories (a label left by an interrupted run is ignored when no other coder run is active). The issue input accepts only a plain number. When to run coders in parallel: [PARALLEL_CODERS.md](PARALLEL_CODERS.md).

What `claude.yml` does, in order:

1. Selects the next ready story and prepares `story/issue-<N>-run-<run-id>-<attempt>` (Java 25,
   disposable PostgreSQL 17 and a placeholder GW2 key are provided). Helper scripts run from trusted copies
   made before the agent starts, so the story branch cannot alter them.
2. For rework only: writes a context file with the failing checks of the current head (annotation
   messages) and the unresolved review threads, which the agent must read first (section 4).
3. Runs the programmer (`claude-code-action`) with the application-only scope, an allow list of tools and
   deny rules for harness paths (section 5).
4. Discards any change the agent made under a harness path (section 5).
5. Commits and pushes the branch, then opens the PR or comments on the existing one with the report.
6. Opens a `harness-feedback` issue when the agent reported feedback or tried to change the harness.
7. On failure, saves a seven-day recovery artifact (section 7).

The programmer reads the issue and the shared instructions, implements its scope with tests, and runs
focused checks. It writes the temporary report named by `GW2_RUN_REPORT` with these parts:

- changes, exact checks and results, changed or weakened assertions with reasons;
- `## Acceptance criteria evidence`: a table `| Criterion | Test or evidence | Result |`, one row per
  criterion with the concrete test or evidence (or `none` and why);
- `## Harness feedback`: what in the instructions, rules or tools was wrong, missing or unclear, or `none`;
- the standalone lines `Local-only checks still needed: none` and `Unresolved gaps: none`, only when true.
  Local-only means a check that needs the owner's machine; the complete CI suites are never listed there.
- the standalone line `Boundary review: done (code BR-4471)` (the code is known only from the skill text, so it proves the skill was loaded) after the programmer invoked the project skill
  `.claude/skills/boundary-review` (a short checklist built from recurring review findings), or
  `Boundary review: skill unavailable`. The skill is a trial: compare run metrics and review findings per PR
  over the next stories before keeping it.

The workflow publishes the PR with `Closes #N` and an exact-head marker
`<!-- gw2-claude-run-report:v1 head=<40-character-SHA> -->`. The body ends with `## Run metrics` (turns,
wall-clock time, tokens, API-equivalent cost) rendered by `summarize_claude_run.py`; missing fields show
`n/a` and never fail a run. An unchanged new story fails instead of opening an empty PR.

## 3. CI, review and merge

[`ci.yml`](../.github/workflows/ci.yml) runs on pushes, pull requests and explicit dispatch:

- **Backend tests (Maven):** the default suites on a `postgres:17` service, plus Checkstyle, Error Prone
  and the ArchUnit rules, and the bounded public API compatibility step.
- **Frontend tests (Vitest):** lint, unit tests with coverage, type check and build, and the curated
  controlled browser journeys (`npm run smoke:ci`).
- **Workflow checks:** actionlint, the documentation link check and the helper-script tests.
- **Container smoke (Compose):** both images built as Compose builds them, stack started, offline health
  and boundary checks, restart on the managed schema.
- **Coverage KPI report:** summarizes the product coverage (a warning below 90%, never a failure).

**Documentation-only changes** (owner 2026-12-03): the first job, *Change scope*, compares the change with
its base. When every changed file is Markdown outside `.github/` or lies under `docs/`, the backend,
frontend, container smoke and coverage jobs are skipped; they cannot test a documentation change. Workflow
checks still run, including the link check. GitHub and the merge gate count a skipped required check as
passed. **Frontend-only or backend-only changes** (owner 2026-12-13): when every non-documentation file is
under `frontend/`, the Maven suite is skipped; when every one is under `backend/`, Vitest is skipped; the
container smoke runs for both, and the coverage KPI only when both suites ran. Any other file (both sides,
workflows, Docker, scripts), an unknown base or a manual dispatch runs everything.

Commands, layers and limits are in [Test strategy](../docs/TEST_STRATEGY.md); run counts stay in CI.
Every PR also receives the native Codex review.

After every push to `master`, [`update-behind-prs.yml`](../.github/workflows/update-behind-prs.yml) merges
master into each open auto-merge PR that is behind, with the automation token so its CI runs; conflicts
stay with the supervisor.

**Automatic merge.** [`review-merge.yml`](../.github/workflows/review-merge.yml) runs the merge gate
(`merge_ready_pr.py`, trusted default-branch code) on CI and review events. A squash merge requires:

- an open, non-draft, same-repository PR to `master` on a `story/issue-<N>-run-...` branch that closes its
  open `auto` story, with no issue or PR hold;
- a current-head report with both truthful `none` lines, a populated criteria table and a
  `## Harness feedback` section, and without `## Out-of-scope changes discarded`;
- all five checks above successful at the exact head;
- the latest Codex summary for that head completed with no findings and none unresolved;
- no supervised-only path in the diff: the harness paths and dependency manifests listed in
  `harness_paths.py`.

The merge is conditioned on the head SHA. A new head needs fresh checks, report and review.

**Supervised merge** (a PR that the gate does not take: harness or manifest changes, unresolved gaps, a
supervisor's own PR). Branch protection requires `Backend tests (Maven)` and `Frontend tests (Vitest)` on
the head, a branch that is up to date with `master`, and resolved conversations; no human review is
required, and administrators are not exempt. The supervisor merges only when all five checks are green on
the current head and the Codex summary for that head has no unresolved finding. Every Codex thread is
answered and resolved (fix first, then reply; the one exception is the review-loop rule in section 4). A PR that is behind `master` is updated
(`gh pr update-branch`) and the checks are awaited again. Merge with a squash commit titled
`Title (#N)`. Required local-only checks need recorded evidence; green CI does not stand in for them. New
UI layouts need the owner's acceptance in the running local app unless that publication is already
approved (a merged theme specification approves the layouts it describes; section 0); browser automation
does not replace it.

## 4. Rework

CI failures, completed review findings or a behind-base eligible PR queue `needs-rework`; a running or
stale result does not. The next explicit dispatch continues the PR before new work: it merges current
`master` into the branch first (a conflict stops before any model use), then runs the agent with the
context file. A rework that changes nothing, not even the prepared merge, fails visibly and keeps
`needs-rework`; it does not publish a report.

**Supervisor direction.** The context file contains the failing checks, the unresolved review threads and,
first, the supervisor's direction: PR comments by the repository owner that contain
`<!-- gw2-supervisor-direction -->` and are newer than the latest run report. This is the only way an
instruction outside checks and threads reaches the programmer (a gap in the report, a criterion it skipped);
plain PR comments are not read. For such a gap the supervisor posts the direction, adds `needs-rework` to the
issue and dispatches.

**Review loops.** A rework adds code, and the next review round can find an edge of that new code (STORY-CRAFT-377
needed five rounds, each with a new finding in the same flow). After the third rework round of one PR the
supervisor ends the loop: a finding about the story's own acceptance criteria is still fixed; a finding about
behavior outside the criteria (a pre-existing or neighbouring path, an unlikely combination) becomes a follow-up
issue, the thread gets a reply with its link and is then resolved, and the PR states the decision. Before that, the
supervisor can shorten the loop by giving the programmer the whole flow at once (a table of the expected state after
each step fails) instead of one finding per run. A rework push can end `action_required` (approval hold); the
supervisor then approves the held run (`gh api -X POST repos/<repo>/actions/runs/<id>/approve`), because the gate
does not run on a PR without checks. The rework is pushed with the automation token so the normal
`pull_request` CI runs; if that push is refused the workflow falls back to the workflow token and
dispatches CI explicitly. A missing report or a pending local check holds the merge without starting
another coding run.

## 5. Harness boundary, feedback and stewardship

The harness is everything that steers or checks the agents. `harness_paths.py` lists it once for the
merge gate and the post-run step: `.github/`, `agent/`, `tasks/`, `.claude/`, `.agents/`, `AGENTS.md`, `CLAUDE.md`,
the rule documents (coding guidelines, test strategy, frontend UX guidelines) and the quality-gate
configuration. Dependency manifests are supervised-only but editable by a story. The programmer and the
planner work only on the application: the run denies reading `agent/` and `.github/` and editing harness
paths, and `discard_out_of_scope.py` restores any harness path the agent changed to the state the run
started from, listing the files in the PR body under `## Out-of-scope changes discarded`. Such a PR is
never merged automatically.

Agents report instead of fixing. A non-empty `## Harness feedback`, or discarded changes, opens an issue
labelled `harness-feedback` even when the run publishes no PR. The supervisor (or the owner) corrects the
harness, in its own pull request with the evidence, when the same deviation occurs twice, one deviation is
costly, review findings recur or a drift finding confirms it. A deterministic check is preferred over a
sentence of prose, and rules that stopped earning their place are removed.

## 6. Documentation drift check

[`docs-drift.yml`](../.github/workflows/docs-drift.yml) compares the documents that describe the
application with the code. It commits nothing and starts no story. It runs nightly (02:00 UTC, in practice
a few hours later) but works only when `master` has commits since the last successful check, so a quiet
day costs one cheap job. Commits that are only the supervisor's drift fixes (subject starting with
`Docs drift `, so name every drift-fix PR that way) do not count: fixing a report does not start the next
check (owner 2026-12-25). The first run is a baseline check. `Run workflow` offers `force` and `test_run`
(not counted, no issue). A forced check without new commits runs in baseline mode.

Every counted run checks all of these, one parallel job per group (twelve, at most four at a time), so coverage
does not depend on how often work happens. The groups are listed in
[`drift-groups.json`](../.github/drift-groups.json): the domain specification in five parts, the crafting
references, the UI specification in two parts, `ARCHITECTURE`, the current-state documents in two parts
(facts, workflows) and `KNOWN_PROBLEMS` (entries that are already fixed). Behavior claims are checked against
the code and the tests that pin them; a rule that code implements but no test pins is listed as an untested
rule, not as drift. The harness documents are not part of the model comparison: judging them is the
supervisor's job, and `check_doc_references.py` still lists links and repository paths in all active documents
that point at nothing.

Each finding carries its git history: the last change of the document and of the cited code, and the
commits and PR numbers that touched the code since. The supervisor uses it to decide which side is stale
(`doc-wrong`, `code-wrong` or `owner-decision`) and can look at the issues that touched the subject. A run
counts as checked only if every group completed and wrote a valid report (`STATUS: drift` or
`STATUS: clean`); otherwise it fails and the next night repeats it. Each group keeps its report, including
the `Checked` and `Not checked` lists, as a 30-day artifact, and the log prints the combined result. Findings
go into one open `docs-drift` issue (a comment when one is open); the owner or supervisor decides each
finding, then fixes the document or opens a story.

The same nightly workflow also runs `note_game_build.py`, a deterministic step without a model: it reads the public
`GET /v2/build` and opens one issue `Game build <n>: read the patch notes`, labelled `game-build`, when no issue
names that build yet. That is the supervisor's cue to read the patch notes and judge whether recipes, items, prices
or currencies changed (recipe details reload by themselves when the build changes; see STORY-SYNC-012). A failing
build request only prints a warning and never fails the night. `test_run` skips it.

## 7. Failed attempts

[`save_claude_recovery.py`](../.github/scripts/save_claude_recovery.py) attempts to save a seven-day
recovery artifact with `base-commit.txt`, a binary-capable `changes.patch`, the available report and
instructions. Hard cancellation can prevent capture, and publication can partly succeed: inspect the
remote PR and branch first. Download into ignored output, then inspect and apply in an isolated checkout:

```sh
git switch --detach <recorded-base-commit>
git apply --check <path-to-changes.patch>
git apply <path-to-changes.patch>
```

Recovered work still needs review and checks. Re-running an old job uses its old workflow; dispatch a new
run on `master` after a workflow fix. No automatic paid fallback is authorized.

## 8. Credentials and deployment

Repository secrets `CLAUDE_CODE_OAUTH_TOKEN` and `GW2_AUTOMATION_TOKEN` supply the subscription credential
and the PR publisher; `GITHUB_TOKEN` handles branch operations. `ANTHROPIC_API_KEY` is explicitly empty. Do
not enable API billing or usage credits without owner authorization. Turn and time limits do not enforce
subscription quotas. Never record secret values in tracked files, reports or issues.

A merge does not deploy. For an authorized release, select the reviewed commit, create a `git archive`,
upload it over SSH/SCP and run the existing release helper in the owner's visible terminal. Preserve the
protected production environment and HTTPS Compose override, verify health and the applicable public and
authentication boundaries, and record the results in GitHub. The ignored private deployment guide holds
machine-specific commands and credentials. [Current state](../docs/CURRENT_STATE_SPEC.md) records lasting
deployed facts and host inputs. Documentation-only changes need no application rebuild.

Entry points: [`claude.yml`](../.github/workflows/claude.yml),
[`select_claude_story.py`](../.github/scripts/select_claude_story.py),
[`merge_ready_pr.py`](../.github/scripts/merge_ready_pr.py), [`harness_paths.py`](../.github/scripts/harness_paths.py)
and the workflows linked above.
