import assert from 'node:assert/strict';
import test from 'node:test';
import { createCinemaPreviewResolver, validCinemaPreviewInput } from './universal-metadata-cinema-preview.mjs';

const movie = { action: 'cinemaPreview', kind: 'movie', tmdbId: 1396, wantYouTube: true };
const series = { ...movie, kind: 'series' };
const video = { youtube_video_id: 'EJJedP2_7_k', categories: ['Trailer'] };

test('requires a bounded typed identifier and accepts no unrelated fields', () => {
  assert.equal(validCinemaPreviewInput(movie), true);
  for (const invalid of [null, { ...movie, kind: 'episode' }, { ...movie, tmdbId: -1 },
    { ...movie, tmdbId: '1396' }, { ...movie, wantYouTube: 'true' }, { ...movie, url: 'https://example.com' }]) {
    assert.equal(validCinemaPreviewInput(invalid), false);
  }
});

test('native clips must be explicitly approved and exact to the kind and ID', async () => {
  const path = '/media/cinema-previews/approved_1.mp4';
  const resolve = createCinemaPreviewResolver({
    clips: { movie: { 1396: path }, series: { 1396: 'https://example.com/video.mp4' } }
  });
  assert.equal((await resolve(movie)).data.clipPath, path);
  assert.equal((await resolve(series)).data.clipPath, null);
  assert.equal((await resolve({ ...movie, tmdbId: 1 })).data.clipPath, null);
});

test('duplicate exact lookups share a request and cannot cross movie and series', async () => {
  const urls = [];
  const resolve = createCinemaPreviewResolver({
    kinoCheckEnabled: true,
    fetchImpl: async url => {
      urls.push(url);
      return Response.json({ tmdb_id: url.pathname === '/movies' ? 1396 : 999, trailer: video });
    }
  });
  const results = await Promise.all([resolve(movie), resolve(movie)]);
  assert.equal(results[0].data.youtubeId, video.youtube_video_id);
  assert.deepEqual(results[0], results[1]);
  assert.equal((await resolve(movie)).data.youtubeId, video.youtube_video_id);
  assert.equal((await resolve(series)).data.youtubeId, null);
  assert.equal(urls.length, 2);
  assert.equal(urls[0].hostname, 'api.kinocheck.com');
  assert.equal(urls[0].searchParams.get('tmdb_id'), '1396');
  assert.equal(urls[0].searchParams.has('categories'), false);
  assert.equal(urls[1].pathname, '/shows');
  assert.equal((await resolve({ ...movie, tmdbId: 200, wantYouTube: false })).data.youtubeId, null);
  assert.equal(urls.length, 2);
});

test('regains access after a KinoCheck rate limit without blocking local artwork or clips', async () => {
  let clock = 0;
  let calls = 0;
  const path = '/media/cinema-previews/approved_1.mp4';
  const resolve = createCinemaPreviewResolver({
    clips: { movie: { 1396: path } },
    kinoCheckEnabled: true,
    now: () => clock,
    fetchImpl: async () => ++calls === 1
      ? new Response(null, { status: 429 })
      : Response.json({ tmdb_id: 1396, trailer: video })
  });
  assert.equal((await resolve(movie)).data.clipPath, path);
  assert.equal((await resolve(movie)).data.youtubeId, null);
  assert.equal(calls, 1);
  clock += 61 * 60_000;
  assert.equal((await resolve(movie)).data.youtubeId, video.youtube_video_id);
  assert.equal(calls, 2);
});

test('a provider error with HTTP 200 cannot poison the exact-match cache', async () => {
  let calls = 0;
  const resolve = createCinemaPreviewResolver({
    kinoCheckEnabled: true,
    fetchImpl: async () => ++calls === 1
      ? Response.json({ error: 'Error', message: 'One or more categories not found' })
      : Response.json({ tmdb_id: 1396, trailer: video })
  });
  assert.equal((await resolve(movie)).data.youtubeId, null);
  assert.equal((await resolve(movie)).data.youtubeId, video.youtube_video_id);
  assert.equal(calls, 2);
});
