"""Open one issue per new game build, so the supervisor reads the patch notes (deterministic, no model).

Runs in the nightly documentation drift workflow. It reads the public GET /v2/build, looks at the issues
labelled `game-build` (open and closed) and creates `Game build <n>: read the patch notes` when none names
this build yet. A failing request or an unusable answer is a warning, never a failed night.
"""

from __future__ import annotations

import json
import os
import re
import urllib.error
import urllib.request

BUILD_URL = "https://api.guildwars2.com/v2/build"
LABEL = "game-build"
TITLE = re.compile(r"^Game build (\d+):")
NOTES_URL = "https://wiki.guildwars2.com/wiki/Game_updates"


def parse_build(payload: object) -> int | None:
    """The build number of a /v2/build answer, or None when the answer is not {"id": <positive int>}."""
    if not isinstance(payload, dict):
        return None
    value = payload.get("id")
    if isinstance(value, bool) or not isinstance(value, int) or value <= 0:
        return None
    return value


def known_builds(issues: list[dict]) -> set[int]:
    """Builds that already have an issue (pull requests are never counted)."""
    found = set()
    for issue in issues:
        if "pull_request" in issue:
            continue
        match = TITLE.match(issue.get("title") or "")
        if match:
            found.add(int(match.group(1)))
    return found


def decide(build: int, issues: list[dict]) -> tuple[bool, int | None]:
    """(create an issue?, the newest earlier build we noted, if any)."""
    known = known_builds(issues)
    if build in known:
        return False, None
    earlier = [number for number in known if number < build]
    return True, max(earlier) if earlier else None


def issue_body(build: int, previous: int | None) -> str:
    since = f" (the last build we noted was {previous})" if previous is not None else ""
    return (
        f"The game reports build **{build}**{since}.\n\n"
        f"Supervisor: read the patch notes of this update ({NOTES_URL}), judge whether recipes, items, "
        "the Trading Post or currencies that this tool uses changed, and tell the owner what to do.\n\n"
        "- Recipes: the periodic recipe check already reloads all recipe details when the build changes "
        "(STORY-SYNC-012), so nothing has to be pressed for recipe changes that come with a build.\n"
        "- Items, prices, currencies: ask the owner to press the matching refresh in System Status only if the "
        "notes mention such a change.\n"
        "- Data that ArenaNet changes without a new build is only picked up by the owner's full refresh "
        "(see docs/KNOWN_PROBLEMS.md).\n\n"
        "Close this issue with one line: `no impact`, or what was done. Written by the nightly documentation "
        "drift workflow; the planner ignores issues labelled `game-build`.\n"
    )


def _request(url: str, token: str | None = None, data: dict | None = None) -> object:
    headers = {"Accept": "application/json", "User-Agent": "GW2-game-build-note"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
        headers["X-GitHub-Api-Version"] = "2022-11-28"
    body = json.dumps(data).encode() if data is not None else None
    request = urllib.request.Request(url, data=body, headers=headers)
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)


def _labelled_issues(repo: str, token: str) -> list[dict]:
    issues, page = [], 1
    while True:
        batch = _request(
            f"https://api.github.com/repos/{repo}/issues?labels={LABEL}&state=all&per_page=100&page={page}", token
        )
        issues.extend(batch)
        if len(batch) < 100:
            return issues
        page += 1


def main() -> None:
    try:
        build = parse_build(_request(BUILD_URL))
    except (urllib.error.URLError, TimeoutError, ValueError) as error:
        print(f"WARN: game build check skipped: {type(error).__name__}")
        return
    if build is None:
        print("WARN: game build check skipped: unusable build response")
        return
    repo, token = os.environ["GITHUB_REPOSITORY"], os.environ["GH_TOKEN"]
    create, previous = decide(build, _labelled_issues(repo, token))
    if not create:
        print(f"Game build {build} is already noted.")
        return
    try:
        _request(f"https://api.github.com/repos/{repo}/labels", token,
                 {"name": LABEL, "color": "0e8a16", "description": "New game build: supervisor reads the patch notes"})
    except urllib.error.HTTPError as error:
        if error.code != 422:  # 422: the label exists already
            raise
    created = _request(
        f"https://api.github.com/repos/{repo}/issues", token,
        {"title": f"Game build {build}: read the patch notes", "labels": [LABEL], "body": issue_body(build, previous)},
    )
    print(f"Noted game build {build}: {created.get('html_url')}")


if __name__ == "__main__":
    main()
