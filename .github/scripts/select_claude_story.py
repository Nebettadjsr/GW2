"""Choose one ready GitHub story without invoking Claude for an empty queue."""

from __future__ import annotations

import json
import os
import re
import urllib.error
import urllib.request
from pathlib import Path


STORY_ID = re.compile(r"^(STORY-[A-Z]+-\d+)\b")
DEPENDENCY_SECTION = re.compile(r"^## Dependencies[ \t]*\r?\n([\s\S]*?)(?=^## |\Z)", re.MULTILINE)
DEPENDENCY_LINE = re.compile(r"^Migration status:.*?Dependencies:\s*([^\n]*)", re.MULTILINE)
PR_CLOSES = re.compile(r"\b(?:closes|fixes|resolves)\s+#(\d+)\b", re.IGNORECASE)


def story_id(issue: dict) -> str | None:
    match = STORY_ID.match(issue["title"])
    return match.group(1) if match else None


def dependencies(issue: dict) -> set[str]:
    body = issue.get("body") or ""
    section = DEPENDENCY_SECTION.search(body)
    if section:
        source = section.group(1)
    else:
        line = DEPENDENCY_LINE.search(body)
        source = line.group(1) if line else ""
    return set(re.findall(r"STORY-[A-Z]+-\d+", source))


def linked_prs(issue: dict, pulls: list[dict]) -> list[dict]:
    number = issue["number"]
    prefixes = (f"story/issue-{number}-run-", f"story/{number}-")
    matches = []
    for pull in pulls:
        if pull["state"] != "open":
            continue
        if pull["head"]["ref"].startswith(prefixes) or str(number) in PR_CLOSES.findall(
            pull.get("body") or ""
        ):
            matches.append(pull)
    return matches


def dependency_merged(dependency: str, by_id: dict[str, dict], pulls: list[dict]) -> bool:
    issue = by_id.get(dependency)
    if issue is None or issue["state"] != "closed" or issue.get("state_reason") == "not_planned":
        return False
    number = issue["number"]
    prefixes = (f"story/issue-{number}-run-", f"story/{number}-")
    return any(
        pull.get("merged_at")
        and pull["base"]["ref"] == "master"
        and pull["base"]["repo"]["full_name"] == issue["repository_url"].removeprefix(
            "https://api.github.com/repos/"
        )
        and (
            pull["head"]["ref"].startswith(prefixes)
            or str(number) in PR_CLOSES.findall(pull.get("body") or "")
        )
        for pull in pulls
    )


def select_story(
    issues: list[dict],
    pulls: list[dict],
    requested: int | None = None,
    other_runs_active: bool = True,
) -> tuple[dict | None, dict | None, list[str]]:
    """`other_runs_active` is False when no other coder run is queued or running: an
    `in-progress` label is then left over from an interrupted run and is ignored."""
    stories = [issue for issue in issues if "pull_request" not in issue and story_id(issue)]
    by_id = {story_id(issue): issue for issue in stories}
    reasons = []
    def priority(item: dict) -> tuple[int, int]:
        labels = {label["name"] for label in item.get("labels", [])}
        return (0 if "needs-rework" in labels else 1, item["number"])

    for issue in sorted(stories, key=priority):
        if issue["state"] != "open":
            continue
        labels = {label["name"] for label in issue.get("labels", [])}
        number = issue["number"]
        if requested is not None and number != requested:
            continue
        if "auto" not in labels:
            if requested is not None:
                reasons.append(f"#{number}: requested story has no auto label")
            continue
        if "in-progress" in labels:
            if other_runs_active:
                reasons.append(f"#{number}: another coder run is working on it")
                continue
            reasons.append(f"#{number}: stale in-progress label ignored (no other coder run is active)")
        if labels & {"pairing", "needs-decision", "blocked"}:
            reasons.append(f"#{number}: pairing, decision, or blocked label")
            continue
        if re.search(r"^Migration status:\s*BLOCKED\b", issue.get("body") or "", re.MULTILINE):
            reasons.append(f"#{number}: issue body still says BLOCKED")
            continue
        unmet = [dep for dep in sorted(dependencies(issue)) if not dependency_merged(dep, by_id, pulls)]
        if unmet:
            reasons.append(f"#{number}: dependency lacks merged completion ({', '.join(unmet)})")
            continue
        matching = linked_prs(issue, pulls)
        if len(matching) > 1:
            reasons.append(f"#{number}: multiple open PRs match this story")
            continue
        linked = matching[0] if matching else None
        if linked is not None and (linked.get("head", {}).get("repo") or {}).get("full_name") != issue[
            "repository_url"
        ].removeprefix("https://api.github.com/repos/"):
            reasons.append(f"#{number}: open PR is from a fork and cannot be continued here")
            continue
        if linked is not None and linked["base"]["ref"] != "master":
            reasons.append(f"#{number}: open PR does not target master")
            continue
        if "needs-rework" in labels and linked is None:
            reasons.append(f"#{number}: needs-rework label has no open PR")
            continue
        if linked is not None and "needs-rework" not in labels:
            reasons.append(f"#{number}: an open PR already exists")
            continue
        return issue, linked, reasons
    return None, None, reasons


