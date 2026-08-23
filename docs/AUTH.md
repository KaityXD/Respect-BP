# Respect — License, HWID & Server-Side Module System

Kryton-style premium auth for the Respect b2 client.

- **Modules never ship in the client jar.** The jar users download contains only
  the framework (event bus, GUI, settings, mixins). Module implementations are
  packaged per-module, encrypted per-session, downloaded at runtime and loaded
  **entirely in memory** — nothing module-related ever touches disk.
- **Username/password accounts** bound to a machine HWID, claimed through
  Discord. Admin HWID reset, ban/revoke, rate-limited login and per-user
  session control.
- **Auth terminal**: on first run the client opens a real terminal window
  (Windows Terminal/cmd on Windows, kitty/ghostty/alacritty/konsole/gnome-terminal/
  xterm on Linux, iTerm/Terminal.app on macOS) with the Kryton-style login UI.

## Account lifecycle

```
admin creates key (panel or /genkey)
   → buyer runs /register key:… in discord → modal: username + password
   → buyer runs the client → terminal asks username/password
   → first login binds the account to the buyer's HWID
   → heartbeat keeps the session alive (60s)
```

Passwords are stored as salted **scrypt** hashes; unknown-user and wrong-password
return the same error (no account oracle).

## Architecture

```
 ┌─────────────── client (user PC) ───────────────┐      ┌──── auth server ────┐
 │ MC + framework jar (no modules)                │      │  Deno (single exe)  │
 │  ├─ AuthManager ── spawns terminal ───────────────┐   │  HTTP API + admin   │
 │  │      └─ AuthTerminal (login UI) ───────────────┼──►│  panel + Discord bot│
 │  ├─ ModuleClassLoader (in-memory classes)     │   │   │  KV store (sessions,│
 │  └─ RemoteModuleManager ── manifest+modules ──┼───┼───┼─► keys, users)      │
 └───────────────────────────────────────────────┘   │   │  server/modules/*.jar│
                                                     │   └─────────────────────┘
```

### Crypto design

| Layer | Scheme |
|---|---|
| Transport | HTTPS + **TLS SPKI pinning** (client refuses to talk to any other key) |
| Server authenticity | **Ed25519** signatures over canonical strings (login payload + module manifest). Pubkey pinned in the build |
| Module delivery | **AES-256-GCM**, key = `HKDF(masterKey, sha256("hwid:"+hwidHash), "respect:modules:"+token)` — unique per session, per user, per machine |
| Session blob | AES-256-GCM keyed by HKDF(HWID + embedded salt) — copying the blob to another PC fails |
| Key storage | Only SHA-256 hashes of keys and HWIDs stored server-side; raw key shown once |
| Strings | Server URL, pins and keys are XOR-obfuscated build-time constants (never plain in the jar) |
| Sessions | Short-lived tokens, sliding renewal on heartbeat, revocable server-side, single-session enforcement |

### Auth lifecycle

```
launch → session.bin valid? ──yes──► modules load → heartbeat loop (60s)
          │ no                             │
          ▼                                ▼ server says RESET/BANNED/REVOKED
   spawn auth terminal               lock: all modules disabled,
   (banner, HWID, key prompt)        session wiped, terminal reopens
          │
   login → server binds key↔HWID (first time) → writes session.bin
```

Offline grace: if the server is unreachable the client keeps running for
`offlineGraceHours`, then locks.

## Server setup

