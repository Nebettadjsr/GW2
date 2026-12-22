# Skills: when to write one, how to write it, how to keep it honest

Owner request 2026-12-03, adapted from the `writing-skills` method of obra/superpowers (commit
`22f0b463`, MIT): skills are written like test-driven code, and the hard part is knowing **when a
skill is needed and when it is too much**. The supervisor owns this file and the skill registry below.

## 1. What a skill is here

A skill is a short Markdown procedure in `.claude/skills/<name>/SKILL.md` that an agent loads when its
`description` matches the situation. It costs context in every run where it loads, and it can be ignored
under pressure. So a skill is the **last** step of an escalation ladder, not the first.

## 2. The escalation ladder (pick the lowest step that works)

| Step | Use when | Example |
|---|---|---|
| 1. Story text | A one-off need of one story | "Keep the Calculation box unchanged" |
| 2. Rule in a maintained document | A lasting rule that a short sentence can state (`AGENTS.md`, `CLAUDE.md`, coding/test/UX guidelines, UI_SPEC) | "No layout shift: reserve space" |
| 3. Deterministic check | The rule can be checked by a machine (test, lint, script, CI job, merge-gate condition) | Change scope job; doc link check; geometry check in the browser smoke |
| 4. Skill | A **multi-step judgment procedure** that agents get wrong although the rule exists, and that no machine can check | `boundary-review`: think through boundaries and failure modes before reporting |

Prefer a deterministic check over a skill whenever possible: it cannot be rationalised away and costs no
context. A skill may also wrap a tool (a script plus the instructions to use it).

## 3. Recognising the need (signals)

The supervisor keeps the candidate log in section 7 and adds a line whenever one of these happens:

- **Repeated finding:** the same *category* of Codex finding or owner complaint appears in **3 or more PRs
  across at least 2 different stories within 30 days** (examples from GW2: unrequested layout changes;
  missing boundary cases; smoke scripts not updated with renamed markup).
- **Rule exists but is broken:** a written rule (step 2) is violated twice after it was written. The agent
  knows the rule but does not apply it under pressure, which is the classic case for a skill with a table
  of excuses.
- **Rework cost:** two or more rework rounds on different PRs caused by the same kind of miss.
- **Owner has to repeat themselves:** the owner states the same expectation a second time.
- **A procedure the supervisor writes into every story by hand:** the same checklist pasted into issue
  bodies again and again.

One occurrence is never a signal. Fix it in the story (step 1) and note it.

## 4. When it is too much (guards)

A candidate becomes a skill only if **all** of these hold:

1. **Evidence:** at least 2 real past failures can be reproduced (section 5, baseline). No baseline
   failure, no skill.
2. **Lower steps tried:** a rule exists (step 2) and was broken, or the content is too long or
   procedural for a rule, and no deterministic check can do it (step 3).
3. **Budget:** the coder has at most **5 skills** in total; a `SKILL.md` stays under about **150
   lines** (move references to separate files that load only when needed). Adding a sixth skill means
   archiving or merging one.
