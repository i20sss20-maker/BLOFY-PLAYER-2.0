#!/usr/bin/env bash
# Preserve the installed Gradle and pinned dependencies. Retry only a confirmed
# transient Maven rate limit, not compiler errors, failed tests or license gates.
set -euo pipefail
if [[ "${1:-}" == "--version" ]]; then exec gradle "$@"; fi
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
for n in 1 2 3; do
  set +e
  gradle "$@" 2>&1 | tee "$log"
  rc=${PIPESTATUS[0]}
  set -e
  if [[ "$rc" == 0 ]]; then exit 0; fi
  if [[ "$n" == 3 ]] || ! grep -Eiq '429.*Too Many Requests' "$log" ||
    grep -Eiq 'There were failing tests|Compilation error|AssertionError|^e: .*\.kt:' "$log"; then
    exit "$rc"
  fi
  echo "MAVEN_RATE_LIMIT_RETRY=$n"
  sleep "$((90*n))"
done
