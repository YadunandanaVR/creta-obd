// Offline cache so the app opens in the car without mobile data.
// Network-first: always tries to fetch the latest version, falls back to the cached copy.
const CACHE = "creta-obd-v14";
const FILES = ["./", "index.html", "ui.css", "obd-engine.js", "obd-demo.js", "manifest.json", "icon.svg", "icon-192.png", "icon-512.png", "trips.js", "background.js", "car.js", "update.js", "hood.js", "hidden.js", "extras.js", "hood3d.js", "driving.js"];

self.addEventListener("install", e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES)).then(() => self.skipWaiting()));
});
self.addEventListener("activate", e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener("fetch", e => {
  if (e.request.method !== "GET" || new URL(e.request.url).origin !== location.origin) return;
  e.respondWith(
    fetch(e.request).then(r => {
      if (r.ok) { const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); }   // never cache error pages
      return r;
    }).catch(() => caches.match(e.request, {ignoreSearch: true}))
  );
});
