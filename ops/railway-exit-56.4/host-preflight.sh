#!/usr/bin/env bash
# Read-only host readiness check for BLOFY 56.4. No install, restart, DNS changes,
# database writes, secret reads, or network probes. Run on each target host.
set -euo pipefail
export LC_ALL=C
role="${1:-}"
case "$role" in hostbrr|linode) ;; *) echo "usage: bash host-preflight.sh hostbrr|linode" >&2; exit 2;; esac
echo "role=$role"
echo "utc=$(date -u +%FT%TZ)"
echo "arch=$(uname -m)"
echo "kernel=$(uname -r)"
echo "cpu_count=$(getconf _NPROCESSORS_ONLN)"
awk '/^MemTotal:|^MemAvailable:|^SwapTotal:|^SwapFree:/{print}' /proc/meminfo
echo "load=$(cat /proc/loadavg)"
df -hP / 
if [ -d /var/lib/docker ]; then df -hP /var/lib/docker; fi
if [ -d /var/lib/postgresql ]; then df -hP /var/lib/postgresql; fi
for binary in docker podman node npm bun nginx caddy ffmpeg psql pg_dump pg_restore systemctl ss; do
  if command -v "$binary" >/dev/null 2>&1; then echo "binary_$binary=present"; else echo "binary_$binary=missing"; fi
done
if command -v systemctl >/dev/null 2>&1; then
  for unit in docker nginx caddy postgresql; do
    state="$(systemctl is-active "$unit" 2>/dev/null || true)"
    printf 'unit_%s=%s\n' "$unit" "${state:-unknown}"
  done
fi
if command -v ss >/dev/null 2>&1; then
  echo "Listening TCP ports (no process arguments):"
  ss -H -lnt | awk '{print $4}' | sed 's/.*://' | sort -nu
fi
echo "preflight_complete=true"
echo "NOTE: host readiness only; no database restore, capacity, or failover certification."
