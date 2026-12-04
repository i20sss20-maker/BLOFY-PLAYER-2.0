#!/usr/bin/env bash
# Start a tested candidate only; never stop/reconfigure a production container.
set -euo pipefail
umask 077
: "${BLOFY_CANDIDATE_ENV_FILE:?Set path to root-owned candidate env file}"
: "${BLOFY_CANDIDATE_NETWORK:?Set existing private Docker network name}"
name=blofy-stream-web-native-candidate
port="${BLOFY_CANDIDATE_PORT:-18987}"
image=blofy-native-web:qa
[[ "$port" =~ ^[0-9]{4,5}$ ]] && (( 10#$port >= 1024 && 10#$port <= 65535 )) || { echo "Invalid candidate port"; exit 1; }
[[ -f "$BLOFY_CANDIDATE_ENV_FILE" && ! -L "$BLOFY_CANDIDATE_ENV_FILE" ]] || { echo "Invalid env file"; exit 1; }
[[ "$(stat -c %u "$BLOFY_CANDIDATE_ENV_FILE")" == "$(id -u)" ]] || { echo "Env file owner mismatch"; exit 1; }
mode="$(stat -c %a "$BLOFY_CANDIDATE_ENV_FILE")"
[[ "$mode" == 600 || "$mode" == 400 ]] || { echo "Env file must be mode 600 or 400"; exit 1; }
docker network inspect "$BLOFY_CANDIDATE_NETWORK" >/dev/null
docker image inspect "$image" >/dev/null
if docker container inspect "$name" >/dev/null 2>&1; then echo "Candidate already exists; no replacement performed"; exit 1; fi
# No dependency on a retired web upstream. Configuration keys are required,
# but their values are not printed and the file is never sourced as shell code.
for key in BLOFY_NATIVE_ACTIVATION_ORIGIN VIDAA_SESSION_KEY BLOFY_NATIVE_MEDIA_ORIGIN VIDAA_COMPAT_KEY; do
 grep -qE "^${key}=.+" "$BLOFY_CANDIDATE_ENV_FILE" || { echo "Missing configuration key: $key"; exit 1; }
done
if grep -qE '^BLOFY_NATIVE_API_ORIGIN=.+' "$BLOFY_CANDIDATE_ENV_FILE"; then echo "Candidate must not use old web upstream"; exit 1; fi
docker run -d --name "$name" --network "$BLOFY_CANDIDATE_NETWORK" \
 --env-file "$BLOFY_CANDIDATE_ENV_FILE" --env HOST=0.0.0.0 --env PORT=8080 \
 --publish "127.0.0.1:$port:8080" --restart no --read-only --tmpfs /tmp:rw,noexec,nosuid,size=32m \
 --cap-drop ALL --security-opt no-new-privileges --pids-limit 128 --memory 512m "$image" >/dev/null
for attempt in {1..20}; do
 if curl -fsS --max-time 2 "http://127.0.0.1:$port/readyz" >/dev/null && curl -fsSI --max-time 2 "http://127.0.0.1:$port/vendor/hls.min.js" >/dev/null; then
  if [[ "$(curl -sS --max-time 3 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/api/session")" == 401 && "$(curl -sS --max-time 3 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/api/page?kind=live")" == 401 ]]; then
   echo "Candidate configuration and anonymous access checks passed on loopback $port; production routes unchanged."; exit 0
  fi
 fi
 sleep 1
done
echo "Candidate readiness failed. Only the candidate was stopped."
docker stop "$name" >/dev/null || true
exit 1
