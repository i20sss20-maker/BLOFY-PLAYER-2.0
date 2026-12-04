// Port of Android HomeLayoutSpec.kt and LiveChannelPanelPolicy.kt.
// The caller supplies the actual device interaction mode, not a guessed UA.
const clamp = (n, lo, hi) => Math.min(hi, Math.max(lo, n));
export function homeLayout({width, height, remote = false}) {
  if (!Number.isFinite(width) || !Number.isFinite(height) || width <= 0 || height <= 0)
    throw new RangeError("Invalid viewport");
  const compact = !remote && width < 600;
  const gutter = compact ? 16 : remote ? 20 : 18;
  const railWidth = remote ? 150 : 136;
  const railRowHeight = remote && height <= 600 ? 44 : 48;
  const posterWidth = compact ? clamp(Math.trunc((width - gutter * 2 - 28) / 2.5), 104, 148)
    : remote ? Math.max(88, Math.trunc((width - gutter * 2 - railWidth - 22 - 10) / 5) - 12)
    : width < 1000 ? 122 : 140;
  const heroHeight = compact ? clamp(Math.trunc(height * .56), 340, 430)
    : remote && height <= 600 ? 224 : 274;
  return {compact, gutter, railWidth, railRowHeight, posterWidth, heroHeight, actionHeight: remote ? 34 : 48};
}
export function livePanelDimensions({tv = false, tablet = false} = {}) {
  return tv ? {width: .31, height: .94}
    : tablet ? {width: .42, height: .92}
    : {width: .82, height: .92};
}
export function livePanelActions(expanded = false) {
  const compact = ["BLOFY_AUDIO", "MORE"];
  return expanded ? [...compact, "FAVORITE", "EPG", "AUDIO_TRACKS", "SUBTITLES",
    "VIDEO_QUALITY", "STREAM_INFO", "RECONNECT"] : compact;
}
export function initialChannelIndex(rows, lastFocusedKey, playingKey, key = row => row.id) {
  if (!rows.length) return -1;
  for (const candidate of [lastFocusedKey, playingKey]) {
    if (candidate == null || String(candidate).trim() === "") continue;
    const index = rows.findIndex(row => key(row) === candidate);
    if (index >= 0) return index;
  }
  return 0;
}
