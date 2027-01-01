# Releasing

A release is two clicks in the GitHub UI: start *Prepare release*, then merge the
PR it opens. Everything else (version bump, changelog draft, tag, build, checks,
publishing) is automated. Rules that bind agents are in
[AGENTS.md](../AGENTS.md#repository-and-releases); this page is the how-to.

```mermaid
flowchart LR
    A["Actions → Prepare release<br/>Run workflow"] --> B["PR: release: vX.Y.Z<br/>version + CHANGELOG draft"]
    B -->|"reword, then merge<br/>(owner's approval)"| C["Release on merge<br/>tags vX.Y.Z"]
    C --> D["Build, test and release<br/>from the tag, publish on"]
    D --> E["GitHub Release<br/>APK + SHA256SUMS + attestation"]
    B -.->|close| X["nothing released"]
```

| Workflow | File | Started by |
| :--- | :--- | :--- |
| Prepare release | `.github/workflows/prepare-release.yml` | you: Run workflow |
| Release on merge | `.github/workflows/release-on-merge.yml` | a merge to master that changes `versionName` |
| Build, test and release | `.github/workflows/android.yml` | every push and PR; publishes only on a dispatch from a `v*` tag |

## Step by step

### 1. Prepare the release

**Actions → Prepare release → Run workflow** on `master`. Choose the bump:

| bump | Result |
| :--- | :--- |
| `auto` (default) | major on a breaking change (`type!:` or `BREAKING CHANGE`), minor on any `feat`, otherwise patch |
| `patch` / `minor` / `major` | that, regardless of the commits |

`tools/prepare-release.py` then:

- bumps `versionName`, and `versionCode` by one, in `app/build.gradle.kts`;
- updates the "Current release" line in `README.md`;
- drafts a `CHANGELOG.md` section from every commit since the last release (see
  [below](#the-changelog-section)).

The workflow commits that to `release/vX.Y.Z` and opens a PR titled
`release: vX.Y.Z (N)`. The PR description shows the draft. It refuses to start
while another release PR is open, or when there is nothing to release.

To see the draft without running anything: `just prepare-release-dry` (or
`python3 tools/prepare-release.py auto --dry-run`).

### 2. Review and merge

Edit `CHANGELOG.md` on the PR's branch (the pencil icon in *Files changed*):

- **Reword the summary sentence.** It opens the release page, and the draft is
  only built from commit titles.
- Check the highlights. Add an `### Upgrade notes` entry if riders have to do
  something.
- Check the carried-over `### Known issues`.

Then **merge**. Squash, merge or rebase all work. **Merging is the owner's
approval for that version.** Closing the PR releases nothing; delete its branch
and start again later.

### 3. The rest is automatic

*Release on merge* sees `versionName` change on master. It checks that the
`CHANGELOG.md` section exists, tags the merge commit `vX.Y.Z`, and dispatches
*Build, test and release* from that tag with `publish_release=true`. The release
appears under **Releases**, marked Latest, about five minutes later.

## The CHANGELOG section

The section is the top of the release page. Its format:

```markdown
## v4.1.2 — 2026-12-15 (versionCode 53)

One sentence that says what this release is about.

- New: **scope:** a feature
- Fixed: **scope:** a fix
- Internal: 2 changes (docs, test); the release notes list them all.

### Upgrade notes        (optional)

- What a rider has to do: grant a permission, re-pair, and so on.

### Known issues         (optional)

- Open problems a rider would notice.
```

| Part | Drafted from | Yours to |
| :--- | :--- | :--- |
| Summary sentence | the first `feat` (or `fix`) title, plus a count of the rest | **reword**; required, and the release fails without it |
| Highlights | one bullet per `feat`, `fix` and `perf` commit; other types are counted | trim and reword |
| Upgrade notes | a `uses-permission` or `minSdk` that changed since the last tag | add anything else riders must do |
| Known issues | the previous release's section, carried over | update |

Commit titles follow [Conventional Commits](https://www.conventionalcommits.org/)
(`fix(transport): …`); that is what makes the draft and the version bump
possible. A commit reverted before the release drops out together with its
revert.

## What gets published

The release job (in `android.yml`) refuses to publish unless:

- the tag equals `v` + `versionName`;
- detekt, lint, every unit test and every screenshot comparison pass;
- the merged permission set is exactly the expected list;
- the APK is signed with the project key
  (SHA-256 `089a702f…87030`, in [AGENTS.md](../AGENTS.md));
- the `CHANGELOG.md` section and its summary exist.

It publishes:

| Asset | What |
| :--- | :--- |
| `TVSRide-vX.Y.Z.apk` | the debuggable `assembleDebug` build, on purpose: `run-as` pulls the on-device log |
| `SHA256SUMS` | checksum of the APK |
| build-provenance attestation | proves the APK was built by this repo's workflow from the tag |

The release notes are composed by `tools/release-notes.py`. They contain the
summary, an at-a-glance table, upgrade notes, highlights, every commit since the
previous *published* release (git-cliff with `cliff.toml`, grouped by type, with
PR numbers and authors), known issues, collapsed install-and-verify
instructions, and a compare link. Preview them with
`just release-notes vX.Y.Z vPREV path/to/apk`.

### Verifying a download

```bash
sha256sum -c SHA256SUMS
gh attestation verify TVSRide-vX.Y.Z.apk -R athulkrishna2015/TVSRideCompanion   # needs a recent gh
apksigner verify --print-certs TVSRide-vX.Y.Z.apk                                 # signer SHA-256 089a702f…
```

Every release is signed with the same key, so `adb install -r` upgrades in
place. An app installed from a local build is signed with a different (debug)
key: uninstall it once, after backing up the log.

## Reproducible builds (F-Droid)

Releases are [reproducibly built](https://f-droid.org/docs/Reproducible_Builds/):
F-Droid rebuilds the app from source using the fdroiddata recipe (draft in
[`../fdroid/dev.tvsopen.yml`](../fdroid/dev.tvsopen.yml), submitted as
[fdroiddata MR !65289](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/65289))
and compares the result with the signed universal APK on GitHub releases (the
recipe's `Binaries:` URL). If they match, F-Droid publishes the
developer-signed APK, so F-Droid, GitHub and Obtainium builds share one
signing key and update each other in place. Verified for 4.6.3: the F-Droid
build plus the release signature is byte-identical to `TVSRide-v4.6.3.apk`
(sha256 `d84388d65a099d8abb98348a70a7f9e9421a655f275ed87d84192208531284bc`).
The recipe disables ABI splits in `prebuild` so F-Droid produces the single
universal APK; per-ABI APKs are GitHub-only.

To keep future releases reproducible:

- Keep `dependenciesInfo { includeInApk = false; includeInBundle = false }`
  in the release build type. AGP's encrypted dependency-metadata signing
  block makes F-Droid's check-apk job reject the signed APK.
- Keep the universal APK asset name `TVSRide-v<version>.apk` under tag
  `v<version>` — the recipe's `Binaries:` URL is built from the version name.
- Keep the `signingConfig` assignment single-line in `app/build.gradle.kts`:
  F-Droid strips signing-config lines from the recipe build, and a multi-line
  expression breaks it.
- Do not change the signing key. Its certificate SHA-256 is
  `089a702ffddf65e89aa9c29b2b289e896bf54b55b4e652977368988bfb687030`
  (the recipe's `AllowedAPKSigningKeys`).
- Avoid timestamps, build paths or filesystem-order-dependent content in
  generated files, and keep AGP/build-tools versions pinned.

Verify a release yourself with
[apksigcopier](https://github.com/obfusk/apksigcopier): copy the signature
from the GitHub APK onto F-Droid's unsigned build and compare hashes.

```bash
apksigcopier copy TVSRide-v<version>.apk fdroid-unsigned.apk copied.apk
sha256sum TVSRide-v<version>.apk copied.apk   # must match
```

If a release ever fails to reproduce, F-Droid skips publishing that version:
fix the cause and ship a new version — never re-upload a different APK under
an existing version.

## Rules

- **The owner approves every version.** With this flow the approval is the
  merge of the release PR. Never publish any other way: no `gh release create`,
  no *Draft a new release* in the UI. Those skip the signing check, the
  checksums, the attestation and the notes.
- **Docs move with features.** When a release changes rider-facing
  behaviour, update the README (screenshots, compatibility summary; the
  version line is automated) and the wiki sources in `docs/guide/` in
  the same change — the *Sync wiki* workflow publishes them, and the
  vehicle compatibility matrix (README summary + wiki page) is the
  first place support claims go stale.
- **Never delete a published release.**
- A tag push on its own publishes nothing: its build only attaches an artifact.

## Fallbacks

**Terminal route.** Write the `CHANGELOG.md` section by hand, then run
`tools/bump-version.sh [patch|minor|major]` on a clean, up-to-date master. It
commits the bump and pushes the commit and the tag. *Release on merge* sees that
the tag already exists and does nothing, so publish by hand: **Actions → Build,
test and release → Run workflow → Use workflow from: Tags → vX.Y.Z → tick
publish_release**, or
`gh workflow run android.yml --ref vX.Y.Z -f publish_release=true`.

**The PR could not be opened.** *Prepare release* needs the repository setting
**Settings → Actions → General → Workflow permissions → Allow GitHub Actions to
create and approve pull requests**. Without it, the workflow pushes
`release/vX.Y.Z` and stops with an error. Open the PR from that branch by hand;
merging it still triggers step 3.

## Troubleshooting

| Symptom | Fix |
| :--- | :--- |
| *Prepare release*: "a release PR is already open" | merge or close that PR first |
| *Prepare release*: "nothing to release" | there are no commits since the last tag |
| *Prepare release*: "vX.Y.Z is not tagged" | the current version was never released; release it, or tag it, first |
| *Release on merge*: "no '## vX.Y.Z' section" | the section was deleted in the PR. Add it on master, then tag and dispatch by hand (terminal route) |
| *Build, test and release*: "tag … does not match versionName" | the tag points at the wrong commit. Delete the tag (it was never released) and re-tag the bump commit |
| Release job: "not signed with the project key" | the signing secrets are missing (always the case on forks) |
| Release job failed on something transient | re-run the failed jobs of that run, or dispatch again from the tag |
| Screenshot mismatch | download the `reports` artifact; `*_compare.png` shows reference, diff and actual |

## One-time setup

- **Signing secrets** (owner only): `TVS_KEYSTORE_B64`, `TVS_KEYSTORE_PASS`,
  `TVS_KEY_ALIAS`, `TVS_KEY_PASS`. The keystore lives outside the repository; see
  [AGENTS.md](../AGENTS.md#build-push-then-take-the-apk-from-ci).
- **The Actions setting above**, for *Prepare release* to open its PR.
