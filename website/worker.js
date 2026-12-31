/**
 * 七天（7days-car）官网 Cloudflare Worker（L1 内存热缓存 + L2 边缘 Cache API + 边缘 SSR 预注入）
 * - L1 Isolate 进程内存级缓存（0.1ms 级直出，零 R2 回源、零磁盘 I/O，完美解决 SaaS 域回源延迟）；
 * - L2 Cloudflare 节点 Cache API（caches.default），冷 Isolate 启动后自动承接；
 * - 首页 / 在边缘并行读取 site-index.html 与 latest.json 完成 SSR 预注入（0 客户端首屏瀑布、0 CLS）。
 */

const STATIC_ROUTES = {
  "/styles.css": { key: "qitian/site-styles.css", type: "text/css; charset=utf-8", cache: "public, max-age=31536000, immutable", ttlMs: 3600_000 },
  "/app.js": { key: "qitian/site-app.js", type: "application/javascript; charset=utf-8", cache: "public, max-age=31536000, immutable", ttlMs: 3600_000 },
  "/icon.webp": { key: "qitian/site-icon.webp", type: "image/webp", cache: "public, max-age=31536000, immutable", ttlMs: 3600_000 },
  "/icon.png": { key: "qitian/site-icon.png", type: "image/png", cache: "public, max-age=31536000, immutable", ttlMs: 3600_000 },
  "/favicon.svg": { key: "qitian/site-favicon.svg", type: "image/svg+xml", cache: "public, max-age=31536000, immutable", ttlMs: 3600_000 },
};

const HTML_TTL_MS = 120_000;
const L1_CACHE = new Map();

