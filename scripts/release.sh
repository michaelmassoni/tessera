#!/usr/bin/env bash
# Releases, in two steps (CLAUDE.md, Releases):
#
#   scripts/release.sh bump <app> "<what's new>" [patch|minor]   # versionCode+1, versionName, changelog
#   scripts/release.sh tag <app> [<app>…]                        # after the PR is merged, on main
#
# bump edits apps/<app>/build.gradle.kts and writes fastlane's changelogs/<versionCode>.txt.
# tag pushes <app>-v<versionName> for each app, 20 s apart (release.yml wants one tag per push),
# then lists the release runs.
set -euo pipefail
cd "$(dirname "$0")/.."

bump() {
  local app=$1 notes=$2 part=${3:-patch}
  local f=apps/$app/build.gradle.kts
  [ -f "$f" ] || { echo "no app $app" >&2; exit 1; }
  local code name
  code=$(grep -oP 'versionCode = \K[0-9]+' "$f")
  name=$(grep -oP 'versionName = "\K[^"]+' "$f")
  IFS=. read -r major minor patch <<<"$name"
  case $part in
    patch) patch=$((patch + 1)) ;;
    minor) minor=$((minor + 1)); patch=0 ;;
    *) echo "patch or minor, not $part" >&2; exit 1 ;;
  esac
  local next=$((code + 1)) new="$major.$minor.$patch"
  sed -i "s/versionCode = $code\$/versionCode = $next/; s/versionName = \"$name\"/versionName = \"$new\"/" "$f"
  printf '%s\n' "$notes" > "apps/$app/fastlane/metadata/android/en-US/changelogs/$next.txt"
  echo "$app $name -> $new ($next)"
}

tag() {
  [ "$(git rev-parse --abbrev-ref HEAD)" = main ] || { echo "tag from main" >&2; exit 1; }
  git pull -q
  local first=1
  for app in "$@"; do
    local name
    name=$(grep -oP 'versionName = "\K[^"]+' "apps/$app/build.gradle.kts")
    [ $first = 1 ] || sleep 20
    first=0
    git tag "$app-v$name" && git push -q origin "$app-v$name"
    echo "pushed $app-v$name"
  done
  sleep 10
  gh run list --workflow release.yml --limit "$#" --json headBranch,status -q '.[] | "\(.headBranch) \(.status)"'
}

case ${1:-} in
  bump) shift; bump "$@" ;;
  tag) shift; tag "$@" ;;
  *) sed -n '2,9p' "$0"; exit 1 ;;
esac
