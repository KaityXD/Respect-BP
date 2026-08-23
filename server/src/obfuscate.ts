// Per-user module obfuscation.
//
// Every account gets its OWN renamed copy of the module set, produced
// server-side by ProGuard at delivery time and cached on disk. Two
// properties fall out of this that plain obfuscation can never give you:
//
//   1. leak attribution — a leaked jar's package tag identifies the account
//      that pulled it (on top of the plaintext watermark inside the jar)
//   2. crack non-portability — a crack built against user A's renamed
//      classes does not match user B's, so "the crack" can't be shared
//
// The profile renames classes and private members only; public/protected
// member names survive, so framework overrides, enum constants (config +
// GUI names), @EventHandler scanning and cross-module references all keep
// working. The full game classpath (server/tools/game) plus java.base are
// passed as library jars so ProGuard's preverifier can recompute stackmap
// frames with the real type hierarchy.
//
// Requires the ProGuard runtime in server/tools (./gradlew exportObfuscator),
// the game classpath in server/tools/game (./gradlew exportGameClasspath)
// and a java binary. If either is missing the server logs loudly and falls
// back to shipping the plain jars — availability beats silence.

import { sha256Hex, sha256B64 } from "./crypto.ts";
import { config } from "./config.ts";

export interface ObfEntry {
  jar: string;       // file name inside the per-user dir
  mainClass: string; // obfuscated main class name
  hash: string;      // sha256 base64url of the obfuscated jar
  size: number;
}

export interface ObfSet {
  tag: string;
  dir: string;
  entries: Map<string, ObfEntry>;
}

const cacheRoot = new URL("../data/obf/", import.meta.url).pathname;
const toolsDir = new URL("../tools/", import.meta.url).pathname;
const inflight = new Map<string, Promise<ObfSet>>();

// bump when the obfuscation profile changes so old cached sets are rebuilt
const OBF_VERSION = "v3-libverified";

