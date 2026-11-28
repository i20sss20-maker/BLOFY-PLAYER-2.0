#!/usr/bin/env bash
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
ffmpeg -v error -f lavfi -i testsrc2=size=160x90:rate=25 -f lavfi -i sine=frequency=440:sample_rate=48000 -t 8 -c:v libx264 -preset ultrafast -g 25 -c:a aac -f mpegts "$work/input.ts"
mkdir "$work/fast" "$work/paced"
run_case(){
 local name="$1";shift
 local start end
 start=$(date +%s%3N)
 ffmpeg -v error -nostdin "$@" -i pipe:0 -map 0:v:0 -map 0:a:0 -c:v copy -c:a aac -f hls -hls_time 1 -hls_list_size 8 -hls_flags delete_segments+independent_segments+temp_file -hls_segment_filename "$work/$name/seg-%06d.ts" "$work/$name/index.m3u8" < "$work/input.ts"
 end=$(date +%s%3N)
 test -s "$work/$name/index.m3u8"
 grep -q '#EXT-X-ENDLIST' "$work/$name/index.m3u8"
 test "$(find "$work/$name" -name 'seg-*.ts' | wc -l)" -eq 8
 echo "$((end-start))"
}
fast=$(run_case fast)
paced=$(run_case paced -readrate 1.1)
printf 'Unpaced=%s ms; paced=%s ms; both eight playable synthetic TS segments\n' "$fast" "$paced"
test "$paced" -ge 5000
test "$paced" -gt "$fast"
# Ensure the generated HLS remains decodable, not merely a list of files.
ffmpeg -v error -i "$work/paced/index.m3u8" -f null -
