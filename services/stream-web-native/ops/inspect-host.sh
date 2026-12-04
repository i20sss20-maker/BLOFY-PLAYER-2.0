#!/usr/bin/env bash
# Read-only inventory; never print environment values, private keys or credentials.
set -euo pipefail
printf 'HOST=%s\n' "$(hostname)"
printf '\n=== Docker services ===\n'
docker ps --format '{{.Names}} {{.Status}}'
printf '\n=== Private networks and configured key names (values omitted) ===\n'
while IFS= read -r name; do
 [[ "$name" == blofy-* ]] || continue
 printf '%s networks=' "$name"
 docker inspect --format '{{range $k,$v := .NetworkSettings.Networks}}{{$k}} {{end}}' "$name"
 docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$name" |
 awk -F= '$1 ~ /^(VIDAA_SESSION_KEY|VIDAA_COMPAT_KEY|VIDAA_COMPAT_URL|BLOFY_NATIVE_[A-Z_]+|BLOFY_WEB_VOD_DOWNLOAD_ENABLED|PORT)$/ {print "  " $1 " present"}'
done < <(docker ps --format '{{.Names}}')
printf '\n=== Candidate loopback port ===\n'
if command -v ss >/dev/null; then
 ss -ltnH 'sport = :18987' | awk '{print $4}' 
fi
printf '\n=== Complete: no containers or configuration were changed ===\n'
