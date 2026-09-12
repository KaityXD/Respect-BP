import { config } from "./config.ts";

export type WebhookType = "auth" | "alert" | "audit" | "build";

interface EmbedField {
  name: string;
  value: string;
  inline?: boolean;
}

interface DiscordEmbed {
  title: string;
  description?: string;
  color: number;
  fields?: EmbedField[];
  footer?: { text: string };
  timestamp?: string;
}

function resolveWebhookUrl(type: WebhookType): string | undefined {
  const d = config.discord;
  if (type === "auth") return d.authWebhookUrl || d.buildWebhookUrl;
  if (type === "alert") return d.alertWebhookUrl || d.authWebhookUrl || d.buildWebhookUrl;
  if (type === "audit") return d.auditWebhookUrl || d.authWebhookUrl || d.buildWebhookUrl;
  if (type === "build") return d.buildWebhookUrl;
  return d.buildWebhookUrl;
}

export async function sendWebhook(
  type: WebhookType,
  title: string,
  description: string,
  fields: EmbedField[] = [],
  colorOverride?: number,
): Promise<boolean> {
  const url = resolveWebhookUrl(type);
  if (!url || !url.startsWith("https://")) return false;

  let color = 0x3498db;
  if (colorOverride !== undefined) {
    color = colorOverride;
  } else if (type === "auth") {
    color = 0x2ecc71;
  } else if (type === "alert") {
    color = 0xe74c3c;
  } else if (type === "audit") {
    color = 0x3498db;
  } else if (type === "build") {
    color = 0x9b59b6;
  }

  const embed: DiscordEmbed = {
    title,
    description,
    color,
    fields,
    footer: { text: "Respect Auth Sentinel" },
    timestamp: new Date().toISOString(),
  };

  const payload = {
    username: "Respect Sentinel",
    avatar_url: "https://i.imgur.com/rN5E3nC.png",
    embeds: [embed],
  };

  try {
    const res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    return res.ok;
  } catch (err) {
    console.warn(`[webhook] failed to dispatch ${type} webhook: ${err}`);
    return false;
  }
}

export function maskIp(ip: string): string {
  if (ip === "local" || ip === "127.0.0.1" || ip === "::1") return "localhost";
  const parts = ip.split(".");
  if (parts.length === 4) {
    return `${parts[0]}.${parts[1]}.***.***`;
  }
  return ip.slice(0, Math.min(ip.length, 12)) + "...";
}

export function notifyLoginSuccess(username: string, hwidSnippet: string, ip: string, plan: string): void {
  sendWebhook(
    "auth",
    "🟢 Client Login Authorized",
    `User **\`${username}\`** successfully authenticated.`,
    [
      { name: "Account", value: `\`${username}\``, inline: true },
      { name: "Plan", value: `\`${plan.toUpperCase()}\``, inline: true },
      { name: "HWID", value: `\`${hwidSnippet}…\``, inline: true },
      { name: "IP Address", value: `\`${maskIp(ip)}\``, inline: true },
      { name: "Time", value: `<t:${Math.floor(Date.now() / 1000)}:R>`, inline: true },
    ],
    0x2ecc71,
  ).catch(() => {});
}

export function notifyLoginFailure(username: string, hwidSnippet: string, ip: string, reason: string): void {
  sendWebhook(
    "alert",
    "🚨 Authentication Failure",
    `Failed login attempt for user **\`${username}\`**.`,
    [
      { name: "User", value: `\`${username || "unknown"}\``, inline: true },
      { name: "Reason", value: `\`${reason}\``, inline: true },
      { name: "HWID", value: `\`${hwidSnippet || "unknown"}…\``, inline: true },
      { name: "IP Address", value: `\`${maskIp(ip)}\``, inline: true },
      { name: "Time", value: `<t:${Math.floor(Date.now() / 1000)}:R>`, inline: true },
    ],
    0xe74c3c,
  ).catch(() => {});
}

export function notifyRegistration(username: string, keyId: string, discordTag?: string): void {
  sendWebhook(
    "auth",
    "✨ New Account Registered",
    `Account **\`${username}\`** registered via Discord.`,
    [
      { name: "Account", value: `\`${username}\``, inline: true },
      { name: "Key ID", value: `\`${keyId}\``, inline: true },
      { name: "Discord", value: discordTag ? discordTag : "none", inline: true },
      { name: "Time", value: `<t:${Math.floor(Date.now() / 1000)}:R>`, inline: true },
    ],
    0x2ecc71,
  ).catch(() => {});
}

export function notifyKeyCreated(count: number, plan: string, days: number, creator: string): void {
  sendWebhook(
    "audit",
    "🔑 License Keys Generated",
    `Admin **\`${creator}\`** generated **${count}** key(s).`,
    [
      { name: "Count", value: `${count}`, inline: true },
      { name: "Plan", value: `\`${plan.toUpperCase()}\``, inline: true },
      { name: "Duration", value: days === 0 ? "Lifetime" : `${days} days`, inline: true },
      { name: "Admin", value: creator, inline: true },
    ],
    0x3498db,
  ).catch(() => {});
}

export function notifyKeyAction(keyId: string, action: string, admin: string): void {
  sendWebhook(
    "audit",
    "⚙️ License Key Updated",
    `Key **\`${keyId}\`** was updated: **${action.toUpperCase()}**.`,
    [
      { name: "Key ID", value: `\`${keyId}\``, inline: true },
      { name: "Action", value: `\`${action}\``, inline: true },
      { name: "Admin", value: admin, inline: true },
    ],
    action === "revoke" || action === "delete" ? 0xe74c3c : 0xf1c40f,
  ).catch(() => {});
}

export function notifyUserAction(target: string, action: string, admin: string, reason?: string): void {
  const fields: EmbedField[] = [
    { name: "Target", value: `\`${target}\``, inline: true },
    { name: "Action", value: `\`${action}\``, inline: true },
    { name: "Admin", value: admin, inline: true },
  ];
  if (reason) {
    fields.push({ name: "Reason", value: reason, inline: false });
  }
  sendWebhook(
    "audit",
    "🛡️ User Administrative Action",
    `Administrative action performed on user/hardware.`,
    fields,
    action === "ban" || action === "delete" ? 0xe74c3c : 0xf1c40f,
  ).catch(() => {});
}

export function notifyIncomingWebhookKey(orderId: string, email: string, key: string, plan: string): void {
  sendWebhook(
    "auth",
    "🛒 Automated Store Purchase",
    `A new license was generated automatically via store webhook.`,
    [
      { name: "Order ID", value: `\`${orderId}\``, inline: true },
      { name: "Plan", value: `\`${plan.toUpperCase()}\``, inline: true },
      { name: "Customer", value: `\`${email}\``, inline: true },
      { name: "Key", value: `||${key}||`, inline: false },
    ],
    0x2ecc71,
  ).catch(() => {});
}
