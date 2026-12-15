const CACHE = "ampinator-shell-v13";

function shellUrl(name) {
  return new URL(name, self.registration.scope).href;
}

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE).then((cache) => cache.addAll([
      self.registration.scope,
      shellUrl("index.html"),
      shellUrl("manifest.webmanifest"),
      shellUrl("projectm/projectm.wasm"),
    ])).then(() => self.skipWaiting()),
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((key) => key !== CACHE).map((key) => caches.delete(key)))).then(() => self.clients.claim()),
  );
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  const navigate = request.mode === "navigate";
  event.respondWith((async () => {
    try {
      const response = await fetch(request);
      if (response.ok) {
        const cache = await caches.open(CACHE);
        await cache.put(request, response.clone());
      }
      return response;
    } catch {
      const hit = await caches.match(request);
      if (hit) return hit;
      if (navigate) {
        const shell = await caches.match(shellUrl("index.html"));
        if (shell) return shell;
      }
      return new Response("offline", { status: 504, statusText: "offline" });
    }
  })());
});
