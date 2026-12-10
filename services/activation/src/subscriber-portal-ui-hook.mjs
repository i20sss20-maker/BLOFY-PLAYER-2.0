import http from 'node:http';

const PORTAL_PATHS = new Set(['/', '/portal', '/connect']);
export function injectSubscriberPortalUi(html, { allowRenewal = true } = {}) {
  const source = String(html || '');
  if (!source.includes('</body>') || source.includes('data-blofy-subscriber-ui="5"')) return source;

  const renewalStyles = String.raw`  #blofyRenewBtn{min-height:48px;padding:0 18px;border:1px solid rgba(82,223,154,.30);border-radius:15px;background:rgba(82,223,154,.10);color:#9ff1cb;font-weight:800;cursor:pointer}
  #blofyRenewBtn:hover{background:rgba(82,223,154,.16)}
  .blofy-renew-modal{position:fixed;inset:0;z-index:9999;display:grid;place-items:center;padding:18px;background:rgba(0,0,0,.72);backdrop-filter:blur(8px)}
  .blofy-renew-modal.hidden{display:none!important}
  .blofy-renew-card{width:min(470px,100%);padding:24px;border:1px solid var(--line-accent,rgba(164,97,255,.34));border-radius:24px;background:linear-gradient(155deg,rgba(27,22,42,.98),rgba(12,10,19,.98));box-shadow:0 30px 90px rgba(0,0,0,.55)}
  .blofy-renew-card h3{margin:0 0 8px;font-size:24px}.blofy-renew-card p{margin:0 0 18px;color:var(--muted,#aaa4b7);font-size:13px;line-height:1.7}
  .blofy-renew-options{display:grid;grid-template-columns:1fr 1fr;gap:10px}
  .blofy-renew-option{min-height:62px;border:1px solid var(--line,rgba(184,140,255,.19));border-radius:14px;background:#100d18;color:#fff;font-weight:800;cursor:pointer;display:grid;place-items:center;gap:3px}
  .blofy-renew-option:hover{border-color:var(--accent,#8b37ff);background:#171122}.blofy-renew-option small{color:#9ff1cb;font-size:12px;font-weight:900}
  .blofy-renew-close{width:100%;min-height:46px;margin-top:12px;border:1px solid var(--line,rgba(184,140,255,.19));border-radius:13px;background:transparent;color:#c8c1cf;font-weight:800;cursor:pointer}
  @media(max-width:640px){.blofy-renew-options{grid-template-columns:1fr}.dashboard-head .actions{gap:8px}#blofyRenewBtn{flex:1}}`;
  const renewalScript = String.raw`
  function installRenewalUi() {
    var actions = document.querySelector('.dashboard-head .actions');
    if (!actions || qs('blofyRenewBtn')) return;
    var button = document.createElement('button');
    button.id = 'blofyRenewBtn'; button.type = 'button'; button.textContent = '♻ تجديد التفعيل والدفع';
    actions.insertBefore(button, actions.firstChild);
    button.onclick = function () {
      // The official payment page reads the linked device from same-tab
      // sessionStorage. Never put the activation PIN in query strings or WhatsApp.
      window.location.assign('/pay');
    };
  }
`;
  const injection = String.raw`
<style data-blofy-subscriber-ui="5">
  #blofySubscriberHint{grid-column:1/-1!important;border-radius:13px!important;margin-top:2px!important;padding:11px 13px!important;background:rgba(139,55,255,.09)!important;border:1px solid var(--line-accent,rgba(164,97,255,.34))!important;color:#d9c4ff!important;line-height:1.65!important}
${allowRenewal ? renewalStyles : ''}
</style>
<script>
(function () {
  var editingSubscriberId = null;
  var editorGeneration = 0;

  function qs(id) { return document.getElementById(id); }
  function fieldWrapper(input) { return input && input.closest ? input.closest('.field') : null; }
  function setHidden(node, hidden) {
    if (!node) return;
    node.classList.toggle('hidden', hidden);
    node.style.display = hidden ? 'none' : '';
  }
  function status(message, bad) {
    var node = qs('editorStatus');
    if (!node) return;
    node.textContent = message || '';
    node.classList.toggle('bad', !!bad);
    node.classList.toggle('good', !bad && !!message);
  }
  function deviceAuth() {
    var state = typeof auth !== 'undefined' && auth;
    return {
      deviceId: String(state && state.deviceId || '').trim(),
      activationCode: String(state && state.activationCode || '').trim()
    };
  }
  function isSubscriberPlaylist(item) {
    if (!item || !item.baseUrl) return false;
    try { return new URL(item.baseUrl).pathname.replace(/\/+$/, '') === '/api/v1/subscribers/xtream'; }
    catch (_) { return false; }
  }
  function installOptionalName() {
    var input = qs('name');
    if (!input || input.dataset.blofyOptionalName === '1') return;
    input.dataset.blofyOptionalName = '1';
    input.required = false;
    var labels = {
      ar: 'اسم القائمة (اختياري)', en: 'Playlist name (optional)', fr: 'Nom de la playlist (facultatif)',
      es: 'Nombre de la lista (opcional)', pt: 'Nome da playlist (opcional)', de: 'Playlist-Name (optional)',
      it: 'Nome della playlist (facoltativo)', tr: 'Oynatma listesi adı (isteğe bağlı)', nl: 'Naam van afspeellijst (optioneel)',
      ru: 'Название плейлиста (необязательно)', fa: 'نام فهرست (اختیاری)', ur: 'پلے لسٹ کا نام (اختیاری)',
      hi: 'प्लेलिस्ट का नाम (वैकल्पिक)', id: 'Nama daftar putar (opsional)', zh: '播放列表名称（可选）'
    };
    if (typeof translations !== 'undefined') Object.keys(labels).forEach(function (code) { if (translations[code]) translations[code].playlistNameLabel = labels[code]; });
    var label = input.labels && input.labels[0];
    if (label) label.textContent = typeof t === 'function' ? t('playlistNameLabel') : labels.ar;
  }
  function configureProviderOptions() {
    var select = qs('providerType');
    if (!select) return;
    var xtream = select.querySelector('option[value="xtream"]');
    if (xtream) xtream.textContent = 'Xtream Codes';
    Array.from(select.options).forEach(function (option) { if (option.value === 'm3u') option.remove(); });
    if (!select.querySelector('option[value="blofy"]')) {
      var option = document.createElement('option');
      option.value = 'blofy';
      option.textContent = 'STROING 8K';
      select.appendChild(option);
    }
    var existingSubscriber = select.querySelector('option[value="blofy"]');
    if (existingSubscriber) existingSubscriber.textContent = 'STROING 8K';
    if (!select.querySelector('option[value="blofycode"]')) {
      var codeChoice = document.createElement('option');
      codeChoice.value = 'blofycode';
      codeChoice.textContent = 'BLOFY (كود)';
      select.appendChild(codeChoice);
    }
    if (!qs('blofyCodeField')) {
      var codeLabel = document.createElement('label');
      codeLabel.className = 'field full';
      codeLabel.id = 'blofyCodeField';
      codeLabel.style.display = 'none';
      codeLabel.textContent = 'كود اشتراك BLOFY';
      var codeInput = document.createElement('input');
      codeInput.id = 'blofyCode';
      codeInput.name = 'blofy-code';
      codeInput.placeholder = 'أدخل الكود';
      codeInput.maxLength = 32;
      codeInput.autocomplete = 'off';
      codeInput.spellcheck = false;
      codeInput.style.direction = 'ltr';
      codeLabel.appendChild(codeInput);
      var codeGrid = select.closest('.form-grid');
      if (codeGrid) codeGrid.appendChild(codeLabel);
    }
    if (!qs('blofySubscriberHint')) {
      var hint = document.createElement('div');
      hint.id = 'blofySubscriberHint';
      hint.className = 'full';
      hint.style.display = 'none';
      hint.textContent = 'أدخل اسم المستخدم وكلمة المرور فقط. عنوان السيرفر محفوظ داخل BLOFY.';
      var grid = select.closest('.form-grid');
      if (grid) grid.appendChild(hint);
    }
  }
  function applyMode() {
    configureProviderOptions();
    var select = qs('providerType');
    if (!select) return;
    var blofy = select.value === 'blofy';
    var coded = select.value === 'blofycode';
    var base = qs('baseUrl'), user = qs('username'), pass = qs('password');
    var hint = qs('blofySubscriberHint'), codeField = qs('blofyCodeField');
    setHidden(fieldWrapper(base), blofy || coded);
    if (blofy || coded) {
      setHidden(fieldWrapper(user), coded);
      setHidden(fieldWrapper(pass), coded);
    }
    if (hint) hint.style.display = blofy ? 'block' : 'none';
    if (codeField) codeField.style.display = coded ? '' : 'none';
    if (coded) {
      if (base) { base.value = ''; base.required = false; base.setCustomValidity(''); }
      if (user) { user.required = false; user.value = ''; }
      if (pass) { pass.required = false; pass.value = ''; }
      editingSubscriberId = null;
      status('أدخل كود BLOFY فقط. لا تحتاج رابط أو اسم مستخدم.', false);
    } else if (blofy) {
      if (base) { base.value = ''; base.required = false; base.setCustomValidity(''); }
      if (user) { user.placeholder = 'اسم المستخدم'; user.required = true; }
      if (pass) { pass.placeholder = 'كلمة المرور'; pass.required = true; }
      status('STROING 8K: أدخل اسم المستخدم وكلمة المرور فقط.', false);
    } else {
      editingSubscriberId = null;
      if (base) base.required = true;
      if (user) user.required = true;
      if (pass) pass.required = true;
    }
  }
  function installFormOverrides() {
    if (window.blofySubscriberOverridesV5) return;
    var originalTypeUi = typeof typeUi === 'function' ? typeUi : null;
    var originalEdit = typeof edit === 'function' ? edit : null;
    var originalClearEditor = typeof clearEditor === 'function' ? clearEditor : null;
    var originalOpenEditor = typeof openEditor === 'function' ? openEditor : null;
    if (!originalTypeUi || !originalEdit) return;
    window.blofySubscriberOverridesV5 = true;

    typeUi = function () {
      editorGeneration++;
      var select = qs('providerType');
      if (!select || (select.value !== 'blofy' && select.value !== 'blofycode')) originalTypeUi.apply(this, arguments);
      applyMode();
    };
    var select = qs('providerType');
    if (select) select.onchange = typeUi;

    if (originalClearEditor) clearEditor = function () {
      editorGeneration++;
      editingSubscriberId = null;
      originalClearEditor.apply(this, arguments);
      configureProviderOptions();
      if (qs('providerType')) qs('providerType').value = 'xtream';
      applyMode();
    };
    if (originalOpenEditor) {
      openEditor = function () {
        editorGeneration++;
        editingSubscriberId = null;
        originalOpenEditor.apply(this, arguments);
        configureProviderOptions();
        if (qs('providerType')) qs('providerType').value = 'xtream';
        if (typeof originalTypeUi === 'function') originalTypeUi();
        applyMode();
      };
      if (qs('newBtn')) qs('newBtn').onclick = openEditor;
    }
    edit = function (item) {
      editorGeneration++;
      originalEdit.apply(this, arguments);
      configureProviderOptions();
      if (!isSubscriberPlaylist(item)) { editingSubscriberId = null; applyMode(); return; }
      editingSubscriberId = item.id;
      if (qs('providerType')) qs('providerType').value = 'blofy';
      if (qs('baseUrl')) qs('baseUrl').value = '';
      if (qs('username')) qs('username').value = '';
      if (qs('password')) qs('password').value = '';
      applyMode();
      status('أدخل بيانات STROING 8K من جديد لتحديث الاشتراك.', false);
    };
  }
  async function createSubscriberSession(state) {
    var username = String(qs('username') && qs('username').value || '').trim();
    var password = String(qs('password') && qs('password').value || '');
    if (!username || !password) throw new Error('أدخل اسم المستخدم وكلمة المرور');
    if (!state.deviceId || !state.activationCode) throw new Error('بيانات الجهاز غير مكتملة. أعد الدخول إلى البوابة.');
    var response = await fetch('/api/v1/subscribers/session', {
      method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ deviceId: state.deviceId, activationCode: state.activationCode, username: username, password: password })
    });
    var payload = {};
    try { payload = await response.json(); } catch (_) {}
    if (!response.ok) {
      var code = payload && payload.error;
      if (code === 'subscriber_login_failed') throw new Error('اسم المستخدم أو كلمة المرور غير صحيحة');
      if (code === 'device_activation_required') throw new Error('الجهاز مرتبط بالموقع لكن تفعيله غير سارٍ. افتح BLOFY PLAYER على الجهاز وأكمل التفعيل أو التجديد، ثم سجّل الخروج من الموقع وأعد الدخول برمز الجهاز الحالي.');
      if (code === 'unauthorized_device') throw new Error('تعذر التحقق من رقم الجهاز أو رمز الربط. سجّل الخروج من الموقع ثم أدخل الرقم والرمز الظاهرين داخل التطبيق من جديد.');
      if (code === 'rate_limited') throw new Error('عدد محاولات التحقق كبير. انتظر قليلًا قبل إعادة المحاولة.');
      if (code === 'subscriber_service_unavailable') throw new Error('خدمة مشتركين BLOFY غير متاحة حاليًا');
      if (code === 'subscriber_bootstrap_unavailable') throw new Error('تعذر الاتصال بسيرفر المشتركين للتحقق من الاشتراك.');
      if (code === 'subscriber_upstream_unavailable') throw new Error('سيرفر المشتركين لا يستجيب حاليًا');
      throw new Error('تعذر تسجيل الدخول إلى STROING 8K');
    }
    if (!payload.baseUrl || !payload.username || !payload.password) throw new Error('تعذر تجهيز بيانات مشترك BLOFY. حاول مرة أخرى.');
    return payload;
  }
  async function redeemBlofyCode(device) {
    var input = qs('blofyCode');
    var code = String(input && input.value || '').trim().toUpperCase();
    if (!/^[A-Z0-9-]{8,32}$/.test(code)) throw new Error('تحقق من كود BLOFY (8 إلى 32 حرفًا).');
    if (!device.deviceId || !device.activationCode) throw new Error('اربط الجهاز أولاً ثم أعد المحاولة.');
    var response = await fetch('/api/v1/blofy-codes/redeem', {
      method: 'POST', credentials: 'same-origin',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ deviceId: device.deviceId, activationCode: device.activationCode, code: code })
    });
    var payload = {};
    try { payload = await response.json(); } catch (_) {}
    if (!response.ok) {
      if (payload.error === 'code_unavailable') throw new Error('الكود غير صحيح أو منتهٍ أو مرتبط بجهاز آخر.');
      if (payload.error === 'rate_limited') throw new Error('محاولات كثيرة. حاول بعد قليل.');
      if (payload.error === 'device_not_active') throw new Error('الجهاز غير مفعّل. راجع تفعيل BLOFY.');
      throw new Error('تعذر ربط كود BLOFY. أعد المحاولة.');
    }
    if (payload.delivery !== 'direct' || payload.baseUrl !== 'http://annkel.com:80' ||
        !/^[0-9a-f-]{36}$/i.test(payload.providerId || '') || !payload.username || !payload.password) {
      throw new Error('استجابة سيرفر BLOFY غير مكتملة.');
    }
    return payload;
  }
  async function saveSubscriber() {
    var button = qs('saveBtn');
    if (!button || button.dataset.blofyBusy === '1') return;
    button.dataset.blofyBusy = '1';
    button.disabled = true;
    // Capture the selected device and editor before either asynchronous request.
    var saved = {
      auth: deviceAuth(), authReference: typeof auth !== 'undefined' && auth,
      generation: editorGeneration, id: editingSubscriberId || undefined,
      name: String(qs('name') && qs('name').value || '').trim(),
      mode: qs('providerType') && qs('providerType').value,
      active: !qs('active') || qs('active').checked
    };
    function sameDevice() {
      var current = deviceAuth();
      return saved.authReference === (typeof auth !== 'undefined' && auth) &&
        saved.auth.deviceId === current.deviceId && saved.auth.activationCode === current.activationCode;
    }
    function stillCurrent() { return sameDevice() && saved.generation === editorGeneration; }
    status(saved.mode === 'blofycode' ? 'جاري التحقق من كود BLOFY…' : 'جاري التحقق من STROING 8K…', false);
    try {
      var session = saved.mode === 'blofycode' ? await redeemBlofyCode(saved.auth) : await createSubscriberSession(saved.auth);
      if (!stillCurrent()) return;
      var response = await fetch('/api/v1/portal/playlists', {
        method: 'POST', headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          deviceId: saved.auth.deviceId, activationCode: saved.auth.activationCode,
          id: saved.id || (saved.mode === 'blofycode' ? session.providerId : undefined),
          name: saved.name || (saved.mode === 'blofycode' ? 'BLOFY' : 'STROING 8K'),
          providerType: 'xtream', baseUrl: session.baseUrl, username: session.username, password: session.password,
          active: saved.active
        })
      });
      if (!response.ok) throw new Error('تعذر حفظ اشتراك BLOFY. حاول مرة أخرى.');
      // A completed old write must not close, clear or refresh a newer editor.
      if (!stillCurrent()) return;
      status('تم حفظ اشتراك BLOFY بنجاح.', false);
      editingSubscriberId = null;
      if (qs('editor')) qs('editor').classList.add('hidden');
      if (typeof clearEditor === 'function') clearEditor();
      var refreshGeneration = editorGeneration;
      if (typeof load === 'function') {
        try { await load(); }
        catch (_) {
          if (sameDevice() && refreshGeneration === editorGeneration) {
            status('تم الحفظ، لكن تعذر تحديث العرض. حدّث الصفحة لعرض القائمة.', true);
          }
        }
      }
    } catch (error) {
      if (stillCurrent()) status(error && error.message ? error.message : 'تعذر الحفظ', true);
    } finally {
      button.disabled = false;
      button.dataset.blofyBusy = '0';
    }
  }
  // Keep BLOFY subscriber credentials on a single deterministic save path.
  // Capture phase wins over the portal's normal onclick handler even if script
  // installation order changes or another hook reassigns onclick later.
  function installSaveInterceptor() {
    var button = qs('saveBtn');
    var select = qs('providerType');
    if (!button || !select || button.dataset.blofySubscriberInterceptorV6) return;
    button.dataset.blofySubscriberInterceptorV6 = '1';
    button.addEventListener('click', function (event) {
      if (select.value !== 'blofy' && select.value !== 'blofycode') return;
      if (event) {
        if (typeof event.preventDefault === 'function') event.preventDefault();
        if (typeof event.stopImmediatePropagation === 'function') event.stopImmediatePropagation();
        else if (typeof event.stopPropagation === 'function') event.stopPropagation();
      }
      return saveSubscriber();
    }, true);
  }
${allowRenewal ? renewalScript : ''}
  function install() {
    installOptionalName();
    configureProviderOptions();
    installFormOverrides();
    installSaveInterceptor();
${allowRenewal ? '    installRenewalUi();' : ''}
    applyMode();
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', install, { once: true });
  else install();
})();
</script>`;

  return source.replace('</body>', injection + '\n</body>');
}

