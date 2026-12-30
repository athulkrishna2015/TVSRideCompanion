#!/usr/bin/env python3
"""Compose a GitHub Release body for one version.

Usage:
  tools/release-notes.py --tag v4.1.1 --prev v4.1.0 --changes changes.md \\
      --apk TVSRide-v4.1.1.apk [--signer-sha256 HEX] [--repo OWNER/REPO]

The body, top to bottom:

  1. the one-sentence summary of the CHANGELOG.md section for --tag
  2. an at-a-glance table (version, versionCode, minimum Android, APK size,
     whether it upgrades in place)
  3. "Upgrade notes", only if the section has that subsection
  4. the section's highlight bullets
  5. every commit since --prev (the git-cliff output in --changes)
  6. known issues: the section's subsection if any, plus a link to the list
  7. install and verify instructions, collapsed
  8. the compare link

CHANGELOG.md section format (see the top of that file):

  ## v4.1.1 — 2026-12-15 (versionCode 52)

  One sentence that says what this release is about.

  - highlight
  - highlight

  ### Upgrade notes        (optional)
  ### Known issues         (optional)

Missing section or missing summary is an error, not an empty heading: a
release whose notes were never written should fail before it is published.
--signer-sha256 is passed only after the release job has checked the signer,
so "upgrades in place" is never claimed for an APK that was not checked.

Standard library only; reads app/build.gradle.kts and CHANGELOG.md relative to
the repository root (the parent of this script's folder).
"""

from __future__ import annotations

import argparse
import hashlib
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent

# Android version for each minSdk this app could plausibly use.
ANDROID_VERSIONS = {
    24: "7.0", 25: "7.1", 26: "8.0", 27: "8.1", 28: "9", 29: "10", 30: "11",
    31: "12", 32: "12L", 33: "13", 34: "14", 35: "15", 36: "16",
}

INSTALL_TEMPLATE = """\
<details>
<summary><b>Install and verify</b></summary>

**Install.** Download `{apk}` and install it, either from the phone or with
`adb install -r {apk}`. Every release is signed with the same project key, so
it installs over the previous one and keeps your settings and logs. Then
grant notification access, so navigation mirroring can read turn-by-turn
instructions from your maps app.

Releases are minified with R8 and split by CPU architecture (`arm64-v8a` for
most modern phones, `armeabi-v7a` for older 32-bit phones, `x86_64`/`x86` for
emulators, plus the universal `{apk}` fallback). Export session logs directly
from **Log → Export…** inside the app.

**Privacy.** Network access is used only by in-app navigation (OpenStreetMap
tiles, Nominatim search, OSRM routing). The app talks to no TVS server, needs
no account, and uploads no telemetry.

**Verify the download.**

```
SHA-256  {sha256}  {apk}
```

```bash
sha256sum -c SHA256SUMS
gh attestation verify {apk} -R {repo}
```

The attestation proves the APK was built by this repository's GitHub Actions
workflow from tag `{tag}`.{signer}

</details>
"""


def fail(msg: str) -> None:
    print(f"release-notes: {msg}", file=sys.stderr)
    sys.exit(1)


def changelog_section(tag: str) -> tuple[str, str]:
    """Return (header line, body) of the `## <tag>` section."""
    text = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8")
    m = re.search(r"^## " + re.escape(tag) + r"(?:\s.*)?$", text, re.M)
    if not m:
        fail(f"CHANGELOG.md has no '## {tag}' section")
    rest = text[m.end():]
    nxt = re.search(r"^## ", rest, re.M)
    return m.group(0), (rest[:nxt.start()] if nxt else rest).strip()


