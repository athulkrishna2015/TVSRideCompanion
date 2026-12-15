#!/usr/bin/env python3
"""Prepare the next release: version bump plus a generated CHANGELOG section.

Usage:
  tools/prepare-release.py [auto|patch|minor|major] [--dry-run]

Run by .github/workflows/prepare-release.yml, which commits the result to a
`release/vX.Y.Z` branch and opens a PR. Merging that PR is the owner's approval
for the version; .github/workflows/release-on-merge.yml then tags and
publishes it. Run locally with --dry-run to see what it would write.

What it changes:

- `versionName` and `versionCode` (+1) in app/build.gradle.kts
- the "Current release" line in README.md
- a new `## vX.Y.Z — date (versionCode N)` section at the top of CHANGELOG.md,
  in the format tools/release-notes.py reads:
    * a summary sentence and highlights generated from the commits since the
      last release (feat, fix and perf are user-visible; the rest is counted)
    * "Upgrade notes" when a permission or minSdk changed in the manifest or
      build file since the last release
    * "Known issues" carried over from the previous section
  It is a draft: reword it in the release PR before merging.

The bump, with `auto`: a breaking change (`type!:` or `BREAKING CHANGE`) is
major, a `feat` is minor, anything else is patch. The last release is the tag
of the current versionName, so the range is v<current>..HEAD.

Writes the new version to $GITHUB_OUTPUT (version, code, tag) when that is set.
Standard library only.
"""

from __future__ import annotations

import argparse
import datetime
import os
import re
import subprocess
import sys
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
GRADLE = ROOT / "app" / "build.gradle.kts"
README = ROOT / "README.md"
CHANGELOG = ROOT / "CHANGELOG.md"
MANIFEST = "app/src/main/AndroidManifest.xml"

CONVENTIONAL = re.compile(r"^(?P<type>[a-zA-Z]+)(?:\((?P<scope>[^)]*)\))?(?P<bang>!)?:\s*(?P<desc>.+)$")
VISIBLE = {"feat": "New", "fix": "Fixed", "perf": "Faster"}


def fail(msg: str) -> None:
    print(f"prepare-release: {msg}", file=sys.stderr)
    sys.exit(1)


def git(*args: str) -> str:
    return subprocess.run(["git", *args], cwd=ROOT, check=True, text=True,
                          capture_output=True).stdout


def current_version() -> tuple[str, int]:
    text = GRADLE.read_text(encoding="utf-8")
    name = re.search(r'versionName = "(\d+\.\d+\.\d+)"', text)
    code = re.search(r"versionCode = (\d+)", text)
    if not name or not code:
        fail("versionName/versionCode not found in app/build.gradle.kts")
    return name.group(1), int(code.group(1))


def commits_since(tag: str) -> list[dict]:
    """Commits in tag..HEAD, oldest first, minus release bumps and any
    commit reverted inside the range (together with its revert)."""
    sep, end = "\x1f", "\x1e"
    raw = git("log", "--reverse", f"--format=%h{sep}%s{sep}%b{end}", f"{tag}..HEAD")
    commits = []
    for entry in raw.split(end):
        if not entry.strip():
            continue
        sha, subject, body = (entry.strip("\n").split(sep) + ["", ""])[:3]
        commits.append({"sha": sha, "subject": subject.strip(), "body": body})
    reverted = set()
    subjects = {c["subject"] for c in commits}
    for c in commits:
        m = re.match(r'^Revert "(.+)"$', c["subject"])
        if m and m.group(1) in subjects:
            reverted |= {m.group(1), c["subject"]}
    return [c for c in commits
            if c["subject"] not in reverted
            and not re.match(r"^release[:(]", c["subject"])
            and not re.match(r'^Revert "release', c["subject"])]


def classify(c: dict) -> dict:
    m = CONVENTIONAL.match(c["subject"])
    if not m:
        return {**c, "type": "other", "scope": "", "desc": c["subject"], "breaking": False}
    breaking = bool(m.group("bang")) or "BREAKING CHANGE" in c["body"]
    return {**c, "type": m.group("type").lower(), "scope": m.group("scope") or "",
            "desc": m.group("desc").strip(), "breaking": breaking}


def bump(version: str, part: str, commits: list[dict]) -> str:
    if part == "auto":
        if any(c["breaking"] for c in commits):
            part = "major"
        elif any(c["type"] == "feat" for c in commits):
            part = "minor"
        else:
            part = "patch"
    major, minor, patch = (int(x) for x in version.split("."))
    if part == "major":
        return f"{major + 1}.0.0"
    if part == "minor":
        return f"{major}.{minor + 1}.0"
    return f"{major}.{minor}.{patch + 1}"


def sentence(desc: str) -> str:
    desc = desc.strip().rstrip(".")
    return desc[:1].upper() + desc[1:]


def permissions(ref: str | None) -> set[str]:
    text = (git("show", f"{ref}:{MANIFEST}") if ref
            else (ROOT / MANIFEST).read_text(encoding="utf-8"))
    return set(re.findall(r'<uses-permission[^>]*android:name="([^"]+)"', text))


def min_sdk(ref: str | None) -> int | None:
    text = (git("show", f"{ref}:app/build.gradle.kts") if ref
            else GRADLE.read_text(encoding="utf-8"))
    m = re.search(r"minSdk = (\d+)", text)
    return int(m.group(1)) if m else None


