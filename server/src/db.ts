import { sha256B64, sha256Hex, b64 } from "./crypto.ts";

const kv = await Deno.openKv(new URL("../data/kv.db", import.meta.url).pathname);

// ---------------------------------------------------------------------------
// Types
// ---------------------------------------------------------------------------

export type KeyStatus = "UNCLAIMED" | "CLAIMED" | "BOUND" | "REVOKED";

export interface LicenseKey {
  id: string;            // internal id (sha256 of raw key)
  keyHash: string;       // sha256 hex of raw key
  masked: string;        // first group shown in listings (RESPECT-XXXX-...)
  plan: string;
  durationDays: number;
  createdAt: number;
  expiresAt: number | null; // null = never
  createdBy: string;     // "panel" | discord username
  status: KeyStatus;
  discordUserId: string | null;
  discordTag: string | null;
  claimedAt: number | null;
}

export interface Account {
  username: string;      // lowercase, unique — also the account id
  passwordHash: string;  // scrypt salt:hash
  discordUserId: string | null;
  discordTag: string | null;
  keyId: string;
  createdAt: number;
  banned: boolean;
  banReason: string | null;
}

export interface User {
  hwidHash: string;      // sha256 hex of client HWID
  accountId: string;     // username
  createdAt: number;
  lastLoginAt: number;
  lastIp: string;
  hwidReset: boolean;    // when set, next login rebinds HWID
  resetRequestedAt: number;
  loginCount: number;
}

export interface Session {
  tokenHash: string;     // sha256 hex of token
  userKey: string;       // hwidHash
  accountId: string;
  createdAt: number;
  expiresAt: number;
  lastSeenAt: number;
  ip: string;
}

// ---------------------------------------------------------------------------
// Keys
// ---------------------------------------------------------------------------

const KKEY = ["keys"];

export async function putKey(k: LicenseKey): Promise<void> {
  await kv.set([...KKEY, k.keyHash], k);
}

export async function getKeyByHash(hash: string): Promise<LicenseKey | null> {
  const r = await kv.get<LicenseKey>([...KKEY, hash]);
  return r.value ?? null;
}

export async function getKeyById(id: string): Promise<LicenseKey | null> {
  const it = kv.list<LicenseKey>({ prefix: KKEY });
  for await (const { value } of it) {
    if (value.id === id) return value;
  }
  return null;
}

export async function listKeys(): Promise<LicenseKey[]> {
  const out: LicenseKey[] = [];
  const it = kv.list<LicenseKey>({ prefix: KKEY });
  for await (const { value } of it) out.push(value);
  out.sort((a, b) => b.createdAt - a.createdAt);
  return out;
}

export async function deleteKey(keyHash: string): Promise<void> {
  await kv.delete([...KKEY, keyHash]);
}

// ---------------------------------------------------------------------------
// Accounts (username + scrypt password)
// ---------------------------------------------------------------------------

const AKEY = ["acc"];

export async function putAccount(a: Account): Promise<void> {
  await kv.set([...AKEY, a.username], a);
}

export async function getAccount(username: string): Promise<Account | null> {
  const r = await kv.get<Account>([...AKEY, username.toLowerCase()]);
  return r.value ?? null;
}

export async function deleteAccount(username: string): Promise<void> {
  await kv.delete([...AKEY, username.toLowerCase()]);
}

export async function listAccounts(): Promise<Account[]> {
  const out: Account[] = [];
  const it = kv.list<Account>({ prefix: AKEY });
  for await (const { value } of it) out.push(value);
  out.sort((a, b) => a.createdAt - b.createdAt);
  return out;
}

/** Accounts are indexed by username; Discord linkage needs a scan. Small N, fine. */
export async function findAccountByDiscordId(discordUserId: string): Promise<Account | null> {
  for (const a of await listAccounts()) {
    if (a.discordUserId === discordUserId) return a;
  }
  return null;
}

// ---------------------------------------------------------------------------
// Users (bound HWIDs)
// ---------------------------------------------------------------------------

const UKEY = ["users2"];

export async function putUser(u: User): Promise<void> {
  await kv.set([...UKEY, u.hwidHash], u);
}

export async function deleteUser(hwidHash: string): Promise<void> {
  await kv.delete([...UKEY, hwidHash]);
}

