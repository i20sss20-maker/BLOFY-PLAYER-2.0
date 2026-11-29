import crypto from 'node:crypto';
import { mergedXtreamMetadata, safeXtreamArtwork } from './xtream-item-details.mjs';

function keyBuffer(keyHex) {
  const value = String(keyHex || '').trim();
  if (!/^[a-fA-F0-9]{64}$/.test(value)) throw new Error('xtream_gateway_key_invalid');
  return Buffer.from(value, 'hex');
}

export function normalizeGatewayUsername(value) {
  const text = String(value || '').trim();
  if (!/^[A-Za-z0-9_]{4,32}$/.test(text)) throw new Error('xtream_gateway_username_invalid');
  return text;
}

export function normalizeGatewayPassword(value) {
  const text = String(value || '').trim();
  if (!/^[A-Za-z0-9_-]{8,64}$/.test(text)) throw new Error('xtream_gateway_password_invalid');
  return text;
}

export function gatewayCredentialProof(username, password, keyHex) {
  const user = normalizeGatewayUsername(username);
  const pass = normalizeGatewayPassword(password);
  return crypto.createHmac('sha256', keyBuffer(keyHex))
    .update('blofy-xtream-gateway:v1\0', 'utf8')
    .update(user, 'utf8')
    .update('\0', 'utf8')
    .update(pass, 'utf8')
    .digest('hex');
}

export function verifyGatewayCredential(storedProof, username, password, keyHex) {
  let candidate;
  try { candidate = gatewayCredentialProof(username, password, keyHex); }
  catch { return false; }
  const left = Buffer.from(String(storedProof || ''), 'hex');
  const right = Buffer.from(candidate, 'hex');
  return left.length === 32 && right.length === 32 && crypto.timingSafeEqual(left, right);
}

// Easy to type on a remote control: no confusing O/0, I/l/1, and no
// punctuation or branded prefixes. Uses crypto.randomBytes (not Math.random)
// and rejection sampling to avoid modulo bias for the 57-character alphabet.
// Change only automatically generated NEW account credentials; existing
// username/password proofs, session tokens and upstream credentials are intact.
const GATEWAY_ALPHABET='ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789';
function randomGatewayCredential(length, randomBytes = crypto.randomBytes) {
  const max=256-(256%GATEWAY_ALPHABET.length);
  let result='';
  for(let attempt=0;result.length<length&&attempt<16;attempt++){
    for(const byte of randomBytes((length-result.length)*2)){
      if(byte<max){
        result+=GATEWAY_ALPHABET[byte%GATEWAY_ALPHABET.length];
        if(result.length===length)break;
      }
    }
  }
  if(result.length!==length)throw Error('xtream_gateway_secure_random_unavailable');
  return result;
}
export function generateGatewayUsername(randomBytes = crypto.randomBytes) {
  return randomGatewayCredential(8, randomBytes);
}

export function generateGatewayPassword(randomBytes = crypto.randomBytes) {
  return randomGatewayCredential(12, randomBytes);
}

export function safeGatewayExtension(value, fallback = 'ts') {
  const ext = String(value || '').trim().replace(/^\./, '').toLowerCase();
  return /^[a-z0-9]{1,8}$/.test(ext) ? ext : fallback;
}

// Keep existing TS default and VOD container extensions; only explicit HLS
// output changes live playlist URLs. The authorized media route still checks
// account, source, item and provider format on every request.
export function m3uExportExtension(mediaType, containerExtension, output) {
  if (mediaType !== 'live') return safeGatewayExtension(containerExtension, 'mp4');
  return ['m3u8', 'hls'].includes(String(output || '').trim().toLowerCase()) ? 'm3u8' : 'ts';
}

export function stripUpstreamSecrets(value) {
  if (Array.isArray(value)) return value.map(stripUpstreamSecrets);
  if (!value || typeof value !== 'object') return value;
  const out = {};
  for (const [key, raw] of Object.entries(value)) {
    const lower = key.toLowerCase();
    if (['username','password','direct_source','directsource','server_url','serverurl','host'].includes(lower)) continue;
    out[key] = stripUpstreamSecrets(raw);
  }
  return out;
}

// Presentation-only cleanup: provider names sometimes contain long # runs
// around a useful channel number. Preserve the stored source title unchanged.
export function cleanGatewayDisplayName(value) {
  const original=String(value||'').trim();
  const cleaned=original.replace(/#{3,}/g,' ').replace(/\s{2,}/g,' ').trim();
  return cleaned||original;
}
export function formatGatewayCategory(row) {
  return {
    category_id: String(row.gateway_id),
    category_name: cleanGatewayDisplayName(row.name),
    parent_id: 0
  };
}

export function formatGatewayItem(mediaType, row) {
  const meta = mergedXtreamMetadata(row.metadata);
  const categoryId = row.category_gateway_id == null ? '0' : String(row.category_gateway_id);
  // Use valid source backdrops for catalogs where the provider omits the
  // primary image. Never expose third-party URLs with embedded credentials.
  const backdrop = Array.isArray(meta.backdropPath) ?
    meta.backdropPath.map(safeXtreamArtwork).filter(Boolean).slice(0, 4) : [];
  // Preserve already-published provider poster URLs, including valid signed
  // image-CDN queries. Validate only the NEW backdrop fallback candidates.
  const sourceArtwork = String(row.icon_url || '').trim();
  const primaryArtwork = sourceArtwork && !/^(?:null|undefined)$/i.test(sourceArtwork) ?
    sourceArtwork : backdrop[0] || '';
  const base = {
    name: cleanGatewayDisplayName(row.name),
    stream_icon: primaryArtwork,
    category_id: categoryId,
    added: meta.added == null ? '' : String(meta.added)
  };
  if (mediaType === 'live') {
    return {
      num: row.channel_number ?? meta.num ?? null,
      is_favorite: row.featured ? 1 : 0,
      ...base,
      stream_type: 'live',
      stream_id: Number(row.gateway_id),
      epg_channel_id: meta.epgChannelId || '',
      custom_sid: meta.customSid || '',
      tv_archive: meta.archive ? 1 : 0,
      direct_source: '',
      tv_archive_duration: Number(meta.archiveDuration || 0)
    };
  }
  if (mediaType === 'movie') {
    return {
      num: meta.num ?? null,
      ...base,
      stream_type: 'movie',
      stream_id: Number(row.gateway_id),
      rating: meta.rating ?? '',
      rating_5based: meta.rating5 ?? '',
      container_extension: safeGatewayExtension(row.container_extension, 'mp4'),
      backdrop_path: backdrop,
      custom_sid: meta.customSid || '',
      direct_source: ''
    };
  }
  return {
    num: meta.num ?? null,
    series_id: Number(row.gateway_id),
    name: cleanGatewayDisplayName(row.name),
    cover: primaryArtwork,
    plot: meta.plot || '',
    cast: meta.cast || '',
    director: meta.director || '',
    genre: meta.genre || '',
    releaseDate: meta.releaseDate || '',
    last_modified: meta.added == null ? '' : String(meta.added),
    rating: meta.rating ?? '',
    rating_5based: meta.rating5 ?? '',
    backdrop_path: backdrop,
    youtube_trailer: meta.youtubeTrailer || '',
    episode_run_time: meta.episodeRunTime ?? '',
    category_id: categoryId
  };
}

export function escapeM3uAttribute(value) {
  return String(value ?? '').replace(/[\r\n]+/g, ' ').replace(/"/g, "'").slice(0, 1000);
}
