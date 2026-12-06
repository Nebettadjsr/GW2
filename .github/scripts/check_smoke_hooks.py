"""Fail when a browser smoke script uses a `data-test` hook that no longer exists in the frontend.

The smoke scripts in frontend/scripts run only in CI's browser journeys or by hand, so a renamed or
removed hook breaks them late (agent/SKILLS.md candidate log: 8 PRs between 2026-12-01 and 2026-12-04).
This check runs in a second.

A hook used in a script exists when the frontend source (frontend/src, tests excluded) contains it as a
quoted literal, or a template whose fixed prefix (`sync-trigger-${task}`) or suffix (`${testId}-list`)
it matches. Hooks built from script variables (`${...}`) are skipped.

Known exceptions live in smoke_hooks_allowed.txt next to this script (one `script: [data-test=hook]`
per line, then `#` and the reason). Only the supervisor edits that file. An entry whose hook exists
again is reported as obsolete but does not fail the check.

Usage: python .github/scripts/check_smoke_hooks.py [repo root]
"""
from __future__ import annotations

import pathlib
import re
import sys

SCRIPT_HOOK = re.compile(r"""\[data-test([\^*]?)=\\?["']?([^"'\\\]]+)\\?["']?\]""")
TEMPLATE_PREFIX = re.compile(r"`([A-Za-z0-9_-]+)\$\{")
TEMPLATE_SUFFIX = re.compile(r"\}([A-Za-z0-9_-]+)`")
# Templates count only inside a bound data-test attribute, so unrelated keys (`i${fi}`) cannot excuse a hook.
DATA_TEST_BINDING = re.compile(r''':data-test="([^"]*)"''')
SOURCE_SUFFIXES = {".vue", ".ts", ".js"}
ALLOWED_FILE = pathlib.Path(__file__).with_name("smoke_hooks_allowed.txt")


def script_hooks(text: str) -> set[tuple[str, str]]:
    """(operator, hook) pairs used by one script; operator is '', '^' or '*'."""
    return {(op, hook) for op, hook in SCRIPT_HOOK.findall(text) if "$" not in hook}


def hook_exists(op: str, hook: str, source: str, prefixes: set[str], suffixes: set[str]) -> bool:
    if op in ("^", "*"):
        return hook in source
    if any(f"{quote}{hook}{quote}" in source for quote in "\"'`"):
        return True
    if any(hook.startswith(prefix) and len(hook) > len(prefix) for prefix in prefixes):
        return True
    return any(hook.endswith(suffix) and len(hook) > len(suffix) for suffix in suffixes if suffix.startswith("-"))


def source_text(src: pathlib.Path) -> str:
    parts = []
    for path in sorted(src.rglob("*")):
        if path.suffix in SOURCE_SUFFIXES and "__tests__" not in path.parts and not path.name.endswith(".spec.ts"):
            parts.append(path.read_text(encoding="utf-8"))
    return "\n".join(parts)


def parse_allowed(text: str) -> set[str]:
    entries = set()
    for line in text.splitlines():
        entry = line.split("#", 1)[0].strip()
        if entry:
            entries.add(entry)
    return entries


def template_parts(source: str) -> tuple[set[str], set[str]]:
    """Fixed prefixes and suffixes of template literals inside bound data-test attributes."""
    bindings = " ".join(DATA_TEST_BINDING.findall(source))
    return set(TEMPLATE_PREFIX.findall(bindings)), set(TEMPLATE_SUFFIX.findall(bindings))


def missing_hooks(root: pathlib.Path) -> list[str]:
    source = source_text(root / "frontend" / "src")
    prefixes, suffixes = template_parts(source)
    missing = []
    for script in sorted((root / "frontend" / "scripts").glob("*.mjs")):
        for op, hook in sorted(script_hooks(script.read_text(encoding="utf-8"))):
            if not hook_exists(op, hook, source, prefixes, suffixes):
                missing.append(f"{script.relative_to(root).as_posix()}: [data-test{op}={hook}]")
    return missing


def main() -> int:
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    allowed = parse_allowed(ALLOWED_FILE.read_text(encoding="utf-8")) if ALLOWED_FILE.exists() else set()
    missing = missing_hooks(root)
    failing = [entry for entry in missing if entry not in allowed]
    for entry in sorted(allowed - set(missing)):
        print(f"Obsolete allowlist entry (the hook exists or the script no longer uses it): {entry}")
    for entry in failing:
        print(f"Missing data-test hook: {entry}")
    if failing:
        print("A smoke script uses a hook that frontend/src no longer has. Update the script in the same change.")
        print("Recognised in frontend/src: the hook as a quoted literal, or a template inside a bound data-test attribute"
              " with a fixed prefix (`sort-${key}`) or suffix (`${prefix}-list`). A name built only from variables"
              " (`${prefix}${key}`) is not recognised: spell the hook out or keep a fixed prefix/suffix.")
        return 1
    print(f"All data-test hooks used by frontend/scripts exist in frontend/src ({len(missing)} allowed exceptions).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
