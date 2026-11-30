#!/usr/bin/env bash
# One-shot read-only engine survey. No service restarts, provider GETs, secrets or packet captures.
set -u
export LC_ALL=C
printf '=== BLOFY ENGINE SNAPSHOT ===\n'
date -u '+utc=%Y-%m-%dT%H:%M:%SZ'
printf 'cpu_count='; getconf _NPROCESSORS_ONLN
printf 'load='; cut -d ' ' -f 1-3 /proc/loadavg
awk '/^(MemTotal|MemAvailable|SwapTotal|SwapFree):/{print}' /proc/meminfo
printf '\n=== Process counts (names only) ===\n'
ps -eo comm= | awk '/^(ffmpeg|mediamtx|node|bun|nginx|caddy)$/ {n[$1]++} END{for(k in n)print k,n[k]}' | sort
printf '\n=== Network counters (cumulative) ===\n'
for d in /sys/class/net/*; do
  [ -d "$d/statistics" ] || continue
  [ "${d##*/}" = lo ] && continue
  printf 'interface=%s ' "${d##*/}"
  for k in rx_bytes tx_bytes rx_errors tx_errors rx_dropped tx_dropped; do
    v=$(cat "$d/statistics/$k" 2>/dev/null || printf unavailable)
    printf '%s=%s ' "$k" "$v"
  done
  printf '\n'
done
if command -v nstat >/dev/null 2>&1; then
  nstat -az 2>/dev/null | awk '$1 ~ /^(TcpRetransSegs|TcpOutSegs|TcpInSegs|TcpEstabResets|TcpAttemptFails|TcpExtTCPTimeouts|TcpExtTCPAbortOnTimeout|TcpExtTCPBacklogDrop|TcpExtTCPRcvQDrop|TcpExtTCPSpuriousRTOs)$/ {print $1,$2}'
else
  awk '/^Tcp:/{if(++i==1){for(j=2;j<=NF;j++)k[j]=$j}else{for(j=2;j<=NF;j++)if(k[j] ~ /^(RetransSegs|OutSegs|InSegs|EstabResets|AttemptFails)$/)print "Tcp"k[j],$j}}' /proc/net/snmp
fi
if command -v ss >/dev/null 2>&1; then ss -s; fi
printf '\n=== END (compare two snapshots; cumulative values are not incident rates) ===\n'
