#!/usr/bin/env bash
# Tags HEAD as a release, annotated with its notes (cliff.toml), the same ones the GitHub release gets.
# Pushing the tag is what releases.
#
# Usage: ./tag-release.sh v1.2.3
set -euo pipefail
cd "$(dirname "$0")"
version=${1:?usage: $0 vX.Y.Z}

cliff() {
    if command -v git-cliff > /dev/null; then git-cliff "$@"; else nix run nixpkgs#git-cliff -- "$@"; fi
}

notes=$(cliff --unreleased --tag "$version" --strip all)
# Git's default cleanup would drop the headings, as lines starting with # are comments to it.
git tag --annotate "$version" --cleanup=whitespace --message "$version" --message "$notes"
git tag --list --format='%(contents)' "$version"
echo "Release it with: git push origin $version"
