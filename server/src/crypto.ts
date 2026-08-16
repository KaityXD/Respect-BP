// Crypto helpers: Ed25519 signing (WebCrypto), AES-256-GCM, HKDF-SHA256, SHA-256,
// scrypt password hashing.

import { createHash, randomBytes, scrypt as _scrypt, timingSafeEqual } from "node:crypto";
import { promisify } from "node:util";

const scrypt = promisify(_scrypt);

const te = new TextEncoder();

function ab(u: Uint8Array): Uint8Array<ArrayBuffer> {
  return new Uint8Array(u);
}

export function b64(buf: ArrayBuffer | Uint8Array): string {
  const bytes = buf instanceof Uint8Array ? buf : new Uint8Array(buf);
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

export function unb64(s: string): Uint8Array<ArrayBuffer> {
  const pad = s.length % 4 === 0 ? "" : "=".repeat(4 - (s.length % 4));
  const bin = atob(s.replaceAll("-", "+").replaceAll("_", "/") + pad);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export async function sha256(data: Uint8Array | string): Promise<Uint8Array<ArrayBuffer>> {
  const bytes = ab(typeof data === "string" ? te.encode(data) : data);
  return new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
}

export function sha256Hex(data: Uint8Array | string): string {
  // sync path for quick hashing (tokens, hwids)
  return createHash("sha256").update(data).digest("hex");
}

export async function sha256B64(data: Uint8Array | string): Promise<string> {
  return b64(await sha256(data));
}

// ---------------------------------------------------------------------------
// Ed25519
// ---------------------------------------------------------------------------

export async function importEd25519(b64key: string, usage: "sign" | "verify"): Promise<CryptoKey> {
  const seed = unb64(b64key);
  if (usage === "sign") {
    // Deno WebCrypto doesn't accept raw Ed25519 private keys; wrap the 32-byte
    // seed into the RFC 8410 PKCS#8 PrivateKeyInfo structure instead.
    if (seed.length !== 32) throw new Error("ed25519 seed must be 32 bytes");
    const der = new Uint8Array(48);
    der.set([0x30, 0x2e, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x04, 0x22, 0x04, 0x20], 0);
    der.set(seed, 16);
    return await crypto.subtle.importKey("pkcs8", der, { name: "Ed25519" }, false, ["sign"]);
  }
  return await crypto.subtle.importKey(
    "raw",
    seed,
    { name: "Ed25519" },
    false,
    [usage],
  );
}

export async function signEd25519(privateB64: string, data: Uint8Array): Promise<string> {
  const key = await importEd25519(privateB64, "sign");
  const sig = await crypto.subtle.sign({ name: "Ed25519" }, key, ab(data));
  return b64(sig);
}

export async function verifyEd25519(publicB64: string, data: Uint8Array, sigB64: string): Promise<boolean> {
  const key = await importEd25519(publicB64, "verify");
  return await crypto.subtle.verify({ name: "Ed25519" }, key, unb64(sigB64), ab(data));
}

export async function generateEd25519(): Promise<{ publicKey: string; privateKey: string }> {
  const pair = (await crypto.subtle.generateKey({ name: "Ed25519" }, true, ["sign", "verify"])) as CryptoKeyPair;
  const pub = await crypto.subtle.exportKey("raw", pair.publicKey);
  const priv = await crypto.subtle.exportKey("pkcs8", pair.privateKey);
  // pkcs8 contains the 32-byte seed at offset 16
  return {
    publicKey: b64(pub),
    privateKey: b64(new Uint8Array(priv).slice(16, 48)),
  };
}

// ---------------------------------------------------------------------------
// HKDF-SHA256 (RFC 5869)
// ---------------------------------------------------------------------------

export async function hkdf(
  ikm: Uint8Array,
  salt: Uint8Array,
  info: Uint8Array,
  length: number,
): Promise<Uint8Array<ArrayBuffer>> {
  const key = await crypto.subtle.importKey("raw", ab(ikm), { name: "HKDF" }, false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "HKDF", hash: "SHA-256", salt: ab(salt), info: ab(info) },
    key,
    length * 8,
  );
  return new Uint8Array(bits);
}

// ---------------------------------------------------------------------------
// AES-256-GCM
// ---------------------------------------------------------------------------

export interface GcmSealed {
  ciphertext: Uint8Array<ArrayBuffer>;
  iv: Uint8Array<ArrayBuffer>;
}

export async function aesGcmEncrypt(key: Uint8Array, plaintext: Uint8Array): Promise<GcmSealed> {
  const cryptoKey = await crypto.subtle.importKey("raw", ab(key), { name: "AES-GCM" }, false, ["encrypt"]);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt(
    { name: "AES-GCM", iv, additionalData: te.encode("respect-modules-v1") },
    cryptoKey,
    ab(plaintext),
  );
  return { ciphertext: new Uint8Array(ct), iv: ab(iv) };
}

export async function aesGcmDecrypt(key: Uint8Array, sealed: GcmSealed): Promise<Uint8Array<ArrayBuffer>> {
  const cryptoKey = await crypto.subtle.importKey("raw", ab(key), { name: "AES-GCM" }, false, ["decrypt"]);
  const pt = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: sealed.iv, additionalData: te.encode("respect-modules-v1") },
    cryptoKey,
    sealed.ciphertext,
  );
  return new Uint8Array(pt);
}

// ---------------------------------------------------------------------------
// Per-session module key derivation
//
// Both sides derive the same key from (moduleMasterKey, token, hwidHash):
//   K = HKDF-SHA256(ikm=master, salt=sha256("hwid:"+hwidHash), info="respect:modules:"+token)
// ---------------------------------------------------------------------------

export async function deriveSessionModuleKey(
  masterB64: string,
  token: string,
  hwidHash: string,
): Promise<Uint8Array<ArrayBuffer>> {
  const master = unb64(masterB64);
  const salt = await sha256("hwid:" + hwidHash);
  const info = te.encode("respect:modules:" + token);
  return await hkdf(master, salt, info, 32);
}

export function randomToken(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  return b64(bytes);
}

export function randomKeyId(): string {
  return crypto.randomUUID().replaceAll("-", "");
}

// ---------------------------------------------------------------------------
// Password hashing (scrypt, salted, constant-time compare)
// ---------------------------------------------------------------------------

// scrypt is deliberately slow; run it off the event loop so logins never
// block heartbeats / module downloads.
export async function hashPassword(password: string): Promise<string> {
  const salt = randomBytes(16).toString("hex");
  const hash = ((await scrypt(password, salt, 64)) as Buffer).toString("hex");
  return `${salt}:${hash}`;
}

export async function verifyPassword(password: string, stored: string): Promise<boolean> {
  const [salt, hash] = stored.split(":");
  if (!salt || !hash) return false;
  const test = await scrypt(password, salt, 64) as Buffer;
  const storedBuf = Buffer.from(hash, "hex");
  return test.length === storedBuf.length && timingSafeEqual(test, storedBuf);
}
