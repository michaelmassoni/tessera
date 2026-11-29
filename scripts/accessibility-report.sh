#!/usr/bin/env bash
# Collects the accessibility findings the screenshot tests wrote (core:testing,
# AccessibilityPreviewTester) into one Markdown list: build/reports/accessibility.md.
# Run the unit tests first, e.g. ./gradlew testDebugUnitTest
set -euo pipefail
cd "$(dirname "$0")/.."
out=build/reports/accessibility.md
mkdir -p "$(dirname "$out")"
{
    echo "# Accessibility findings"
    echo
    echo "From Google's Accessibility Test Framework on every @Preview, $(date +%F)."
    for dir in apps/*/build/reports/accessibility core/*/build/reports/accessibility; do
        [ -d "$dir" ] || continue
        module=${dir%/build/reports/accessibility}
        files=("$dir"/*.txt)
        [ -e "${files[0]}" ] || continue
        echo
        echo "## $module (${#files[@]} previews)"
        for f in "${files[@]}"; do
            echo
            echo "### $(basename "$f" .txt | sed 's/^io\.github\.michaelmassoni\.tessera\.//')"
            echo
            # One finding per line, without the framework's long preamble.
            { grep -o 'View with bounds: [^.]*\.[^R]*Reported by [A-Za-z.]*' "$f" || true; } | sed 's/^/- /; s/ Reported by com\.google\.android\.apps\.common\.testing\.accessibility\.framework\.checks\./ (/; s/$/)/'
        done
    done
} > "$out"
echo "$out: $(grep -c '^- ' "$out" || true) findings in $(grep -c '^### ' "$out" || true) previews"
