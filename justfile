# Task runner. `just --list` to see recipes.

# Bump version (major|minor|patch, default patch): updates versionName +
# versionCode, commits, tags vX.Y.Z, and pushes. The tag push triggers a CI
# build whose APK is a workflow artifact. No GitHub Release is published;
# that needs a manual dispatch with the owner's permission (see AGENTS.md).
bump part="patch":
    bash tools/bump-version.sh {{part}}

# Preview a bump without changing anything.
bump-dry part="patch":
    DRY_RUN=1 bash tools/bump-version.sh {{part}}

# Preview the GitHub Release notes for a tag, as the release job writes them:
# `just release-notes v4.1.1 v4.1.0 path/to/TVSRide-v4.1.1.apk`. Needs uv (for
# git-cliff) and the tag to exist locally; a GitHub token (from `gh auth token`)
# lets git-cliff add usernames. Writes nothing to the repository.
release-notes tag prev apk:
    #!/usr/bin/env bash
    set -euo pipefail
    changes=$(mktemp)
    trap 'rm -f "$changes"' EXIT
    cliff=(uvx git-cliff --config cliff.toml
           --tag-pattern "^$(sed 's/\./\\./g' <<< "{{tag}}")\$"
           "{{prev}}..{{tag}}" --strip all)
    # Online adds GitHub usernames. It fails while the tag exists only
    # locally (GitHub has no such ref yet), so fall back to offline.
    GITHUB_TOKEN="$(gh auth token 2>/dev/null || true)" "${cliff[@]}" \
        > "$changes" 2>/dev/null \
      || "${cliff[@]}" --offline > "$changes"
    python3 tools/release-notes.py --tag "{{tag}}" --prev "{{prev}}" \
        --signer-sha256 "${SIGNER_SHA256:-089a702ffddf65e89aa9c29b2b289e896bf54b55b4e652977368988bfb687030}" \
        --changes "$changes" --apk "{{apk}}"

# Show what the Prepare release workflow would write (version bump and
# drafted CHANGELOG section) without changing anything. part: auto (default),
# patch, minor or major.
prepare-release-dry part="auto":
    python3 tools/prepare-release.py {{part}} --dry-run
