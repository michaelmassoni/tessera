#!/usr/bin/env bash
# Runs the checks for what this branch changes, instead of every app (CLAUDE.md, Build and quality):
#
#   scripts/check-changed.sh [-n] [gradle args…]     # -n: print the tasks, don't run them
#
# Compares against origin/main (committed, staged, unstaged and new files) and runs
# assembleDebug, check and compileReleaseKotlin for:
#   apps/<app>/…           that app (store listings under fastlane/ need no build)
#   core/<module>/…        the module, and every app and module that uses it
#   core:design, core:settings, core:testing, build-logic/, gradle/, root Gradle files,
#   flake.nix and anything else not listed here: everything
#   docs/, scripts/, .github/, *.md: nothing
# CI runs this on every pull request, and the full check on main after each merge.
#
# Runs itself inside `nix develop` when the Android SDK isn't set up.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

if [ -z "${ANDROID_HOME:-}" ]; then exec nix develop -c "$0" "$@"; fi

dry=false
if [ "${1:-}" = "-n" ]; then dry=true; shift; fi

base=$(git merge-base HEAD origin/main)
changed=$({
    git diff --name-only "$base"
    git diff --name-only --cached
    git ls-files --others --exclude-standard
} | sort -u)

full=false
modules=()
add() { [[ " ${modules[*]-} " == *" $1 "* ]] || modules+=("$1"); }

# Every module whose build file names :core:<module>, and theirs in turn.
dependents() {
    local queue=("$1") seen=" $1 " m d
    while [ ${#queue[@]} -gt 0 ]; do
        m=${queue[0]}; queue=("${queue[@]:1}")
        for d in $(grep -l "project(\":$m\")" apps/*/build.gradle.kts core/*/build.gradle.kts 2>/dev/null | xargs -r -n1 dirname | tr / :); do
            [[ "$seen" == *" $d "* ]] && continue
            seen+="$d "; queue+=("$d"); add "$d"
        done
    done
}

while IFS= read -r f; do
    [ -z "$f" ] && continue
    case "$f" in
        docs/* | scripts/* | .github/* | *.md | LICENSE) ;;
        apps/*/fastlane/*) ;;
        apps/*/*)
            app=${f#apps/}; add "apps:${app%%/*}" ;;
        core/design/* | core/settings/* | core/testing/*) full=true ;;
        core/*/*)
            mod=${f#core/}; mod="core:${mod%%/*}"; add "$mod"; dependents "$mod" ;;
        *) full=true ;;
    esac
done <<< "$changed"

if $full; then
    tasks=(assembleDebug check compileReleaseKotlin)
elif [ ${#modules[@]} -eq 0 ]; then
    echo "Nothing to build: only docs, scripts or store listings changed."
    exit 0
else
    tasks=()
    for m in "${modules[@]}"; do
        if [[ "$m" == apps:* ]]; then tasks+=(":$m:assembleDebug"); fi
        tasks+=(":$m:check" ":$m:compileReleaseKotlin")
    done
fi

echo "./gradlew ${tasks[*]} $*"
$dry && exit 0
exec ./gradlew "${tasks[@]}" "$@"
