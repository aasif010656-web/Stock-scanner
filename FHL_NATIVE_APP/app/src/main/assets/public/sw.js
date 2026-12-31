const CACHE_NAME = 'fhl-electronics-v6.1-build-246';
const APP_SHELL = [
  '/',
  '/index.html',
  '/manifest.json',
  '/icon-192.png',
  '/icon-512.png',
  '/login_reference_logo.png',
  '/js/xlsx.full.min.js',
  '/js/supabase-firestore-compat.js'
];
// Optional offline libraries: cached when present, never block install if one is missing.
const OPTIONAL_SHELL = [
  '/js/jszip.min.js',
  '/js/jspdf.umd.min.js',
  '/js/JsBarcode.all.min.js',
  '/fhl-electronics-logo.png'
];
// Cross-origin script hosts cached at runtime (CDN fallbacks) so they also work offline after first use.
const CDN_HOSTS = ['cdnjs.cloudflare.com', 'www.gstatic.com'];
const NETWORK_TIMEOUT_MS = 4000;

const fresh = (url) => new Request(url, { cache: 'reload' });

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      // 'reload' skips the browser's own cache, so a new release is not filled with old files.
      .then((cache) => cache.addAll(APP_SHELL.map(fresh)).then(() => Promise.all(OPTIONAL_SHELL.map((u) => cache.add(fresh(u)).catch(() => null)))))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((key) => key !== CACHE_NAME).map((key) => caches.delete(key))))
      .then(() => self.clients.claim())
  );
});

function isSameOrigin(request) {
  return new URL(request.url).origin === self.location.origin;
}

// Set when the server did not answer in time, so the files that follow are not each waited for again.
let networkStalled = false;

// Newest copy from the server; the saved copy if the network fails, errors or hangs.
function newestOrSaved(event, request) {
  const isPage = request.mode === 'navigate';
  const saved = () => caches.match(request).then((cached) => cached || (isPage ? caches.match('/index.html') : undefined));
  // A script is revalidated with the server, not taken from the browser's own cache.
  const network = fetch(request, isPage ? undefined : { cache: 'no-cache' }).then((response) => {
    networkStalled = false;
    if (response.ok) {
      const copy = response.clone();
      caches.open(CACHE_NAME).then((cache) => cache.put(request, copy));
    }
    return response;
  });
  event.waitUntil(network.catch(() => null));
  return new Promise((resolve, reject) => {
    const useSaved = () => saved().then((cached) => { if (cached) resolve(cached); });
    if (!isPage && networkStalled) useSaved();
    const timer = setTimeout(() => { networkStalled = true; useSaved(); }, NETWORK_TIMEOUT_MS);
    network.then((response) => {
      clearTimeout(timer);
      if (response.ok || response.type === 'opaqueredirect') return resolve(response);
      saved().then((cached) => resolve(cached || response));
    }).catch((error) => {
      clearTimeout(timer);
      saved().then((cached) => { if (cached) resolve(cached); else reject(error); });
    });
  });
}

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;
  if (!isSameOrigin(request)) {
    if (CDN_HOSTS.indexOf(new URL(request.url).hostname) < 0) return;
    event.respondWith(
      caches.match(request).then((cached) => cached || fetch(request).then((response) => {
        if (response.ok || response.type === 'opaque') {
          const copy = response.clone();
          caches.open(CACHE_NAME).then((cache) => cache.put(request, copy));
        }
        return response;
      }))
    );
    return;
  }

  // The page and its scripts must come from the same release, so both are asked from the server first.
  if (request.mode === 'navigate' || new URL(request.url).pathname.startsWith('/js/')) {
    event.respondWith(newestOrSaved(event, request));
    return;
  }

  event.respondWith(
    caches.match(request).then((cached) => {
      const refresh = fetch(request).then((response) => {
        if (response.ok || response.type === 'opaque') {
          const copy = response.clone();
          caches.open(CACHE_NAME).then((cache) => cache.put(request, copy));
        }
        return response;
      }).catch(() => cached);
      return cached || refresh;
    })
  );
});
