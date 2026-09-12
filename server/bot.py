#!/usr/bin/env python3
"""Respect Discord Bot (py-cord).
Talks to the Deno auth server over localhost admin API.

Commands:
  /manage                   Open the Interactive Master Admin Control Panel (admin)
  /keys [status] [plan]     Browse and search license keys with pagination (admin)
  /users [status]           Browse registered users and hardware with pagination (admin)
  /genkey plan:… days:…     Create new license keys (admin)
  /revoke key:…             Revoke a key immediately and kill active sessions (admin)
  /delete-key key:…         Permanently delete a key from database (admin)
  /ban user:… [reason]      Ban an account and kill active sessions (admin)
  /unban user:…             Unban an account (admin)
  /delete-user user:…       Delete an account and unbind hardware (admin)
  /reset-hwid user:…        Allow an account to rebind to a new machine (admin)
  /rekey user:… key:…       Swap the license key on an existing account (admin)
  /userinfo user:…          View full account details with quick-action buttons (admin)
  /postbuild [notes]        Publish the latest client build to release channel (admin)
  /register key:…           Claim key and create account in modal (members)
  /login                    Authorize launcher via HWID (members)
  /review rating:…          Submit client review (members)
  /config …                 Shared configs manager
"""

import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import urllib.error
import urllib.request

import discord
from discord import ui

with open("config.json") as f:
    CFG = json.load(f)

DISCORD = CFG["discord"]
API = CFG.get("botApiUrl", "http://127.0.0.1:18443")
ADMIN_TOKEN = CFG["adminToken"]
GUILD_ID = int(DISCORD["guildId"])
ADMIN_ROLE_ID = int(DISCORD["adminRoleId"]) if DISCORD.get("adminRoleId") else None
ADMIN_USER_IDS = [int(u) for u in DISCORD.get("adminUserIds", [])]
BUILD_WEBHOOK_URL = DISCORD.get("buildWebhookUrl", "")
AUTH_WEBHOOK_URL = DISCORD.get("authWebhookUrl", "") or BUILD_WEBHOOK_URL
ALERT_WEBHOOK_URL = DISCORD.get("alertWebhookUrl", "") or AUTH_WEBHOOK_URL
AUDIT_WEBHOOK_URL = DISCORD.get("auditWebhookUrl", "") or AUTH_WEBHOOK_URL
BUYER_ROLE_ID = int(DISCORD["buyerRoleId"]) if DISCORD.get("buyerRoleId") else None

bot = discord.Bot()

