import { loadModules } from "./src/modules.ts";
import { ensureUserModules } from "./src/obfuscate.ts";

const plain = await loadModules();
const set = await ensureUserModules("testaccount", plain, "/home/kaity/respect/server/modules/");
console.log("TAG", set.tag);
console.log("DIR", set.dir);
for (const [id, e] of set.entries) {
  console.log(`${id} ${e.mainClass} ${e.jar}`);
}
