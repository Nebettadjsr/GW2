"""Print the next free story id of an area, counting open and closed issues.

Usage: python .github/scripts/next_story_id.py STATUS [--repo OWNER/NAME]

Two story ids were reused by mistake because the number was taken from a partial search. This reads
all issue titles through the gh CLI and returns the highest number of the area plus one.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys

DEFAULT_REPO = "Nebettadjsr/GW2"
WINDOWS_GH = r"C:\Program Files\GitHub CLI\gh.exe"


def gh_command():
    """The gh CLI from PATH; on Windows fall back to its default install location."""
    return shutil.which("gh") or (WINDOWS_GH if os.path.exists(WINDOWS_GH) else "gh")


def next_id(titles, area):
    pattern = re.compile(rf"^STORY-{re.escape(area.upper())}-(\d+)\b")
    numbers = [int(m.group(1)) for m in (pattern.match(t.strip()) for t in titles) if m]
    return (max(numbers) if numbers else 0) + 1


def load_titles(repo):
    result = subprocess.run(
        [gh_command(), "issue", "list", "--repo", repo, "--state", "all", "--limit", "5000", "--json", "title"],
        capture_output=True, text=True, check=True)
    return [item["title"] for item in json.loads(result.stdout)]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("area", help="area of the story id, e.g. STATUS")
    parser.add_argument("--repo", default=DEFAULT_REPO)
    args = parser.parse_args(argv)
    try:
        titles = load_titles(args.repo)
    except (OSError, subprocess.CalledProcessError, json.JSONDecodeError) as error:
        print(f"could not read the issue list: {error}", file=sys.stderr)
        return 1
    area = args.area.upper()
    print(f"STORY-{area}-{next_id(titles, area):03d}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
