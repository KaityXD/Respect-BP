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
| Module delivery | **AES-256-GCM**, per-session key issued INSIDE the signed login payload. The server derives it from its own master secret; the client holds **no long-lived key material** (no master key in the jar) |
| Per-user obfuscation | The server re-obfuscates the whole module set **per account** (ProGuard, unique package tag) at delivery time and caches it. A leaked jar identifies the leaker by its class names alone, and a crack built for one user's set does not match anyone else's |
| Client integrity | `server/modules/client-jar.sha256` (written by build.sh) pins the official jar's sha256; login + pending reject anything else (`TAMPERED`) |
| Session blob | AES-256-GCM keyed by HKDF(HWID + embedded salt) — copying the blob to another PC fails |
| Key storage | Only SHA-256 hashes of keys and HWIDs stored server-side; raw key shown once |
| Dev mode | Compiled into the build (`IS_DEV`): production jars have no runtime switch, no extracted-folder bypass, no `-Drespect.dev` |
| Anti-dump | Class bytes zeroed after `defineClass`; per-account watermarks retained for leak tracing; debugger/agent detection at boot and while running |
| Sessions | Short-lived tokens, sliding renewal on heartbeat, revocable server-side, single-session enforcement, IP-change tracking |

### Auth lifecycle

```
launch → tamper check (prod jar, no debugger/agent)
   → session.bin valid? ──yes──► modules load (parallel + disk cache) → heartbeat
          │ no
          ▼
   spawn auth terminal (username prefill, 2s auto-close)
   login → server binds key↔HWID → session.bin written
```

Offline grace: if the server is unreachable the client keeps running for
`offlineGraceHours`, then locks. Module jars are cached on disk encrypted
with the session key — restarts with a valid session skip downloads.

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

One command bakes every secret into the jar. No master key goes into the
client anymore — the per-session module key is issued by the server:

```bash
./gradlew build \
  -PrespectServerUrl=https://auth.yourdomain.com \
  -PrespectSpkiPin=<pin from spki-pin.ts> \
  -PrespectServerPubkey=<ed25519 publicKey from config.json>
```

Without the properties the build is dev-only (localhost, no pinning) and
compiles `IS_DEV=true` — dev mode can never be switched on at runtime in a
shipped jar.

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
- `/login` — authorize this machine (HWID) to launch — no terminal needed
- `/renew key:…` — self-serve: swap in a new key when yours expires (username, password, HWID binding all kept; no admin needed)
- `/genkey plan:… days:… [count]` — admin creates keys (raw key shown once)
- `/keys` — admin listing
- `/rekey user:… key:…` — admin: swap the key on any account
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

Dev builds are dev because the gradle build ran without prod secrets
(`IS_DEV=true` compiled in) — no runtime flags, no directory tricks. They skip
auth and load plaintext module jars from `modules/build/libs/`. To test the
real auth flow under runClient: `./gradlew runClient -PrespectProdTest`.

## What this protects against (honest threat model)

- **Sharing the client**: requires a valid key bound to your HWID; key → one machine.
- **Sharing modules**: jars are encrypted with a per-session key issued in the
  signed login payload — a dumped jar blob is useless to anyone else.
- **Fake auth servers / patched hosts**: Ed25519 signature + TLS pinning.
- **Session blob copying**: encrypted with an HWID-derived key.
- **Brute forcing keys**: rate limiting (socket-IP based, header spoofing
  fixed) + unguessable key alphabet.
- **Heap dumps**: class byte arrays are zeroed after definition, so a plain
  heap dump no longer contains plaintext module code.
- **Leak tracing**: every delivered jar carries a per-account watermark that
  the client retains in memory for the session — a leaked set of modules can
  be traced back to the account that pulled it.
- **Expired-key hell**: `/renew` keeps username/password/HWID binding; the
  only thing that changes is the key.
- **Not protected**: a paying user attaching a JVM agent and dumping classes
  directly out of the metaspace (inherent to any client-side mod — the
  protection is that only paying users ever *have* the modules at all, and
  detection/watermarks make casual redistribution traceable).

## Secrets checklist

- `server/config.json` — never commit (gitignored)
- Client build properties — pass on the command line, never commit
- `w` at the repo root used to contain an API key — **deleted from the
  working tree, but it's still in git history: rotate that key and purge
  it from history**
