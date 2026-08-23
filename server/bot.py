#!/usr/bin/env python3
"""Respect discord bot (py-cord). Talks to the Deno auth server over localhost admin API.

Commands:
  /register key:…           claim a key, pick username + password in a modal
  /login                    authorize this machine (hwid) to launch — no terminal needed
  /genkey plan:… days:… [count]   (admin)
  /keys                      (admin)
  /reset-hwid user:…         (admin)
  /ban user:… [reason]       (admin)
  /unban user:…              (admin)
  /userinfo user:…           (admin)
"""

import json
import re
import urllib.request

import discord
from discord import ui

with open("config.json") as f:
    CFG = json.load(f)

DISCORD = CFG["discord"]
API = CFG.get("botApiUrl", "http://127.0.0.1:8443")
ADMIN_TOKEN = CFG["adminToken"]
GUILD_ID = int(DISCORD["guildId"])
ADMIN_ROLE_ID = int(DISCORD["adminRoleId"]) if DISCORD.get("adminRoleId") else None
ADMIN_USER_IDS = [int(u) for u in DISCORD.get("adminUserIds", [])]

bot = discord.Bot()


def api(path, method="GET", body=None):
    req = urllib.request.Request(
        f"{API}{path}",
        method=method,
        headers={
            "Authorization": f"Bearer {ADMIN_TOKEN}",
            "Content-Type": "application/json",
        },
        data=json.dumps(body).encode() if body is not None else None,
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return r.status, json.loads(r.read() or "{}")
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read() or "{}")
        except Exception:
            return e.code, {}
    except Exception as e:
        return 0, {"error": str(e)}


def fmt_expiry(ms):
    """Millisecond timestamp -> 'YYYY-MM-DD', or 'never' when absent."""
    if not ms:
        return "never"
    import datetime
    return datetime.datetime.fromtimestamp(ms / 1000).strftime("%Y-%m-%d")


def is_admin(user: discord.User, member: discord.Member | None):
    if user.id in ADMIN_USER_IDS:
        return True
    if member and ADMIN_ROLE_ID and any(r.id == ADMIN_ROLE_ID for r in member.roles):
        return True
    return False


def admin_only(ctx):
    member = ctx.guild.get_member(ctx.author.id) if ctx.guild else None
    return is_admin(ctx.author, member)


@bot.event
async def on_ready():
    print(f"[bot] logged in as {bot.user}")
    await bot.sync_commands(guild_ids=[GUILD_ID])
    print("[bot] slash commands registered")


# ---------------------------------------------------------------------------
# /register — modal flow
# ---------------------------------------------------------------------------

class RegisterModal(ui.Modal):
    def __init__(self, key: str):
        super().__init__(title="Respect — create your account")
        self.key = key
        self.add_item(ui.InputText(
            label="Username", placeholder="a-z 0-9 _", min_length=3, max_length=16))
        self.add_item(ui.InputText(
            label="Password", placeholder="8+ characters", min_length=8, max_length=100))

    async def callback(self, interaction: discord.Interaction):
        username = self.children[0].value.strip().lower()
        password = self.children[1].value
        if not re.fullmatch(r"[a-z0-9_]{3,16}", username):
            return await interaction.response.send_message(
                "❌ Username must be 3-16 chars: a-z 0-9 _", ephemeral=True)
        status, data = api("/api/admin/accounts", "POST",
                           {"username": username, "password": password, "key": self.key,
                            "discordUserId": str(interaction.user.id),
                            "discordTag": str(interaction.user)})
        if status == 201:
            await interaction.response.send_message(
                f"✅ Account created!\n\nUsername: `{username}`\n\n"
                "You can now log in two ways:\n"
                "• terminal — the client asks for your username and password\n"
                "• no terminal? run `/login` and paste your HWID — the client unlocks itself.\n"
                "Your HWID binds automatically on first login.", ephemeral=False)
        else:
            await interaction.response.send_message(
                f"❌ {data.get('message') or data.get('error') or 'failed'}", ephemeral=True)


