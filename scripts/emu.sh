#!/usr/bin/env bash
# Drives the emulator in one call, steps run in order:
#
#   scripts/emu.sh start <pkg>/<activity> wait 2 tap 540 1200 text hello key BACK wait 1 shot editor
#
#   start <component>   am start -n (add args with `am <args…;>` instead)
#   tap X Y             swipe X1 Y1 X2 Y2    text WORD (%s for spaces)    key NAME|CODE
#   wait SECONDS        install APK          am ARGS… ;  (until a lone ";")
#   shot NAME           screenshot, 540 px wide, to $EMU_SHOTS (default /tmp/emu)/NAME.png; prints the path
#   dump                the screen's text and content descriptions (uiautomator), when the layout
#                       doesn't matter: much cheaper than a screenshot
#   top                 the activity in front
#
# Runs itself inside `nix develop` when adb isn't on the PATH.
set -euo pipefail
cd "$(dirname "$0")/.."
command -v adb >/dev/null || exec nix develop -c "$0" "$@"
shots=${EMU_SHOTS:-/tmp/emu}
mkdir -p "$shots"
while [ $# -gt 0 ]; do
  step=$1; shift
  case $step in
    start) adb shell am start -n "$1" >/dev/null; shift ;;
    tap) adb shell input tap "$1" "$2"; shift 2 ;;
    swipe) adb shell input swipe "$1" "$2" "$3" "$4" 300; shift 4 ;;
    text) adb shell input text "$1"; shift ;;
    key) k=$1; shift; [[ $k =~ ^[0-9]+$ ]] || k=KEYCODE_$k; adb shell input keyevent "$k" ;;
    wait) sleep "$1"; shift ;;
    install) adb install -r "$1" | tail -1; shift ;;
    am) args=(); while [ $# -gt 0 ] && [ "$1" != ";" ]; do args+=("$1"); shift; done; [ $# -gt 0 ] && shift; adb shell am "${args[@]}" ;;
    shot)
      adb exec-out screencap -p > "$shots/$1.full.png"
      nix shell nixpkgs#imagemagick -c magick "$shots/$1.full.png" -resize 540x "$shots/$1.png" && rm "$shots/$1.full.png"
      echo "$shots/$1.png"; shift ;;
    dump)
      adb shell uiautomator dump /sdcard/emu.xml >/dev/null
      adb shell cat /sdcard/emu.xml | grep -oE '(text|content-desc)="[^"]+"' | sed 's/^text=//; s/^content-desc=/desc: /' ;;
    top) adb shell dumpsys activity activities | grep -m1 topResumedActivity | sed 's/.* u0 //; s/ t[0-9]*}//' ;;
    *) echo "unknown step: $step" >&2; sed -n '2,15p' "$0"; exit 2 ;;
  esac
done
