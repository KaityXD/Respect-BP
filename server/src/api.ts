// HTTP API: auth endpoints, signed manifest, per-session encrypted module
// delivery, and the admin panel.

import { config } from "./config.ts";
import {
  b64, unb64, sha256, sha256B64, signEd25519, randomToken,
  hashPassword, verifyPassword, deriveSessionModuleKey,
} from "./crypto.ts";
import * as db from "./db.ts";
import { buildManifest, encryptJarForSession, reloadModules, loadModules } from "./modules.ts";

const te = new TextEncoder();

export type LoginCode =
  | "INVALID_KEY"
  | "REVOKED"
  | "EXPIRED"
  | "UNCLAIMED"
  | "HWID_MISMATCH"
  | "HWID_BOUND"
  | "BANNED";

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

function json(_res: unknown, status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

async function readJson<T>(req: Request): Promise<T> {
  try {
    return await req.json();
  } catch {
    throw new ApiError(400, "BAD_JSON", "invalid json body");
  }
}

function bearer(req: Request): string | null {
  const h = req.headers.get("authorization");
  if (!h || !h.startsWith("Bearer ")) return null;
  return h.slice(7);
}

/**
 * Client IP for rate limiting, in trust order:
 *  1. cf-connecting-ip (set by Cloudflare, never spoofable)
 *  2. x-forwarded-for — only when config.rateLimit.trustProxy is set
 *     (i.e. a trusted reverse proxy you control is in front)
 *  3. x-respect-real-ip — the socket address Deno.serve itself saw
 * A direct-to-server attacker can spoof anything except #1 and #3.
 */
function clientIp(req: Request): string {
  const cf = req.headers.get("cf-connecting-ip");
  if (cf) return cf;
  if (config.rateLimit.trustProxy) {
    const xff = req.headers.get("x-forwarded-for");
    if (xff) return xff.split(",")[0].trim();
  }
  return req.headers.get("x-respect-real-ip") ?? "local";
}

// ---------------------------------------------------------------------------
// Client jar integrity (pinned release hash, written by build.sh)
// ---------------------------------------------------------------------------

let pinnedJarHashes: Set<string> | null | undefined;
let pinnedJarHashAt = 0;

/**
 * The sha256 of the official client jar(s), or null when no pin file exists
 * (dev). Read from server/modules/client-jar.sha256 (written by build.sh
 * right after obfuscation) with a 5s cache, so a redeploy takes effect
 * without a server restart in either direction. Supports multiple hashes (one per line).
 */
async function pinnedClientHashes(): Promise<Set<string> | null> {
  if (Date.now() - pinnedJarHashAt < 5_000) return pinnedJarHashes ?? null;
  pinnedJarHashAt = Date.now();
  try {
    const txt = await Deno.readTextFile(new URL("../modules/client-jar.sha256", import.meta.url));
    const lines = txt.split(/\r?\n/)
      .map((l) => l.trim().toLowerCase())
      .filter((l) => l.length === 64 && !l.startsWith("#"));
    pinnedJarHashes = lines.length > 0 ? new Set(lines) : null;
  } catch {
    pinnedJarHashes = null;
  }
  return pinnedJarHashes;
}

async function requireOfficialJar(jarHash: string | undefined): Promise<void> {
  const pinned = await pinnedClientHashes();
  if (!pinned || pinned.size === 0) return; // no pin file — check off (dev)
  if (!jarHash || !pinned.has(jarHash.toLowerCase())) {
    throw new ApiError(403, "TAMPERED", "client jar integrity check failed");
  }
}

// ---------------------------------------------------------------------------
// Rate limiting (in-memory per IP)
// ---------------------------------------------------------------------------

const loginHits = new Map<string, number[]>();
function checkRate(ip: string): void {
  const now = Date.now();
  const windowMs = config.rateLimit.windowSeconds * 1000;
  const hits = (loginHits.get(ip) ?? []).filter((t) => now - t < windowMs);
  if (hits.length >= config.rateLimit.loginPerWindow) {
    throw new ApiError(429, "RATE_LIMITED", "too many attempts, try again later");
  }
  loginHits.set(ip, hits);
}

/** Records a FAILED login attempt only — successes never lock anyone out. */
function recordFailure(ip: string): void {
  const now = Date.now();
  const windowMs = config.rateLimit.windowSeconds * 1000;
  const hits = (loginHits.get(ip) ?? []).filter((t) => now - t < windowMs);
  hits.push(now);
  loginHits.set(ip, hits);
}

// ---------------------------------------------------------------------------
// Auth
// ---------------------------------------------------------------------------

interface LoginBody {
  username?: string;
  password?: string;
  key?: string;
  hwid: string;
  clientVersion?: string;
  jarHash?: string;
}

export async function handleLogin(req: Request): Promise<Response> {
  const ip = clientIp(req);
  checkRate(ip);

  const body = await readJson<LoginBody>(req);
  const username = (body.username ?? "").trim().toLowerCase();
  const password = body.password ?? "";
  const hwid = (body.hwid ?? "").trim();
  if (!username || !password || !hwid) {
    throw new ApiError(400, "BAD_REQUEST", "username, password and hwid required");
  }
  if (hwid.length < 16 || hwid.length > 256) throw new ApiError(400, "BAD_HWID", "invalid hwid");

  // jar integrity first — patched jars never even reach the credential check
  await requireOfficialJar(body.jarHash);

  const hwidHash = db.hashHwid(hwid);
  const account = await db.getAccount(username);
  // identical error for unknown user and wrong password — no account oracle
  if (!account || !(await verifyPassword(password, account.passwordHash))) {
    recordFailure(ip);
    throw new ApiError(401, "INVALID_CREDENTIALS", "invalid username or password");
  }
  if (account.banned) {
    recordFailure(ip);
    throw new ApiError(403, "BANNED", `banned: ${account.banReason ?? "no reason"}`);
  }

  const key = await db.getKeyById(account.keyId);
  if (!key || key.status === "REVOKED") {
    recordFailure(ip);
    throw new ApiError(401, "REVOKED", "key revoked");
  }
  if (key.expiresAt && key.expiresAt < Date.now()) {
    recordFailure(ip);
    const expiredOn = new Date(key.expiresAt).toISOString().slice(0, 10);
    throw new ApiError(401, "EXPIRED",
      `license expired on ${expiredOn} — grab a new key and run /renew in the discord`);
  }

  const payload = await bindAndIssue(account, key, hwidHash, ip);
  console.log(`[auth] login ok  user=${account.username} hwid=${hwidHash.slice(0, 12)}… ip=${ip}`);
  return json(req, 200, payload);
}

/**
 * HWID ⇄ account binding + single-session enforcement + session issuance.
 * Shared by the terminal login and the Discord /login flow. Returns the
 * signed session payload the client consumes byte-for-byte.
 */
async function bindAndIssue(
  account: db.Account, key: db.LicenseKey, hwidHash: string, ip: string,
): Promise<Record<string, unknown>> {
  const now = Date.now();
  const hwidUser = await db.getUser(hwidHash);
  const accountUser = await db.findUserByAccount(account.username);

  // Conflicts without an admin-approved reset:
  //   machine already on another account -> HWID_BOUND
  //   account already on another machine -> HWID_MISMATCH
  if (hwidUser && hwidUser.accountId !== account.username && !hwidUser.hwidReset) {
    throw new ApiError(401, "HWID_BOUND", "this machine is bound to a different account");
  }
  if (accountUser && accountUser.hwidHash !== hwidHash && !accountUser.hwidReset) {
    throw new ApiError(401, "HWID_MISMATCH", "hwid mismatch — ask admin to reset your hwid");
  }

  // A reset (on either side) frees the conflicting binding entirely.
  if (hwidUser && hwidUser.accountId !== account.username) {
    await db.deleteUser(hwidHash);
    await db.revokeSessionsForUser(hwidHash);
  }
  if (accountUser && accountUser.hwidHash !== hwidHash) {
    await db.deleteUser(accountUser.hwidHash);
    await db.revokeSessionsForUser(accountUser.hwidHash);
  }

  // ensure the binding exists
  const existing = await db.getUser(hwidHash);
  if (!existing) {
    const user: db.User = {
      hwidHash,
      accountId: account.username,
      createdAt: now,
      lastLoginAt: now,
      lastIp: ip,
      hwidReset: false,
      resetRequestedAt: 0,
      loginCount: 1,
    };
    await db.putUser(user);
    key.status = "BOUND";
    await db.putKey(key);
  }

  // single session enforcement
  if (config.auth.singleSession) {
    await db.revokeSessionsForUser(hwidHash);
  }

  const token = randomToken();
  const expiresAt = now + config.auth.sessionHours * 3600_000;
  await db.putSession({
    tokenHash: db.hashToken(token),
    userKey: hwidHash,
    accountId: account.username,
    createdAt: now,
    expiresAt,
    lastSeenAt: now,
    ip,
  });

  const lastUser = await db.getUser(hwidHash);
  if (lastUser) {
    lastUser.lastLoginAt = now;
    lastUser.lastIp = ip;
    lastUser.loginCount = (lastUser.loginCount ?? 0) + 1;
    await db.putUser(lastUser);
  }

  // Per-session module decryption key: the server derives it from its own
  // master secret and ships it inside the signed payload. The client never
  // holds any long-lived key material (no master key in the jar anymore).
  const moduleKey = b64(await deriveSessionModuleKey(config.moduleMasterKey, token, hwidHash));

  const payload = {
    token,
    hwidHash,
    keyId: key.id,
    plan: key.plan,
    expiresAt,
    issuedAt: now,
    heartbeatSeconds: config.auth.heartbeatSeconds,
    offlineGraceHours: config.auth.offlineGraceHours,
    moduleKey,
    publicKey: config.ed25519.publicKey,
  };
  // Signature over a canonical string both sides rebuild byte-for-byte
  // (JSON key order is not stable across implementations).
  const canonical = [
    payload.token, payload.hwidHash, payload.keyId, payload.plan,
    String(payload.expiresAt), String(payload.issuedAt),
    String(payload.heartbeatSeconds), String(payload.offlineGraceHours),
    payload.moduleKey,
    payload.publicKey,
  ].join("\n");
  const signature = await signEd25519(config.ed25519.privateKey, te.encode(canonical));
  return { ...payload, signature };
}

// ---------------------------------------------------------------------------
// Discord /login — passwordless HWID authorization
// ---------------------------------------------------------------------------

interface PendingLaunch {
  payload: Record<string, unknown>;
  expiresAt: number;
}

// hwidHash -> signed session payload waiting for the client to claim it
const pendingLaunches = new Map<string, PendingLaunch>();
const PENDING_WINDOW_MS = 10 * 60_000; // a /login permit is valid for 10 minutes

/**
 * Called by the Discord bot after the user submits their HWID. Binds the
 * machine to the Discord-linked account (same rules as terminal login) and
 * queues a session for the client to collect.
 */
export async function handleDiscordAuthorize(req: Request): Promise<Response> {
  requireAdmin(req);
  const ip = clientIp(req);
  const body = await readJson<{ hwid?: string; discordUserId?: string }>(req);
  const hwid = (body.hwid ?? "").trim();
  const discordUserId = (body.discordUserId ?? "").trim();
  if (!hwid || !discordUserId) {
    throw new ApiError(400, "BAD_REQUEST", "hwid and discordUserId required");
  }
  if (hwid.length < 16 || hwid.length > 256) throw new ApiError(400, "BAD_HWID", "invalid hwid");

  const account = await db.findAccountByDiscordId(discordUserId);
  if (!account) {
    throw new ApiError(404, "ACCOUNT_NOT_LINKED", "no account linked to this discord user — run /register first");
  }
  if (account.banned) throw new ApiError(403, "BANNED", `banned: ${account.banReason ?? "no reason"}`);
  const key = await db.getKeyById(account.keyId);
  if (!key || key.status === "REVOKED") throw new ApiError(401, "REVOKED", "key revoked");
  if (key.expiresAt && key.expiresAt < Date.now()) throw new ApiError(401, "EXPIRED", "key expired");

  const hwidHash = db.hashHwid(hwid);
  const payload = await bindAndIssue(account, key, hwidHash, ip);
  pendingLaunches.set(hwidHash, { payload, expiresAt: Date.now() + PENDING_WINDOW_MS });

  console.log(`[auth] discord authorize  user=${account.username} hwid=${hwidHash.slice(0, 12)}…`);
  return json(req, 200, { ok: true, hwidHash });
}

/**
 * One-shot claim of a Discord-authorized launch. The client polls this while
 * waiting on its login window. Returns the same signed session payload as
 * /api/auth/login so the client can't tell the difference.
 *
 * No credential rate limit here: permits are only created by the admin-gated
 * authorize endpoint, are keyed by hwidHash and consumed one-shot, so a poll
 * flood can never mint a session.
 */
export async function handlePending(req: Request): Promise<Response> {
  const url = new URL(req.url);
  const hwid = (url.searchParams.get("hwid") ?? "").trim();
  if (!hwid) throw new ApiError(400, "BAD_REQUEST", "hwid required");
  await requireOfficialJar(url.searchParams.get("jar") ?? undefined);
  const hwidHash = db.hashHwid(hwid);

  const entry = pendingLaunches.get(hwidHash);
  if (!entry) throw new ApiError(404, "PENDING_NONE", "no pending launch for this machine");
  pendingLaunches.delete(hwidHash); // one-shot
  if (entry.expiresAt < Date.now()) {
    throw new ApiError(404, "PENDING_NONE", "pending launch expired — run /login again");
  }
  console.log(`[auth] pending claimed  hwid=${hwidHash.slice(0, 12)}…`);
  return json(req, 200, entry.payload);
}

/** Purge expired pending launches (called with the session cleanup interval). */
export function purgePendingLaunches(): void {
  const now = Date.now();
  for (const [hwidHash, entry] of pendingLaunches) {
    if (entry.expiresAt < now) pendingLaunches.delete(hwidHash);
  }
}

/**
 * Self-serve renewal: a user whose key expired buys a new key and runs
 * /renew in the discord. The bot calls this (admin-gated) with the discord
 * user id; the new key must be UNCLAIMED and unexpired. The account keeps
 * its username, password, discord link and HWID binding — no admin involved,
 * no re-register dance. Old sessions die so the client re-authenticates.
 */
export async function handleDiscordRenew(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{ discordUserId?: string; key?: string }>(req);
  const discordUserId = (body.discordUserId ?? "").trim();
  const rawKey = (body.key ?? "").trim().toUpperCase();
  if (!discordUserId || !rawKey) {
    throw new ApiError(400, "BAD_REQUEST", "discordUserId and key required");
  }
  const account = await db.findAccountByDiscordId(discordUserId);
  if (!account) {
    throw new ApiError(404, "ACCOUNT_NOT_LINKED", "no account linked to this discord user — run /register first");
  }
  const newKey = await db.getKeyByHash(db.hashToken(rawKey));
  if (!newKey) throw new ApiError(404, "INVALID_KEY", "invalid key");
  if (newKey.status === "REVOKED") throw new ApiError(400, "REVOKED", "key revoked");
  if (newKey.expiresAt && newKey.expiresAt < Date.now()) {
    throw new ApiError(400, "EXPIRED", "that key is already expired");
  }
  if (newKey.status !== "UNCLAIMED") throw new ApiError(409, "KEY_CLAIMED", "key already claimed");

  const oldKey = await db.getKeyById(account.keyId);
  account.keyId = newKey.id;
  await db.putAccount(account);
  newKey.status = "CLAIMED";
  newKey.claimedAt = Date.now();
  newKey.discordUserId = account.discordUserId;
  newKey.discordTag = account.discordTag;
  await db.putKey(newKey);
  if (oldKey && oldKey.status !== "REVOKED") {
    oldKey.status = "UNCLAIMED";
    oldKey.claimedAt = null;
    oldKey.discordUserId = null;
    oldKey.discordTag = null;
    await db.putKey(oldKey);
  }
  await db.revokeSessionsForAccount(account.username);
  console.log(`[auth] renewed  user=${account.username} key=${newKey.masked}`);
  return json(req, 200, {
    ok: true,
    username: account.username,
    plan: newKey.plan,
    expiresAt: newKey.expiresAt,
  });
}

export async function handleHeartbeat(req: Request): Promise<Response> {
  const token = bearer(req);
  if (!token) throw new ApiError(401, "NO_TOKEN", "missing bearer token");

  const session = await db.getSession(db.hashToken(token));
  if (!session) throw new ApiError(401, "INVALID_TOKEN", "no such session");

  const now = Date.now();
  if (session.expiresAt < now) {
    await db.deleteSession(session.tokenHash);
    throw new ApiError(401, "EXPIRED", "session expired");
  }

  const user = await db.getUser(session.userKey);
  if (!user) throw new ApiError(401, "INVALID_TOKEN", "user gone");
  if (user.hwidReset) {
    await db.deleteSession(session.tokenHash);
    throw new ApiError(401, "RESET", "hwid reset requested — re-authenticate");
  }

  const account = await db.getAccount(session.accountId);
  if (!account) {
    await db.deleteSession(session.tokenHash);
    throw new ApiError(401, "INVALID_TOKEN", "account gone");
  }
  if (account.banned) {
    await db.deleteSession(session.tokenHash);
    throw new ApiError(401, "BANNED", `banned: ${account.banReason ?? "no reason"}`);
  }

  const key = await db.getKeyById(account.keyId);
  if (!key || key.status === "REVOKED") {
    await db.deleteSession(session.tokenHash);
    throw new ApiError(401, "REVOKED", "key revoked");
  }
  if (key.expiresAt && key.expiresAt < now) {
    await db.deleteSession(session.tokenHash);
    throw new ApiError(401, "EXPIRED", "key expired");
  }

  session.expiresAt = now + config.auth.sessionHours * 3600_000;
  session.lastSeenAt = now;

  // Track the IPs a token is used from. Token sharing across machines/VPNs
  // shows up here as many distinct IPs — review-only, no auto-kill (legit
  // users roam between ISPs/VPNs), but logged loudly for the admin.
  const ip = clientIp(req);
  const lastIps = session.lastIps ?? [session.ip];
  if (!lastIps.includes(ip)) {
    lastIps.push(ip);
    if (lastIps.length > 8) lastIps.shift();
    console.warn(
      `[auth] session ip change  user=${session.accountId} from=${session.ip} to=${ip} ips=${lastIps.join(",")}`,
    );
  }
  session.ip = ip;
  session.lastIps = lastIps;
  await db.putSession(session);

  const expiresAt = session.expiresAt;
  const issuedAt = Date.now();
  const heartbeatSeconds = config.auth.heartbeatSeconds;
  const publicKey = config.ed25519.publicKey;
  // Signed like the login payload so the client can tell a real server's
  // heartbeat from a forged one (defense in depth on top of TLS pinning).
  const canonical = [
    String(expiresAt), String(heartbeatSeconds), String(issuedAt), publicKey,
  ].join("\n");
  const signature = await signEd25519(config.ed25519.privateKey, te.encode(canonical));
  return json(req, 200, { ok: true, expiresAt, heartbeatSeconds, issuedAt, publicKey, signature });
}

export async function handleLogout(req: Request): Promise<Response> {
  const token = bearer(req);
  if (token) await db.deleteSession(db.hashToken(token));
  return json(req, 200, { ok: true });
}

// ---------------------------------------------------------------------------
// Modules
// ---------------------------------------------------------------------------

async function sessionFromToken(token: string | null): Promise<db.Session> {
  if (!token) throw new ApiError(401, "NO_TOKEN", "missing bearer token");
  const session = await db.getSession(db.hashToken(token));
  if (!session || session.expiresAt < Date.now()) {
    throw new ApiError(401, "INVALID_TOKEN", "no valid session");
  }
  const account = await db.getAccount(session.accountId);
  if (account?.banned) throw new ApiError(403, "BANNED", "banned");
  return session;
}

export async function handleManifest(req: Request): Promise<Response> {
  const session = await sessionFromToken(bearer(req));
  const manifest = await buildManifest(
    (data) => signEd25519(config.ed25519.privateKey, data),
    session.accountId,
  );
  console.log(`[modules] manifest -> ${session.accountId}`);
  return json(req, 200, manifest);
}

export async function handleModuleDownload(req: Request, id: string): Promise<Response> {
  const token = bearer(req);
  const session = await sessionFromToken(token);
  const blob = await encryptJarForSession(
    id,
    token!,
    session.userKey,
    session.accountId,
    config.moduleMasterKey,
  );
  if (!blob) throw new ApiError(404, "NO_MODULE", "unknown module");
  return json(req, 200, blob);
}

// ---------------------------------------------------------------------------
// Shared configs (session-gated for the client, admin-gated for the bot)
// ---------------------------------------------------------------------------

const CFG_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no ambiguous chars
const CFG_MAX_BYTES = 256 * 1024;

function sanitizeConfigName(name: string): string {
  return (name ?? "").replace(/[^a-zA-Z0-9_-]/g, "").slice(0, 32);
}

function generateShareCode(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  const chars = [...bytes].map((b) => CFG_CODE_ALPHABET[b % CFG_CODE_ALPHABET.length]).join("");
  return `CFG-${chars.match(/.{1,4}/g)!.join("-")}`;
}

function validateConfigContent(content: string): void {
  if (!content || !content.trim()) throw new ApiError(400, "BAD_CONTENT", "config content required");
  if (content.length > CFG_MAX_BYTES) throw new ApiError(400, "TOO_BIG", "config too large (max 256KB)");
  try {
    JSON.parse(content);
  } catch {
    throw new ApiError(400, "BAD_JSON", "config is not valid json");
  }
}

async function upsertConfig(accountId: string, name: string, content: string): Promise<string> {
  const existing = await db.getConfig(accountId, name);
  const shareCode = existing?.shareCode ?? generateShareCode();
  await db.putConfig({
    accountId, name, content, shareCode, updatedAt: Date.now(),
  });
  return shareCode;
}

export async function handleConfigUpload(req: Request): Promise<Response> {
  const session = await sessionFromToken(bearer(req));
  const ip = clientIp(req);
  checkRate(ip);
  const body = await readJson<{ name?: string; content?: string }>(req);
  const name = sanitizeConfigName(body.name ?? "");
  if (!name) throw new ApiError(400, "BAD_NAME", "config name: a-z 0-9 _ - only");
  validateConfigContent(body.content ?? "");
  const shareCode = await upsertConfig(session.accountId, name, body.content!);
  console.log(`[configs] upload  user=${session.accountId} name=${name} code=${shareCode}`);
  return json(req, 200, { ok: true, name, shareCode });
}

export async function handleConfigList(req: Request): Promise<Response> {
  const session = await sessionFromToken(bearer(req));
  const configs = await db.listConfigs(session.accountId);
  return json(req, 200, {
    configs: configs.map((c) => ({ name: c.name, shareCode: c.shareCode, updatedAt: c.updatedAt })),
  });
}

export async function handleConfigImport(req: Request, code: string): Promise<Response> {
  await sessionFromToken(bearer(req));
  const c = await db.getConfigByCode(code.toUpperCase());
  if (!c) throw new ApiError(404, "NO_CONFIG", "no config with that code");
  return json(req, 200, { name: c.name, content: c.content });
}

export async function handleConfigDelete(req: Request): Promise<Response> {
  const session = await sessionFromToken(bearer(req));
  const body = await readJson<{ name?: string }>(req);
  const name = sanitizeConfigName(body.name ?? "");
  if (!name) throw new ApiError(400, "BAD_NAME", "config name required");
  await db.deleteConfig(session.accountId, name);
  return json(req, 200, { ok: true });
}

// --- bot-facing (admin token) ---

export async function handleAdminConfigUpload(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{ discordUserId?: string; name?: string; content?: string }>(req);
  const account = await db.findAccountByDiscordId((body.discordUserId ?? "").trim());
  if (!account) throw new ApiError(404, "ACCOUNT_NOT_LINKED", "no account linked to this discord user — run /register first");
  const name = sanitizeConfigName(body.name ?? "");
  if (!name) throw new ApiError(400, "BAD_NAME", "config name: a-z 0-9 _ - only");
  validateConfigContent(body.content ?? "");
  const shareCode = await upsertConfig(account.username, name, body.content!);
  console.log(`[configs] bot upload user=${account.username} name=${name} code=${shareCode}`);
  return json(req, 200, { ok: true, name, shareCode });
}

export async function handleAdminConfigList(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{ discordUserId?: string }>(req);
  const account = await db.findAccountByDiscordId((body.discordUserId ?? "").trim());
  if (!account) throw new ApiError(404, "ACCOUNT_NOT_LINKED", "no account linked to this discord user — run /register first");
  const configs = await db.listConfigs(account.username);
  return json(req, 200, {
    configs: configs.map((c) => ({ name: c.name, shareCode: c.shareCode, updatedAt: c.updatedAt })),
  });
}

export async function handleAdminConfigFetch(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{ code?: string }>(req);
  const c = await db.getConfigByCode((body.code ?? "").trim().toUpperCase());
  if (!c) throw new ApiError(404, "NO_CONFIG", "no config with that code");
  return json(req, 200, { name: c.name, content: c.content });
}

export async function handleAdminConfigDelete(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{ discordUserId?: string; name?: string }>(req);
  const account = await db.findAccountByDiscordId((body.discordUserId ?? "").trim());
  if (!account) throw new ApiError(404, "ACCOUNT_NOT_LINKED", "no account linked to this discord user — run /register first");
  const name = sanitizeConfigName(body.name ?? "");
  if (!name) throw new ApiError(400, "BAD_NAME", "config name required");
  await db.deleteConfig(account.username, name);
  return json(req, 200, { ok: true });
}

// ---------------------------------------------------------------------------
// Admin
// ---------------------------------------------------------------------------

function requireAdmin(req: Request): void {
  const token = bearer(req);
  if (!token || token !== config.adminToken) {
    throw new ApiError(401, "UNAUTHORIZED", "bad admin token");
  }
}

const KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no ambiguous chars

function generateRawKey(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  const chars = [...bytes].map((b) => KEY_ALPHABET[b % KEY_ALPHABET.length]).join("");
  const groups = chars.match(/.{1,4}/g)!;
  return `RESPECT-${groups.join("-")}`;
}

export async function adminCreateKeys(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{ plan?: string; durationDays?: number; count?: number }>(req);
  const plan = (body.plan ?? "Standard").slice(0, 64);
  const durationDays = Math.max(1, Math.min(3650, Math.floor(body.durationDays ?? 30)));
  const count = Math.max(1, Math.min(25, Math.floor(body.count ?? 1)));

  const created = [];
  for (let i = 0; i < count; i++) {
    const raw = generateRawKey();
    const key: db.LicenseKey = {
      id: db.newId(),
      keyHash: db.hashToken(raw),
      masked: db.maskKey(raw),
      plan,
      durationDays,
      createdAt: Date.now(),
      expiresAt: Date.now() + durationDays * 86400_000,
      createdBy: "panel",
      status: "UNCLAIMED",
      discordUserId: null,
      discordTag: null,
      claimedAt: null,
    };
    await db.putKey(key);
    created.push({ key: raw, plan, durationDays, expiresAt: key.expiresAt });
  }
  console.log(`[admin] created ${count} key(s)`);
  return json(req, 201, { created });
}

export async function adminListKeys(_req: Request): Promise<Response> {
  const keys = await db.listKeys();
  return json(_req, 200, {
    keys: keys.map((k) => ({
      id: k.id,
      keyHash: k.keyHash,
      masked: k.masked,
      plan: k.plan,
      status: k.status,
      createdAt: k.createdAt,
      expiresAt: k.expiresAt,
      createdBy: k.createdBy,
      discordTag: k.discordTag,
    })),
  });
}

export async function adminKeyAction(req: Request, keyHash: string, action: string): Promise<Response> {
  requireAdmin(req);
  const key = await db.getKeyByHash(keyHash);
  if (!key) throw new ApiError(404, "NOT_FOUND", "no such key");
  if (action === "revoke") {
    key.status = "REVOKED";
    await db.putKey(key);
    // revoking kills the license and frees the machine for a new key
    for (const acc of await db.listAccounts()) {
      if (acc.keyId === key.id) {
        await db.revokeSessionsForAccount(acc.username);
        const u = await db.findUserByAccount(acc.username);
        if (u) {
          await db.deleteUser(u.hwidHash);
        }
      }
    }
  } else if (action === "restore") {
    key.status = key.discordUserId ? "CLAIMED" : "UNCLAIMED";
    await db.putKey(key);
  } else if (action === "extend") {
    const body = await readJson<{ days: number }>(req);
    key.expiresAt = (key.expiresAt ?? Date.now()) + Math.floor(body.days ?? 30) * 86400_000;
    await db.putKey(key);
  } else {
    throw new ApiError(400, "BAD_ACTION", "unknown action");
  }
  return json(req, 200, { ok: true });
}

export async function adminListUsers(_req: Request): Promise<Response> {
  const users = await db.listUsers();
  const accounts = await db.listAccounts();
  const keys = await db.listKeys();
  const keyById = new Map(keys.map((k) => [k.id, k]));
  const accByName = new Map(accounts.map((a) => [a.username, a]));
  return json(_req, 200, {
    users: users.map((u) => {
      const acc = accByName.get(u.accountId);
      const key = acc ? keyById.get(acc.keyId) : undefined;
      return {
        hwidHash: u.hwidHash,
        username: u.accountId,
        keyMasked: key?.masked ?? "?",
        plan: key?.plan ?? "?",
        discordTag: acc?.discordTag ?? null,
        banned: acc?.banned ?? false,
        banReason: acc?.banReason ?? null,
        hwidReset: u.hwidReset,
        lastLoginAt: u.lastLoginAt,
        lastIp: u.lastIp,
        loginCount: u.loginCount,
        createdAt: u.createdAt,
      };
    }),
  });
}

export async function adminUserAction(req: Request, hwidHash: string, action: string): Promise<Response> {
  requireAdmin(req);
  const user = await db.getUser(hwidHash);
  if (!user) throw new ApiError(404, "NOT_FOUND", "no such user");
  if (action === "reset-hwid") {
    user.hwidReset = true;
    user.resetRequestedAt = Date.now();
    await db.putUser(user);
    await db.revokeSessionsForUser(hwidHash);
  } else if (action === "unbind") {
    // frees the machine entirely — next login with any account rebinds
    await db.deleteUser(hwidHash);
    await db.revokeSessionsForUser(hwidHash);
  } else if (action === "ban") {
    const body = await readJson<{ reason?: string }>(req);
    const acc = await db.getAccount(user.accountId);
    if (acc) {
      acc.banned = true;
      acc.banReason = body.reason ?? null;
      await db.putAccount(acc);
    }
    await db.revokeSessionsForUser(hwidHash);
  } else if (action === "unban") {
    const acc = await db.getAccount(user.accountId);
    if (acc) {
      acc.banned = false;
      acc.banReason = null;
      await db.putAccount(acc);
    }
  } else {
    throw new ApiError(400, "BAD_ACTION", "unknown action");
  }
  return json(req, 200, { ok: true });
}

/**
 * Creates an account directly (admin panel / manual sales) — the same thing
 * the Discord /register flow does. The key must be UNCLAIMED.
 */
/** Key lookup by raw key (used by the discord bot's /register). */
export async function adminLookupKey(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{ key: string }>(req);
  const raw = (body.key ?? "").trim().toUpperCase();
  const key = await db.getKeyByHash(db.hashToken(raw));
  if (!key) throw new ApiError(404, "INVALID_KEY", "invalid key");
  return json(req, 200, {
    keyHash: key.keyHash,
    masked: key.masked,
    plan: key.plan,
    status: key.status,
    expiresAt: key.expiresAt,
    discordTag: key.discordTag,
  });
}

export async function adminGetAccount(req: Request, username: string): Promise<Response> {
  requireAdmin(req);
  const acc = await db.getAccount(username.toLowerCase());
  if (!acc) throw new ApiError(404, "NOT_FOUND", "no such account");
  const key = await db.getKeyById(acc.keyId);
  const u = await db.findUserByAccount(acc.username);
  return json(req, 200, {
    username: acc.username,
    banned: acc.banned,
    banReason: acc.banReason,
    discordTag: acc.discordTag,
    createdAt: acc.createdAt,
    keyMasked: key?.masked ?? null,
    plan: key?.plan ?? null,
    keyStatus: key?.status ?? null,
    expiresAt: key?.expiresAt ?? null,
    user: u
      ? {
          hwidHash: u.hwidHash,
          lastLoginAt: u.lastLoginAt,
          lastIp: u.lastIp,
          loginCount: u.loginCount,
          hwidReset: u.hwidReset,
        }
      : null,
  });
}

export async function adminAccountAction(req: Request, username: string, action: string): Promise<Response> {
  requireAdmin(req);
  const acc = await db.getAccount(username.toLowerCase());
  if (!acc) throw new ApiError(404, "NOT_FOUND", "no such account");
  const u = await db.findUserByAccount(acc.username);
  if (action === "reset-hwid") {
    if (!u) throw new ApiError(404, "NOT_BOUND", "account has no bound machine yet");
    u.hwidReset = true;
    u.resetRequestedAt = Date.now();
    await db.putUser(u);
    await db.revokeSessionsForUser(u.hwidHash);
  } else if (action === "ban") {
    const body = await readJson<{ reason?: string }>(req);
    acc.banned = true;
    acc.banReason = body.reason ?? null;
    await db.putAccount(acc);
    await db.revokeSessionsForAccount(acc.username);
  } else if (action === "unban") {
    acc.banned = false;
    acc.banReason = null;
    await db.putAccount(acc);
  } else if (action === "rekey") {
    // swap the license on an existing account — keeps username, discord link
    // and hwid binding; the new key must be unclaimed and unexpired
    const body = await readJson<{ key?: string }>(req);
    const rawKey = (body.key ?? "").trim().toUpperCase();
    const newKey = await db.getKeyByHash(db.hashToken(rawKey));
    if (!newKey) throw new ApiError(404, "INVALID_KEY", "invalid key");
    if (newKey.status === "REVOKED") throw new ApiError(400, "REVOKED", "key revoked");
    if (newKey.expiresAt && newKey.expiresAt < Date.now()) throw new ApiError(400, "EXPIRED", "key expired");
    if (newKey.status !== "UNCLAIMED") throw new ApiError(409, "KEY_CLAIMED", "key already claimed");
    const oldKey = await db.getKeyById(acc.keyId);
    acc.keyId = newKey.id;
    await db.putAccount(acc);
    newKey.status = "CLAIMED";
    newKey.claimedAt = Date.now();
    newKey.discordUserId = acc.discordUserId;
    newKey.discordTag = acc.discordTag;
    await db.putKey(newKey);
    if (oldKey && oldKey.status !== "REVOKED") {
      oldKey.status = "UNCLAIMED";
      oldKey.claimedAt = null;
      oldKey.discordUserId = null;
      oldKey.discordTag = null;
      await db.putKey(oldKey);
    }
    await db.revokeSessionsForAccount(acc.username);
    console.log(`[admin] account rekeyed: ${acc.username} -> ${newKey.masked}`);
  } else {
    throw new ApiError(400, "BAD_ACTION", "unknown action");
  }
  return json(req, 200, { ok: true });
}
export async function adminCreateAccount(req: Request): Promise<Response> {
  requireAdmin(req);
  const body = await readJson<{
    username: string; password: string; key: string;
    discordUserId?: string; discordTag?: string;
  }>(req);
  const username = (body.username ?? "").trim().toLowerCase();
  const password = body.password ?? "";
  const rawKey = (body.key ?? "").trim().toUpperCase();
  const discordUserId = (body.discordUserId ?? "").trim().slice(0, 64) || null;
  const discordTag = (body.discordTag ?? "").trim().slice(0, 64) || null;
  if (!/^[a-z0-9_]{3,16}$/.test(username)) {
    throw new ApiError(400, "BAD_USERNAME", "username: 3-16 chars, a-z 0-9 _");
  }
  if (password.length < 8) throw new ApiError(400, "BAD_PASSWORD", "password must be 8+ chars");
  if (await db.getAccount(username)) throw new ApiError(409, "TAKEN", "username taken");
  if (discordUserId && await db.findAccountByDiscordId(discordUserId)) {
    throw new ApiError(409, "DISCORD_LINKED", "this discord user already has an account");
  }
  const key = await db.getKeyByHash(db.hashToken(rawKey));
  if (!key) throw new ApiError(404, "INVALID_KEY", "invalid key");
  if (key.status === "REVOKED") throw new ApiError(400, "REVOKED", "key revoked");
  if (key.expiresAt && key.expiresAt < Date.now()) throw new ApiError(400, "EXPIRED", "key expired");
  if (key.status !== "UNCLAIMED") throw new ApiError(409, "CLAIMED", "key already claimed");

  const account: db.Account = {
    username,
    passwordHash: await hashPassword(password),
    discordUserId,
    discordTag,
    keyId: key.id,
    createdAt: Date.now(),
    banned: false,
    banReason: null,
  };
  await db.putAccount(account);
  key.status = "CLAIMED";
  key.claimedAt = Date.now();
  key.discordUserId = discordUserId;
  key.discordTag = discordTag;
  await db.putKey(key);
  console.log(`[admin] account created: ${username} (discord: ${discordTag ?? "none"})`);
  return json(req, 201, { ok: true, username });
}

export async function adminPanel(_req: Request): Promise<Response> {
  return new Response(ADMIN_HTML, {
    headers: { "content-type": "text/html; charset=utf-8" },
  });
}

export async function adminReloadModules(req: Request): Promise<Response> {
  requireAdmin(req);
  reloadModules();
  await buildManifest((data) => signEd25519(config.ed25519.privateKey, data));
  return json(req, 200, { ok: true, modules: (await loadModules()).length });
}

const ADMIN_HTML = `<!doctype html>
<html><head><meta charset="utf-8"><title>Respect — Admin</title>
<style>
body{background:#0d0d12;color:#e8e8f0;font:14px ui-monospace,monospace;margin:0}
header{padding:14px 20px;background:#12121a;border-bottom:1px solid #23232e}
h1{font-size:15px;margin:0;color:#ff3b3b}
input,select,button{background:#17171f;color:#e8e8f0;border:1px solid #2c2c3a;padding:7px 10px;border-radius:6px;font:inherit}
button{cursor:pointer}button:hover{border-color:#ff3b3b}
section{margin:20px}table{width:100%;border-collapse:collapse;margin-top:10px}
td,th{padding:7px 10px;border-bottom:1px solid #1c1c26;text-align:left;font-size:13px}
th{color:#888}
.badge{padding:2px 8px;border-radius:10px;font-size:11px}
.UNCLAIMED{background:#233049;color:#9db8e8}.CLAIMED{background:#2a3523;color:#b8e89d}
.BOUND{background:#233b2a;color:#8de8a9}.REVOKED{background:#3b2323;color:#e88d8d}
.banned{color:#ff5b5b}.ok{color:#8de8a9}
.tok{width:340px}
</style></head><body>
<header><h1>RESPECT AUTH ADMIN</h1></header>
<section>
  <b>Admin token</b> <input class="tok" id="tok" type="password" placeholder="paste admin token">
  <button id="btnConnect" onclick="connectTok()">connect</button>
  <span id="status"></span>
</section>
<section>
  <h2>Create keys</h2>
  <input id="plan" value="Standard" placeholder="plan">
  <input id="days" type="number" value="30" placeholder="days">
  <input id="count" type="number" value="1" placeholder="count">
  <button onclick="createKeys()">generate</button>
  <pre id="newkeys" style="background:#101018;padding:10px;border-radius:6px;display:none"></pre>
</section>
<section>
  <h2>Create account (username + password)</h2>
  <input id="auser" placeholder="username">
  <input id="apass" type="password" placeholder="password">
  <input id="akey" placeholder="license key">
  <button onclick="createAccount()">create</button>
</section>
<section><h2>Keys</h2><table id="keys"><tr><th>key</th><th>plan</th><th>status</th><th>discord</th><th>expires</th><th></th></tr></table></section>
<section><h2>Users</h2><table id="users"><tr><th>hwid</th><th>key</th><th>plan</th><th>discord</th><th>last login</th><th>ip</th><th></th></tr></table></section>
<script>
let tok = "";
function esc(s){return (s??"").toString().replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;","\"":"&quot;","'":"&#39;"}[c]))}
function connectTok(){
  tok = (document.getElementById('tok').value || "").trim();
  if (!tok) { document.getElementById("status").textContent = "please enter token"; return; }
  localStorage.setItem("respect_admin_tok", tok);
  loadKeys();
}
document.getElementById('tok').addEventListener('keydown', e => { if (e.key === 'Enter') connectTok(); });
window.addEventListener('DOMContentLoaded', () => {
  const saved = localStorage.getItem("respect_admin_tok");
  if (saved) {
    document.getElementById("tok").value = saved;
    tok = saved;
    loadKeys();
  }
});
async function api(path,opts={}){const r=await fetch(path,{...opts,headers:{authorization:"Bearer "+tok,"content-type":"application/json",...(opts.headers||{})}});
if(r.status===401){document.getElementById("status").textContent="bad token";throw new Error("bad token")}return r.json()}
function t(ms){return ms?new Date(ms).toISOString().slice(0,16).replace("T"," "):"—"}
async function loadKeys(){document.getElementById("status").textContent="loading…";
try{const {keys}=await api("/api/admin/keys");const el=document.getElementById("keys");
el.innerHTML="<tr><th>key</th><th>plan</th><th>status</th><th>discord</th><th>expires</th><th></th></tr>"+keys.map(k=>
\`<tr><td>\${esc(k.masked)}</td><td>\${esc(k.plan)}</td><td><span class="badge \${esc(k.status)}">\${esc(k.status)}</span></td><td>\${esc(k.discordTag)||"—"}</td><td>\${t(k.expiresAt)}</td>
<td><button onclick="keyAct('\${esc(k.keyHash||"")}','revoke')">revoke</button></td></tr>\`).join("");
const {users}=await api("/api/admin/users");const uel=document.getElementById("users");
uel.innerHTML="<tr><th>hwid</th><th>key</th><th>plan</th><th>discord</th><th>last login</th><th>ip</th><th></th></tr>"+users.map(u=>
\`<tr class="\${u.banned?"banned":""}"><td title="\${esc(u.hwidHash)}">\${esc(u.hwidHash).slice(0,14)}…</td><td>\${esc(u.keyMasked)}</td><td>\${esc(u.plan)}</td><td>\${esc(u.discordTag)||"—"}</td><td>\${t(u.lastLoginAt)}</td><td>\${esc(u.lastIp)}</td>
<td><button onclick="userAct('\${esc(u.hwidHash)}','reset-hwid')">reset hwid</button>
<button onclick="userAct('\${esc(u.hwidHash)}','unbind')">unbind</button>
<button onclick="userAct('\${esc(u.hwidHash)}','\${u.banned?"unban":"ban"}')">\${u.banned?"unban":"ban"}</button></td></tr>\`).join("");
document.getElementById("status").textContent="ok"}catch(e){document.getElementById("status").textContent="error"}}
async function createKeys(){const plan=document.getElementById("plan").value,durationDays=+document.getElementById("days").value,count=+document.getElementById("count").value;
const {created}=await api("/api/admin/keys",{method:"POST",body:JSON.stringify({plan,durationDays,count})});
const p=document.getElementById("newkeys");p.style.display="block";p.textContent=created.map(c=>c.key+"  ("+c.plan+", "+c.durationDays+"d)").join("\\n");loadKeys()}
async function createAccount(){const username=document.getElementById("auser").value,password=document.getElementById("apass").value,key=document.getElementById("akey").value;
try{const r=await api("/api/admin/accounts",{method:"POST",body:JSON.stringify({username,password,key})});
document.getElementById("status").textContent="account "+r.username+" created"}catch(e){document.getElementById("status").textContent="failed"}}
async function keyAct(hash,action){await api("/api/admin/keys/"+hash+"/"+action,{method:"POST",body:"{}"});loadKeys()}
async function userAct(hwid,action){await api("/api/admin/users/"+hwid+"/"+action,{method:"POST",body:"{}"});loadKeys()}
</script></body></html>`;