@bot.slash_command(name="register", guild_ids=[GUILD_ID], description="Claim your Respect key and create your account")
async def register(ctx: discord.ApplicationContext, key: str):
    status, data = api("/api/admin/keys/lookup", "POST", {"key": key})
    if status != 200:
        return await ctx.respond("❌ Invalid key.", ephemeral=True)
    if data["status"] == "REVOKED":
        return await ctx.respond("❌ This key is revoked.", ephemeral=True)
    if data["expiresAt"] and data["expiresAt"] < __import__("time").time() * 1000:
        return await ctx.respond("❌ This key is expired.", ephemeral=True)
    if data["status"] != "UNCLAIMED":
        return await ctx.respond("❌ This key was already claimed.", ephemeral=True)
    await ctx.send_modal(RegisterModal(key))


# ---------------------------------------------------------------------------
# /login — passwordless launch via HWID (no terminal needed)
# ---------------------------------------------------------------------------

class LoginModal(ui.Modal):
    def __init__(self):
        super().__init__(title="Respect — tell me your hwid")
        self.add_item(ui.InputText(
            label="Your HWID (shown in the client login window)",
            placeholder="64 hex characters — copy it from the client",
            min_length=16, max_length=256))

    async def callback(self, interaction: discord.Interaction):
        hwid = self.children[0].value.strip().lower()
        status, data = api("/api/admin/authorize", "POST", {
            "hwid": hwid,
            "discordUserId": str(interaction.user.id),
        })
        if status == 200:
            await interaction.response.send_message(
                f"✅ Launch authorized for this machine.\n\n"
                f"Start the game — the client window will unlock automatically. "
                f"The permit expires in 10 minutes.", ephemeral=True)
        else:
            await interaction.response.send_message(
                f"❌ {data.get('message') or data.get('error') or 'authorization failed'}", ephemeral=True)


@bot.slash_command(name="login", guild_ids=[GUILD_ID], description="Authorize this machine to launch the client (no terminal needed)")
async def login(ctx: discord.ApplicationContext):
    await ctx.send_modal(LoginModal())


# ---------------------------------------------------------------------------
# /renew — self-serve license renewal
# ---------------------------------------------------------------------------

@bot.slash_command(name="renew", guild_ids=[GUILD_ID], description="Swap in a new license key when yours expires (keeps everything else)")
async def renew(ctx: discord.ApplicationContext, key: str):
    status, data = api("/api/auth/renew", "POST", {
        "discordUserId": str(ctx.author.id),
        "key": key,
    })
    if status == 200:
        import datetime
        exp = datetime.datetime.fromtimestamp(data["expiresAt"] / 1000).strftime("%Y-%m-%d") if data.get("expiresAt") else "never"
        await ctx.respond(
            f"✅ Renewed! Account `{data['username']}` now runs `{data['plan']}` (expires {exp}).\n"
            f"Your username, password and machine binding are unchanged — just log in again in the client.",
            ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or data.get('error') or 'renew failed'}", ephemeral=True)


# ---------------------------------------------------------------------------
# Admin commands
# ---------------------------------------------------------------------------

@bot.slash_command(name="genkey", guild_ids=[GUILD_ID], description="Create license keys (admin)")
async def genkey(ctx: discord.ApplicationContext, plan: str, days: int, count: int = 1):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api("/api/admin/keys", "POST", {"plan": plan, "durationDays": days, "count": count})
    if status != 201:
        return await ctx.respond("❌ Failed.", ephemeral=True)
    lines = [f"`{c['key']}`  ({c['plan']}, {c['durationDays']}d)" for c in data["created"]]
    await ctx.respond(f"✅ Created {len(lines)} key(s):\n" + "\n".join(lines), ephemeral=True)


@bot.slash_command(name="keys", guild_ids=[GUILD_ID], description="List all keys (admin)")
async def keys(ctx: discord.ApplicationContext):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api("/api/admin/keys")
    if status != 200:
        return await ctx.respond("❌ Failed.", ephemeral=True)
    recent = data["keys"][:25]
    lines = [
        f"`{k['masked']}` {k['status']} {k['discordTag'] or ''} {k['plan']} "
        f"{'exp ' + fmt_expiry(k['expiresAt']) if k['expiresAt'] else 'never'}"
        for k in recent
    ]
    await ctx.respond(f"Keys ({len(data['keys'])}):\n" + ("\n".join(lines) or "none"), ephemeral=True)


@bot.slash_command(name="reset-hwid", guild_ids=[GUILD_ID], description="Allow an account to rebind to a new machine (admin)")
async def reset_hwid(ctx: discord.ApplicationContext, user: str):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/reset-hwid", "POST", {})
    if status == 200:
        await ctx.respond(f"✅ HWID reset for `{user.lower()}`. Next login from any machine rebinds the account.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'account not found'}", ephemeral=True)


