#!/usr/bin/env bash
# Builds Health's exercise library from free-exercise-db (public domain, the Unlicense):
#
#   scripts/exercise-db.sh
#
# Writes apps/health/src/main/assets/exercises.json (name, equipment, muscles, type) and one 240 px
# WebP per exercise in apps/health/src/main/assets/exercises/. Both are committed: builds never
# download anything. Pinned to one commit so the output only changes when this script does.
# Needs curl, jq and cwebp (nix shell nixpkgs#jq nixpkgs#libwebp). docs/health.md, Library.
set -euo pipefail

COMMIT=a304abf2afcf2d2e89db658431f2a1ae52b5ebf1
BASE="https://raw.githubusercontent.com/yuhonas/free-exercise-db/$COMMIT"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/apps/health/src/main/assets"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

mkdir -p "$OUT"
curl -fsSL "$BASE/dist/exercises.json" -o "$WORK/all.json"

# Types (engine/strength/Exercise.kt, ExerciseKind): cardio that covers ground is distance and
# duration, other cardio and stretching duration, bodyweight is reps, the rest weight and reps; a few
# are set by hand.
jq -c '
  def kind:
    if .id == "Band_Assisted_Pull-Up" then "assisted"
    elif (.id | test("^Weighted_(Pull_Ups|Bench_Dip)$")) then "weighted"
    elif .category == "cardio" then
      (if (.id | test("Run|Jog|Walk|Bicycl|Bike|Rowing|Swimming|Hiking|Rucking|Skating|Elliptical|Stair|Step_Mill|Sprint|Prowler"))
       then "distance" else "duration" end)
    elif .category == "stretching" or .equipment == "foam roll" or .id == "Plank" then "duration"
    elif .equipment == "body only" or .equipment == null then "reps"
    else "weight" end;
  [ .[] | {
      id,
      name,
      equipment: (.equipment // "body only"),
      primary: .primaryMuscles,
      secondary: .secondaryMuscles,
      kind: kind
    } + (if (.images | length) > 0 then {image: true} else {} end) ]
  | sort_by(.name | ascii_downcase)
' "$WORK/all.json" > "$OUT/exercises.json"

rm -rf "$OUT/exercises"
mkdir -p "$OUT/exercises"
jq -r '.[] | select(.images | length > 0) | "\(.id)\t\(.images[0])"' "$WORK/all.json" |
  while IFS=$'\t' read -r id image; do
    curl -fsSL "$BASE/exercises/$image" -o "$WORK/photo.jpg"
    cwebp -quiet -q 60 -resize 240 0 -metadata none "$WORK/photo.jpg" -o "$OUT/exercises/$id.webp"
  done

echo "$(jq length "$OUT/exercises.json") exercises, $(du -sh "$OUT/exercises" | cut -f1) of photos"
