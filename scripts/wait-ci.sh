#!/usr/bin/env bash
# Waits for a PR's checks, or a workflow run, to finish, and says how they went:
#
#   scripts/wait-ci.sh pr <number>     # exit 0 only if every check passed
#   scripts/wait-ci.sh run <run-id>    # exit 0 only if the run succeeded
#
# A GitHub API error (a 504, a network blip) is retried, never taken as done: merging on a
# timeout once put an unchecked change on main.
set -uo pipefail
kind=${1:-}; id=${2:-}
[ -n "$id" ] || { sed -n '2,6p' "$0"; exit 2; }
for _ in $(seq 1 120); do
  case $kind in
    pr)
      # gh exits non-zero for failed (1) and pending (8) checks too, so go by what it prints: an API
      # error prints nothing here, and is retried.
      out=$(gh pr checks "$id" 2>/dev/null)
      states=$(awk -F'\t' '{print $2}' <<<"$out" | sort -u | paste -sd, -)
      case $states in
        *fail*|*cancel*) echo "PR $id: $states"; echo "$out"; exit 1 ;;
        ""|*pending*|*queued*|*in_progress*) sleep 30 ;;
        pass) echo "PR $id: all checks passed"; exit 0 ;;
        *) echo "PR $id: $states"; echo "$out"; exit 1 ;;
      esac
      ;;
    run)
      out=$(gh run view "$id" --json status,conclusion -q '"\(.status) \(.conclusion)"' 2>/dev/null) || { sleep 30; continue; }
      case $out in
        completed\ success) echo "run $id: success"; exit 0 ;;
        completed\ *) echo "run $id: ${out#completed }"; exit 1 ;;
        *) sleep 30 ;;
      esac
      ;;
    *) sed -n '2,6p' "$0"; exit 2 ;;
  esac
done
echo "still running after an hour" >&2
exit 1
