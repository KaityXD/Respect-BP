// Server-side module registry.
//
// Layout (server/modules/):
//   manifest.json  — array of { id, name, mainClass, jar }
//   <name>.jar     — plaintext module jars (uploaded by `gradlew deployModules`)
//
// The manifest is served Ed25519-signed. Jars are encrypted per-session with
// AES-256-GCM under a key derived from (moduleMasterKey, token, hwidHash),
// so a jar blob is worthless outside the session it was issued for.

import { deriveSessionModuleKey, sha256B64, aesGcmEncrypt, b64 } from "./crypto.ts";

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
}

export interface SignedManifest {
  version: number;
  issuedAt: number;
  modules: ModuleEntry[];
  signature: string; // Ed25519 over JSON of {version, issuedAt, modules}
}

export async function buildManifest(
  sign: (data: Uint8Array) => Promise<string>,
): Promise<SignedManifest> {
  const modules = await loadModules();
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
  hash: string;       // plaintext sha256 (for client verification against manifest)
  size: number;       // plaintext size
}

export async function encryptJarForSession(
  id: string,
  token: string,
  hwidHash: string,
  masterB64: string,
): Promise<EncryptedJar | null> {
  const entry = await getModuleEntry(id);
  if (!entry) return null;

  const key = await deriveSessionModuleKey(masterB64, token, hwidHash);
  const plain = await Deno.readFile(`${dir}${entry.jar}`);
  const sealed = await aesGcmEncrypt(key, plain);
  return {
    jar: entry.jar,
    iv: b64(sealed.iv),
    ciphertext: b64(sealed.ciphertext),
    hash: entry.hash,
    size: plain.length,
  };
}