def github_pages(path: str) -> list[dict]:
    token = os.environ["GH_TOKEN"]
    results = []
    page = 1
    while True:
        request = urllib.request.Request(
            f"https://api.github.com/repos/{os.environ['GITHUB_REPOSITORY']}/{path}"
            f"&page={page}",
            headers={
                "Accept": "application/vnd.github+json",
                "Authorization": f"Bearer {token}",
                "User-Agent": "GW2-Claude-story-selector",
                "X-GitHub-Api-Version": "2022-11-28",
            },
        )
        with urllib.request.urlopen(request, timeout=20) as response:
            batch = json.load(response)
        results.extend(batch)
        if len(batch) < 100:
            return results
        page += 1


def github_get(path: str) -> dict | None:
    request = urllib.request.Request(
        f"https://api.github.com/repos/{os.environ['GITHUB_REPOSITORY']}/{path}",
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {os.environ['GH_TOKEN']}",
            "User-Agent": "GW2-Claude-story-selector",
            "X-GitHub-Api-Version": "2022-11-28",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise


def with_requested_issue(issues: list[dict], fetched: dict | None) -> list[dict]:
    """Adds a directly fetched issue the list endpoint did not return yet (never a pull request)."""
    if fetched is None or fetched.get("pull_request") is not None:
        return issues
    if any(issue["number"] == fetched["number"] for issue in issues):
        return issues
    return [*issues, fetched]


def other_coder_runs_active() -> bool:
    own = os.environ.get("GITHUB_RUN_ID", "")
    for status in ("in_progress", "queued"):
        request = urllib.request.Request(
            f"https://api.github.com/repos/{os.environ['GITHUB_REPOSITORY']}"
            f"/actions/workflows/claude.yml/runs?status={status}&per_page=100",
            headers={
                "Accept": "application/vnd.github+json",
                "Authorization": f"Bearer {os.environ['GH_TOKEN']}",
                "User-Agent": "GW2-Claude-story-selector",
                "X-GitHub-Api-Version": "2022-11-28",
            },
        )
        with urllib.request.urlopen(request, timeout=20) as response:
            runs = json.load(response).get("workflow_runs", [])
        if any(str(run.get("id")) != own for run in runs):
            return True
    return False


def main() -> None:
    issues = github_pages("issues?state=all&per_page=100")
    pulls = github_pages("pulls?state=all&per_page=100")
    requested_text = os.environ.get("REQUESTED_ISSUE") or ""
    # Only the canonical form is accepted: the concurrency group uses the raw input, so "#5",
    # " 5" or "05" must not create a second queue for the same story.
    if requested_text and not re.fullmatch(r"[1-9][0-9]*", requested_text):
        raise SystemExit(f"issue must be a plain issue number such as 582, got {requested_text!r}")
    requested = int(requested_text) if requested_text else None
    if requested is not None and not any(issue["number"] == requested for issue in issues):
        # The list endpoint can lag behind a freshly created issue by minutes; read it directly.
        issues = with_requested_issue(issues, github_get(f"issues/{requested}"))
    selected, linked, reasons = select_story(issues, pulls, requested, other_coder_runs_active())
    if requested is not None and selected is None and not reasons:
        reasons.append(f"#{requested}: not an open STORY issue")
    summary = Path(os.environ["GITHUB_STEP_SUMMARY"])
    output = Path(os.environ["GITHUB_OUTPUT"])
    open_stories = [
        issue for issue in issues
        if issue["state"] == "open" and "pull_request" not in issue and story_id(issue)
    ]
    auto_count = sum(
        any(label["name"] == "auto" for label in issue.get("labels", []))
        for issue in open_stories
    )
    pairing = sorted(
        issue["number"] for issue in open_stories
        if any(label["name"] == "pairing" for label in issue.get("labels", []))
    )
    blocked = sorted(
        issue["number"] for issue in open_stories
        if re.search(r"^Migration status:\s*BLOCKED\b", issue.get("body") or "", re.MULTILINE)
        or any(label["name"] in {"blocked", "needs-decision"} for label in issue.get("labels", []))
    )
    if selected:
        number = selected["number"]
        with output.open("a", encoding="utf-8") as stream:
            stream.write(f"issue_number={number}\n")
            if linked is not None:
                stream.write(f"pr_branch={linked['head']['ref']}\n")
        message = f"Selected [issue #{number}](https://github.com/{os.environ['GITHUB_REPOSITORY']}/issues/{number}).\n"
    else:
        message = f"No ready `auto` story. Claude did not run. Open `auto` stories: {auto_count}.\n"
        if auto_count == 0:
            message += "A planning session must prepare and label the next automatic story.\n"
    message += f"\nOpen pairing stories: {', '.join(f'#{n}' for n in pairing) or 'none'}.\n"
    message += f"Blocked or waiting for a decision: {', '.join(f'#{n}' for n in blocked) or 'none'}.\n"
    if reasons:
        message += "\nSkipped stories:\n" + "\n".join(f"- {reason}" for reason in reasons) + "\n"
    with summary.open("a", encoding="utf-8") as stream:
        stream.write("## Claude story selection\n\n" + message)
    print(message)


if __name__ == "__main__":
    main()
