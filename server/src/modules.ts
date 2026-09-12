
import { deriveSessionModuleKey, sha256, sha256B64, aesGcmEncrypt, b64 } from "./crypto.ts";

export interface ModuleEntry {
  id: string;
  name: string;
  mainClass: string;
  jar: string;
  hash: string;
  size: number;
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
  signature: string;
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

  const moduleBlocks = modules.map((m) =>
    [m.id, m.name, m.mainClass, m.jar, m.hash, String(m.size)].join("\n")
  );
  const canonical = [String(body.version), String(body.issuedAt), moduleBlocks.join("\n--\n")].join("\n");
  const sig = await sign(new TextEncoder().encode(canonical));
  return { ...body, signature: sig };
}

export interface EncryptedJar {
  jar: string;
  iv: string;
  ciphertext: string;
  hash: string;
  size: number;
}

export const WATERMARK_BEGIN = "-----BEGIN RESPECT WATERMARK-----";
export const WATERMARK_END = "-----END RESPECT WATERMARK-----";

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

  const key = await deriveSessionModuleKey(masterB64, token, hwidHash);
  const plain = await Deno.readFile(`${dir}${entry.jar}`);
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
    size: plain.length,
  };
}
