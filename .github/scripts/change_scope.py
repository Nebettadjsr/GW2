"""Classifies the changed paths (one per line on stdin) and prints one word: docs, frontend, backend or code.

Documentation only means: Markdown files outside `.github/`, and any file under `docs/`. Documentation
files are ignored when the rest is classified. When every other path is under `frontend/` the change is
`frontend`; when every other path is under `backend/` it is `backend` (owner 2026-12-13: a text change
must not wait for the 8-minute Maven suite). Everything else (both sides, workflows, Docker, scripts,
`.github/` instructions) is `code`. An empty list is `code`, so an unexpected input never skips suites.
"""

from __future__ import annotations

import sys


def is_documentation(path: str) -> bool:
    path = path.strip().replace("\\", "/")
    if path.startswith(".github/"):
        return False
    return path.startswith("docs/") or path.lower().endswith(".md")


def scope(paths: list[str]) -> str:
    paths = [path.strip().replace("\\", "/") for path in paths if path.strip()]
    if not paths:
        return "code"
    rest = [path for path in paths if not is_documentation(path)]
    if not rest:
        return "docs"
    for side in ("frontend", "backend"):
        if all(path.startswith(side + "/") for path in rest):
            return side
    return "code"


def code_changed(paths: list[str]) -> bool:
    return scope(paths) != "docs"


if __name__ == "__main__":
    print(scope(sys.stdin.read().splitlines()))