@bot.slash_command(name="rekey", guild_ids=[GUILD_ID], description="Swap the license key on an existing account (admin)")
async def rekey(ctx: discord.ApplicationContext, user: str, key: str):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/rekey", "POST", {"key": key})
    if status == 200:
        await ctx.respond(
            f"✅ New key applied to `{user.lower()}`. They need to log in again — "
            f"old sessions were killed.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'rekey failed'}", ephemeral=True)


@bot.slash_command(name="ban", guild_ids=[GUILD_ID], description="Ban an account (admin)")
async def ban(ctx: discord.ApplicationContext, user: str, reason: str = None):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/ban", "POST", {"reason": reason})
    if status == 200:
        await ctx.respond(f"✅ Banned `{user.lower()}`. Their session dies on the next heartbeat.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'account not found'}", ephemeral=True)


@bot.slash_command(name="unban", guild_ids=[GUILD_ID], description="Unban an account (admin)")
async def unban(ctx: discord.ApplicationContext, user: str):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/unban", "POST", {})
    if status == 200:
        await ctx.respond(f"✅ Unbanned `{user.lower()}`.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'account not found'}", ephemeral=True)


@bot.slash_command(name="userinfo", guild_ids=[GUILD_ID], description="Full account status (admin)")
async def userinfo(ctx: discord.ApplicationContext, user: str):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, a = api(f"/api/admin/accounts/{user.lower()}")
    if status != 200:
        return await ctx.respond("❌ Account not found.", ephemeral=True)
    u = a.get("user")
    ban_suffix = f" ({a['banReason']})" if a["banReason"] else ""
    lines = [
        f"Account: `{a['username']}`{' — BANNED' if a['banned'] else ''}{ban_suffix}",
        f"Key: `{a['keyMasked'] or '?'}`",
        f"Plan: {a['plan'] or '?'} — key status {a['keyStatus'] or '?'}",
        f"Expires: {fmt_expiry(a['expiresAt'])}",
        f"Discord: {a['discordTag'] or '—'}",
    ]
    if u:
        import datetime
        last = datetime.datetime.utcfromtimestamp(u["lastLoginAt"] / 1000).strftime("%Y-%m-%d %H:%M")
        lines.append(
            f"Machine: hwid `{u['hwidHash']}`\nLast login: {last} from {u['lastIp']}\n"
            f"Logins: {u['loginCount']}\nHWID reset pending: {'yes' if u['hwidReset'] else 'no'}")
    else:
        lines.append("Machine: not bound yet")
    await ctx.respond("\n".join(lines), ephemeral=True)


# ---------------------------------------------------------------------------
# Config sharing — account-scoped, shareable by code
#   /config list           your configs + share codes
#   /config upload         store a config under your account
#   /config get <code>     fetch any shared config by code
#   /config delete <name>  remove one of your configs
# ---------------------------------------------------------------------------

config_group = bot.create_group("config", "Respect config sharing", guild_ids=[GUILD_ID])


@config_group.command(name="list", description="List your shared configs")
async def config_list(ctx: discord.ApplicationContext):
    status, data = api("/api/admin/configs/list", "POST", {"discordUserId": str(ctx.author.id)})
    if status != 200:
        return await ctx.respond(
            f"❌ {data.get('message') or 'failed'} — link your account first with /register.",
            ephemeral=True)
    cfgs = data["configs"]
    if not cfgs:
        return await ctx.respond(
            "No shared configs yet. Upload one in-game with `.config share <name>`, "
            "or here with `/config upload`.",
            ephemeral=True)
    lines = [f"`{c['name']}` — code `{c['shareCode']}`" for c in cfgs]
    await ctx.respond("Your configs:\n" + "\n".join(lines), ephemeral=True)