function applySecurityHeaders(headers) {
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("Referrer-Policy", "strict-origin-when-cross-origin");
  headers.set("X-Frame-Options", "DENY");
  headers.set("X-Served-By", "7days-website-v3");
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function formatBytes(bytes) {
  const n = Number(bytes) || 0;
  if (n <= 0) return "";
  if (n >= 1048576) return `${(n / 1048576).toFixed(2)} MB`;
  if (n >= 1024) return `${Math.round(n / 1024)} KB`;
  return `${n} B`;
}

function injectSsrSlots(html, manifest) {
  if (!manifest || !manifest.versionName) return html;

  const ver = `v${String(manifest.versionName).replace(/^v/i, "")}`;
  const sizeText = formatBytes(manifest.size || manifest.sizeBytes || 0);
  const pubDate = String(manifest.publishedAt || "").trim();
  const dlUrl = String(manifest.downloadUrl || "").trim() || "https://github.com/fangzhaomou/7days-car/releases";
  const sha = String(manifest.sha256 || "").trim();
  const changelog = String(manifest.changelog || "").trim() || "常规优化与稳定性修复。";
  const verCode = manifest.versionCode ? ` · code ${manifest.versionCode}` : "";

  const safeJson = JSON.stringify({
    versionName: manifest.versionName,
    versionCode: manifest.versionCode || "",
    size: manifest.size || manifest.sizeBytes || 0,
    publishedAt: pubDate,
    downloadUrl: dlUrl,
    sha256: sha,
  }).replace(/<\//g, "<\\/");

  const slots = {
    NAV_VER: escapeHtml(ver),
    DL_URL: escapeHtml(dlUrl),
    HERO_DL_LABEL: escapeHtml(sizeText ? `下载 ${ver} (${sizeText})` : `下载 ${ver}`),
    META_VER: escapeHtml(`最新版本 ${ver}`),
    META_SIZE: escapeHtml(sizeText ? `全量 ${sizeText}` : "原生 C11 DSP"),
    META_DATE: escapeHtml(pubDate ? `发布于 ${pubDate}` : "Cloudflare 优选分发"),
    REL_VERSION: escapeHtml(`${ver}${verCode}`),
    REL_DATE: escapeHtml(pubDate || "—"),
    REL_TITLE: escapeHtml(`七天 ${ver} 正式版`),
    REL_DL_LABEL: escapeHtml(sizeText ? `下载 ${ver} APK (${sizeText})` : `下载 ${ver} APK`),
    SHA_HIDDEN: sha ? "" : "hidden",
    SHA256: escapeHtml(sha || "—"),
    CHANGELOG: escapeHtml(changelog),
    RELEASE_SCRIPT: `<script id="__RELEASE__" type="application/json">${safeJson}</script>`,
  };

  let out = html;
  for (const [key, val] of Object.entries(slots)) {
    const re = new RegExp(`<!--SSR:${key}-->[\\s\\S]*?<!--\\/SSR:${key}-->`, "g");
    out = out.replace(re, () => val);
  }
  return out;
}

function getL1(key) {
  const entry = L1_CACHE.get(key);
  if (!entry) return null;
  if (Date.now() > entry.expiresAt) {
    L1_CACHE.delete(key);
    return null;
  }
  return entry;
}

function setL1(key, body, headersObj, ttlMs) {
  if (L1_CACHE.size > 16) L1_CACHE.clear();
  L1_CACHE.set(key, {
    body,
    headers: headersObj,
    expiresAt: Date.now() + ttlMs,
  });
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    const method = request.method.toUpperCase();

    if (method !== "GET" && method !== "HEAD") {
      return new Response("Method Not Allowed", {
        status: 405,
        headers: { Allow: "GET, HEAD" },
      });
    }

    if (url.pathname === "/healthz") {
      const headers = new Headers({
        "Content-Type": "application/json; charset=utf-8",
        "Cache-Control": "no-store",
      });
      applySecurityHeaders(headers);
      return new Response(method === "HEAD" ? null : JSON.stringify({ ok: true }), { status: 200, headers });
    }

    if (url.pathname === "/api/latest.json") {
      if (!env.RELEASES) {
        return new Response(JSON.stringify({ error: "releases_binding_unconfigured" }), {
          status: 404,
          headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
        });
      }
      const key = env.LATEST_MANIFEST_KEY || "qitian/latest.json";
      const obj = method === "HEAD" ? await env.RELEASES.head(key) : await env.RELEASES.get(key);
      if (!obj) {
        return new Response(JSON.stringify({ error: "manifest_not_found" }), {
          status: 404,
          headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
        });
      }
      const headers = new Headers({
        "Content-Type": "application/json; charset=utf-8",
        "Cache-Control": "public, max-age=30, s-maxage=60, stale-while-revalidate=300",
      });
      if (obj.httpEtag) headers.set("ETag", obj.httpEtag);
      applySecurityHeaders(headers);
      return new Response(method === "HEAD" ? null : obj.body, { status: 200, headers });
    }

    if (env.ASSETS) {
      const resp = await env.ASSETS.fetch(request);
      const headers = new Headers(resp.headers);
      applySecurityHeaders(headers);
      return new Response(resp.body, { status: resp.status, statusText: resp.statusText, headers });
    }

    if (!env.RELEASES) {
      return new Response("Not Found", { status: 404 });
    }

    const bypassCache = url.searchParams.has("nocache");
    const cache = typeof caches !== "undefined" ? caches.default : null;

    // 1. 首页 HTML：L1 进程内存热缓存（0.1ms） -> L2 Cache API -> R2 并行 SSR 注入
    if (url.pathname === "/" || url.pathname === "/index.html") {
      const l1Key = "ssr_index_v3";
      if (!bypassCache) {
        const hit = getL1(l1Key);
        if (hit) {
          const headers = new Headers(hit.headers);
          headers.set("X-Edge-Cache", "HIT-MEM");
          if (request.headers.get("If-None-Match") === headers.get("ETag")) {
            return new Response(null, { status: 304, headers });
          }
          return new Response(method === "HEAD" ? null : hit.body, { status: 200, headers });
        }
      }

      const l2Key = new Request(`https://${url.host}/__edge_ssr_index_v3`, { method: "GET" });
      if (cache && !bypassCache) {
        const cached = await cache.match(l2Key);
        if (cached) {
          const text = await cached.text();
          const hdrObj = Object.fromEntries(cached.headers.entries());
          setL1(l1Key, text, hdrObj, HTML_TTL_MS);
          const headers = new Headers(hdrObj);
          headers.set("X-Edge-Cache", "HIT-EDGE");
          return new Response(method === "HEAD" ? null : text, { status: 200, headers });
        }
      }

      const manifestKey = env.LATEST_MANIFEST_KEY || "qitian/latest.json";
      const [htmlObj, manifestObj] = await Promise.all([
        env.RELEASES.get("qitian/site-index.html"),
        env.RELEASES.get(manifestKey).catch(() => null),
      ]);
      if (!htmlObj) return new Response("Not Found", { status: 404 });

      const rawHtml = await htmlObj.text();
      let manifest = null;
      if (manifestObj) {
        try {
          manifest = await manifestObj.json();
        } catch {
          manifest = null;
        }
      }

      const rendered = injectSsrSlots(rawHtml, manifest);
      const etag = `W/"${(htmlObj.etag || "html").replace(/"/g, "")}-${(manifestObj?.etag || "0").replace(/"/g, "")}"`;

      const headers = new Headers({
        "Content-Type": "text/html; charset=utf-8",
        "Cache-Control": "public, max-age=60, s-maxage=300, stale-while-revalidate=3600",
        "ETag": etag,
        "X-Edge-Cache": "MISS",
        "X-SSR-Manifest": manifest ? "injected" : "none",
      });
      applySecurityHeaders(headers);

      const hdrObj = Object.fromEntries(headers.entries());
      setL1(l1Key, rendered, hdrObj, HTML_TTL_MS);

      if (request.headers.get("If-None-Match") === etag && !bypassCache) {
        return new Response(null, { status: 304, headers });
      }

      const fullResp = new Response(rendered, { status: 200, headers });
      if (cache && ctx && typeof ctx.waitUntil === "function") {
        const toCache = fullResp.clone();
        toCache.headers.set("X-Edge-Cache", "HIT-EDGE");
        ctx.waitUntil(cache.put(l2Key, toCache));
      }

      return method === "HEAD" ? new Response(null, { status: 200, headers }) : fullResp;
    }

    // 2. 静态资源：L1 进程内存 + L2 Cache API
    const staticSpec = STATIC_ROUTES[url.pathname];
    if (staticSpec) {
      const l1Key = `static_${url.pathname}`;
      if (!bypassCache) {
        const hit = getL1(l1Key);
        if (hit) {
          const headers = new Headers(hit.headers);
          headers.set("X-Edge-Cache", "HIT-MEM");
          return new Response(method === "HEAD" ? null : hit.body, { status: 200, headers });
        }
      }

      const obj = method === "HEAD"
        ? await env.RELEASES.head(staticSpec.key)
        : await env.RELEASES.get(staticSpec.key);
      if (!obj) return new Response("Not Found", { status: 404 });

      const headers = new Headers({
        "Content-Type": staticSpec.type,
        "Cache-Control": staticSpec.cache,
        "X-Edge-Cache": "MISS",
      });
      if (obj.httpEtag) headers.set("ETag", obj.httpEtag);
      if (typeof obj.size === "number") headers.set("Content-Length", String(obj.size));
      applySecurityHeaders(headers);

      if (method === "HEAD") {
        return new Response(null, { status: 200, headers });
      }

      const buf = await obj.arrayBuffer();
      const hdrObj = Object.fromEntries(headers.entries());
      setL1(l1Key, buf, hdrObj, staticSpec.ttlMs);
      return new Response(buf, { status: 200, headers });
    }

    return new Response("Not Found", { status: 404 });
  },
};
