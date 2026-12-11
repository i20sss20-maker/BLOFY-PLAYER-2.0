// Independent BLOFY STREAM public release; never share PLAYER update feed.
// Local, hash-verified signed APK imported to the existing Railway persistent volume.
export const STREAM_PREVIOUS_RELEASE_FILENAME = 'BLOFY-STREAM-56.0.1-LIVE-RECONNECT-FIX-OWNER-SIGNED.apk';
export const STREAM_RELEASE_FILENAME = 'BLOFY-STREAM-56.0.2-AUTO-CATALOG-FIX-OWNER-SIGNED.apk';
export const STREAM_RELEASE_URL = 'https://updates.blofyplayer.com/files/releases/BLOFY-STREAM-56.0.2-AUTO-CATALOG-FIX-OWNER-SIGNED.apk';
export const STREAM_PUBLIC_DOWNLOAD = 'https://updates.blofyplayer.com/d/blofy-stream';

// Optional installer-only version. Never use in the stable updater feed.
export const STREAM_TEST_FILENAME = 'BLOFY-STREAM-55.8.33-FOXFm-APP-ONLY-OWNER-SIGNED.apk';
export const STREAM_TEST_PATH = '/d/blofy-stream/foxfm-test';
// Keep the signed hotfix testing alias available for direct QA and troubleshooting.
export const STREAM_LIVE_FIX_TEST_FILENAME = 'BLOFY-STREAM-56.0.1-LIVE-RECONNECT-FIX-OWNER-SIGNED.apk';
export const STREAM_LIVE_FIX_TEST_PATH = '/d/blofy-stream/live-fix-test';

import { STREAM_5605_APK, STREAM_5605_SHA256, STREAM_5605_BYTES } from './stream-upload-oidc.mjs';
export const STREAM_5605_RELEASE_URL = 'https://updates.blofyplayer.com/files/releases/' + STREAM_5605_APK;

export function streamReleaseMetadata(app) {
  if (app?.slug === 'blofy-stream' && app.enabled === true &&
      app.downloadMode === 'direct' && app.version === '56.0.5' &&
      app.downloadUrl === STREAM_5605_RELEASE_URL) {
    return { release: { app: {
      versionCode: 2000120,
      versionName: '2.0.0-rc07.56.0.5-STREAM',
      minSupportedVersionCode: 1,
      packageName: 'tv.blofy.player.v2.stream',
      sha256: STREAM_5605_SHA256,
      apkSizeBytes: STREAM_5605_BYTES,
      downloadUrl: STREAM_PUBLIC_DOWNLOAD,
      releaseNotes: 'BLOFY STREAM 56.0.5 — تحسين استعادة الاتصال وتشغيل البث والأفلام والمسلسلات، وتسجيل الدخول وإدارة المصادر وتوافق المشغل. يحتفظ التطبيق بكود التفعيل والمكتبة والمفضلة.'
    }}};
  }
  // Preserve the exact 56.0.2 feed until the verified catalog transition commits.
  if (!app || app.slug !== 'blofy-stream' || app.enabled !== true ||
      app.version !== '56.0.2' || app.downloadUrl !== STREAM_RELEASE_URL ||
      app.downloadMode !== 'direct') return null;
  return { release: { app: {
    versionCode: 2000117,
    versionName: '2.0.0-rc07.56.0.2-STREAM',
    minSupportedVersionCode: 1,
    packageName: 'tv.blofy.player.v2.stream',
    sha256: '9a3037936b374b3e62e2bc06f4f9fe8b5a3a64441c249c8cf00d78944c58876a',
    apkSizeBytes: 135787039,
    downloadUrl: STREAM_PUBLIC_DOWNLOAD,
    releaseNotes: 'BLOFY STREAM 56.0.2 — تحديث المحتوى تلقائياً في الخلفية بفحص دوري وفتح التطبيق، مع تنزيل التغييرات فقط، وزر تحديث المحتوى داخل الإعدادات يعرض دائرة تحميل وحالة التحديث ونتيجة النجاح أو الخطأ دون الانتقال لشاشة أخرى. تحسين التعامل مع انقطاع Xtream مع حفظ المكتبة والبوسترات السابقة، وعدم التأثير على تشغيل الفيديو. يحتفظ التطبيق بكود التفعيل والمفضلة ومعلومات المشاهدة، ويتطلب توفر الإنترنت والتحديثات على مصدر المحتوى.'
  }}};
}

// 55.8.7 was shipped with PLAYER's legacy endpoint paths but the official
// STREAM-specific version suffix. Only that verified client is routed here.
// User-Agent is a public routing hint, not authentication or upload authority.
export function isLegacyStreamUpdater(path, method, userAgent) {
  return (path === '/release.json' || path === '/health') &&
    (method === 'GET' || method === 'HEAD') &&
    userAgent === 'BLOFY-PLAYER/2.0.0-rc07.55.8.7-STREAM (2000084)';
}

export function legacyStreamReleaseMetadata(metadata) {
  const app = metadata?.release?.app;
  return app?.packageName === 'tv.blofy.player.v2.stream' &&
    Number.isSafeInteger(app.versionCode) && app.versionCode > 2000084 &&
    Number.isSafeInteger(app.apkSizeBytes) && app.apkSizeBytes > 0 &&
    app.apkSizeBytes <= 256 * 1024 * 1024 &&
    /^[a-f0-9]{64}$/.test(app.sha256 || '') &&
    app.downloadUrl === STREAM_PUBLIC_DOWNLOAD &&
    approvedLegacyRelease(app) ? metadata : null;
}

/** A well-formed hash alone is not evidence of an approved public release.
 * Derive accepted identities from the existing pinned catalog mappings. */
function approvedLegacyRelease(app) {
  const approved = [
    { version: '56.0.2', downloadUrl: STREAM_RELEASE_URL },
    { version: '56.0.5', downloadUrl: STREAM_5605_RELEASE_URL }
  ].map(row => streamReleaseMetadata({
    ...row, slug: 'blofy-stream', enabled: true, downloadMode: 'direct'
  })?.release?.app).filter(Boolean);
  return approved.some(release => [
    'versionCode', 'versionName', 'packageName', 'sha256',
    'apkSizeBytes', 'downloadUrl', 'minSupportedVersionCode'
  ].every(key => app[key] === release[key]));
}