const previousCreateServer = http.createServer.bind(http);
http.createServer = function patchedPortalCreateServer(listener) {
  if (typeof listener !== 'function') return previousCreateServer(listener);
  return previousCreateServer(async (req, res) => {
    let pathname = '/';
    try { pathname = new URL(req.url || '/', 'http://localhost').pathname; } catch (_) {}
    if (req.method !== 'GET' || !PORTAL_PATHS.has(pathname)) return listener(req, res);

    const originalWriteHead = res.writeHead.bind(res);
    const originalEnd = res.end.bind(res);
    let statusCode = 200;
    let statusMessage;
    let headers = {};
    let wroteHead = false;

    res.writeHead = function interceptedWriteHead(code, messageOrHeaders, maybeHeaders) {
      statusCode = code;
      if (typeof messageOrHeaders === 'string') {
        statusMessage = messageOrHeaders;
        headers = { ...(maybeHeaders || {}) };
      } else {
        headers = { ...(messageOrHeaders || {}) };
      }
      wroteHead = true;
      return res;
    };

    res.end = function interceptedEnd(chunk, encoding, callback) {
      if (typeof chunk === 'function') { callback = chunk; chunk = undefined; }
      if (typeof encoding === 'function') { callback = encoding; encoding = undefined; }
      const body = chunk == null ? '' : Buffer.isBuffer(chunk) ? chunk.toString(encoding || 'utf8') : String(chunk);
      const modified = injectSubscriberPortalUi(body, { allowRenewal: true });
      // end() may invoke writeHead implicitly. Restore the real method before
      // flushing so setHeader()+end() cannot emit body bytes without HTTP headers.
      res.writeHead = originalWriteHead;
      if (!wroteHead) {
        statusCode = res.statusCode;
        statusMessage = res.statusMessage;
      }
      // This buffered response now has a known UTF-8 length; do not leave stale
      // lengths or combine Content-Length with Transfer-Encoding.
      res.removeHeader('content-length');
      res.removeHeader('transfer-encoding');
      for (const key of Object.keys(headers)) {
        if (['content-length', 'transfer-encoding'].includes(key.toLowerCase())) delete headers[key];
      }
      headers['content-length'] = Buffer.byteLength(modified);
      if (statusMessage) originalWriteHead(statusCode, statusMessage, headers);
      else originalWriteHead(statusCode, headers);
      return originalEnd(modified, 'utf8', callback);
    };

    return listener(req, res);
  });
};