def split_section(body: str) -> tuple[str, str, dict[str, str]]:
    """Split a section body into summary, highlights and ### subsections."""
    parts = re.split(r"^### +(.+?)\s*$", body, flags=re.M)
    main, subs = parts[0].strip(), {}
    for i in range(1, len(parts), 2):
        subs[parts[i].strip().lower()] = parts[i + 1].strip()
    paragraphs = re.split(r"\n\s*\n", main, maxsplit=1)
    summary = paragraphs[0].strip()
    if not summary or summary.startswith(("-", "*")):
        fail("the CHANGELOG section must open with a one-sentence summary "
             "paragraph before its bullets")
    highlights = paragraphs[1].strip() if len(paragraphs) > 1 else ""
    return " ".join(summary.split()), highlights, subs


def gradle_int(name: str) -> int:
    text = (ROOT / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    m = re.search(rf"\b{name}\s*=\s*(\d+)", text)
    if not m:
        fail(f"{name} not found in app/build.gradle.kts")
    return int(m.group(1))


def human_size(n: int) -> str:
    return f"{n / (1024 * 1024):.1f} MB"


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--tag", required=True)
    ap.add_argument("--prev", required=True)
    ap.add_argument("--changes", required=True, type=pathlib.Path,
                    help="git-cliff output for prev..tag")
    ap.add_argument("--apk", required=True, type=pathlib.Path)
    ap.add_argument("--extra-apks", nargs="*", default=[], type=pathlib.Path,
                    help="optional per-ABI APKs published alongside --apk")
    ap.add_argument("--signer-sha256", default="",
                    help="certificate SHA-256, given only once it was checked")
    ap.add_argument("--repo", default="athulkrishna2015/TVSRideCompanion")
    a = ap.parse_args()

    _, body = changelog_section(a.tag)
    summary, highlights, subs = split_section(body)

    apk_bytes = a.apk.read_bytes()
    sha256 = hashlib.sha256(apk_bytes).hexdigest()
    min_sdk = gradle_int("minSdk")
    android = ANDROID_VERSIONS.get(min_sdk, "?")
    upgrade = ("Yes, same signing key as earlier releases"
               if a.signer_sha256 else "Not checked")

    out = [summary, ""]
    out += [
        "| | |",
        "| :-- | :-- |",
        f"| Version | {a.tag} (versionCode {gradle_int('versionCode')}) |",
        f"| Android | {android} or newer (API {min_sdk}) |",
        f"| APK (universal) | `{a.apk.name}`, {human_size(len(apk_bytes))} |",
        *[f"| APK (`{p.stem.removeprefix(a.apk.stem + '-')}`) | `{p.name}`, {human_size(p.stat().st_size)} |"
          for p in a.extra_apks if p.exists()],
        f"| Upgrades in place | {upgrade} |",
        "",
    ]
    if subs.get("upgrade notes"):
        out += ["## Upgrade notes", "", subs["upgrade notes"], ""]
    if highlights:
        out += ["## Highlights", "", highlights, ""]

    changes = a.changes.read_text(encoding="utf-8").strip()
    # git-cliff writes "### Group" headings; nest them under this heading.
    changes = re.sub(r"^### ", "#### ", changes, flags=re.M)
    out += [f"## All changes since {a.prev}", "",
            changes or "_No commits in range._", ""]

    known = subs.get("known issues", "")
    out += ["## Known issues", ""]
    if known:
        out += [known, ""]
    out += [f"Full list: [docs/KNOWN_ISSUES.md](https://github.com/{a.repo}"
            f"/blob/{a.tag}/docs/KNOWN_ISSUES.md)", ""]

    signer = (f"\nSigning certificate SHA-256: `{a.signer_sha256}`."
              if a.signer_sha256 else "")
    out += [INSTALL_TEMPLATE.format(apk=a.apk.name, sha256=sha256,
                                    repo=a.repo, tag=a.tag, signer=signer)]
    out += [f"**Full Changelog**: https://github.com/{a.repo}/compare/"
            f"{a.prev}...{a.tag}"]

    sys.stdout.write("\n".join(out) + "\n")


if __name__ == "__main__":
    main()
