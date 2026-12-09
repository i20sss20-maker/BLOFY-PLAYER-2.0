import { readFile } from 'node:fs/promises';

const clipPathPattern = /^\/media\/cinema-previews\/[A-Za-z0-9][A-Za-z0-9_-]{0,127}\.mp4$/;
const youtubeIdPattern = /^[A-Za-z0-9_-]{11}$/;
const day = 24 * 60 * 60_000;

export function validCinemaPreviewInput(input) {
  return ['movie', 'series'].includes(input?.kind)
    && Number.isSafeInteger(input.tmdbId) && input.tmdbId > 0 && input.tmdbId <= 2147483647
    && typeof input.wantYouTube === 'boolean'
    && Object.keys(input).every(key => ['action', 'kind', 'tmdbId', 'wantYouTube'].includes(key));
}

async function readManifest(path) {
  if (!path) return {};
  try {
    return JSON.parse(await readFile(path, 'utf8')) ?? {};
  } catch (error) {
    console.warn('BLOFY cinema preview manifest unavailable:', error.code ?? error.name);
    return {};
  }
}

async function readKinoCheck(response) {
  const chunks = [];
  let bytes = 0;
  for await (const chunk of response.body) {
    bytes += chunk.byteLength;
    if (bytes > 128 * 1024) return null;
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}

export function createCinemaPreviewResolver({
  clips = {},
  kinoCheckEnabled = false,
  apiKey,
  fetchImpl = fetch,
  now = Date.now
} = {}) {
  const cache = new Map();
  const pending = new Map();
  const requests = [];
  let blockedUntil = 0;

  async function findYouTube(kind, id) {
    const key = `${kind}:${id}`;
    const stamp = now();
    const saved = cache.get(key);
    if (saved?.expires > stamp) return saved.youtubeId;
    if (pending.has(key)) return pending.get(key);
    while (requests.length && requests[0] <= stamp - day) requests.shift();
    if (requests.length >= 900 || pending.size >= 3 || stamp < blockedUntil) return null;
    requests.push(stamp);

    const find = async () => {
      try {
        const url = new URL(kind === 'movie' ? '/movies' : '/shows', 'https://api.kinocheck.com');
        url.search = new URLSearchParams({ tmdb_id: String(id), limit: '5' });
        const headers = { Accept: 'application/json' };
        if (apiKey) {
          headers['X-Api-Key'] = apiKey;
          headers['X-Api-Host'] = url.hostname;
        }
        const response = await fetchImpl(url, { headers, signal: AbortSignal.timeout(3500), redirect: 'error' });
        if (response.status === 429) {
          blockedUntil = now() + 60 * 60_000;
          return null;
        }
        if (!response.ok && response.status !== 404) return null;
        const payload = response.ok ? await readKinoCheck(response) : null;
        if (payload?.error) return null;
        const candidates = payload?.tmdb_id === id
          ? [payload.trailer, ...(Array.isArray(payload.videos) ? payload.videos : [])] : [];
        const selected = candidates.find(item => youtubeIdPattern.test(item?.youtube_video_id ?? '')
          && Array.isArray(item.categories) && item.categories.some(category => ['Trailer', 'Teaser'].includes(category)));
        const youtubeId = selected?.youtube_video_id ?? null;
        while (cache.size >= 2048) cache.delete(cache.keys().next().value);
        cache.set(key, { youtubeId, expires: now() + (youtubeId ? day : 60 * 60_000) });
        return youtubeId;
      } catch {
        return null;
      }
    };
    const job = find();
    pending.set(key, job);
    try {
      return await job;
    } finally {
      pending.delete(key);
    }
  }

  return async ({ kind, tmdbId, wantYouTube }) => {
    const path = (await clips)?.[kind]?.[tmdbId];
    const clipPath = typeof path === 'string' && clipPathPattern.test(path) ? path : null;
    const youtubeId = kinoCheckEnabled && wantYouTube ? await findYouTube(kind, tmdbId) : null;
    return { status: 'ready', source: 'blofy', data: { kind, tmdbId, clipPath, youtubeId } };
  };
}

export const cinemaPreview = createCinemaPreviewResolver({
  clips: readManifest(process.env.BLOFY_CINEMA_PREVIEW_MANIFEST),
  kinoCheckEnabled: process.env.BLOFY_KINOCHECK_ENABLED === '1',
  apiKey: process.env.BLOFY_KINOCHECK_API_KEY
});
