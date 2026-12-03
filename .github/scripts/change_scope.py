"""Prints `true` when the changed paths (one per line on stdin) include application code, else `false`.

Documentation only means: Markdown files outside `.github/`, and any file under `docs/`. Everything
else (code, tests, build files, workflows, scripts, `.github/` instructions) counts as code. An empty
list counts as code, so an unexpected input never skips the suites.
"""

from __future__ import annotations

import sys


def is_documentation(path: str) -> bool:
    path = path.strip().replace("\\", "/")
    if path.startswith(".github/"):
        return False
    return path.startswith("docs/") or path.lower().endswith(".md")


def code_changed(paths: list[str]) -> bool:
    paths = [path for path in paths if path.strip()]
    return not paths or not all(is_documentation(path) for path in paths)


if __name__ == "__main__":
    print("true" if code_changed(sys.stdin.read().splitlines()) else "false")
