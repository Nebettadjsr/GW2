---
name: story-preflight
description: Checklist for the planner before a story issue is written or handed to the supervisor. Use whenever you propose, split or re-word a story.
---

# Story preflight

Run this list once per story, before you write it and again before the handoff. These are the mistakes
that actually happened; each one cost a rework or a renamed issue.

1. **Free ID.** Take the next number of the area from the live list of issues, open and closed
   (`STORY-<AREA>-<n>`). Never reuse a number, never guess it from memory.
2. **Verify the premise.** If the idea comes from an old issue, a known problem or a measurement, check it
   against current code, docs, merged PRs and the page as it is today. A redesign can make a claim obsolete.
   Write where you checked; say plainly what you could not verify.
3. **Facts have evidence.** Every fact a criterion depends on names a file or a command that shows it.
4. **Guarded files.** If the change touches a file that a helper test, a rule document or another harness
   file also covers, say so in the handoff to the supervisor. The programmer may not edit those; the
   supervisor prepares that part separately.
5. **Find every use.** When a story removes a dependency or renames something, search plain and fully
   qualified names, Javadoc, docs, tests and scripts before you write the criteria.
6. **Criteria are literal and testable.** Use exact statuses, limits and wording ("only 200", "never"),
   one criterion per outcome, and a named test or evidence for each. No criterion may require changing a
   harness path.
7. **Frontend stories.** Add a criterion for no layout shift (space reserved for things that appear or
   disappear), keep existing `data-test` hooks, reuse shared components. Add a consistency criterion: name
   the existing control, label or notice that does the same or a similar job and require the same look,
   texts, place and behavior (UX guidelines, section 10); states of one thing differ only in colour or text.
8. **Choices are not yours.** A product or budget choice goes to the owner with `needs-decision`; do not
   decide it inside the story.

When the story is ready, put this exact standalone line in the handoff note to the supervisor:
`Story preflight: done (code SP-5532)`
