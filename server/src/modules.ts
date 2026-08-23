// Server-side module registry.
//
// Layout (server/modules/):
//   manifest.json  — array of { id, name, mainClass, jar }
//   <name>.jar     — plaintext module jars (uploaded by `gradlew deployModules`)
//
// The manifest is served Ed25519-signed. Jars are encrypted per-session with
// AES-256-GCM under a key derived from (moduleMasterKey, token, hwidHash),
// so a jar blob is worthless outside the session it was issued for.
//
// Before encryption every jar gets a watermark trailer identifying the
// account it was issued to. The client strips the trailer before verifying
// the manifest hash (see RespectWatermark), so integrity checks still pass.
// A decrypted/leaked jar can be traced back to the account that pulled it:
//   grep -a "RESPECT WATERMARK" leaked.jar

import { deriveSessionModuleKey, sha256, sha256B64, aesGcmEncrypt, b64 } from "./crypto.ts";
import { ensureUserModules, clearObfCache } from "./obfuscate.ts";
import { config } from "./config.ts";

export interface ModuleEntry {
  id: string;        // stable module id, e.g. "combat.killaura"
  name: string;      // display name
  mainClass: string; // kat.respect.b2.module.modules.combat.KillAura
  jar: string;       // file name in server/modules/
  hash: string;      // sha256 (base64url) of the plaintext jar
  size: number;      // plaintext size in bytes
}

const dir = new URL("../modules/", import.meta.url).pathname;

let cache: { manifest: ModuleEntry[]; byId: Map<string, ModuleEntry> } | null = null;

export async function loadModules(): Promise<ModuleEntry[]> {
  if (cache) return cache.manifest;

  const manifestPath = `${dir}manifest.json`;
  let raw: Array<Omit<ModuleEntry, "hash" | "size">>;
  try {
    raw = JSON.parse(await Deno.readTextFile(manifestPath));
  } catch {
    throw new Error(`missing ${manifestPath} — run ./gradlew deployModules`);
  }

  const entries: ModuleEntry[] = [];
  for (const m of raw) {
    const jarPath = `${dir}${m.jar}`;
    const bytes = await Deno.readFile(jarPath);
    entries.push({
      id: m.id,
      name: m.name,
      mainClass: m.mainClass,
      jar: m.jar,
      hash: await sha256B64(bytes),
      size: bytes.length,
    });
  }

  cache = {
    manifest: entries,
    byId: new Map(entries.map((e) => [e.id, e])),
  };
  return entries;
}

export async function getModuleEntry(id: string): Promise<ModuleEntry | null> {
  const m = await loadModules();
  return m.find((e) => e.id === id) ?? null;
}

export function reloadModules(): void {
  cache = null;
  clearObfCache().catch(() => {});
}

export interface SignedManifest {
  version: number;
  issuedAt: number;
  modules: ModuleEntry[];
  signature: string; // Ed25519 over JSON of {version, issuedAt, modules}
}

/**
 * Builds the manifest for one account. With obfuscation on, the jars are the
 * account's own renamed copies — hashes and mainClass names come from the
 * per-user set, so the manifest is per-user and must not be shared.
 */
export async function buildManifest(
  sign: (data: Uint8Array) => Promise<string>,
  accountId?: string,
): Promise<SignedManifest> {
  let modules = await loadModules();

  if (accountId && config.obfuscation.enabled) {
    try {
      const obf = await ensureUserModules(accountId, modules, dir);
      modules = modules.map((m) => {
        const e = obf.entries.get(m.id);
        return e ? { ...m, mainClass: e.mainClass, hash: e.hash, size: e.size } : m;
      });
    } catch (e) {
      console.warn(`[obf] per-user obfuscation unavailable for ${accountId}, shipping plain jars: ${e}`);
    }
  }

  const body = {
    version: 1,
    issuedAt: Date.now(),
    modules,
  };
  // Canonical signing format (client rebuilds the same string):
  //   version\nissuedAt\n
  //   id\nname\nmainClass\njar\nhash\nsize   (per module, separated by \n--\n)
  const moduleBlocks = modules.map((m) =>
    [m.id, m.name, m.mainClass, m.jar, m.hash, String(m.size)].join("\n")
  );
  const canonical = [String(body.version), String(body.issuedAt), moduleBlocks.join("\n--\n")].join("\n");
  const sig = await sign(new TextEncoder().encode(canonical));
  return { ...body, signature: sig };
}

export interface EncryptedJar {
  jar: string;
  iv: string;         // base64url 12 bytes
  ciphertext: string; // base64url
  hash: string;       // sha256 (base64url) of the watermarked plaintext — matches what the client hashes
  size: number;       // plaintext size
}

export const WATERMARK_BEGIN = "-----BEGIN RESPECT WATERMARK-----";
export const WATERMARK_END = "-----END RESPECT WATERMARK-----";

/** Appends the per-account watermark trailer to a module jar. The trailer is
 *  invisible to the client's ZipInputStream (bytes after the end-of-central-
 *  directory record) and is stripped by the client before hash verification. */
export function watermarkJar(plain: Uint8Array, meta: Record<string, unknown>): Uint8Array {
  const trailer = new TextEncoder().encode(
    `\n${WATERMARK_BEGIN}\n${JSON.stringify(meta)}\n${WATERMARK_END}\n`,
  );
  const out = new Uint8Array(plain.length + trailer.length);
  out.set(plain, 0);
  out.set(trailer, plain.length);
  return out;
}

export async function encryptJarForSession(
  id: string,
  token: string,
  hwidHash: string,
  accountId: string,
  masterB64: string,
): Promise<EncryptedJar | null> {
  const entry = await getModuleEntry(id);
  if (!entry) return null;

  // Per-user jar bytes when obfuscation is on — the same bytes the manifest
  // hash covers. Falls back to the plain jar if the per-user set is missing.
  let plain: Uint8Array;
  let servedEntry = entry;
  if (config.obfuscation.enabled) {
    try {
      const obf = await ensureUserModules(accountId, await loadModules(), dir);
      const e = obf.entries.get(id);
      if (e) {
        plain = await Deno.readFile(`${obf.dir}${e.jar}`);
        servedEntry = { ...entry, hash: e.hash, size: e.size };
      } else {
        plain = await Deno.readFile(`${dir}${entry.jar}`);
      }
    } catch {
      plain = await Deno.readFile(`${dir}${entry.jar}`);
    }
  } else {
    plain = await Deno.readFile(`${dir}${entry.jar}`);
  }

  const key = await deriveSessionModuleKey(masterB64, token, hwidHash);
  const watermarked = watermarkJar(plain, {
    account: accountId,
    hwid: hwidHash,
    nonce: [...crypto.getRandomValues(new Uint8Array(8))]
      .map((b) => b.toString(16).padStart(2, "0"))
      .join(""),
    ts: Date.now(),
  });
  const sealed = await aesGcmEncrypt(key, watermarked);
  return {
    jar: entry.jar,
    iv: b64(sealed.iv),
    ciphertext: b64(sealed.ciphertext),
    hash: b64(await sha256(watermarked)),
    size: servedEntry.size,
  };
}