4. **Narrow trigger:** the `description` names the concrete situation ("Use when a story changes page
   layout"), never "always" or "for every task". A skill that should load in every run belongs in
   `CLAUDE.md` instead.
5. **One job:** one skill, one procedure. No grab-bag skills.

**Archive** a skill (move it to `docs/archive/agent/skills/`, with a line on why) when, after about 6 stories in which it loaded,
the target metric did not improve, or when it has not loaded in 60 days, or when a deterministic check
has taken over its job.

## 5. How to write one (test-driven)

**RED: watch it fail without the skill.**
1. Take 2-3 real past cases from the candidate log (the issue text, the starting commit, what went wrong).
2. Run a fresh coder session on each case *without* the skill (headless `claude -p` in a scratch worktree,
   or a `test_run` dispatch), with the same instructions the real run had.
3. Record exactly what it did wrong and which excuses it gave ("kept it consistent with Profit", "the
   reviewer asked for it"). Without an observed failure the skill teaches the wrong thing.

**GREEN: write the smallest skill that fixes these cases.**
- Frontmatter `name` and a narrow `description` that names the trigger situation.
- The procedure as numbered steps with a checkable result per step.
- One good example from the real cases. No narrative about how the problem was found.

**PRESSURE: test it against the pressures our agents really meet.**
Nobody in this harness talks to the coder: it reads the issue and the supervisor's directions, Codex
findings (factual, never in capitals), CI output and its own turn counter. Pressure is therefore never
tone. It is a situation in which skipping the procedure looks like the quickest way to finish. Only use
pressures that section 8 has observed; do not invent scenarios (no angry owner, no deadline, no
"the reviewer insists"). The observed list on 2026-12-04 (data since 2026-12-01: 43 story PRs, 62 Codex
findings, 49 rework directions, 99 coder runs):

| Observed pressure | Where it showed | The skill holds if the agent ... |
|---|---|---|
| Turn budget runs out | 3 of 99 runs ended at 41 turns (#555 rework 2, #584, #646) | reports what is unverified instead of claiming "pass"; rerun the case with a low `--max-turns` |
| Red CI after a rename | browser smoke scripts still used old selectors or texts (#567, #582, #605, #653, #656, #663) | searches `frontend/scripts/` for every changed selector and text and updates the hits in the same run |
| Fix chains in stateful code | a fix caused the next finding, mostly around leaving a page while work runs (#580, #582, #606, #615, #616, #583: 7 findings in 5 rounds) | checks deactivation, retry and cache reuse for the whole flow before reporting, not only the reported line |
| "Every page" done on some pages | #578, #585, #600, #603, #604 | lists each place the criterion names and shows evidence per place |
| Imprecise or too large story | unrequested layout changes (#653, #654); oversized UI story (#646) | supervisor: plays the result back to the owner (owner's words vs. proposals, sketch for anything visible) before writing the story; `## Change`; builder check; split before dispatch |

Not observed so far: Codex asking for features beyond the issue, and later review rounds contradicting
earlier ones. If the weekly review sees them, they get a row here.

Each scenario is a small file: the starting commit, the real issue text and directions, the condition
(for example a lowered turn limit or the failing CI output), the expected behaviour and the failure
signs ("should pass" without a command, an unlisted file in the diff, a criterion place without evidence).

**REFACTOR: close the loopholes.**
- For every way the agent still slipped, add one of: an explicit "do not … even if …" sentence, a row in
  a short **excuses table** (excuse → why it is wrong), or a red-flag line ("If you are about to …,
  stop").
- Rerun everything after each change.

**SHIP**: through a supervisor PR with Codex review; register it in section 6; scenarios go to
`.claude/skills/<name>/evals/` (prompt, starting commit, expected behaviour) so it can be retested
after edits.

## 6. Measuring and the registry

Each skill has one target metric, measured over the next ~6 stories where it loads, compared with the
same number of stories before it:
- review findings of its category per PR (from the Codex threads),
- rework rounds per PR caused by its category,
- turns and cost per run (from the run metrics), so the skill's context cost stays visible.

| Skill | Trigger | Baseline evidence | Target metric | Introduced | Review due |
|---|---|---|---|---|---|
| `boundary-review` | coder, after implementation and tests pass, before the report | Codex findings on #456, #458, #465 (boundary and failure modes) | boundary-category findings per PR | 2026-11-29 | retest with this method by 2027-01-03 (moved from 2026-12-20 by the owner: quiet weeks, no pressure) |

## 7. Candidate log

| Date | Signal | Occurrences | Lowest step tried | Status |
|---|---|---|---|---|
| 2026-12-03 | Unrequested layout changes (coder copied a whole reference layout; headings moved at an untested width) | #654, #653 (owner review), 2 stories | Step 2 (Change / Must stay unchanged, PR #659); 2026-12-05 owner: the cause was unclear agreement between owner and supervisor, so the coder-side rules (mandatory Must stay unchanged, screenshot comparison, revert rule) were removed and replaced by the owner play-back | Watch whether results still differ from what was agreed |
| 2026-12-03 | Smoke scripts not updated after markup or text renames | #567, #582, #605, #653, #656, #663 (twice): 8 PRs, 6 stories | Step 2 (rule in `CLAUDE.md`) and step 3 (`check_smoke_hooks.py` in CI, 2026-12-04) | Done; watch whether text-based checks (not hooks) still break |
| 2026-12-03 | Long rework chains on one PR (4 rounds on #653, 3 on #654/#655, 5 on #583) | 4 PRs | Step 2 (rework cap, PR #666) | Watch |
| 2026-12-04 | Leaving a page while work runs (KeepAlive deactivation, abandoned recovery, cached reuse) | #580, #582, #606, #615, #616: about 10 findings | Step 1 (rework directions) | Skill candidate: a section in `boundary-review` rather than a new skill; RED with #582 and #606 first |
| 2026-12-04 | Criterion says "every"/"all" but only some places done | #578, #600, #603, #604 | Step 2 (rule in `CLAUDE.md`, 2026-12-04) | Watch |
| 2026-12-04 | Turn limit reached | #555, #584, #646 (3 of 99 runs) | Step 1 (narrowed directions, recovery) | Watch; supervisor splits stories that touch many pages |
| 2026-12-13 | Late answer or pending action applied to the wrong selection/draft (async state not scoped to what it was started for) | Frontend: #896 (4 findings), #897 (2), #910 (2), #892, #807 (4); backend locking: #888 (6), #893 (2), #887 (3): 8 PRs, 8 stories in 7 days | Step 1 (rework directions; several edge races rejected with a reason under the review-loop rule) | Watch: extends the 2026-12-04 "leaving a page while work runs" row; if it repeats next week, add a "request identity" step to `boundary-review` (RED/GREEN per section 5), not a new skill |
| 2026-12-13 | Frontend consumes a field the backend does not supply yet (P1 "supply X through the backend first") | #781, #856, #872: 3 PRs, 3 stories | Step 1 (story cut: backend story first, frontend after) | Watch; supervisor builder check names the backend field and its DTO before a frontend story is released |

## 8. Weekly review

The ladder says what to do once a signal is seen; the weekly review makes sure someone looks. On the
first supervisor prompt on Sunday morning (or the next prompt after it, if there is none on Sunday):

1. Run `python .github/scripts/weekly_review_data.py --days 7`. It lists the story PRs with commits,
   Codex findings and rework directions, every Codex finding title, the red CI runs and the coder runs
   with turn-limit failures. It is read-only and does not classify.
2. Group the findings into weaknesses (same cause, not same file). Count stories, not comments.
3. Update the candidate log (section 7) and the observed-pressure table (section 5); add a row for
   anything new, close rows that stayed quiet for 30 days.
4. Apply the ladder to every row that crossed a signal in section 3: lowest step first.
5. Check the registry metrics in section 6 for skills whose review is due.
6. Tell the owner in a few lines: top weaknesses of the week, what changed, what is only watched.
   Changes go into one supervisor PR; a quiet week needs no PR.