export async function getUser(hwidHash: string): Promise<User | null> {
  const r = await kv.get<User>([...UKEY, hwidHash]);
  return r.value ?? null;
}

export async function findUserByAccount(accountId: string): Promise<User | null> {
  const it = kv.list<User>({ prefix: UKEY });
  for await (const { value } of it) {
    if (value.accountId === accountId) return value;
  }
  return null;
}

export async function listUsers(): Promise<User[]> {
  const out: User[] = [];
  const it = kv.list<User>({ prefix: UKEY });
  for await (const { value } of it) out.push(value);
  out.sort((a, b) => b.lastLoginAt - a.lastLoginAt);
  return out;
}

// ---------------------------------------------------------------------------
// Sessions
// ---------------------------------------------------------------------------

const SKEY = ["sessions"];

export async function putSession(s: Session): Promise<void> {
  await kv.set([...SKEY, s.tokenHash], s);
}

export async function getSession(tokenHash: string): Promise<Session | null> {
  const r = await kv.get<Session>([...SKEY, tokenHash]);
  return r.value ?? null;
}

export async function deleteSession(tokenHash: string): Promise<void> {
  await kv.delete([...SKEY, tokenHash]);
}

export async function revokeSessionsForUser(hwidHash: string): Promise<void> {
  const it = kv.list<Session>({ prefix: SKEY });
  for await (const { value } of it) {
    if (value.userKey === hwidHash) await kv.delete([...SKEY, value.tokenHash]);
  }
}

export async function revokeSessionsForAccount(accountId: string): Promise<void> {
  const it = kv.list<Session>({ prefix: SKEY });
  for await (const { value } of it) {
    if (value.accountId === accountId) await kv.delete([...SKEY, value.tokenHash]);
  }
}

export async function cleanupSessions(now: number): Promise<void> {
  const it = kv.list<Session>({ prefix: SKEY });
  for await (const { value } of it) {
    if (value.expiresAt < now) await kv.delete([...SKEY, value.tokenHash]);
  }
}

// ---------------------------------------------------------------------------
// Shared configs (account-scoped, shareable by code)
// ---------------------------------------------------------------------------

export interface SharedConfig {
  accountId: string;   // username
  name: string;
  content: string;     // raw config JSON
  shareCode: string;   // CFG-XXXX-XXXX
  updatedAt: number;
}

const CKEY = ["configs2"];
const CODEKEY = ["configCodes"];

export async function putConfig(c: SharedConfig): Promise<void> {
  await kv.set([...CKEY, c.accountId, c.name], c);
  await kv.set([...CODEKEY, c.shareCode], c);
}

export async function getConfig(accountId: string, name: string): Promise<SharedConfig | null> {
  const r = await kv.get<SharedConfig>([...CKEY, accountId, name]);
  return r.value ?? null;
}

export async function listConfigs(accountId: string): Promise<SharedConfig[]> {
  const out: SharedConfig[] = [];
  const it = kv.list<SharedConfig>({ prefix: [...CKEY, accountId] });
  for await (const { value } of it) out.push(value);
  out.sort((a, b) => b.updatedAt - a.updatedAt);
  return out;
}

export async function getConfigByCode(code: string): Promise<SharedConfig | null> {
  const r = await kv.get<SharedConfig>([...CODEKEY, code]);
  return r.value ?? null;
}

export async function deleteConfig(accountId: string, name: string): Promise<void> {
  const existing = await getConfig(accountId, name);
  if (existing) await kv.delete([...CODEKEY, existing.shareCode]);
  await kv.delete([...CKEY, accountId, name]);
}

// ---------------------------------------------------------------------------
// Misc helpers
// ---------------------------------------------------------------------------

export function newId(): string {
  return crypto.randomUUID().replaceAll("-", "");
}

export function hashToken(token: string): string {
  return sha256Hex(token);
}

export function maskKey(rawKey: string): string {
  const groups = rawKey.split("-");
  return groups.length > 1 ? `${groups[0]}-****-****-****` : `${rawKey.slice(0, 8)}…`;
}

export function hashHwid(hwid: string): string {
  return sha256Hex(hwid.trim().toLowerCase());
}
