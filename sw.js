// Serves the stored summaries (from IndexedDB) under ./v/<id>/<path>, and the reader itself from its cache, so everything works offline.
const SHELL = 'sumit-reader-shell-v2';
const FILES = ['./', 'index.html', 'app.js', 'style.css', 'fflate.min.js', 'manifest.webmanifest', 'icon-192.png', 'icon-512.png'];
const TYPES = { html: 'text/html; charset=utf-8', htm: 'text/html; charset=utf-8', css: 'text/css; charset=utf-8', js: 'text/javascript; charset=utf-8', json: 'application/json', txt: 'text/plain; charset=utf-8',
  png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', svg: 'image/svg+xml', webp: 'image/webp', ico: 'image/x-icon',
  woff: 'font/woff', woff2: 'font/woff2', ttf: 'font/ttf', otf: 'font/otf', eot: 'application/vnd.ms-fontobject', pdf: 'application/pdf' };

self.addEventListener('install', e => { e.waitUntil(caches.open(SHELL).then(c => c.addAll(FILES)).then(() => self.skipWaiting())); });
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== SHELL).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});

// Summaries were written for a computer screen. Without a viewport tag a phone lays them out 980px wide and
// shrinks everything, and in summaries made before SumIT 1.0.79 a later desktop rule keeps the page menu beside the
// text. The reader adds a viewport tag and, at the very end of the page so it wins, a few small-screen rules.
const VIEWPORT = '<meta name="viewport" content="width=device-width, initial-scale=1">';
const MOBILE_CSS = '<style id="sumit-mobile">@media (max-width:760px){html{-webkit-text-size-adjust:100%;text-size-adjust:100%}'
  + 'body{overflow-wrap:break-word}.wrap{padding-inline:12px!important}'
  + '.bookgrid,.bookgrid.tabs-collapsed{grid-template-columns:minmax(0,1fr)!important;gap:14px!important}'
  + '.booktabs{position:static!important;flex-direction:row!important;flex-wrap:wrap!important}.booklabel{display:none!important}.booktabs button{width:auto!important}'
  + '.bookreading.with-question,.book-paths{grid-template-columns:minmax(0,1fr)!important}.pagenav button{white-space:normal}'
  + 'img,video,canvas,iframe,object{max-width:100%!important;height:auto}svg{max-width:100%}'
  + 'table{display:block;max-width:100%;overflow-x:auto}pre{white-space:pre-wrap}'
  + '.katex-display,.sumit-math{max-width:100%;overflow-x:auto;overflow-y:hidden}.katex{overflow-wrap:normal}}</style>';
function mobilePage(buffer) {
  let html = new TextDecoder('utf-8').decode(buffer);
  if (!/<meta[^>]+name\s*=\s*["']?viewport/i.test(html)) {
    const head = html.search(/<\/head>/i);
    html = head >= 0 ? html.slice(0, head) + VIEWPORT + html.slice(head) : VIEWPORT + html;
  }
  const body = html.search(/<\/body>(?![\s\S]*<\/body>)/i);
  return body >= 0 ? html.slice(0, body) + MOBILE_CSS + html.slice(body) : html + MOBILE_CSS;
}

function openDb() {
  return new Promise((resolve, reject) => {
    const r = indexedDB.open('sumit-reader', 1);
    r.onupgradeneeded = () => { r.result.createObjectStore('items', { keyPath: 'id' }); r.result.createObjectStore('files'); };
    r.onsuccess = () => resolve(r.result); r.onerror = () => reject(r.error);
  });
}
function getFile(db, key) {
  return new Promise((resolve, reject) => { const q = db.transaction('files').objectStore('files').get(key); q.onsuccess = () => resolve(q.result); q.onerror = () => reject(q.error); });
}

self.addEventListener('fetch', e => {
  const req = e.request; if (req.method !== 'GET') return;
  const url = new URL(req.url); if (url.origin !== location.origin) return;
  const base = new URL(self.registration.scope).pathname;
  if (url.pathname.startsWith(base + 'v/')) {
    e.respondWith((async () => {
      const rest = url.pathname.slice(base.length + 2).split('/').map(decodeURIComponent);
      const key = rest.join('/');
      const rec = await getFile(await openDb(), key);
      if (!rec) return new Response('הקובץ לא נמצא בסיכום', { status: 404, headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
      const ext = key.split('.').pop().toLowerCase();
      if (ext === 'html' || ext === 'htm') return new Response(mobilePage(rec), { status: 200, headers: { 'Content-Type': TYPES[ext], 'Cache-Control': 'no-store' } });
      return new Response(rec, { status: 200, headers: { 'Content-Type': TYPES[ext] || 'application/octet-stream', 'Cache-Control': 'no-store' } });
    })());
    return;
  }
  e.respondWith(caches.match(req, { ignoreSearch: true }).then(r => r || fetch(req)));
});