function randomTag(): string {
  return [...crypto.getRandomValues(new Uint8Array(4))]
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

let javaHomeCache: string | null = null;

/** Finds <java.home>/jmods/java.base.jmod for the given java binary, so the
 *  preverifier knows java.lang.Object and the rest of the JDK hierarchy. */
async function javaBaseJmod(javaBin: string): Promise<string | null> {
  if (javaHomeCache === null) {
    const cmd = new Deno.Command(javaBin, {
      args: ["-XshowSettings:properties", "-version"],
      stdout: "piped",
      stderr: "piped",
    });
    const out = await cmd.output();
    const text = new TextDecoder().decode(out.stdout) + new TextDecoder().decode(out.stderr);
    const m = text.match(/java\.home = (.*)/);
    javaHomeCache = m ? m[1].trim() : "";
  }
  if (!javaHomeCache) return null;
  const jmod = `${javaHomeCache}/jmods/java.base.jmod`;
  try {
    await Deno.stat(jmod);
    return jmod;
  } catch {
    return null;
  }
}

/**
 * Returns the per-user obfuscated module set, building it on first use.
 * Throws if obfuscation is impossible and no cached copy exists — callers
 * decide whether to fall back to plain delivery.
 */
export async function ensureUserModules(
  accountId: string,
  plain: { id: string; name: string; mainClass: string; jar: string; hash: string; size: number }[],
  plainDir: string,
): Promise<ObfSet> {
  const setHash = plain.map((m) => `${m.id}:${m.hash}`).join(",");
  const key = (await sha256Hex(`${accountId}|${setHash}|${OBF_VERSION}`)).slice(0, 24);
  const existing = inflight.get(key);
  if (existing) return existing;

  const p = build(key, accountId, plain, plainDir).finally(() => inflight.delete(key));
  inflight.set(key, p);
  return p;
}

async function build(
  key: string,
  accountId: string,
  plain: { id: string; name: string; mainClass: string; jar: string; hash: string; size: number }[],
  plainDir: string,
): Promise<ObfSet> {
  const dir = `${cacheRoot}${key}/`;
  const doneFile = `${dir}done.json`;

  // cache hit
  try {
    const done = JSON.parse(await Deno.readTextFile(doneFile));
    return { tag: done.tag, dir, entries: new Map(Object.entries(done.entries)) };
  } catch { /* not built yet */ }

  if (!config.obfuscation.enabled) throw new Error("obfuscation disabled");

  const started = Date.now();
  const tag = randomTag();
  const tmpDir = `${cacheRoot}tmp-${key}-${tag}/`;
  await Deno.mkdir(tmpDir, { recursive: true });

  try {
    const mapFile = `${tmpDir}mapping.txt`;
    const cfgFile = `${tmpDir}proguard.cfg`;

    const lines = [
      "-dontshrink",
      "-dontoptimize",
      "-dontusemixedcaseclassnames",
      `-repackageclasses 'r${tag}'`,
      `-flattenpackagehierarchy 'r${tag}'`,
      "-useuniqueclassmembernames",
      "-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,Signature,InnerClasses,EnclosingMethod",
      // public/protected member names stay: framework overrides, enum
      // constants (config round-trips + GUI display names) and cross-jar
      // references all keep working without the MC classpath as a library.
      // (two separate rules — "public protected" on one line means AND)
      "-keepclassmembers class ** { public *; }",
      "-keepclassmembers class ** { protected *; }",
      "-dontwarn **",
      "-dontnote **",
      "-ignorewarnings",
    ];
    for (const m of plain) lines.push(`-injars '${plainDir}${m.jar}'`);

    // Game classpath as library jars (server/tools/game, exported by
    // ./gradlew exportGameClasspath) plus the JDK's java.base module. The
    // preverifier needs the FULL type hierarchy to recompute stackmap
    // frames — without it, merges of unknown external types (EndCrystal/
    // Slime/…) collapse to java/lang/Object and the JVM rejects the renamed
    // modules at load time (VerifyError: Bad return type).
    const gameDir = `${toolsDir}game/`;
    const libJars: string[] = [];
    try {
      for await (const e of Deno.readDir(gameDir)) {
        if (e.isFile && e.name.endsWith(".jar")) libJars.push(`${gameDir}${e.name}`);
      }
    } catch { /* no game dir */ }
    if (libJars.length === 0) {
      console.warn("[obf] no library classpath in server/tools/game — run ./gradlew exportGameClasspath (stackmaps may be invalid)");
    }
    const javaBase = await javaBaseJmod(config.obfuscation.javaBin);
    if (javaBase) libJars.push(javaBase);
    for (const j of libJars) lines.push(`-libraryjars '${j}'`);

    // The preverifier must see the FULL game hierarchy or it collapses
    // unknown types (EndCrystal/Slime/…) to java/lang/Object in stackmaps,
    // and the JVM rejects the renamed modules at load time
    // (VerifyError: Bad return type). A missing game classpath produces
    // silently broken jars — so verify the two jars that matter exist
    // before running ProGuard instead of shipping corrupt modules.
    if (!libJars.some((j) => /minecraft-merged-deobf-.*\.jar$/.test(j))) {
      throw new Error("game classpath missing minecraft-merged-deobf jar in server/tools/game — run ./gradlew exportGameClasspath");
    }
    if (!libJars.some((j) => /respect-b2.*\.jar$/.test(j))) {
      throw new Error("game classpath missing client jar in server/tools/game — run ./gradlew exportGameClasspath");
    }
    lines.push(`-outjars '${tmpDir}'`);
    lines.push(`-printmapping '${mapFile}'`);
    await Deno.writeTextFile(cfgFile, lines.join("\n"));

    // tools dir: every jar in server/tools (except the game classpath dir)
    // is on the ProGuard JVM classpath
    const toolJars: string[] = [];
    for await (const e of Deno.readDir(toolsDir)) {
      if (e.isFile && e.name.endsWith(".jar")) toolJars.push(`${toolsDir}${e.name}`);
    }
    if (toolJars.length === 0) throw new Error("no proguard runtime in server/tools — run ./gradlew exportObfuscator");

    const cmd = new Deno.Command(config.obfuscation.javaBin, {
      args: ["-Xmx1536m", "-cp", toolJars.join(":"), "proguard.ProGuard", `@${cfgFile}`],
      stdout: "piped",
      stderr: "piped",
    });
    const out = await cmd.output();
    if (!out.success) {
      throw new Error("proguard failed: " + new TextDecoder().decode(out.stderr).slice(0, 500));
    }

    // mapping: "old.FqName -> rTAG.x:" — we need the module mains
    const mapping = new Map<string, string>();
    const mapText = await Deno.readTextFile(mapFile);
    for (const line of mapText.split("\n")) {
      const m = line.match(/^(\S+) -> (\S+):$/);
      if (m) mapping.set(m[1], m[2]);
    }

    const entries = new Map<string, ObfEntry>();
    for (const m of plain) {
      const obfJar = `${tmpDir}${m.jar}`;
      const bytes = await Deno.readFile(obfJar);
      const mainClass = mapping.get(m.mainClass);
      if (!mainClass) throw new Error(`no mapping for ${m.mainClass}`);
      entries.set(m.id, {
        jar: m.jar,
        mainClass,
        hash: await sha256B64(bytes),
        size: bytes.length,
      });
    }

    // commit atomically-ish: finalize only after every jar read fine
    const done = { tag, entries: Object.fromEntries(entries), accountId, builtAt: Date.now() };
    await Deno.writeTextFile(`${tmpDir}done.json`, JSON.stringify(done));
    await Deno.remove(dir, { recursive: true }).catch(() => {});
    await Deno.rename(tmpDir, dir);

    console.log(`[obf] built per-user set for ${accountId} tag=${tag} in ${Date.now() - started}ms (${plain.length} jars)`);
    return { tag, dir, entries };
  } catch (e) {
    await Deno.remove(tmpDir, { recursive: true }).catch(() => {});
    console.warn(`[obf] FAILED for ${accountId}: ${e}`);
    throw e;
  }
}

/** Drops the whole obfuscation cache (module set changed). */
export async function clearObfCache(): Promise<void> {
  await Deno.remove(cacheRoot, { recursive: true }).catch(() => {});
}