@config_group.command(name="upload", description="Upload a config to your account (shareable)")
async def config_upload(ctx: discord.ApplicationContext,
                        name: str,
                        content: str = None,
                        file: discord.Attachment = None):
    name = re.sub(r"[^a-zA-Z0-9_-]", "", name or "")[:32]
    if not name:
        return await ctx.respond("❌ Config name can only contain a-z 0-9 _ -", ephemeral=True)
    if content is None and file is None:
        return await ctx.respond("Paste the config JSON in the `content` option, or attach the .json file.", ephemeral=True)
    if content is None:
        try:
            content = (await file.read()).decode("utf-8")
        except Exception:
            return await ctx.respond("❌ Could not read that attachment.", ephemeral=True)
    status, data = api("/api/admin/configs/upload", "POST", {
        "discordUserId": str(ctx.author.id),
        "name": name,
        "content": content,
    })
    if status != 200:
        return await ctx.respond(f"❌ {data.get('message') or 'upload failed'}", ephemeral=True)
    await ctx.respond(
        f"✅ Config `{name}` uploaded.\nShare code: `{data['shareCode']}`\n"
        f"Import in-game with `.config import {data['shareCode']}`",
        ephemeral=True)


@config_group.command(name="get", description="Fetch any shared config by code")
async def config_get(ctx: discord.ApplicationContext, code: str):
    status, data = api("/api/admin/configs/fetch", "POST", {"code": code})
    if status != 200:
        return await ctx.respond(f"❌ {data.get('message') or 'no config with that code'}", ephemeral=True)
    import io
    filename = re.sub(r"[^a-zA-Z0-9_-]", "", data["name"]) + ".json"
    await ctx.respond(
        f"Config `{data['name']}` — import in-game with `.config import {code.upper()}`",
        file=discord.File(io.BytesIO(data["content"].encode("utf-8")), filename=filename),
        ephemeral=True)


@config_group.command(name="delete", description="Delete one of your shared configs")
async def config_delete(ctx: discord.ApplicationContext, name: str):
    status, data = api("/api/admin/configs/delete", "POST", {
        "discordUserId": str(ctx.author.id),
        "name": name,
    })
    if status != 200:
        return await ctx.respond(f"❌ {data.get('message') or 'config not found'}", ephemeral=True)
    await ctx.respond(f"✅ Deleted config `{name}`.", ephemeral=True)


# ---------------------------------------------------------------------------
# /review — Client review command
# ---------------------------------------------------------------------------

class ReviewModal(ui.Modal):
    def __init__(self, stars: int):
        super().__init__(title=f"Respect Review — {'⭐' * stars}")
        self.stars = stars
        self.add_item(ui.InputText(
            label="Your Review",
            placeholder="Tell us what you think about Respect client...",
            style=discord.InputTextStyle.long,
            min_length=10,
            max_length=1000
        ))

    async def callback(self, interaction: discord.Interaction):
        feedback = self.children[0].value.strip()
        star_str = "⭐" * self.stars

        embed = discord.Embed(
            title=f"Respect Client Review {star_str}",
            description=feedback,
            color=0x2ecc71 if self.stars >= 4 else (0xf1c40f if self.stars == 3 else 0xe74c3c)
        )
        embed.set_author(name=f"{interaction.user.display_name} ({interaction.user})",
                         icon_url=interaction.user.display_avatar.url if interaction.user.display_avatar else None)
        embed.add_field(name="Rating", value=f"{self.stars} / 5 ({star_str})", inline=True)
        embed.set_footer(text="Respect v2 • 100% Paste-Certified Fabric Client")
        embed.timestamp = discord.utils.utcnow()

        await interaction.response.send_message(
            f"✅ Thank you for your review, {interaction.user.mention}!",
            embed=embed,
            ephemeral=False
        )


@bot.slash_command(
    name="review",
    guild_ids=[GUILD_ID],
    description="Submit a review and rating for Respect client"
)
async def review(
    ctx: discord.ApplicationContext,
    rating: discord.Option(
        int,
        "Rating from 1 to 5 stars",
        choices=[
            discord.OptionChoice(name="⭐⭐⭐⭐⭐ (5/5 Excellent)", value=5),
            discord.OptionChoice(name="⭐⭐⭐⭐ (4/5 Great)", value=4),
            discord.OptionChoice(name="⭐⭐⭐ (3/5 Good)", value=3),
            discord.OptionChoice(name="⭐⭐ (2/5 Needs Improvement)", value=2),
            discord.OptionChoice(name="⭐ (1/5 Poor)", value=1),
        ]
    )
):
    await ctx.send_modal(ReviewModal(stars=rating))


if __name__ == "__main__":
    if not DISCORD.get("enabled") or not DISCORD.get("botToken"):
        print("[bot] disabled — set discord.enabled and discord.botToken in config.json")
        raise SystemExit(0)
    bot.run(DISCORD["botToken"])

