
const env = Deno.env.get;

export interface ServerConfig {
  port: number;
  host: string;

  publicUrl: string;

  ed25519: {
    publicKey: string;
    privateKey: string;
  };

  moduleMasterKey: string;

  tlsPin: string;

  adminToken: string;

  clientPinHint?: string;
  auth: {

    sessionHours: number;

    heartbeatSeconds: number;

    offlineGraceHours: number;

    requireDiscordClaim: boolean;

    singleSession: boolean;
  };
  rateLimit: {

    loginPerWindow: number;
    windowSeconds: number;
  };
  discord: {
    enabled: boolean;
    botToken: string;
    guildId: string;
    adminRoleId: string;

    adminUserIds: string[];
    buildChannelId?: string;
    buildWebhookUrl?: string;
    authWebhookUrl?: string;
    alertWebhookUrl?: string;
    auditWebhookUrl?: string;
    buyerRoleId?: string;
    webhookSecret?: string;
  };
}

function load(): ServerConfig {
  let fileCfg: Partial<ServerConfig> = {};
  try {
    fileCfg = JSON.parse(Deno.readTextFileSync(new URL("../config.json", import.meta.url)));
  } catch {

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
    authWebhookUrl: env("RESPECT_DISCORD_AUTH_WEBHOOK"),
    alertWebhookUrl: env("RESPECT_DISCORD_ALERT_WEBHOOK"),
    auditWebhookUrl: env("RESPECT_DISCORD_AUDIT_WEBHOOK"),
    buyerRoleId: env("RESPECT_DISCORD_BUYER_ROLE"),
    webhookSecret: env("RESPECT_WEBHOOK_SECRET"),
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
      authWebhookUrl: e.authWebhookUrl ?? fileCfg.discord?.authWebhookUrl ?? "",
      alertWebhookUrl: e.alertWebhookUrl ?? fileCfg.discord?.alertWebhookUrl ?? "",
      auditWebhookUrl: e.auditWebhookUrl ?? fileCfg.discord?.auditWebhookUrl ?? "",
      buyerRoleId: e.buyerRoleId ?? fileCfg.discord?.buyerRoleId ?? "",
      webhookSecret: e.webhookSecret ?? fileCfg.discord?.webhookSecret ?? "",
    },
  };
  return cfg;
}

export const config: ServerConfig = load();
