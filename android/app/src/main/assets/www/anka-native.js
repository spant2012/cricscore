/* ANKA for Android: connects the web app to the phone.
   Loaded first, only inside the Android app (the website never loads it). */
(function () {
  'use strict';
  var N = window.AnkaNative;
  if (!N) return;
  window.ANKA_APP = true;
  // Links for a laptop or another device (OBS overlay, control room, commentary) point at the website.
  window.ANKA_WEB = 'https://spant2012.github.io/cricscore/';
  function def(obj, key, val) { try { Object.defineProperty(obj, key, { value: val, configurable: true, writable: true }); } catch (e) { try { obj[key] = val; } catch (e2) {} } }
  function getter(obj, key, fn) { try { Object.defineProperty(obj, key, { get: fn, configurable: true }); } catch (e) {} }

  // The app is already installed, so the "Install ANKA" pop-up never shows.
  getter(navigator, 'standalone', function () { return true; });
  // Everything is already inside the app, so no offline cache is needed.
  try { if (navigator.serviceWorker) navigator.serviceWorker.register = function () { return Promise.reject(new Error('not needed in the app')); }; } catch (e) {}

  /* ---------- files ---------- */
  var blobs = {};
  var mkURL = URL.createObjectURL.bind(URL), rmURL = URL.revokeObjectURL.bind(URL);
  URL.createObjectURL = function (o) { var u = mkURL(o); try { if (o instanceof Blob) blobs[u] = o; } catch (e) {} return u; };
  URL.revokeObjectURL = function (u) { setTimeout(function () { delete blobs[u]; }, 60000); return rmURL(u); };
  function toB64(blob) {
    return new Promise(function (res, rej) {
      var r = new FileReader();
      r.onload = function () { var s = String(r.result); res(s.slice(s.indexOf(',') + 1)); };
      r.onerror = function () { rej(r.error); };
      r.readAsDataURL(blob);
    });
  }
  var TYPES = { pdf: 'application/pdf', png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', json: 'application/json', csv: 'text/csv', txt: 'text/plain', html: 'text/html', svg: 'image/svg+xml', webp: 'image/webp' };
  function guess(name, t) { if (t) return t.split(';')[0]; var m = /\.([a-z0-9]+)$/i.exec(name || ''); return (m && TYPES[m[1].toLowerCase()]) || 'application/octet-stream'; }
  function blobFor(href) { return blobs[href] ? Promise.resolve(blobs[href]) : fetch(href).then(function (r) { return r.blob(); }); }
  function saveLink(a) {
    var href = a.href, name = a.getAttribute('download') || 'anka-file';
    blobFor(href).then(function (b) { return toB64(b).then(function (d) { N.saveFile(name, guess(name, b.type), d); }); })
      .catch(function () { try { N.saveFile(name, 'text/plain', ''); } catch (e) {} });
  }
  function isFileLink(a) { return a && a.hasAttribute && a.hasAttribute('download') && /^(blob|data):/i.test(a.href || ''); }
  var click = HTMLElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () { if (isFileLink(this)) { saveLink(this); return; } return click.apply(this, arguments); };
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
    if (isFileLink(a)) { e.preventDefault(); e.stopPropagation(); saveLink(a); }
  }, true);

  /* ---------- share sheet ---------- */
  def(navigator, 'canShare', function (d) { return !!d && !!((d.files && d.files.length) || d.text || d.url || d.title); });
  def(navigator, 'share', function (d) {
    d = d || {};
    if (d.files && d.files.length) {
      return Promise.all(Array.prototype.map.call(d.files, function (f) {
        return toB64(f).then(function (x) { return { name: f.name || 'anka-file', mime: guess(f.name, f.type), data: x }; });
      })).then(function (arr) {
        var r = N.shareFiles(JSON.stringify({ files: arr, title: d.title || '', text: d.text || '' }));
        if (r === 'error') throw new Error('share failed');
      });
    }
    var t = [d.text, d.url].filter(Boolean).join('\n') || d.title || '';
    N.shareText(t, d.title || '');
    return Promise.resolve();
  });

  /* ---------- copy ---------- */
  var clip = { writeText: function (t) { N.copyText(String(t == null ? '' : t)); return Promise.resolve(); },
               readText: function () { return Promise.resolve(N.readText()); } };
  if (navigator.clipboard) { try { navigator.clipboard.writeText = clip.writeText; navigator.clipboard.readText = clip.readText; } catch (e) { def(navigator, 'clipboard', clip); } }
  else def(navigator, 'clipboard', clip);

  /* ---------- voice calls (Android text to speech) ---------- */
  function Utterance(t) { this.text = t || ''; this.lang = 'en-IN'; this.rate = 1; this.pitch = 1; this.volume = 1; this.voice = null; this.onend = null; this.onstart = null; this.onerror = null; }
  Utterance.prototype.addEventListener = function () {};
  Utterance.prototype.removeEventListener = function () {};
  var synth = {
    pending: false, paused: false, onvoiceschanged: null,
    speak: function (u) { try { N.speak(String(u.text || ''), String(u.lang || ''), +u.rate || 1, +u.pitch || 1); } catch (e) {} },
    cancel: function () { try { N.stopSpeaking(); } catch (e) {} },
    pause: function () {}, resume: function () {},
    getVoices: function () { return []; },
    addEventListener: function () {}, removeEventListener: function () {}
  };
  getter(synth, 'speaking', function () { try { return N.isSpeaking(); } catch (e) { return false; } });
  def(window, 'SpeechSynthesisUtterance', Utterance);
  def(window, 'speechSynthesis', synth);

  /* ---------- vibration ---------- */
  def(navigator, 'vibrate', function (p) {
    try { N.vibrate(JSON.stringify(Array.isArray(p) ? p.map(Number) : [Number(p) || 0])); } catch (e) {}
    return true;
  });

  /* ---------- keep the screen on ---------- */
  var locks = 0;
  def(navigator, 'wakeLock', {
    request: function () {
      locks++; N.keepAwake(true);
      var done = false, fns = [];
      var s = { type: 'screen', released: false, onrelease: null,
        release: function () {
          if (done) return Promise.resolve();
          done = true; s.released = true; locks = Math.max(0, locks - 1); N.keepAwake(locks > 0);
          fns.forEach(function (f) { try { f({ type: 'release' }); } catch (e) {} });
          if (s.onrelease) { try { s.onrelease({ type: 'release' }); } catch (e) {} }
          return Promise.resolve();
        },
        addEventListener: function (t, f) { if (t === 'release') fns.push(f); },
        removeEventListener: function () {} };
      return Promise.resolve(s);
    }
  });

  /* ---------- full screen and turning the phone ---------- */
  var fsEl = null;
  function fsEvent() { try { document.dispatchEvent(new Event('fullscreenchange')); } catch (e) {} }
  getter(document, 'fullscreenElement', function () { return fsEl; });
  getter(document, 'webkitFullscreenElement', function () { return fsEl; });
  getter(document, 'fullscreenEnabled', function () { return true; });
  Element.prototype.requestFullscreen = function () { fsEl = this; N.setFullscreen(true); fsEvent(); return Promise.resolve(); };
  Element.prototype.webkitRequestFullscreen = Element.prototype.requestFullscreen;
  document.exitFullscreen = function () { if (!fsEl) return Promise.resolve(); fsEl = null; N.setFullscreen(false); fsEvent(); return Promise.resolve(); };
  document.webkitExitFullscreen = document.exitFullscreen;
  try {
    if (screen.orientation) {
      screen.orientation.lock = function (o) { N.setOrientation(String(o || 'any')); return Promise.resolve(); };
      screen.orientation.unlock = function () { N.setOrientation('default'); };
    }
  } catch (e) {}

  /* ---------- links ---------- */
  function localBase() { return location.href.split('#')[0].split('?')[0]; }
  window.open = function (u) {
    try {
      var url = new URL(String(u), location.href);
      var web = window.ANKA_WEB;
      if (url.host === location.host || url.href.indexOf(web) === 0) {
        location.href = localBase() + url.hash;
        setTimeout(function () { location.reload(); }, 30);
      } else {
        N.openExternal(url.href);
      }
    } catch (e) {}
    return null;
  };

  /* ---------- back button ---------- */
  window.__ankaBack = function () {
    var b;
    if (fsEl || (typeof ui !== 'undefined' && ui && ui.big)) {
      b = document.querySelector('[data-a="bigClose"]');
      if (b) b.click();
      if (fsEl) document.exitFullscreen();
      return true;
    }
    b = document.querySelector('#sheet.open .x2') || document.querySelector('#sheet.open [data-a="closeSheet"]');
    if (b) { b.click(); return true; }
    b = document.querySelector('#inst [data-a="installLater"]');
    if (b) { b.click(); return true; }
    if (/(overlay|control|commentary|camera|link)/.test(location.hash) && typeof goMode === 'function') { goMode(''); return true; }
    return false;
  };

  /* ---------- system bars follow the light and dark theme ---------- */
  function syncBars() {
    try {
      var light = document.documentElement.getAttribute('data-theme') === 'light';
      N.setBars(light);
      var els = [document.body, document.documentElement];
      for (var i = 0; i < els.length; i++) {
        if (!els[i]) continue;
        var m = /rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?/.exec(getComputedStyle(els[i]).backgroundColor || '');
        if (m && (m[4] === undefined || +m[4] > 0.5)) {
          N.setBackground('#' + [m[1], m[2], m[3]].map(function (x) { return ('0' + (+x).toString(16)).slice(-2); }).join(''));
          break;
        }
      }
    } catch (e) {}
  }
  try { new MutationObserver(function () { setTimeout(syncBars, 60); }).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] }); } catch (e) {}
  document.addEventListener('DOMContentLoaded', syncBars);
  window.addEventListener('load', function () { setTimeout(syncBars, 200); });
})();
