#!/usr/bin/env bash
# Checks that R8 kept what Glance needs in the release APKs (build-logic/glance-rules.pro):
#
#   scripts/check-widget-callbacks.sh [<app>…]                  # apps with a built release APK
#   scripts/check-widget-callbacks.sh --apk <file> <app>        # one APK, a published one say
#
# Every ActionCallback in an app's source must be in its APK under its own name with its
# no-argument constructor, and every GlanceAppWidget under its own name. Without them a widget's
# buttons do nothing (Calendar 0.5, Health 1.1 to 1.6.1), which no debug build or unit test shows.
# Needs dexdump from the Android build tools (`nix develop`).
set -euo pipefail
cd "$(dirname "$0")/.."

tools=$(grep -oP '^build-tools = "\K[^"]+' gradle/libs.versions.toml)
dexdump="${ANDROID_HOME:?run inside nix develop}/build-tools/$tools/dexdump"
[ -x "$dexdump" ] || { echo "no dexdump at $dexdump" >&2; exit 2; }

# The classes in app $1 that extend or implement $2, as dex descriptors.
classes() {
  local f package name
  { grep -rlE --include='*.kt' "^(internal )?class [A-Za-z]+.*: *$2\b" "apps/$1/src/main/kotlin" || true; } | while read -r f; do
    package=$(grep -oP '^package \K.*' "$f" | tr . /)
    grep -oP "^(internal )?class \K[A-Za-z]+(?=.*: *$2\b)" "$f" | while read -r name; do echo "L$package/$name;"; done
  done
}

failed=0
checked=0
check() {
  local app=$1 apk=$2 dump class
  dump=$(mktemp)
  # Each class, then "<class> <init>" when it has a no-argument constructor.
  "$dexdump" "$apk" | awk -F"'" '
    /Class descriptor/ { class = $2; print class }
    /^ +name +:/ { name = $2 }
    /^ +type +:/ { if (name == "<init>" && $2 == "()V") print class " <init>"; name = "" }' > "$dump"
  while read -r class; do
    checked=$((checked + 1))
    grep -qxF "$class <init>" "$dump" || { echo "$app: $class lost its constructor: tapping it in the widget does nothing" >&2; failed=1; }
  done < <(classes "$app" ActionCallback)
  while read -r class; do
    checked=$((checked + 1))
    grep -qxF "$class" "$dump" || { echo "$app: $class was renamed or merged" >&2; failed=1; }
  done < <(classes "$app" GlanceAppWidget)
  rm -f "$dump"
}

if [ "${1:-}" = --apk ]; then
  check "${3:?which app?}" "$2"
else
  apps=("$@")
  [ ${#apps[@]} -gt 0 ] || mapfile -t apps < <(ls apps)
  for app in "${apps[@]}"; do
    apk=$(ls "apps/$app"/build/outputs/apk/release/*.apk 2>/dev/null | head -1 || true)
    if [ -n "$apk" ]; then
      check "$app" "$apk"
    elif [ $# -gt 0 ]; then
      echo "$app: no release APK, run ./gradlew :apps:$app:assembleRelease" >&2; failed=1
    fi
  done
fi
# Nothing found means the search or the build broke, not that all is well (an app may have no widget).
if [ $# -eq 0 ] && [ $checked -eq 0 ]; then echo "no widget classes checked" >&2; exit 1; fi
[ $failed = 0 ] && echo "Widgets: $checked classes kept"
exit $failed
