---
name: boundary-review
description: Boundary and failure-mode checklist for the coder. Use once, after the implementation and tests pass and before writing the run report, and on every rework.
---

# Boundary review

Our review findings are almost never about the happy path. They are about the edge the story names.
Run this list against your diff once, then fix or report what it shows. Do not repeat it per file.

1. **Contract wording is literal.** If the story says "only `200` confirms", "exactly", "never" or
   "every", the code checks exactly that (`status == 200`, not "any 2xx"; not-found is its own case).
   Name each such word in the story and point at the line that enforces it.
2. **Decide from the current response, not from stored state.** A cache row, an old database row or a
   default must not stand in for "the upstream returned it now". Track what this response omitted.
3. **Bounds cover the whole operation.** A timeout, deadline or size limit must bound reading the full
   body and must cancel on expiry; a header-only timeout is not a bound. Release locks, admissions and
   connections on every exit path.
4. **A failure publishes nothing.** After a thrown error, no partial rows, no marker saying "complete",
   and a later run can start. Check the order of writes versus the marker.
5. **The test exercises the case the criterion names.** The fixture reproduces the awkward input (stalled
   mid-body, stale cached row, 206, duplicate id, empty file), and fails against the old code. A test that
   only passes on the happy path proves nothing.
6. **Changing a contract means finding its old assertions.** Search tests, fixtures, docs and scripts for
   the old behavior (grep the method and its callers, the old constant, the old message). A test under a
   path you may not edit is a harness gap: put it under `## Harness feedback`, do not skip it.
7. **UI consistency.** For every control, label, status or notice you add or change, find the existing
   one that does the same or a similar job and compare shape, tokens, texts, place and behavior (UX
   guidelines, section 10). Reuse it; a deliberate difference gets a reason in the report; an
   inconsistency you meet in the area is fixed or listed.
8. **Report honestly.** One row per criterion with the concrete test; anything not run or not verifiable
   is written down as such.

When the review is finished, put this exact standalone line in the run report:
`Boundary review: done (code BR-4471)`
