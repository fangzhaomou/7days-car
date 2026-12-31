/**
 * 七天（7days-car）官网 Cloudflare Worker
 * - 静态资源支持双模式：优先使用 Workers Assets（env.ASSETS），若未挂载则透明回落至 R2 桶（env.RELEASES）的 site-* 对象；
 * - 同源只读接口 GET /api/latest.json 直接读取 R2 桶中的最新更新清单（no-cache），避免前端硬编码域名或跨域。
 */

const STATIC_ROUTES = {
  "/": { key: "qitian/site-index.html", type: "text/html; charset=utf-8", cache: "public, max-age=300" },
  "/index.html": { key: "qitian/site-index.html", type: "text/html; charset=utf-8", cache: "public, max-age=300" },
  "/styles.css": { key: "qitian/site-styles.css", type: "text/css; charset=utf-8", cache: "public, max-age=3600" },
  "/app.js": { key: "qitian/site-app.js", type: "application/javascript; charset=utf-8", cache: "public, max-age=3600" },
  "/favicon.svg": { key: "qitian/site-favicon.svg", type: "image/svg+xml", cache: "public, max-age=86400" },
  "/icon.png": { key: "qitian/site-icon.png", type: "image/png", cache: "public, max-age=86400" },
};

function applySecurityHeaders(headers) {
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("Referrer-Policy", "strict-origin-when-cross-origin");
  headers.set("X-Frame-Options", "DENY");
  headers.set("X-Served-By", "7days-website");
}

export default {
  async fetch(request, env) {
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
      return new Response(method === "HEAD" ? null : JSON.stringify({ ok: true }), {
        status: 200,
        headers,
      });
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
        "Cache-Control": "no-cache, max-age=0",
      });
      if (obj.httpEtag) headers.set("ETag", obj.httpEtag);
      applySecurityHeaders(headers);
      return new Response(method === "HEAD" ? null : obj.body, { status: 200, headers });
    }

    if (env.ASSETS) {
      const resp = await env.ASSETS.fetch(request);
      const headers = new Headers(resp.headers);
      applySecurityHeaders(headers);
      return new Response(resp.body, {
        status: resp.status,
        statusText: resp.statusText,
        headers,
      });
    }

    const staticSpec = STATIC_ROUTES[url.pathname];
    if (staticSpec && env.RELEASES) {
      const obj = method === "HEAD"
        ? await env.RELEASES.head(staticSpec.key)
        : await env.RELEASES.get(staticSpec.key, { onlyIf: request.headers });
      if (!obj) {
        return new Response("Not Found", { status: 404 });
      }
      const headers = new Headers({
        "Content-Type": staticSpec.type,
        "Cache-Control": staticSpec.cache,
      });
      if (obj.httpEtag) headers.set("ETag", obj.httpEtag);
      if (typeof obj.size === "number") headers.set("Content-Length", String(obj.size));
      applySecurityHeaders(headers);

      if (method === "GET" && (!("body" in obj) || obj.body === undefined)) {
        return new Response(null, { status: 304, headers });
      }
      return new Response(method === "HEAD" ? null : obj.body, { status: 200, headers });
    }

    return new Response("Not Found", { status: 404 });
  },
};