def send_webhook(webhook_url: str, embed: discord.Embed, username: str = "Respect Sentinel") -> bool:
    if not webhook_url or not webhook_url.startswith("https://"):
        return False
    try:
        payload = json.dumps({"username": username, "embeds": [embed.to_dict()]}).encode()
        req = urllib.request.Request(
            webhook_url,
            data=payload,
            headers={"Content-Type": "application/json", "User-Agent": "RespectBot/2.0"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status in (200, 204)
    except Exception as e:
        print(f"[bot] webhook send failed: {e}")
        return False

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
    return datetime.datetime.fromtimestamp(ms / 1000, datetime.timezone.utc).strftime("%Y-%m-%d")

def fmt_datetime(ms):
    if not ms:
        return "never"
    return datetime.datetime.fromtimestamp(ms / 1000, datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC")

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

class PaginatorView(ui.View):
    def __init__(self, pages: list[discord.Embed], author_id: int, timeout: float = 180.0):
        super().__init__(timeout=timeout)
        self.pages = pages
        self.author_id = author_id
        self.current_page = 0
        self.update_buttons()

    def update_buttons(self):
        total = len(self.pages)
        self.first_btn.disabled = self.current_page == 0 or total <= 1
        self.prev_btn.disabled = self.current_page == 0 or total <= 1
        self.page_indicator.label = f"Page {self.current_page + 1} / {max(1, total)}"
        self.next_btn.disabled = self.current_page >= total - 1 or total <= 1
        self.last_btn.disabled = self.current_page >= total - 1 or total <= 1

    async def interaction_check(self, interaction: discord.Interaction) -> bool:
        if interaction.user.id != self.author_id:
            await interaction.response.send_message("❌ This menu belongs to someone else.", ephemeral=True)
            return False
        return True

    @ui.button(emoji="⏮️", style=discord.ButtonStyle.secondary, row=0)
    async def first_btn(self, button: ui.Button, interaction: discord.Interaction):
        self.current_page = 0
        self.update_buttons()
        await interaction.response.edit_message(embed=self.pages[self.current_page], view=self)

    @ui.button(emoji="◀️", style=discord.ButtonStyle.primary, row=0)
    async def prev_btn(self, button: ui.Button, interaction: discord.Interaction):
        if self.current_page > 0:
            self.current_page -= 1
        self.update_buttons()
        await interaction.response.edit_message(embed=self.pages[self.current_page], view=self)

    @ui.button(label="Page 1 / 1", style=discord.ButtonStyle.secondary, disabled=True, row=0)
    async def page_indicator(self, button: ui.Button, interaction: discord.Interaction):
        pass

    @ui.button(emoji="▶️", style=discord.ButtonStyle.primary, row=0)
    async def next_btn(self, button: ui.Button, interaction: discord.Interaction):
        if self.current_page < len(self.pages) - 1:
            self.current_page += 1
        self.update_buttons()
        await interaction.response.edit_message(embed=self.pages[self.current_page], view=self)

    @ui.button(emoji="⏭️", style=discord.ButtonStyle.secondary, row=0)
    async def last_btn(self, button: ui.Button, interaction: discord.Interaction):
        self.current_page = len(self.pages) - 1
        self.update_buttons()
        await interaction.response.edit_message(embed=self.pages[self.current_page], view=self)

    @ui.button(label="Close", emoji="🗑️", style=discord.ButtonStyle.danger, row=1)
    async def close_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.defer()
        await interaction.delete_original_response()

def build_key_pages(keys_data: list[dict], title: str = "License Keys Browser") -> list[discord.Embed]:
    if not keys_data:
        embed = discord.Embed(
            title=title,
            description="*No license keys found matching this query.*",
            color=0x34495E,
            timestamp=discord.utils.utcnow()
        )
        return [embed]

    ITEMS_PER_PAGE = 8
    pages = []
    total_pages = (len(keys_data) + ITEMS_PER_PAGE - 1) // ITEMS_PER_PAGE

    for i in range(0, len(keys_data), ITEMS_PER_PAGE):
        chunk = keys_data[i:i + ITEMS_PER_PAGE]
        embed = discord.Embed(
            title=f"🔑 {title}",
            description=f"Showing **{len(keys_data)}** total key(s) in database.\n",
            color=0x5865F2,
            timestamp=discord.utils.utcnow()
        )
        for k in chunk:
            st = k.get("status", "UNCLAIMED")
            status_badge = {
                "UNCLAIMED": "🔵 `UNCLAIMED`",
                "CLAIMED": "🟢 `CLAIMED`",
                "BOUND": "🟢 `BOUND`",
                "REVOKED": "🔴 `REVOKED`"
            }.get(st, f"`{st}`")

            masked = k.get("masked", "RESPECT-????")
            plan = k.get("plan", "Standard")
            exp = fmt_expiry(k.get("expiresAt"))
            tag = k.get("discordTag") or "*Unclaimed*"
            key_hash = k.get("keyHash", "")[:12]

            field_val = (
                f"**Status**: {status_badge} • **Plan**: `{plan}`\n"
                f"**Owner**: {tag} • **Expires**: `{exp}`\n"
                f"**Hash**: `{key_hash}…`"
            )
            embed.add_field(name=f"🔑 {masked}", value=field_val, inline=False)

        embed.set_footer(text=f"Page {len(pages) + 1} of {total_pages} • Respect Licensing")
        pages.append(embed)

    return pages

def build_user_pages(users_data: list[dict], title: str = "Registered Users Browser") -> list[discord.Embed]:
    if not users_data:
        embed = discord.Embed(
            title=title,
            description="*No users found matching this query.*",
            color=0x34495E,
            timestamp=discord.utils.utcnow()
        )
        return [embed]

    ITEMS_PER_PAGE = 6
    pages = []
    total_pages = (len(users_data) + ITEMS_PER_PAGE - 1) // ITEMS_PER_PAGE

    for i in range(0, len(users_data), ITEMS_PER_PAGE):
        chunk = users_data[i:i + ITEMS_PER_PAGE]
        embed = discord.Embed(
            title=f"👥 {title}",
            description=f"Showing **{len(users_data)}** registered client account(s).\n",
            color=0x2ECC71,
            timestamp=discord.utils.utcnow()
        )
        for u in chunk:
            username = u.get("username", "unknown")
            banned = u.get("banned", False)
            ban_reason = u.get("banReason")
            status_badge = f"⛔ `BANNED` ({ban_reason})" if banned else "🟢 `ACTIVE`"
            key_masked = u.get("keyMasked", "None")
            plan = u.get("plan", "None")
            tag = u.get("discordTag") or "*None*"
            last_ip = u.get("lastIp", "N/A")
            last_login = fmt_datetime(u.get("lastLoginAt"))
            logins = u.get("loginCount", 0)
            hwid_hash = u.get("hwidHash", "")
            hwid_short = f"`{hwid_hash[:12]}…`" if hwid_hash else "*Unbound*"
            hwid_reset = " ⚠️ *(HWID Reset Pending)*" if u.get("hwidReset") else ""

            field_val = (
                f"**Status**: {status_badge}{hwid_reset}\n"
                f"**License**: `{key_masked}` (`{plan}`) • **Discord**: {tag}\n"
                f"**Hardware**: {hwid_short} • **Logins**: `{logins}`\n"
                f"**Last Login**: `{last_login}` (`{last_ip}`)"
            )
            embed.add_field(name=f"👤 `{username}`", value=field_val, inline=False)

        embed.set_footer(text=f"Page {len(pages) + 1} of {total_pages} • Respect Licensing")
        pages.append(embed)

    return pages

class GenKeyModal(ui.Modal):
    def __init__(self):
        super().__init__(title="Respect — Generate License Keys")
        self.add_item(ui.InputText(label="Plan Name", placeholder="Standard / Premium / Lifetime", value="Standard"))
        self.add_item(ui.InputText(label="Duration (Days)", placeholder="30", value="30"))
        self.add_item(ui.InputText(label="Count", placeholder="1 to 25", value="1"))

    async def callback(self, interaction: discord.Interaction):
        plan = self.children[0].value.strip() or "Standard"
        try:
            days = int(self.children[1].value.strip())
            count = max(1, min(25, int(self.children[2].value.strip())))
        except ValueError:
            return await interaction.response.send_message("❌ Days and count must be valid numbers.", ephemeral=True)

        status, data = api("/api/admin/keys", "POST", {"plan": plan, "durationDays": days, "count": count})
        if status != 201:
            return await interaction.response.send_message(f"❌ Failed: {data.get('message') or 'API error'}", ephemeral=True)

        created = data.get("created", [])
        key_lines = [f"`{c['key']}` — **{c['plan']}** ({c['durationDays']}d)" for c in created]

        embed = discord.Embed(
            title="✅ License Keys Generated",
            description=f"Generated **{len(created)}** key(s) under plan `{plan}` ({days} days):\n\n" + "\n".join(key_lines),
            color=0x2ECC71,
            timestamp=discord.utils.utcnow()
        )
        embed.set_footer(text="Distribute these keys to users to claim via /register")
        await interaction.response.send_message(embed=embed, ephemeral=True)

class RevokeKeyModal(ui.Modal):
    def __init__(self, default_key: str = ""):
        super().__init__(title="Respect — Revoke License Key")
        self.add_item(ui.InputText(
            label="Key, Key Hash, or Full Key Code",
            placeholder="RESPECT-XXXX-XXXX-XXXX or SHA256 Hash",
            value=default_key,
            min_length=8,
            max_length=128
        ))

    async def callback(self, interaction: discord.Interaction):
        raw = self.children[0].value.strip()
        if raw.upper().startswith("RESPECT-"):
            key_hash = hashlib.sha256(raw.upper().encode()).hexdigest()
        else:
            key_hash = raw

        status, data = api(f"/api/admin/keys/{key_hash}/revoke", "POST", {})
        if status == 200:
            embed = discord.Embed(
                title="🚫 Key Revoked",
                description=f"Successfully revoked key with hash `{key_hash[:16]}…`.\n\nAll linked sessions and machine bindings were terminated.",
                color=0xE74C3C,
                timestamp=discord.utils.utcnow()
            )
            await interaction.response.send_message(embed=embed, ephemeral=True)
        else:
            await interaction.response.send_message(f"❌ {data.get('message') or 'Key not found or could not be revoked'}", ephemeral=True)

class DeleteKeyModal(ui.Modal):
    def __init__(self, default_key: str = ""):
        super().__init__(title="Respect — Delete License Key Permanently")
        self.add_item(ui.InputText(
            label="Key, Key Hash, or Full Key Code",
            placeholder="RESPECT-XXXX-XXXX-XXXX or SHA256 Hash",
            value=default_key,
            min_length=8,
            max_length=128
        ))

    async def callback(self, interaction: discord.Interaction):
        raw = self.children[0].value.strip()
        if raw.upper().startswith("RESPECT-"):
            key_hash = hashlib.sha256(raw.upper().encode()).hexdigest()
        else:
            key_hash = raw

        status, data = api(f"/api/admin/keys/{key_hash}/delete", "POST", {})
        if status == 200:
            embed = discord.Embed(
                title="🗑️ Key Permanently Deleted",
                description=f"Key `{key_hash[:16]}…` has been completely removed from the database.",
                color=0xE74C3C,
                timestamp=discord.utils.utcnow()
            )
            await interaction.response.send_message(embed=embed, ephemeral=True)
        else:
            await interaction.response.send_message(f"❌ {data.get('message') or 'Key not found'}", ephemeral=True)

class BanUserModal(ui.Modal):
    def __init__(self, default_user: str = ""):
        super().__init__(title="Respect — Ban User Account")
        self.add_item(ui.InputText(label="Username", placeholder="Account username", value=default_user))
        self.add_item(ui.InputText(
            label="Ban Reason",
            placeholder="Chargeback, Leaking, Sharing, etc.",
            style=discord.InputTextStyle.long,
            required=False,
            max_length=256
        ))

    async def callback(self, interaction: discord.Interaction):
        user = self.children[0].value.strip().lower()
        reason = self.children[1].value.strip() or "Violation of terms"
        status, data = api(f"/api/admin/accounts/{user}/ban", "POST", {"reason": reason})
        if status == 200:
            embed = discord.Embed(
                title="⛔ User Banned",
                description=f"Account **`{user}`** has been banned.\n**Reason:** `{reason}`\n\nActive sessions have been killed.",
                color=0xE74C3C,
                timestamp=discord.utils.utcnow()
            )
            await interaction.response.send_message(embed=embed, ephemeral=True)
        else:
            await interaction.response.send_message(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

class UnbanUserModal(ui.Modal):
    def __init__(self, default_user: str = ""):
        super().__init__(title="Respect — Unban User Account")
        self.add_item(ui.InputText(label="Username", placeholder="Account username", value=default_user))

    async def callback(self, interaction: discord.Interaction):
        user = self.children[0].value.strip().lower()
        status, data = api(f"/api/admin/accounts/{user}/unban", "POST", {})
        if status == 200:
            embed = discord.Embed(
                title="🟢 User Unbanned",
                description=f"Account **`{user}`** has been unbanned and restored.",
                color=0x2ECC71,
                timestamp=discord.utils.utcnow()
            )
            await interaction.response.send_message(embed=embed, ephemeral=True)
        else:
            await interaction.response.send_message(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

class ResetHwidModal(ui.Modal):
    def __init__(self, default_user: str = ""):
        super().__init__(title="Respect — Reset User HWID Binding")
        self.add_item(ui.InputText(label="Username", placeholder="Account username", value=default_user))

    async def callback(self, interaction: discord.Interaction):
        user = self.children[0].value.strip().lower()
        status, data = api(f"/api/admin/accounts/{user}/reset-hwid", "POST", {})
        if status == 200:
            embed = discord.Embed(
                title="🔄 HWID Reset",
                description=f"HWID lock reset for **`{user}`**.\nThe next login from any machine will rebind their hardware.",
                color=0x3498DB,
                timestamp=discord.utils.utcnow()
            )
            await interaction.response.send_message(embed=embed, ephemeral=True)
        else:
            await interaction.response.send_message(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

class DeleteUserModal(ui.Modal):
    def __init__(self, default_user: str = ""):
        super().__init__(title="Respect — Delete Account Permanently")
        self.add_item(ui.InputText(label="Username", placeholder="Account username to delete", value=default_user))
        self.add_item(ui.InputText(label="Type 'DELETE' to confirm", placeholder="DELETE", min_length=6, max_length=6))

    async def callback(self, interaction: discord.Interaction):
        user = self.children[0].value.strip().lower()
        confirm = self.children[1].value.strip()
        if confirm != "DELETE":
            return await interaction.response.send_message("❌ Deletion aborted: you must type `DELETE` to confirm.", ephemeral=True)

        status, data = api(f"/api/admin/accounts/{user}/delete", "POST", {})
        if status == 200:
            embed = discord.Embed(
                title="🗑️ Account Deleted",
                description=f"Account **`{user}`** has been permanently deleted.\nHardware unlinked, sessions killed, and license key returned to unclaimed pool.",
                color=0xE74C3C,
                timestamp=discord.utils.utcnow()
            )
            await interaction.response.send_message(embed=embed, ephemeral=True)
        else:
            await interaction.response.send_message(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

class LookupUserModal(ui.Modal):
    def __init__(self):
        super().__init__(title="Respect — Lookup Account")
        self.add_item(ui.InputText(label="Username", placeholder="Account username to lookup"))

    async def callback(self, interaction: discord.Interaction):
        user = self.children[0].value.strip().lower()
        status, a = api(f"/api/admin/accounts/{user}")
        if status != 200:
            return await interaction.response.send_message(f"❌ Account `{user}` not found.", ephemeral=True)

        embed = build_user_card_embed(a)
        view = UserCardView(username=a["username"], is_banned=a.get("banned", False), author_id=interaction.user.id)
        await interaction.response.send_message(embed=embed, view=view, ephemeral=True)

def build_user_card_embed(a: dict) -> discord.Embed:
    u = a.get("user")
    banned = a.get("banned", False)
    ban_reason = a.get("banReason")

    embed = discord.Embed(
        title=f"👤 Account Profile: {a['username']}",
        color=0xE74C3C if banned else 0x2ECC71,
        timestamp=discord.utils.utcnow()
    )
    status_str = f"⛔ **BANNED** (`{ban_reason or 'No reason specified'}`)" if banned else "🟢 **ACTIVE**"
    embed.add_field(name="Account Status", value=status_str, inline=True)
    embed.add_field(name="Discord Tag", value=a.get("discordTag") or "*Not Linked*", inline=True)
    embed.add_field(name="Created", value=fmt_datetime(a.get("createdAt")), inline=True)

    embed.add_field(name="License Key", value=f"`{a.get('keyMasked') or 'None'}`", inline=True)
    embed.add_field(name="Plan Tier", value=f"`{a.get('plan') or 'None'}`", inline=True)
    embed.add_field(name="Key Expires", value=fmt_expiry(a.get("expiresAt")), inline=True)

    if u:
        hwid_reset_str = "⚠️ **PENDING RESET**" if u.get("hwidReset") else "🔒 **BOUND**"
        embed.add_field(name="HWID Lock Status", value=hwid_reset_str, inline=True)
        embed.add_field(name="Login Count", value=str(u.get("loginCount", 0)), inline=True)
        embed.add_field(name="Last Known IP", value=f"`{u.get('lastIp', 'N/A')}`", inline=True)
        embed.add_field(name="Bound HWID Hash", value=f"`{u.get('hwidHash', 'N/A')}`", inline=False)
        embed.add_field(name="Last Login Timestamp", value=fmt_datetime(u.get("lastLoginAt")), inline=False)
    else:
        embed.add_field(name="Machine Hardware", value="*No machine bound yet (first login pending)*", inline=False)

    embed.set_footer(text="Respect Client • Account Administration")
    return embed

class UserCardView(ui.View):
    def __init__(self, username: str, is_banned: bool, author_id: int):
        super().__init__(timeout=120.0)
        self.username = username
        self.is_banned = is_banned
        self.author_id = author_id

        self.ban_btn.label = "Unban User" if is_banned else "Ban User"
        self.ban_btn.style = discord.ButtonStyle.success if is_banned else discord.ButtonStyle.danger
        self.ban_btn.emoji = "🔓" if is_banned else "🔨"

    async def interaction_check(self, interaction: discord.Interaction) -> bool:
        if interaction.user.id != self.author_id:
            await interaction.response.send_message("❌ This menu belongs to someone else.", ephemeral=True)
            return False
        return True

    @ui.button(label="Reset HWID", emoji="🔄", style=discord.ButtonStyle.primary, row=0)
    async def reset_hwid_btn(self, button: ui.Button, interaction: discord.Interaction):
        status, data = api(f"/api/admin/accounts/{self.username}/reset-hwid", "POST", {})
        if status == 200:
            await interaction.response.send_message(f"✅ HWID lock reset for `{self.username}`.", ephemeral=True)
        else:
            await interaction.response.send_message(f"❌ {data.get('message') or 'Action failed'}", ephemeral=True)

    @ui.button(label="Ban User", emoji="🔨", style=discord.ButtonStyle.danger, row=0)
    async def ban_btn(self, button: ui.Button, interaction: discord.Interaction):
        if self.is_banned:
            status, data = api(f"/api/admin/accounts/{self.username}/unban", "POST", {})
            if status == 200:
                await interaction.response.send_message(f"✅ Unbanned `{self.username}`.", ephemeral=True)
            else:
                await interaction.response.send_message(f"❌ {data.get('message') or 'Action failed'}", ephemeral=True)
        else:
            await interaction.response.send_modal(BanUserModal(default_user=self.username))

    @ui.button(label="Rekey", emoji="🔑", style=discord.ButtonStyle.secondary, row=0)
    async def rekey_btn(self, button: ui.Button, interaction: discord.Interaction):
        class RekeyInputModal(ui.Modal):
            def __init__(self, username: str):
                super().__init__(title=f"Rekey {username}")
                self.username = username
                self.add_item(ui.InputText(label="New License Key", placeholder="RESPECT-XXXX-XXXX-XXXX"))

            async def callback(self, modal_interaction: discord.Interaction):
                new_key = self.children[0].value.strip()
                s, d = api(f"/api/admin/accounts/{self.username}/rekey", "POST", {"key": new_key})
                if s == 200:
                    await modal_interaction.response.send_message(f"✅ Rekeyed `{self.username}` to new key.", ephemeral=True)
                else:
                    await modal_interaction.response.send_message(f"❌ {d.get('message') or 'Rekey failed'}", ephemeral=True)

        await interaction.response.send_modal(RekeyInputModal(self.username))

    @ui.button(label="Delete Account", emoji="❌", style=discord.ButtonStyle.danger, row=0)
    async def delete_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(DeleteUserModal(default_user=self.username))

class ManagerDashboardView(ui.View):
    def __init__(self, author_id: int):
        super().__init__(timeout=300.0)
        self.author_id = author_id

    async def interaction_check(self, interaction: discord.Interaction) -> bool:
        if interaction.user.id != self.author_id:
            await interaction.response.send_message("❌ This dashboard is controlled by the user who invoked it.", ephemeral=True)
            return False
        return True

    @ui.button(label="Generate Keys", emoji="🔑", style=discord.ButtonStyle.primary, row=0)
    async def genkey_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(GenKeyModal())

    @ui.button(label="Revoke Key", emoji="🚫", style=discord.ButtonStyle.danger, row=0)
    async def revoke_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(RevokeKeyModal())

    @ui.button(label="Delete Key", emoji="🗑️", style=discord.ButtonStyle.danger, row=0)
    async def delete_key_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(DeleteKeyModal())

    @ui.button(label="Lookup User", emoji="👤", style=discord.ButtonStyle.secondary, row=0)
    async def lookup_user_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(LookupUserModal())

    @ui.button(label="Ban User", emoji="🔨", style=discord.ButtonStyle.danger, row=1)
    async def ban_user_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(BanUserModal())

    @ui.button(label="Unban User", emoji="🔓", style=discord.ButtonStyle.success, row=1)
    async def unban_user_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(UnbanUserModal())

    @ui.button(label="Reset HWID", emoji="🔄", style=discord.ButtonStyle.primary, row=1)
    async def reset_hwid_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(ResetHwidModal())

    @ui.button(label="Delete Account", emoji="❌", style=discord.ButtonStyle.danger, row=1)
    async def delete_acc_btn(self, button: ui.Button, interaction: discord.Interaction):
        await interaction.response.send_modal(DeleteUserModal())

    @ui.button(label="Browse Keys", emoji="📜", style=discord.ButtonStyle.secondary, row=2)
    async def list_keys_btn(self, button: ui.Button, interaction: discord.Interaction):
        status, data = api("/api/admin/keys")
        if status != 200:
            return await interaction.response.send_message("❌ Could not fetch keys.", ephemeral=True)
        pages = build_key_pages(data.get("keys", []))
        paginator = PaginatorView(pages, author_id=interaction.user.id)
        await interaction.response.send_message(embed=pages[0], view=paginator, ephemeral=True)

    @ui.button(label="Browse Users", emoji="👥", style=discord.ButtonStyle.secondary, row=2)
    async def list_users_btn(self, button: ui.Button, interaction: discord.Interaction):
        status, data = api("/api/admin/users")
        if status != 200:
            return await interaction.response.send_message("❌ Could not fetch users.", ephemeral=True)
        pages = build_user_pages(data.get("users", []))
        paginator = PaginatorView(pages, author_id=interaction.user.id)
        await interaction.response.send_message(embed=pages[0], view=paginator, ephemeral=True)

    @ui.button(label="Post Build", emoji="🚀", style=discord.ButtonStyle.primary, row=2)
    async def post_build_btn(self, button: ui.Button, interaction: discord.Interaction):
        jar_path = find_latest_jar()
        if not jar_path or not jar_path.exists():
            return await interaction.response.send_message("❌ No client build found on server. Run `./build.sh` first.", ephemeral=True)

        class NotesModal(ui.Modal):
            def __init__(self):
                super().__init__(title="Publish Build to Channel")
                self.add_item(ui.InputText(
                    label="Release Notes / Changelog (Optional)",
                    placeholder="Describe what is new in this build...",
                    style=discord.InputTextStyle.long,
                    required=False
                ))

            async def callback(self, modal_interaction: discord.Interaction):
                notes = self.children[0].value.strip() or None
                channel = bot.get_channel(BUILD_CHANNEL_ID)
                if not channel:
                    try:
                        channel = await bot.fetch_channel(BUILD_CHANNEL_ID)
                    except Exception as e:
                        return await modal_interaction.response.send_message(f"❌ Channel {BUILD_CHANNEL_ID} error: {e}", ephemeral=True)

                embed = create_build_embed(jar_path, notes=notes)
                file = discord.File(str(jar_path), filename=jar_path.name)
                git = get_git_info()
                msg = await channel.send(
                    content=f"✨ **New Client Build Available!** (`{git['hash']}` on `{git['branch']}`)",
                    embed=embed,
                    file=file
                )
                await modal_interaction.response.send_message(
                    f"✅ Published `{jar_path.name}` to {channel.mention} ([Jump]({msg.jump_url}))",
                    ephemeral=True
                )

        await interaction.response.send_modal(NotesModal())

    @ui.button(label="Refresh Stats", emoji="🔄", style=discord.ButtonStyle.secondary, row=2)
    async def refresh_btn(self, button: ui.Button, interaction: discord.Interaction):
        embed = build_dashboard_embed()
        await interaction.response.edit_message(embed=embed, view=self)

def build_dashboard_embed() -> discord.Embed:
    status, stats = api("/api/admin/stats")
    if status != 200:
        stats = {}

    total_accs = stats.get("totalAccounts", 0)
    active_users = stats.get("activeUsers", 0)
    banned_accs = stats.get("bannedAccounts", 0)

    total_keys = stats.get("totalKeys", 0)
    unclaimed = stats.get("unclaimedKeys", 0)
    claimed = stats.get("claimedKeys", 0)
    revoked = stats.get("revokedKeys", 0)
    total_machines = stats.get("totalMachines", 0)

    embed = discord.Embed(
        title="👑 Respect Client — Master Control Panel",
        description="Select an administrative action from the menu below to manage license keys, accounts, machines, or publish builds.",
        color=0x5865F2,
        timestamp=discord.utils.utcnow()
    )

    embed.add_field(
        name="👥 Account Statistics",
        value=f"• **Total Accounts:** `{total_accs}`\n• **Active Users:** `{active_users}`\n• **Banned Users:** `{banned_accs}`",
        inline=True
    )
    embed.add_field(
        name="🔑 License Key Inventory",
        value=f"• **Total Keys:** `{total_keys}`\n• **Unclaimed:** `{unclaimed}`\n• **Claimed / Active:** `{claimed}`\n• **Revoked:** `{revoked}`",
        inline=True
    )
    embed.add_field(
        name="🖥️ Hardware & Server",
        value=f"• **Bound Machines:** `{total_machines}` HWIDs\n• **API Gateway:** `🟢 Online (Port 18443)`\n• **Guild ID:** `{GUILD_ID}`",
        inline=True
    )

    embed.set_footer(text="Respect Administration Console • Real-time Auth KV")
    return embed

@bot.slash_command(
    name="manage",
    guild_ids=[GUILD_ID],
    description="(Admin) Open the interactive Master Management Dashboard"
)
async def manage_command(ctx: discord.ApplicationContext):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    embed = build_dashboard_embed()
    view = ManagerDashboardView(author_id=ctx.author.id)
    await ctx.respond(embed=embed, view=view, ephemeral=True)

@bot.slash_command(
    name="admin",
    guild_ids=[GUILD_ID],
    description="(Admin) Alias for /manage control dashboard"
)
async def admin_dashboard_command(ctx: discord.ApplicationContext):
    await manage_command(ctx)

@bot.slash_command(name="genkey", guild_ids=[GUILD_ID], description="(Admin) Create license keys")
async def genkey(
    ctx: discord.ApplicationContext,
    plan: discord.Option(str, "Plan name (e.g. Standard, Premium, Lifetime)", default="Standard"),
    days: discord.Option(int, "Duration in days", default=30),
    count: discord.Option(int, "Number of keys to generate (1-25)", default=1)
):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api("/api/admin/keys", "POST", {"plan": plan, "durationDays": days, "count": count})
    if status != 201:
        return await ctx.respond(f"❌ Failed: {data.get('message') or 'API error'}", ephemeral=True)
    lines = [f"`{c['key']}` — **{c['plan']}** ({c['durationDays']}d)" for c in data.get("created", [])]
    embed = discord.Embed(
        title="✅ License Keys Generated",
        description="\n".join(lines),
        color=0x2ECC71,
        timestamp=discord.utils.utcnow()
    )
    await ctx.respond(embed=embed, ephemeral=True)

@bot.slash_command(name="revoke", guild_ids=[GUILD_ID], description="(Admin) Revoke a license key immediately")
async def revoke(ctx: discord.ApplicationContext, key: discord.Option(str, "License key (RESPECT-XXXX...) or key hash")):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    raw = key.strip()
    key_hash = hashlib.sha256(raw.upper().encode()).hexdigest() if raw.upper().startswith("RESPECT-") else raw
    status, data = api(f"/api/admin/keys/{key_hash}/revoke", "POST", {})
    if status == 200:
        await ctx.respond(f"✅ Key `{key_hash[:16]}…` revoked. Active sessions and hardware bindings killed.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'Key not found'}", ephemeral=True)

@bot.slash_command(name="delete-key", guild_ids=[GUILD_ID], description="(Admin) Permanently delete a license key from DB")
async def delete_key(ctx: discord.ApplicationContext, key: discord.Option(str, "License key or key hash")):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    raw = key.strip()
    key_hash = hashlib.sha256(raw.upper().encode()).hexdigest() if raw.upper().startswith("RESPECT-") else raw
    status, data = api(f"/api/admin/keys/{key_hash}/delete", "POST", {})
    if status == 200:
        await ctx.respond(f"✅ Key `{key_hash[:16]}…` permanently deleted from database.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'Key not found'}", ephemeral=True)

@bot.slash_command(name="keys", guild_ids=[GUILD_ID], description="(Admin) Browse license keys with pagination")
async def keys(
    ctx: discord.ApplicationContext,
    status_filter: discord.Option(
        str,
        "Filter by key status",
        choices=[
            discord.OptionChoice(name="All Keys", value="ALL"),
            discord.OptionChoice(name="Unclaimed Only", value="UNCLAIMED"),
            discord.OptionChoice(name="Claimed / Bound Only", value="CLAIMED"),
            discord.OptionChoice(name="Revoked Only", value="REVOKED"),
        ],
        required=False,
        default="ALL"
    )
):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api("/api/admin/keys")
    if status != 200:
        return await ctx.respond("❌ Failed to fetch keys from auth server.", ephemeral=True)

    all_keys = data.get("keys", [])
    if status_filter != "ALL":
        if status_filter == "CLAIMED":
            all_keys = [k for k in all_keys if k.get("status") in ("CLAIMED", "BOUND")]
        else:
            all_keys = [k for k in all_keys if k.get("status") == status_filter]

    pages = build_key_pages(all_keys, title=f"License Keys ({status_filter})")
    paginator = PaginatorView(pages, author_id=ctx.author.id)
    await ctx.respond(embed=pages[0], view=paginator, ephemeral=True)

@bot.slash_command(name="users", guild_ids=[GUILD_ID], description="(Admin) Browse registered users with pagination")
async def users(
    ctx: discord.ApplicationContext,
    status_filter: discord.Option(
        str,
        "Filter users",
        choices=[
            discord.OptionChoice(name="All Users", value="ALL"),
            discord.OptionChoice(name="Active Users Only", value="ACTIVE"),
            discord.OptionChoice(name="Banned Users Only", value="BANNED"),
        ],
        required=False,
        default="ALL"
    )
):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api("/api/admin/users")
    if status != 200:
        return await ctx.respond("❌ Failed to fetch users from auth server.", ephemeral=True)

    all_users = data.get("users", [])
    if status_filter == "ACTIVE":
        all_users = [u for u in all_users if not u.get("banned", False)]
    elif status_filter == "BANNED":
        all_users = [u for u in all_users if u.get("banned", False)]

    pages = build_user_pages(all_users, title=f"Registered Users ({status_filter})")
    paginator = PaginatorView(pages, author_id=ctx.author.id)
    await ctx.respond(embed=pages[0], view=paginator, ephemeral=True)

@bot.slash_command(name="reset-hwid", guild_ids=[GUILD_ID], description="(Admin) Allow an account to rebind to a new machine")
async def reset_hwid(ctx: discord.ApplicationContext, user: discord.Option(str, "Account username")):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/reset-hwid", "POST", {})
    if status == 200:
        await ctx.respond(f"✅ HWID reset for `{user.lower()}`. Next login from any machine rebinds the account.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

@bot.slash_command(name="rekey", guild_ids=[GUILD_ID], description="(Admin) Swap the license key on an existing account")
async def rekey(ctx: discord.ApplicationContext, user: discord.Option(str, "Account username"), key: discord.Option(str, "New license key")):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/rekey", "POST", {"key": key})
    if status == 200:
        await ctx.respond(f"✅ New key applied to `{user.lower()}`. Old sessions terminated.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'Rekey failed'}", ephemeral=True)

@bot.slash_command(name="ban", guild_ids=[GUILD_ID], description="(Admin) Ban an account")
async def ban(
    ctx: discord.ApplicationContext,
    user: discord.Option(str, "Account username"),
    reason: discord.Option(str, "Ban reason", required=False, default=None)
):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/ban", "POST", {"reason": reason})
    if status == 200:
        if BUYER_ROLE_ID and ctx.guild:
            try:
                acc_status, acc_data = api(f"/api/admin/accounts/{user.lower()}")
                if acc_status == 200 and acc_data.get("discordUserId"):
                    mem = ctx.guild.get_member(int(acc_data["discordUserId"]))
                    if mem:
                        role = ctx.guild.get_role(BUYER_ROLE_ID)
                        if role and role in mem.roles:
                            await mem.remove_roles(role, reason="Respect Account Banned")
            except Exception as e:
                print(f"[bot] error revoking role on ban: {e}")
        await ctx.respond(f"✅ Banned `{user.lower()}`. Reason: `{reason or 'None'}`.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

@bot.slash_command(name="unban", guild_ids=[GUILD_ID], description="(Admin) Unban an account")
async def unban(ctx: discord.ApplicationContext, user: discord.Option(str, "Account username")):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/unban", "POST", {})
    if status == 200:
        await ctx.respond(f"✅ Unbanned `{user.lower()}`.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

@bot.slash_command(name="delete-user", guild_ids=[GUILD_ID], description="(Admin) Permanently delete an account and free its key")
async def delete_user(ctx: discord.ApplicationContext, user: discord.Option(str, "Account username")):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, data = api(f"/api/admin/accounts/{user.lower()}/delete", "POST", {})
    if status == 200:
        await ctx.respond(f"✅ Account `{user.lower()}` has been deleted and its key returned to unclaimed pool.", ephemeral=True)
    else:
        await ctx.respond(f"❌ {data.get('message') or 'Account not found'}", ephemeral=True)

@bot.slash_command(name="userinfo", guild_ids=[GUILD_ID], description="(Admin) Full account status with action buttons")
async def userinfo(ctx: discord.ApplicationContext, user: discord.Option(str, "Account username")):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)
    status, a = api(f"/api/admin/accounts/{user.lower()}")
    if status != 200:
        return await ctx.respond(f"❌ Account `{user.lower()}` not found.", ephemeral=True)

    embed = build_user_card_embed(a)
    view = UserCardView(username=a["username"], is_banned=a.get("banned", False), author_id=ctx.author.id)
    await ctx.respond(embed=embed, view=view, ephemeral=True)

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
            role_msg = ""
            if BUYER_ROLE_ID and interaction.guild:
                try:
                    member = interaction.guild.get_member(interaction.user.id)
                    if member:
                        role = interaction.guild.get_role(BUYER_ROLE_ID)
                        if role and role not in member.roles:
                            await member.add_roles(role, reason="Respect License Claimed")
                            role_msg = "\n🎉 **Role Assigned**: You have been granted the Customer role!"
                except Exception as e:
                    print(f"[bot] failed to assign role: {e}")
            await interaction.response.send_message(
                f"✅ Account created!\n\nUsername: `{username}`{role_msg}\n\n"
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
    lines = [f"• `{c['name']}` — code `{c['shareCode']}`" for c in cfgs]
    await ctx.respond("Your shared configs:\n" + "\n".join(lines), ephemeral=True)

@config_group.command(name="upload", description="Store a config under your account and get a share code")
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

def find_latest_jar() -> Path | None:
    candidates_dirs = [
        Path(__file__).resolve().parent.parent / "build" / "libs",
        Path(__file__).resolve().parent / "build" / "libs",
        Path("build/libs"),
        Path("../build/libs"),
    ]
    for d in candidates_dirs:
        if d.exists():
            obf = d / "respect-b2-b2.0-obf.jar"
            if obf.exists():
                return obf
            normal = d / "respect-b2-b2.0.jar"
            if normal.exists():
                return normal
            jars = [j for j in d.glob("*.jar") if not j.name.endswith("-sources.jar") and not j.name.endswith("-dev.jar")]
            if jars:
                jars.sort(key=lambda p: p.stat().st_mtime, reverse=True)
                return jars[0]
    return None

def get_git_info() -> dict:
    root = Path(__file__).resolve().parent.parent
    info = {"hash": "latest", "branch": "main", "message": "Latest build", "author": "Respect Dev"}
    try:
        info["hash"] = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=root, stderr=subprocess.DEVNULL).decode().strip()
        info["branch"] = subprocess.check_output(["git", "branch", "--show-current"], cwd=root, stderr=subprocess.DEVNULL).decode().strip() or "main"
        info["message"] = subprocess.check_output(["git", "log", "-1", "--pretty=%s"], cwd=root, stderr=subprocess.DEVNULL).decode().strip()
        info["author"] = subprocess.check_output(["git", "log", "-1", "--pretty=%an"], cwd=root, stderr=subprocess.DEVNULL).decode().strip()
    except Exception:
        pass
    return info

def create_build_embed(jar_path: Path, notes: str = None) -> discord.Embed:
    jar_bytes = jar_path.read_bytes()
    size_mb = len(jar_bytes) / (1024 * 1024)
    md5_hash = hashlib.md5(jar_bytes).hexdigest()
    sha256_hash = hashlib.sha256(jar_bytes).hexdigest()
    git = get_git_info()
    is_obf = "obf" in jar_path.name

    desc = []
    if notes:
        desc.append(f"**Notes / Changes:**\n{notes}\n")
    desc.append(f"**Latest Commit:** `{git['message']}`\n**Author:** {git['author']}")

    embed = discord.Embed(
        title=f"🚀 Respect Client — Build `{git['hash']}`",
        description="\n".join(desc),
        color=0x2ecc71 if is_obf else 0x3498db,
        timestamp=discord.utils.utcnow()
    )
    embed.add_field(name="📦 Artifact", value=f"`{jar_path.name}`", inline=True)
    embed.add_field(name="⚖️ Size", value=f"`{size_mb:.2f} MB`", inline=True)
    embed.add_field(name="🌿 Branch", value=f"`{git['branch']}`", inline=True)
    embed.add_field(name="⚡ Build Mode", value="`Production (Obfuscated)`" if is_obf else "`Development`", inline=True)
    embed.add_field(name="🔒 MD5 Checksum", value=f"`{md5_hash}`", inline=False)
    embed.add_field(name="🛡️ SHA-256", value=f"`{sha256_hash}`", inline=False)
    embed.set_footer(text="Respect v2 • Fabric 1.21.4 (MC 26.1.2)")
    return embed

@bot.slash_command(
    name="postbuild",
    guild_ids=[GUILD_ID],
    description="(Admin) Post the latest client build to the release channel"
)
async def post_build(
    ctx: discord.ApplicationContext,
    notes: discord.Option(str, "Optional release notes or changelog", required=False, default=None)
):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)

    await ctx.defer(ephemeral=True)
    jar_path = find_latest_jar()
    if not jar_path or not jar_path.exists():
        return await ctx.respond("❌ No client build found. Build the client first using `./build.sh`.", ephemeral=True)

    channel = bot.get_channel(BUILD_CHANNEL_ID)
    if not channel:
        try:
            channel = await bot.fetch_channel(BUILD_CHANNEL_ID)
        except Exception as e:
            return await ctx.respond(f"❌ Could not find target channel ({BUILD_CHANNEL_ID}): {e}", ephemeral=True)

    embed = create_build_embed(jar_path, notes=notes)
    file = discord.File(str(jar_path), filename=jar_path.name)
    git = get_git_info()

    msg = await channel.send(
        content=f"✨ **New Client Build Available!** (`{git['hash']}` on `{git['branch']}`)",
        embed=embed,
        file=file
    )
    await ctx.respond(f"✅ Published build `{jar_path.name}` to {channel.mention} ([Jump to message]({msg.jump_url}))", ephemeral=True)

@bot.slash_command(name="stats", guild_ids=[GUILD_ID], description="View Respect licensing server statistics")
async def server_stats(ctx: discord.ApplicationContext):
    status, data = api("/api/admin/stats", "GET")
    if status != 200:
        return await ctx.respond("❌ Failed to fetch stats from auth server.", ephemeral=True)

    embed = discord.Embed(
        title="📊 Respect Auth Sentinel — Statistics",
        color=0x3498db,
        timestamp=datetime.datetime.now(datetime.timezone.utc)
    )
    embed.add_field(name="🔑 Total Keys", value=str(data.get("totalKeys", 0)), inline=True)
    embed.add_field(name="✨ Unclaimed Keys", value=str(data.get("unclaimedKeys", 0)), inline=True)
    embed.add_field(name="🔒 Claimed Keys", value=str(data.get("claimedKeys", 0)), inline=True)
    embed.add_field(name="🚫 Revoked Keys", value=str(data.get("revokedKeys", 0)), inline=True)
    embed.add_field(name="👥 Active Users", value=str(data.get("activeUsers", 0)), inline=True)
    embed.add_field(name="⛔ Banned Users", value=str(data.get("bannedAccounts", 0)), inline=True)
    embed.add_field(name="💻 Bound Hardware", value=str(data.get("totalUsers", 0)), inline=True)
    embed.set_footer(text="Respect Sentinel Security Core")
    await ctx.respond(embed=embed, ephemeral=False)

@bot.slash_command(name="lookup", guild_ids=[GUILD_ID], description="(Admin) Look up an account or license key")
async def lookup_cmd(
    ctx: discord.ApplicationContext,
    query: discord.Option(str, "Username or license key")
):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)

    query = query.strip()
    embed = discord.Embed(title=f"🔍 Lookup: `{query}`", color=0x3498db)

    k_status, k_data = api("/api/admin/keys/lookup", "POST", {"key": query})
    if k_status == 200:
        embed.add_field(name="Type", value="License Key", inline=True)
        embed.add_field(name="Plan", value=f"`{k_data.get('plan')}`", inline=True)
        embed.add_field(name="Status", value=f"`{k_data.get('status')}`", inline=True)
        embed.add_field(name="Expires", value=fmt_datetime(k_data.get("expiresAt")), inline=True)
        embed.add_field(name="Discord Tag", value=f"`{k_data.get('discordTag') or 'None'}`", inline=True)
        return await ctx.respond(embed=embed, ephemeral=True)

    u_status, u_data = api(f"/api/admin/accounts/{query.lower()}")
    if u_status == 200:
        embed.add_field(name="Type", value="User Account", inline=True)
        embed.add_field(name="Username", value=f"`{u_data.get('username')}`", inline=True)
        embed.add_field(name="Plan", value=f"`{u_data.get('plan')}`", inline=True)
        embed.add_field(name="Banned", value="`Yes`" if u_data.get("banned") else "`No`", inline=True)
        embed.add_field(name="Bound HWID", value=f"`{u_data.get('hwidHash', 'None')[:16]}…`", inline=True)
        embed.add_field(name="Discord User", value=f"<@{u_data.get('discordUserId')}>" if u_data.get("discordUserId") else "`None`", inline=True)
        return await ctx.respond(embed=embed, ephemeral=True)

    await ctx.respond(f"❌ Nothing found matching `{query}`.", ephemeral=True)

@bot.slash_command(name="webhook-test", guild_ids=[GUILD_ID], description="(Admin) Test configured Discord webhooks")
async def webhook_test_cmd(ctx: discord.ApplicationContext):
    if not admin_only(ctx):
        return await ctx.respond("❌ Admin only.", ephemeral=True)

    test_embed = discord.Embed(
        title="🔔 Discord Webhook Test",
        description="Testing Respect Webhook notification channels.",
        color=0x2ecc71,
        timestamp=datetime.datetime.now(datetime.timezone.utc)
    )
    test_embed.add_field(name="Triggered By", value=str(ctx.author), inline=True)
    test_embed.add_field(name="Status", value="Operational", inline=True)

    results = []
    if AUTH_WEBHOOK_URL:
        ok = send_webhook(AUTH_WEBHOOK_URL, test_embed, username="Respect Auth Test")
        results.append(f"• Auth Webhook: {'✅ Success' if ok else '❌ Failed'}")
    else:
        results.append("• Auth Webhook: ⚠️ Not configured")

    if ALERT_WEBHOOK_URL and ALERT_WEBHOOK_URL != AUTH_WEBHOOK_URL:
        ok = send_webhook(ALERT_WEBHOOK_URL, test_embed, username="Respect Alert Test")
        results.append(f"• Alert Webhook: {'✅ Success' if ok else '❌ Failed'}")

    if BUILD_WEBHOOK_URL and BUILD_WEBHOOK_URL not in (AUTH_WEBHOOK_URL, ALERT_WEBHOOK_URL):
        ok = send_webhook(BUILD_WEBHOOK_URL, test_embed, username="Respect Build Test")
        results.append(f"• Build Webhook: {'✅ Success' if ok else '❌ Failed'}")

    await ctx.respond("Webhook Test Results:\n" + "\n".join(results), ephemeral=True)

if __name__ == "__main__":
    if not DISCORD.get("enabled") or not DISCORD.get("botToken"):
        print("[bot] disabled — set discord.enabled and discord.botToken in config.json")
        raise SystemExit(0)
    bot.run(DISCORD["botToken"])