def upgrade_notes(tag: str) -> list[str]:
    notes = []
    old, new = permissions(tag), permissions(None)
    for p in sorted(new - old):
        notes.append(f"- Adds the `{p.removeprefix('android.permission.')}` permission. "
                     "If Android asks for it, allow it, or grant it later in "
                     "Settings → Apps → TVSRide.")
    for p in sorted(old - new):
        notes.append(f"- The app no longer uses `{p.removeprefix('android.permission.')}`.")
    before, after = min_sdk(tag), min_sdk(None)
    if before and after and after != before:
        notes.append(f"- Minimum Android API level changes from {before} to {after}.")
    return notes


def previous_known_issues(version: str) -> str:
    text = CHANGELOG.read_text(encoding="utf-8")
    m = re.search(r"^## v" + re.escape(version) + r"\b.*$", text, re.M)
    if not m:
        return ""
    rest = text[m.end():]
    nxt = re.search(r"^## ", rest, re.M)
    section = rest[:nxt.start()] if nxt else rest
    k = re.search(r"^### Known issues\s*$(.*?)(?=^### |\Z)", section, re.M | re.S)
    return k.group(1).strip() if k else ""


def build_section(new: str, code: int, tag: str, commits: list[dict]) -> str:
    # Features lead (the summary names the first one), then fixes, then perf.
    order = list(VISIBLE)
    visible = sorted((c for c in commits if c["type"] in VISIBLE),
                     key=lambda c: order.index(c["type"]))
    internal = [c for c in commits if c["type"] not in VISIBLE]

    if visible:
        first = sentence(visible[0]["desc"])
        more = len(commits) - 1
        summary = first + (f", plus {more} more change{'s' if more != 1 else ''}."
                           if more else ".")
    else:
        summary = ("A maintenance release: no new features or fixes, "
                   f"{len(commits)} internal change{'s' if len(commits) != 1 else ''}.")

    lines = [f"## v{new} — {datetime.date.today().isoformat()} (versionCode {code})",
             "", summary, ""]
    for c in visible:
        scope = f"**{c['scope']}:** " if c["scope"] else ""
        lines.append(f"- {VISIBLE[c['type']]}: {scope}{sentence(c['desc'])}")
    if internal:
        kinds = sorted({c["type"] for c in internal})
        lines.append(f"- Internal: {len(internal)} change{'s' if len(internal) != 1 else ''} "
                     f"({', '.join(kinds)}); the release notes list them all.")
    lines.append("")

    notes = upgrade_notes(tag)
    if notes:
        lines += ["### Upgrade notes", "", *notes, ""]
    known = previous_known_issues(tag.removeprefix("v"))
    if known:
        lines += ["### Known issues", "", known, ""]
    return "\n".join(lines)


def insert_section(section: str) -> str:
    text = CHANGELOG.read_text(encoding="utf-8")
    # Above the newest version section; the format note above it stays first.
    m = re.search(r"^## v\d", text, re.M)
    if not m:
        fail("CHANGELOG.md has no version section to insert above")
    return text[:m.start()] + section + "\n" + text[m.start():]


def main() -> None:
    ap = argparse.ArgumentParser(description="Bump the version and draft the CHANGELOG section.")
    ap.add_argument("part", nargs="?", default="auto", choices=["auto", "patch", "minor", "major"])
    ap.add_argument("--dry-run", action="store_true", help="print, change nothing")
    a = ap.parse_args()

    version, code = current_version()
    tag = f"v{version}"
    if subprocess.run(["git", "rev-parse", "-q", "--verify", f"refs/tags/{tag}"],
                      cwd=ROOT, capture_output=True).returncode != 0:
        fail(f"{tag} (the current versionName) is not tagged: release it before preparing the next")
    commits = [classify(c) for c in commits_since(tag)]
    if not commits:
        fail(f"nothing to release: no commits since {tag}")

    new = bump(version, a.part, commits)
    new_code = code + 1
    if re.search(r"^## v" + re.escape(new) + r"\b", CHANGELOG.read_text(encoding="utf-8"), re.M):
        fail(f"CHANGELOG.md already has a v{new} section")
    section = build_section(new, new_code, tag, commits)

    print(f"{version} ({code}) -> {new} ({new_code}), {a.part}, {len(commits)} commits since {tag}")
    print()
    print(section)
    if a.dry_run:
        return

    gradle = GRADLE.read_text(encoding="utf-8")
    gradle = gradle.replace(f"versionCode = {code}", f"versionCode = {new_code}", 1)
    gradle = gradle.replace(f'versionName = "{version}"', f'versionName = "{new}"', 1)
    GRADLE.write_text(gradle, encoding="utf-8")
    readme = README.read_text(encoding="utf-8")
    readme = re.sub(r"Current release: \*\*v[0-9.]+\*\* \(versionCode \d+, [0-9-]+\)",
                    f"Current release: **v{new}** (versionCode {new_code}, "
                    f"{datetime.date.today().isoformat()})", readme)
    README.write_text(readme, encoding="utf-8")
    CHANGELOG.write_text(insert_section(section), encoding="utf-8")

    out = os.environ.get("GITHUB_OUTPUT")
    if out:
        with open(out, "a", encoding="utf-8") as f:
            f.write(f"version={new}\ncode={new_code}\ntag=v{new}\n")


if __name__ == "__main__":
    main()
