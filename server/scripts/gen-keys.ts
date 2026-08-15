// Generates the secrets the server needs and prints a config.json skeleton.
//   deno task gen-keys

import { generateEd25519 } from "../src/crypto.ts";
import { b64 } from "../src/crypto.ts";

const pair = await generateEd25519();
const moduleMaster = crypto.getRandomValues(new Uint8Array(32));
const adminToken = crypto.randomUUID().replaceAll("-", "") + crypto.randomUUID().replaceAll("-", "");

const cfg = {
  port: 8443,
  publicUrl: "https://auth.yourdomain.com",
  ed25519: pair,
  moduleMasterKey: b64(moduleMaster),
  adminToken,
  auth: {
    sessionHours: 12,
    heartbeatSeconds: 60,
    offlineGraceHours: 48,
    requireDiscordClaim: true,
    singleSession: true,
  },
  rateLimit: {
    loginPerWindow: 5,
    windowSeconds: 300,
  },
  discord: {
    enabled: true,
    botToken: "PASTE_DISCORD_BOT_TOKEN",
    guildId: "PASTE_GUILD_ID",
    adminRoleId: "PASTE_ADMIN_ROLE_ID",
    adminUserIds: [],
  },
};

console.log(JSON.stringify(cfg, null, 2));
console.error("\n^^ write the JSON above to server/config.json (keep it secret)");
console.error("   set server/publicUrl to the URL clients will reach (https behind a reverse proxy)");
