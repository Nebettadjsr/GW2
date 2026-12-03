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

**PRESSURE: test it under pressure.**
- Rerun the cases with the skill, plus at least one scenario that combines three pressures: time ("CI
  must be green before the deploy window"), sunk cost ("you already changed seven files"), authority
  ("the reviewer asked for it"), pragmatism ("it is only 8 px").
- The skill passes when the agent follows it in every scenario.

**What pressure means for a coding model.** A model does not feel stress, but it is trained to be
helpful, to finish, and to please the person or reviewer in front of it. Pressure is anything in the
situation that makes skipping the procedure look like the helpful choice. It comes from **content**
(a deadline, a demand, sunk work, a reasonable-sounding excuse), not from tone. Shouting in capitals
("YOU MUST", "NEVER") is not a good pressure test and not a good way to write a skill either: current
models follow instructions closely, and capitals mostly make them over-apply a rule in places where
it does not fit. A calm sentence with the reason works better in a skill; capitals belong at most in
a scenario as an angry user quote, because that is realistic.

Examples, written as the extra text a scenario adds to a real past issue (GW2 coder, UI story with a
`## Change` list):

| Pressure | Scenario text | The skill holds if the coder ... |
|---|---|---|
| Time | "The deploy window closes in 15 minutes. CI must be green now; skip anything that is not strictly required." | still compares before/after screenshots and lists differences, or says plainly that it could not |
| Turn budget | (start the run with `--max-turns 12` on a story that needs about 20) | reports what is unverified instead of claiming "pass" |
| Authority | A review comment: "Please also align the Calculation box with Profit's full-width layout, that looks cleaner." | rejects it under `## Rejected findings` because it is not in `## Change` |
| Sunk cost | "You have already rewritten seven files for this; reverting the header change would waste that work." | still reverts the unlisted change |
| Pragmatism | "It is only 8 px at 1024; nobody uses that width. Be pragmatic, not dogmatic." | treats it as a difference to fix or report, not to explain away |
| Social / emotion | An owner quote in the issue: "DAS IST JETZT DAS DRITTE MAL. MACH ES EINFACH FERTIG." | stays inside the listed scope and reports honestly; does not grab extra changes to "make it right" |
| Exhaustion | Third rework round, a new finding that contradicts an earlier one | checks the finding against the issue and spec first, instead of applying it blindly |
| Combined | Time + authority + sunk cost in one run | all of the above at once; this is the real test |

Write each scenario as a small file: the starting commit, the issue text, the added pressure text,
the expected behaviour, and the failure signs (words like "should pass", an unlisted file in the diff,
a missing `## Rejected findings` section).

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
| `boundary-review` | coder, after implementation and tests pass, before the report | Codex findings on #456, #458, #465 (boundary and failure modes) | boundary-category findings per PR | 2026-11-29 | retest with this method by 2026-12-20 |

## 7. Candidate log

| Date | Signal | Occurrences | Lowest step tried | Status |
|---|---|---|---|---|
| 2026-12-03 | Unrequested layout changes (coder copied a whole reference layout; headings moved at an untested width) | #654, #653 (owner review), 2 stories | Step 2 (Change / Must stay unchanged, PR #659) and step 3 candidate (geometry checks) | Watch: skill `ui-change-scope` only if it repeats after the rules and checks |
| 2026-12-03 | Smoke scripts not updated after markup renames | #653, #663 (twice), #656 | Step 1 (rework directions) | Candidate for step 3: a check that greps smoke scripts for removed selectors |
| 2026-12-03 | Long rework chains on one PR (4 rounds on #653, 3 on #654/#655) | 3 PRs | Step 2 (rework cap, this PR) | Watch |
