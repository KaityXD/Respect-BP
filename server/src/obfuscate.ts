
import { sha256Hex, sha256B64 } from "./crypto.ts";
import { config } from "./config.ts";

export interface ObfEntry {
  jar: string;
  mainClass: string;
  hash: string;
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

const OBF_VERSION = "v3-libverified";

function randomTag(): string {
  return [...crypto.getRandomValues(new Uint8Array(4))]
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

let javaHomeCache: string | null = null;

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

  try {
    const done = JSON.parse(await Deno.readTextFile(doneFile));
    return { tag: done.tag, dir, entries: new Map(Object.entries(done.entries)) };
  } catch {  }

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

      "-keepclassmembers class ** { public *; }",
      "-keepclassmembers class ** { protected *; }",
      "-dontwarn **",
      "-dontnote **",
      "-ignorewarnings",
    ];
    for (const m of plain) lines.push(`-injars '${plainDir}${m.jar}'`);

    const gameDir = `${toolsDir}game/`;
    const libJars: string[] = [];
    try {
      for await (const e of Deno.readDir(gameDir)) {
        if (e.isFile && e.name.endsWith(".jar")) libJars.push(`${gameDir}${e.name}`);
      }
    } catch {  }
    if (libJars.length === 0) {
      console.warn("[obf] no library classpath in server/tools/game — run ./gradlew exportGameClasspath (stackmaps may be invalid)");
    }
    const javaBase = await javaBaseJmod(config.obfuscation.javaBin);
    if (javaBase) libJars.push(javaBase);
    for (const j of libJars) lines.push(`-libraryjars '${j}'`);

    if (!libJars.some((j) => /minecraft-merged-deobf-.*\.jar$/.test(j))) {
      throw new Error("game classpath missing minecraft-merged-deobf jar in server/tools/game — run ./gradlew exportGameClasspath");
    }
    if (!libJars.some((j) => /respect-b2.*\.jar$/.test(j))) {
      throw new Error("game classpath missing client jar in server/tools/game — run ./gradlew exportGameClasspath");
    }
    lines.push(`-outjars '${tmpDir}'`);
    lines.push(`-printmapping '${mapFile}'`);
    await Deno.writeTextFile(cfgFile, lines.join("\n"));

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

    try {
      const stringEncJar = `${toolsDir}stringenc.jar`;
      const asmJar = `${toolsDir}game/asm-9.9.jar`;
      if (await Deno.stat(stringEncJar).then(() => true).catch(() => false) &&
          await Deno.stat(asmJar).then(() => true).catch(() => false)) {
        const stringEncCp = [
          stringEncJar,
          asmJar,
          `${toolsDir}game/asm-commons-9.9.jar`,
          `${toolsDir}game/asm-tree-9.9.jar`,
        ].join(":");
        const jarArgs = plain.map((m) => `${tmpDir}${m.jar}`);
        const seed = Math.floor(Math.random() * 0x7fffffff);
        const encCmd = new Deno.Command(config.obfuscation.javaBin, {
          args: ["-cp", stringEncCp, "stringenc.StringEnc", `r${tag}`, String(seed), ...jarArgs],
          stdout: "piped",
          stderr: "piped",
        });
        const encOut = await encCmd.output();
        if (encOut.success) {
          console.log(`[obf] string encryption applied to ${plain.length} jars (seed=${seed})`);
        } else {
          console.warn("[obf] stringenc warning: " + new TextDecoder().decode(encOut.stderr).slice(0, 300));
        }
      }
    } catch (encErr) {
      console.warn(`[obf] string encryption pass skipped: ${encErr}`);
    }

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

export async function clearObfCache(): Promise<void> {
  await Deno.remove(cacheRoot, { recursive: true }).catch(() => {});
}
