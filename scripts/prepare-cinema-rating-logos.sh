#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
dest=app/src/main/res/drawable-nodpi
mkdir -p "$dest"
# Official IMDb icon and TMDB approved blue short mark. Keep the original artwork
# and aspect ratio. Bundle locally; never make poster scrolling depend on these hosts.
curl --fail --silent --show-error --location --retry 2 --max-time 30 'https://m.media-amazon.com/images/G/01/imdb/images-ANDW73HA/favicon_desktop_32x32._CB1582158068_.png' -o "$tmp/imdb.png"
curl --fail --silent --show-error --location --retry 2 --max-time 30 'https://www.themoviedb.org/assets/v4/logos/v2/blue_short-8e7b30f73a4020692ccca9c88bafe5dcb6f8a62a4c6bc55cd9ba82bb2cd95f6c.svg' -o "$tmp/tmdb.svg"
python3 - "$tmp/imdb.png" "$tmp/tmdb.svg" <<'PY'
import sys, struct, xml.etree.ElementTree as ET
p=open(sys.argv[1],'rb').read()
assert p[:8]==b'\x89PNG\r\n\x1a\n' and len(p)<100000
w,h=struct.unpack('>II',p[16:24])
assert 16<=w<=512 and 16<=h<=512
s=open(sys.argv[2],'rb').read()
assert len(s)<250000 and b'<!DOCTYPE' not in s.upper()
assert ET.fromstring(s).tag.endswith('}svg')
PY
rsvg-convert --width 384 --keep-aspect-ratio "$tmp/tmdb.svg" -o "$tmp/tmdb.png"
install -m 644 "$tmp/imdb.png" "$dest/cinema_official_imdb.png"
install -m 644 "$tmp/tmdb.png" "$dest/cinema_official_tmdb.png"
echo "Official rating images prepared"
