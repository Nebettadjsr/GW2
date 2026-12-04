"""Collect the facts for the supervisor's weekly review (agent/SKILLS.md section 8).

Read-only: it queries GitHub through the `gh` CLI and prints Markdown. It does not classify;
grouping the findings into weaknesses is the supervisor's judgment.

Usage: python .github/scripts/weekly_review_data.py [--days 7] [--repo owner/name]
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import re
import subprocess
import sys

DIRECTION_MARKER = "<!-- gw2-supervisor-direction -->"
CODEX_LOGIN_PART = "codex"
_BADGE = re.compile(r"\b(P\d) Badge\b")
_MARKUP = re.compile(r"<[^>]+>|!\[[^\]]*\]\([^)]*\)|\*\*")


def codex_title(body: str) -> tuple[str, str]:
    """Return (priority, title) from the first line of a Codex review comment."""
    first = body.split("\n", 1)[0] if body else ""
    badge = _BADGE.search(first)
    title = _MARKUP.sub("", first).strip()
    return (badge.group(1) if badge else "-", title)


def is_direction(body: str) -> bool:
    return (body or "").lstrip().startswith(DIRECTION_MARKER)


def is_codex(login: str) -> bool:
    return CODEX_LOGIN_PART in (login or "").lower()


def in_window(timestamp: str, since: str) -> bool:
    """True when an ISO timestamp (2026-12-04T10:00:00Z) lies on or after the ISO date `since`."""
    return (timestamp or "")[:10] >= since


def older_than_a_day(created_at: str, now: dt.datetime | None = None) -> bool:
    """True when an ISO timestamp (2026-12-04T10:00:00Z) is more than 24 hours before now (UTC)."""
    created = dt.datetime.fromisoformat(created_at.replace("Z", "+00:00"))
    return (now or dt.datetime.now(dt.timezone.utc)) - created > dt.timedelta(days=1)


def _gh(args: list[str]) -> object:
    out = subprocess.run(["gh", *args], check=True, capture_output=True, text=True, encoding="utf-8").stdout
    return json.loads(out) if out.strip() else []


def _max_turns(repo: str, run_id: int) -> bool:
    log = subprocess.run(["gh", "run", "view", str(run_id), "-R", repo, "--log"],
                         capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
    return "error_max_turns" in log


def collect(repo: str, since: str) -> str:
    # Every state: a story still open or closed unmerged after rework is exactly what the review is for.
    prs = _gh(["pr", "list", "-R", repo, "--state", "all", "--limit", "200",
               "--search", f"updated:>={since}", "--json", "number,headRefName,title,state"])
    lines = [f"# Weekly review data since {since}", "", "## Story PRs", "",
             "Findings and directions count only activity in the window.", "",
             "| PR | State | Title | Commits | Codex findings | Supervisor directions |", "|---|---|---|---|---|---|"]
    findings: list[str] = []
    for pr in sorted(prs, key=lambda p: p["number"]):
        if not pr["headRefName"].startswith("story/"):
            continue
        n = pr["number"]
        commits = _gh(["api", f"repos/{repo}/pulls/{n}"])["commits"]
        inline = _gh(["api", f"repos/{repo}/pulls/{n}/comments?per_page=100"])
        talk = _gh(["api", f"repos/{repo}/issues/{n}/comments?per_page=100"])
        codex = [c for c in inline if is_codex(c["user"]["login"]) and not c.get("in_reply_to_id")
                 and in_window(c["created_at"], since)]
        directions = sum(1 for c in talk if is_direction(c["body"]) and in_window(c["created_at"], since))
        if not codex and not directions and pr["state"] != "MERGED":
            continue
        lines.append(f"| #{n} | {pr['state'].lower()} | {pr['title']} | {commits} | {len(codex)} | {directions} |")
        for c in codex:
            prio, title = codex_title(c["body"])
            findings.append(f"- #{n} {prio} `{c['path']}`: {title}")
    lines += ["", "## Codex findings", ""] + (findings or ["none"])

    stale = _gh(["pr", "list", "-R", repo, "--state", "open", "--limit", "100",
                 "--json", "number,title,headRefName,createdAt"])
    old = [p for p in stale if not p["headRefName"].startswith("story/") and older_than_a_day(p["createdAt"])]
    lines += ["", "## Open supervisor PRs older than a day", ""]
    lines += [f"- #{p['number']} `{p['headRefName']}` since {p['createdAt'][:10]}: {p['title']}" for p in old] or ["none"]

    ci = _gh(["run", "list", "-R", repo, "--workflow", "ci.yml", "--status", "failure", "--limit", "200",
              "--created", f">={since}", "--json", "headBranch,createdAt,databaseId"])
    lines += ["", "## Red CI runs", ""]
    lines += [f"- {r['createdAt'][:16]} `{r['headBranch']}` run {r['databaseId']}" for r in ci] or ["none"]

    runs = _gh(["run", "list", "-R", repo, "--workflow", "claude.yml", "--limit", "300",
                "--created", f">={since}", "--json", "conclusion,databaseId,createdAt"])
    counts: dict[str, int] = {}
    for r in runs:
        counts[r["conclusion"] or "running"] = counts.get(r["conclusion"] or "running", 0) + 1
    lines += ["", "## Coder runs", "", ", ".join(f"{k}: {v}" for k, v in sorted(counts.items())) or "none"]
    for r in runs:
        if r["conclusion"] == "failure":
            reason = "turn limit" if _max_turns(repo, r["databaseId"]) else "other (read the log)"
            lines.append(f"- {r['createdAt'][:16]} run {r['databaseId']}: {reason}")
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--days", type=int, default=7)
    parser.add_argument("--repo", default="Nebettadjsr/GW2")
    args = parser.parse_args()
    since = (dt.date.today() - dt.timedelta(days=args.days)).isoformat()
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stdout.write(collect(args.repo, since))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
