# Forge catalogue hand check, 2026-12 (archive)

This folder holds the supervisor's working data from the Forge catalogue review (owner review 2026-12-09/10). It is archived so that the hand-collected wiki findings survive outside one local PC. Owner decision 2026-12-10: there is no DB backup, because this data is not in the database.

The **authoritative** catalogue data lives in `backend/tools/mystic-forge/source/`:
- `verified-corrections.json`
- `verified-acquisition.json`
- the pinned wiki captures

Everything here is evidence and tooling behind those files. It is not read by the application or by CI.

- `forge-review-2026-12-09.md`: the owner review log, with decisions, findings, deliveries and follow-ups.
- `INSTRUCTIONS-*.md`, `acq/INSTRUCTIONS.md`: the instructions given to the check agents.
- `lint.py`, `rulec.py`, `b4/w*/`: the supervisor check scripts. These are working tools, not maintained code.
- `result-*`, `b4/result-*`, `acq/result-*`, `consolidated-*.json`, `acquisition-sweep.json`, `untradeable-no-origin.json`: the raw and merged agent findings.
- `db-backup-concept.md`: the draft backup concept, closed by the owner decision above.

Left out: the wiki page caches (`b4/_w*`), because they can be fetched again and are wiki content, and superseded chunk inputs.