Requires [Deno](https://deno.com) only — no npm, no databases.

```bash
cd server
deno task gen-keys          # prints a config skeleton
# → save it as server/config.json, fill in discord token/guild/role, set publicUrl
mkdir -p modules data
deno task start             # or use ./auth.sh to manage with tmux
```

### Managing with Tmux (`./auth.sh`)

You can easily manage the Auth Server, Discord Bot, and Cloudflare Tunnel in background `tmux` sessions:

```bash
./auth.sh start               # Start auth server + discord bot in tmux
./auth.sh start --server      # Start ONLY the auth server
./auth.sh start --bot         # Start ONLY the discord bot
./auth.sh start --with-tunnel # Start server + bot + cloudflare tunnel

./auth.sh stop                # Stop all services and kill tmux session
./auth.sh stop --server       # Stop ONLY the auth server
./auth.sh stop --bot          # Stop ONLY the discord bot

./auth.sh status              # Live status and health checks
./auth.sh attach              # Attach to tmux console (Ctrl+b d to detach)
./auth.sh logs -s             # View recent server logs
./auth.sh logs -b             # View recent bot logs
```

Put it behind a TLS reverse proxy (Caddy/nginx) so clients hit
`https://auth.yourdomain.com`. Then pin the cert:

```bash
deno run --allow-net scripts/spki-pin.ts https://auth.yourdomain.com
```

## Building the client with secrets

One command bakes every secret into the jar (XOR-obfuscated):

```bash
./gradlew build \
  -PrespectServerUrl=https://auth.yourdomain.com \
  -PrespectSpkiPin=<pin from spki-pin.ts> \
  -PrespectServerPubkey=<ed25519 publicKey from config.json> \
  -PrespectModuleMasterKey=<moduleMasterKey from config.json>
```

Without the properties the build is dev-only (localhost, no pinning).

Ship `build/libs/respect-b2-b2.0.jar`. It contains **zero module code**.

## Publishing modules

```bash
./gradlew deployModules     # packages per-module jars + manifest into server/modules/
```

Restart the server (or hit `POST /api/admin/reload-modules` — the server picks
manifest changes on next request anyway via `reloadModules`).

## Discord bot

Commands register on `deno task start` (bot runs in the same process):

- `/register key:…` — user claims a key and picks username + password in a modal (required before first login)
- `/genkey plan:… days:… [count]` — admin creates keys (raw key shown once)
- `/keys` — admin listing
- `/reset-hwid user:…` — admin allows the account to rebind to a new machine
- `/ban user:… [reason]` / `/unban user:…` — admin
- `/userinfo user:…` — admin status dump

Admin = Discord role id from `config.json` (`discord.adminRoleId`) or explicit
user ids (`discord.adminUserIds`).

## Admin panel

`GET /api/admin/panel` with `Authorization: Bearer <adminToken>` (from
`server/config.json`) — key creation, key/user lists, HWID reset, ban.

## API surface

| Endpoint | Auth | Purpose |
|---|---|---|
| `POST /api/auth/login` | — | `{username, password, hwid}` → signed `{token, plan, expiresAt, …}` |
| `POST /api/auth/heartbeat` | session token | renew session; `401 RESET/BANNED/REVOKED/EXPIRED` kicks client |
| `GET /api/modules/manifest` | session token | Ed25519-signed module list |
| `GET /api/modules/download/:id` | session token | AES-GCM jar (per-session key) |
| `POST /api/admin/keys` | admin token | generate keys |
| `GET /api/admin/keys`, `/users` | admin token | listings |
| `POST /api/admin/users/:hwid/reset-hwid\|ban\|unban` | admin token | user control |
| `POST /api/admin/keys/:hash/revoke\|restore\|extend` | admin token | key control |

Login errors: `INVALID_CREDENTIALS`, `HWID_MISMATCH`, `HWID_BOUND`,
`REVOKED`, `EXPIRED`, `BANNED`, `RATE_LIMITED` (5 attempts / 5 min per IP).

## Dev workflow

```bash
./gradlew runClient
```

Dev builds (classes loaded from a directory, or `-Drespect.dev=true`) skip auth
and load plaintext module jars from `modules/build/libs/` — the client must be
built with the server running on `http://localhost:8443` for the terminal flow.

## What this protects against (honest threat model)

- **Sharing the client**: requires a valid key bound to your HWID; key → one machine.
- **Sharing modules**: jars are encrypted per-session with a key derived from the
  session token — a dumped jar blob is useless to anyone else, and decrypted
  classes exist only in memory.
- **Fake auth servers / patched hosts**: Ed25519 signature + TLS pinning.
- **Session blob copying**: encrypted with an HWID-derived key.
- **Brute forcing keys**: rate limiting + unguessable key alphabet.
- **Not protected**: a paying user dumping their own memory at runtime (inherent
  to any client-side mod — the protection is that only paying users ever *have*
  the modules at all).

## Secrets checklist

- `server/config.json` — never commit (gitignored)
- Client build properties — pass on the command line, never commit
- The `w` file at the repo root contains an old token and should be deleted
