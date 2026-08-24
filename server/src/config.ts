// Respect licensing + module server configuration.
// Edit values below or provide them via environment variables (env wins).
// NEVER commit the real config.json — it contains secrets.

const env = Deno.env.get;

export interface ServerConfig {
  port: number;
  host: string;
  /** Public base URL the client reaches (e.g. https://auth.yourdomain.com) */
  publicUrl: string;
  /** Ed25519 keypair used to sign manifests / login responses. Generate: deno task gen-keys */
  ed25519: {
    publicKey: string; // base64url
    privateKey: string; // base64url
  };
  /** 32-byte random secret, base64url. Derives per-session module encryption keys. */
  moduleMasterKey: string;
  /** sha256(base64url) SPKI pin the client bakes in; may match ANY cert in the
   *  TLS chain (pin the intermediate so leaf rotation doesn't break clients). */
  tlsPin: string;
  /** Admin API bearer token. Generate: deno task gen-keys */
  adminToken: string;
  /** sha256 (base64url) of the client's compiled-in public key pin — informational, used by /api/bootstrap */
  clientPinHint?: string;
  auth: {
    /** Session lifetime, renewed on heartbeat */
    sessionHours: number;
    /** Heartbeat interval recommended to the client (seconds) */
    heartbeatSeconds: number;
    /** How long a client may run offline before locking (hours) */
    offlineGraceHours: number;
    /** Require the key to be claimed via Discord /register before first login */
    requireDiscordClaim: boolean;
    /** Allow only one active session per user */
    singleSession: boolean;
  };
  rateLimit: {
    /** max login attempts per IP per window */
    loginPerWindow: number;
    windowSeconds: number;
  };
  discord: {
    enabled: boolean;
    botToken: string;
    guildId: string;
    adminRoleId: string;
    /** Discord user ids allowed to use admin commands (alternative to role) */
    adminUserIds: string[];
    buildChannelId?: string;
    buildWebhookUrl?: string;
  };
}

function load(): ServerConfig {
  let fileCfg: Partial<ServerConfig> = {};
  try {
    fileCfg = JSON.parse(Deno.readTextFileSync(new URL("../config.json", import.meta.url)));
  } catch {
    // no config file — env only
  }

  const e = {
    port: env("RESPECT_PORT"),
    host: env("RESPECT_HOST"),
    publicUrl: env("RESPECT_PUBLIC_URL"),
    pubKey: env("RESPECT_ED25519_PUBLIC"),
    privKey: env("RESPECT_ED25519_PRIVATE"),
    moduleMasterKey: env("RESPECT_MODULE_MASTER_KEY"),
    tlsPin: env("RESPECT_TLS_PIN"),
    adminToken: env("RESPECT_ADMIN_TOKEN"),
    discordToken: env("RESPECT_DISCORD_TOKEN"),
    guildId: env("RESPECT_DISCORD_GUILD"),
    adminRoleId: env("RESPECT_DISCORD_ADMIN_ROLE"),
    buildChannelId: env("RESPECT_DISCORD_BUILD_CHANNEL"),
    buildWebhookUrl: env("RESPECT_DISCORD_BUILD_WEBHOOK"),
  };

  const cfg: ServerConfig = {
    port: parseInt(e.port ?? fileCfg.port?.toString() ?? "8443"),
    host: e.host ?? fileCfg.host ?? "0.0.0.0",
    publicUrl: e.publicUrl ?? fileCfg.publicUrl ?? "http://localhost:8443",
    ed25519: {
      publicKey: e.pubKey ?? fileCfg.ed25519?.publicKey ?? "",
      privateKey: e.privKey ?? fileCfg.ed25519?.privateKey ?? "",
    },
    moduleMasterKey: e.moduleMasterKey ?? fileCfg.moduleMasterKey ?? "",
    tlsPin: e.tlsPin ?? fileCfg.tlsPin ?? "",
    adminToken: e.adminToken ?? fileCfg.adminToken ?? "",
    clientPinHint: fileCfg.clientPinHint,
    auth: {
      sessionHours: fileCfg.auth?.sessionHours ?? 12,
      heartbeatSeconds: fileCfg.auth?.heartbeatSeconds ?? 60,
      offlineGraceHours: fileCfg.auth?.offlineGraceHours ?? 48,
      requireDiscordClaim: fileCfg.auth?.requireDiscordClaim ?? true,
      singleSession: fileCfg.auth?.singleSession ?? true,
    },
    rateLimit: {
      loginPerWindow: fileCfg.rateLimit?.loginPerWindow ?? 5,
      windowSeconds: fileCfg.rateLimit?.windowSeconds ?? 300,
    },
    discord: {
      enabled: fileCfg.discord?.enabled ?? (e.discordToken ? true : false),
      botToken: e.discordToken ?? fileCfg.discord?.botToken ?? "",
      guildId: e.guildId ?? fileCfg.discord?.guildId ?? "",
      adminRoleId: e.adminRoleId ?? fileCfg.discord?.adminRoleId ?? "",
      adminUserIds: fileCfg.discord?.adminUserIds ?? [],
      buildChannelId: e.buildChannelId ?? fileCfg.discord?.buildChannelId ?? "",
      buildWebhookUrl: e.buildWebhookUrl ?? fileCfg.discord?.buildWebhookUrl ?? "",
    },
  };
  return cfg;
}

export const config: ServerConfig = load();
