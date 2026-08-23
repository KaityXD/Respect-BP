// Respect licensing + module server entrypoint.

import { config } from "./config.ts";
import * as api from "./api.ts";
import { ApiError } from "./api.ts";
import * as db from "./db.ts";

async function route(req: Request): Promise<Response> {
  const url = new URL(req.url);
  const path = url.pathname;
  const method = req.method;

  try {
    if (method === "GET" && path === "/api/health") {
      return new Response(JSON.stringify({ ok: true, name: "respect-auth", version: 1 }));
    }

    // ---- auth ----
    if (method === "POST" && path === "/api/auth/login") return await api.handleLogin(req);
    if (method === "GET" && path === "/api/auth/pending") return await api.handlePending(req);
    if (method === "POST" && path === "/api/auth/heartbeat") return await api.handleHeartbeat(req);
    if (method === "POST" && path === "/api/auth/logout") return await api.handleLogout(req);
    if (method === "POST" && path === "/api/auth/renew") return await api.handleDiscordRenew(req);

    // ---- modules (session-gated) ----
    if (method === "GET" && path === "/api/modules/manifest") return await api.handleManifest(req);
    const dl = path.match(/^\/api\/modules\/download\/([A-Za-z0-9._-]+)$/);
    if (method === "GET" && dl) return await api.handleModuleDownload(req, decodeURIComponent(dl[1]));

    // ---- shared configs (session-gated) ----
    if (method === "GET" && path === "/api/configs") return await api.handleConfigList(req);
    if (method === "POST" && path === "/api/configs") return await api.handleConfigUpload(req);
    if (method === "POST" && path === "/api/configs/delete") return await api.handleConfigDelete(req);
    const cfgCode = path.match(/^\/api\/configs\/code\/([A-Za-z0-9-]+)$/);
    if (method === "GET" && cfgCode) return await api.handleConfigImport(req, cfgCode[1]);

    // ---- shared configs (bot-facing, admin-gated) ----
    if (method === "POST" && path === "/api/admin/configs/upload") return await api.handleAdminConfigUpload(req);
    if (method === "POST" && path === "/api/admin/configs/list") return await api.handleAdminConfigList(req);
    if (method === "POST" && path === "/api/admin/configs/fetch") return await api.handleAdminConfigFetch(req);
    if (method === "POST" && path === "/api/admin/configs/delete") return await api.handleAdminConfigDelete(req);

    // ---- admin ----
    if (method === "POST" && path === "/api/admin/authorize") return await api.handleDiscordAuthorize(req);
    if (method === "GET" && path === "/api/admin/panel") return await api.adminPanel(req);
    if (method === "POST" && path === "/api/admin/reload-modules") return await api.adminReloadModules(req);
    if (method === "GET" && path === "/api/admin/keys") return await api.adminListKeys(req);
    if (method === "POST" && path === "/api/admin/keys") return await api.adminCreateKeys(req);
    if (method === "POST" && path === "/api/admin/keys/lookup") return await api.adminLookupKey(req);
    if (method === "POST" && path === "/api/admin/accounts") return await api.adminCreateAccount(req);
    const accAct = path.match(/^\/api\/admin\/accounts\/([a-z0-9_]+)\/(reset-hwid|ban|unban|rekey)$/);
    if (method === "POST" && accAct) return await api.adminAccountAction(req, accAct[1], accAct[2]);
    if (method === "GET" && path.startsWith("/api/admin/accounts/")) {
      return await api.adminGetAccount(req, decodeURIComponent(path.slice("/api/admin/accounts/".length)));
    }
    const keyAct = path.match(/^\/api\/admin\/keys\/([A-Za-z0-9]+)\/(revoke|restore|extend)$/);
    if (method === "POST" && keyAct) return await api.adminKeyAction(req, keyAct[1], keyAct[2]);
    if (method === "GET" && path === "/api/admin/users") return await api.adminListUsers(req);
    const userAct = path.match(/^\/api\/admin\/users\/([A-Za-z0-9]+)\/(reset-hwid|ban|unban|unbind)$/);
    if (method === "POST" && userAct) return await api.adminUserAction(req, userAct[1], userAct[2]);

    return new Response(JSON.stringify({ error: "NOT_FOUND" }), { status: 404 });
  } catch (e) {
    if (e instanceof ApiError) {
      return new Response(
        JSON.stringify({ error: e.code, message: e.message }),
        { status: e.status, headers: { "content-type": "application/json" } },
      );
    }
    console.error("[error]", e);
    return new Response(JSON.stringify({ error: "INTERNAL", message: String(e) }), {
      status: 500,
      headers: { "content-type": "application/json" },
    });
  }
}

if (!config.ed25519.privateKey || !config.moduleMasterKey || !config.adminToken) {
  console.error(
    "Missing secrets. Create server/config.json with ed25519 keys, moduleMasterKey and adminToken.\n" +
      "Generate them with:  deno task gen-keys",
  );
  Deno.exit(1);
}

Deno.serve({ port: config.port, hostname: config.host }, async (req, connInfo) => {
  // Real socket address, attached server-side (client-supplied headers with
  // the same name are stripped first — rate limiting must never trust a
  // spoofable x-forwarded-for).
  const headers = new Headers(req.headers);
  headers.delete("x-respect-real-ip");
  headers.set("x-respect-real-ip", connInfo.remoteAddr.hostname);
  const req2 = new Request(req, { headers });

  const started = performance.now();
  const res = await route(req2);
  console.log(
    `[http] ${req2.method} ${new URL(req2.url).pathname} ${res.status} ${Math.round(performance.now() - started)}ms`,
  );
  return res;
});

// periodic session cleanup
setInterval(() => {
  db.cleanupSessions(Date.now());
  api.purgePendingLaunches();
}, 3600_000).unref?.();
