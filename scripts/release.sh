#!/usr/bin/env bash
# Releases (CLAUDE.md, Releases; docs/decisions.md, 2026-12-21):
#
#   scripts/release.sh bump <app> "<what's new>" [patch|minor]   # in each PR that changes an app
#   scripts/release.sh pending                                   # apps bumped but not yet tagged
#   scripts/release.sh tag [<app>…]                              # on main; no apps: every pending one
#
# Tag a visible change right after its merge; leave an invisible one untagged until the app's next
# visible change. bump edits apps/<app>/build.gradle.kts and writes fastlane's
# changelogs/<versionCode>.txt. If the app's current version hasn't been tagged yet, it adds the note
# to that version's changelog instead of bumping again (and turns a pending patch into a minor when
# asked), so the waiting changes ship in the same release. tag pushes <app>-v<versionName> for each
# app, 20 s apart (GitHub ignores a push of more than three tags), then lists the release runs.
set -euo pipefail
cd "$(dirname "$0")/.."

version() { grep -oP "$2 = \"?\K[0-9.]+" "apps/$1/build.gradle.kts"; }
tagged() { [ -n "$(git tag -l "$1-v$(version "$1" versionName)")" ]; }
changelog() { echo "apps/$1/fastlane/metadata/android/en-US/changelogs/$2.txt"; }

bump() {
  local app=$1 notes=$2 part=${3:-patch}
  local f=apps/$app/build.gradle.kts
  [ -f "$f" ] || { echo "no app $app" >&2; exit 1; }
  case $part in patch | minor) ;; *) echo "patch or minor, not $part" >&2; exit 1 ;; esac
  git fetch -q --tags origin 2>/dev/null || true
  local code name major minor patch
  code=$(version "$app" versionCode)
  name=$(version "$app" versionName)
  IFS=. read -r major minor patch <<<"$name"
  if ! tagged "$app"; then
    # Not released yet: one more change in the same release.
    local log
    log=$(changelog "$app" "$code")
    printf '%s %s\n' "$(cat "$log")" "$notes" > "$log"
    if [ "$part" = minor ] && [ "$patch" != 0 ]; then
      local new="$major.$((minor + 1)).0"
      sed -i "s/versionName = \"$name\"/versionName = \"$new\"/" "$f"
      name=$new
    fi
    echo "$app $name ($code), not released yet: note added"
  else
    case $part in
      patch) patch=$((patch + 1)) ;;
      minor) minor=$((minor + 1)); patch=0 ;;
    esac
    local next=$((code + 1)) new="$major.$minor.$patch"
    sed -i "s/versionCode = $code\$/versionCode = $next/; s/versionName = \"$name\"/versionName = \"$new\"/" "$f"
    printf '%s\n' "$notes" > "$(changelog "$app" "$next")"
    echo "$app $name -> $new ($next)"
    code=$next
  fi
  local size
  size=$(wc -c < "$(changelog "$app" "$code")")
  [ "$size" -le 500 ] || echo "warning: the changelog is $size characters; F-Droid shows at most 500" >&2
}

pending() {
  git fetch -q --tags origin 2>/dev/null || true
  for d in apps/*/; do
    local app
    app=$(basename "$d")
    tagged "$app" || echo "$app"
  done
}

tag() {
  [ "$(git rev-parse --abbrev-ref HEAD)" = main ] || { echo "tag from main" >&2; exit 1; }
  git pull -q
  # release.yml only builds. The PR's CI checked the changed apps; main's full run on this commit may
  # still be going (don't wait for it), but a failed one means a clash between PRs: fix that first.
  local ci
  ci=$(gh run list --workflow ci.yml --branch main --commit "$(git rev-parse HEAD)" --event push \
    --json status,conclusion -q '.[0] | if . == null then "none" elif .status != "completed" then "running" else .conclusion end')
  case $ci in
    success | running | none) ;;
    *) echo "main's CI on $(git rev-parse --short HEAD) is $ci: fix main before releasing" >&2; exit 1 ;;
  esac
  local apps=("$@")
  [ ${#apps[@]} -gt 0 ] || mapfile -t apps < <(pending)
  [ ${#apps[@]} -gt 0 ] || { echo "nothing to release"; exit 0; }
  local first=1
  for app in "${apps[@]}"; do
    local name
    name=$(version "$app" versionName)
    [ $first = 1 ] || sleep 20
    first=0
    git tag "$app-v$name" && git push -q origin "$app-v$name"
    echo "pushed $app-v$name"
  done
  sleep 10
  gh run list --workflow release.yml --limit "${#apps[@]}" --json headBranch,status,databaseId \
    -q '.[] | "\(.headBranch) \(.status) \(.databaseId)"'
}

case ${1:-} in
  bump) shift; bump "$@" ;;
  pending) pending ;;
  tag) shift; tag "$@" ;;
  *) sed -n '2,13p' "$0"; exit 1 ;;
esac
