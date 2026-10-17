# Respect v2

<div align="center">

![Minecraft](https://img.shields.io/badge/Minecraft-26.1.2-informational)
![Java](https://img.shields.io/badge/Java-25-orange)
![Fabric](https://img.shields.io/badge/Fabric-0.19.2%2B-dbb69c)
![License](https://img.shields.io/badge/License-CC0--1.0-lightgrey)

A client-side Fabric mod for Minecraft **26.1.2** built around a thin framework and
hot-loaded, per-session encrypted module jars served from a license/auth server.

</div>

---

## Table of Contents

- [Overview](#overview)
- [Feature Highlights](#feature-highlights)
- [Module List](#module-list)
- [Architecture](#architecture)
- [Requirements](#requirements)
- [Getting Started](#getting-started)
- [In-Game Usage](#in-game-usage)
- [Server, Auth & Discord Bot](#server-auth--discord-bot)
- [Build Tasks](#build-tasks)
- [Adding a Module](#adding-a-module)
- [Project Layout](#project-layout)
- [Documentation](#documentation)
- [License](#license)

---

## Overview

Respect v2 is a Fabric utility client with a deliberate split between the **framework**
and the **modules**:

- The distributed client jar contains only infrastructure: event bus, settings system,
  ClickGUI, mixins, rotation engine, and the module loader.
- Every feature lives in a separate module jar. Modules are packaged per-module,
  encrypted per session, downloaded at runtime, and loaded **entirely in memory** —
  no module code is ever written to disk.
- Accounts are username/password based, bound to a machine HWID, and managed through
  a Deno auth server with a Discord bot and admin panel.

The project also supports two auth-free build modes for development and offline use:

| Mode | Command | Description |
| :--- | :--- | :--- |
| **Dev** | `./build.sh --dev` | No secrets baked in, modules loaded from `modules/build/libs`. |
| **Self-contained** | `./build.sh --self-contained` | Modules bundled inside the jar, no auth server contacted. |
| **Production** | `./build.sh` | Reads secrets from `server/config.json`, builds and obfuscates the client. |

---

## Feature Highlights

- **Combat suite** — KillAura, AimAssist, TriggerBot, Crystal and manual Crystal
  optimization, Anchor/SafeAnchor, Mace tools, AutoPot, Velocity, and more.
- **Movement** — Fly, Speed, Freeze, TargetStrafe, DiveBomb, PearlCatch, JumpReset.
- **Render** — ESP family (players, storage, blocks, chunks, stashes), XRay, FreeCam,
  FreeLook, JumpCircles.
- **Custom render engine** — an instanced OpenGL 3.3+ pipeline with SDF rounded
  rectangles, SDF fonts/icons, liquid-glass panels, and dual Kawase blur. It replaces
  Minecraft's immediate-mode GUI drawing for the client's overlays and ClickGUI.
- **Remote module delivery** — Ed25519-signed manifests, AES-256-GCM per-session
  module encryption, TLS SPKI pinning, and in-memory class loading.
- **Config system** — named JSON configs, cloud sharing/import with share codes.
- **Discord integration** — Rich Presence, plus a management bot for key
  generation, account registration, HWID resets, and bans.

---

## Module List

### Combat

| | | | |
| :--- | :--- | :--- | :--- |
| KillAura | AimAssist | AntiBot | TriggerBot |
| Crystal | CrystalOptimizer | Dtap | ShieldStun |
| StunWeb | Anchor | SafeAnchor | MaceSwap |
| MaceKiller | LungeAssist | AutoMace | WTap |
| Reach | Hitbox | HitFlick | Backtrack |
| AutoClicker | Criticals | KnockbackDelay | AutoPot |
| AutoPotRefill | AutoDrain | AutoCart | Velocity |
| XbowCart | | | |

### Movement

DiveBomb · Fly · Freeze · JumpReset · KeyPearlMacro · MovementFix · PearlCatch · Speed · TargetStrafe

### Render

BlockESP · ChunkFinder · ESP · FreeCam · FreeLook · JumpCircles · StashFinder · StorageESP · XRay

### Misc

AutoInventoryTotem · DiscordPresence · Friends · HoverTotem · InvItems · Notifications · Teams · TotemOffhand

### World

FastPlace · SafeWalk · Scaffold

### Client

ClickGUI

> 58 modules are registered by default. See `modules/build.gradle` for the authoritative list.

---

## Architecture

### At a glance

```
┌──────────────────────────── client (user machine) ────────────────────────────┐
│                                                                               │
│  Minecraft + Respect framework jar (no module code)                           │
│   ├── AuthManager ──► auth terminal (username / password / HWID)              │
│   ├── RemoteModuleManager ──► manifest + encrypted jars ──┐                   │
│   ├── ModuleClassLoader (classes defined in memory only)  │                   │
│   ├── ModuleManager / EventBus / Settings                 │                   │
│   └── ClickGUI + custom instanced renderer                │                   │
│                                                           │                   │
└───────────────────────────────────────────────────────────┼───────────────────┘
                                                            │ HTTPS + SPKI pin
                                              ┌─────────────▼──────────────┐
                                              │  Deno auth server          │
                                              │  ├── HTTP API + admin panel│
                                              │  ├── Discord bot (Python)  │
                                              │  ├── KV session/user store │
                                              │  └── server/modules/*.jar  │
                                              └────────────────────────────┘
```

### Module delivery & security

| Layer | Mechanism |
| :--- | :--- |
| Transport | HTTPS with TLS SPKI pinning (client refuses any other key). |
| Server authenticity | Ed25519 signatures over canonical login payloads and the module manifest. |
| Module delivery | AES-256-GCM; key = `HKDF(masterKey, sha256("hwid:" + hwidHash), "respect:modules:" + token)` — unique per user, session, and machine. |
| Session blob | AES-256-GCM keyed by HKDF over HWID + embedded salt; copying `session.bin` to another PC fails. |
| Key storage | Server stores only SHA-256 hashes of keys/HWIDs; raw keys are shown once. |
| Embedded strings | Server URL, pins, and keys are XOR-obfuscated build-time constants. |
| Sessions | Short-lived tokens with heartbeat renewal, revocable server-side, optional single-session enforcement. |
| Integrity | Module and manifest hashes verified before class loading; watermarks stripped/checked. |

Full threat model and crypto design: [`docs/AUTH.md`](docs/AUTH.md).

### Rendering engine

The GUI and 2D overlays use a custom renderer (internally called *Mobile*): a static
unit-quad VAO with instanced attributes, a UBO projection matrix, SDF fragment shaders
for rounded rects and fonts, a liquid-glass shader with chromatic dispersion, and a
dual Kawase blur pyramid. Technical write-up: [`docs/MOBILE_GUI_METHOD.md`](docs/MOBILE_GUI_METHOD.md).

---

## Requirements

**To play / run the client**

- Minecraft **26.1.2** with Fabric Loader **0.19.2+**
- Fabric API **0.152.1+26.1.2**
- Java **25**

**To build from source**

- JDK **25** (full JDK with `jmods` for the ProGuard obfuscation step)
- Gradle wrapper is included; no system Gradle needed

**To run the server (production builds only)**

- [Deno](https://deno.com) (auth server)
- Python 3.10+ with `py-cord` (Discord bot)
- Docker and Docker Compose (optional deployment path)

---

## Getting Started

### Development build

```bash
git clone git@gitlab.com:kaityxd/respect.git
cd respect

# launches the game with the client and packaged dev modules
./gradlew runClient
```

Dev mode is detected automatically when classes are loaded from a directory, and can
be forced with `-Drespect.dev=true` (or disabled with `-Drespect.forceProd=true`).
In dev mode auth is skipped and modules are read from `modules/build/libs`.

### Self-contained build

Bundles all modules into the jar and never contacts an auth server:

```bash
./build.sh --self-contained           # build + obfuscate
./build.sh --self-contained --deploy  # also copy to a PrismLauncher instance
```

Output: `build/libs/respect-b2-b2.0-obf.jar`.

### Production build

Reads `server/config.json` and bakes the server URL, TLS pin, Ed25519 public key, and
module master key into the jar. Requires a configured server:

```bash
./build.sh                 # build + obfuscate
./build.sh --deploy        # also copy to the local Prism instance
./build.sh --no-send       # skip the Discord build upload
./build.sh --notes "..."   # attach release notes
```

The script deploys the current modules to `server/modules`, reloads the server cache,
then builds and obfuscates the client. For manual builds:

```bash
./gradlew build \
  -PrespectServerUrl=https://auth.example.com \
  -PrespectSpkiPin=<spki pin> \
  -PrespectServerPubkey=<ed25519 public key> \
  -PrespectModuleMasterKey=<module master key>
```

### Installing

1. Install Fabric Loader for Minecraft 26.1.2.
2. Drop `fabric-api` and the built `respect-b2-b2.0(-obf).jar` into your `mods` folder.
3. Launch. Production builds open the auth terminal on first run; dev and
   self-contained builds skip it.

---

## In-Game Usage

### Keybinds

| Action | Default |
| :--- | :--- |
| Open ClickGUI | `Right Shift` |
| Toggle module | Module-specific (set in the GUI) |
| Bind a module | Hover it in the ClickGUI and press a key; `Backspace` clears; `Escape` cancels |

### Commands

Chat commands use the `.` prefix and are intercepted before reaching the server.

| Command | Description |
| :--- | :--- |
| `.help` | List all commands |
| `.hwid` | Show your HWID and copy it to the clipboard |
| `.config save <name>` | Save the current config |
| `.config load <name>` | Load a saved config |
| `.config list` | List saved configs |
| `.config delete <name>` | Delete a config |
| `.config share <name>` | Upload a config and get a share code |
| `.config import <code>` | Import a config by share code |

Cloud sharing is unavailable in self-contained builds.

### Configs

Configs are stored as JSON under `<game directory>/respect/configs/`, with GUI layout
in `<game directory>/respect/gui.json`. Configs autosave every 60 seconds and on
shutdown.

---

## Server, Auth & Discord Bot

The auth stack lives in [`server/`](server/) and is documented in
[`docs/AUTH.md`](docs/AUTH.md) and [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

### Deploying

```bash
./deploy.sh              # tmux session (default)
./deploy.sh --docker     # Docker Compose
./deploy.sh --systemd    # systemd user services
```

On first run, `deploy.sh` generates `server/config.json` with fresh cryptographic
secrets. Fill in your `publicUrl`, TLS pin, and Discord settings before building a
production client.

### Managing services

```bash
./auth.sh start [--server|--bot|--with-tunnel]
./auth.sh stop  [--server|--bot]
./auth.sh status
./auth.sh attach
./auth.sh logs -s   # server logs
./auth.sh logs -b   # bot logs
```

### Publishing modules

```bash
./gradlew :modules:packageModules   # -> modules/build/libs/*.jar + manifest.json
./gradlew :modules:deployModules    # -> copies into server/modules/
```

Restart the server or call `POST /api/admin/reload-modules` to pick up changes.

### Discord bot

Slash commands registered by the bot: `/register`, `/genkey`, `/keys`,
`/reset-hwid`, `/ban`, `/unban`, `/userinfo`. Admin access is controlled by
`discord.adminRoleId` and `discord.adminUserIds` in `server/config.json`.

---

## Build Tasks

| Task | Purpose |
| :--- | :--- |
| `./gradlew build` | Compiles the framework and generates `AuthConstants`. |
| `./gradlew runClient` | Dev client; depends on `:modules:packageModules`. |
| `./gradlew :modules:packageModules` | Packages one jar per module plus `manifest.json`. |
| `./gradlew :modules:deployModules` | Copies packaged modules into `server/modules/`. |
| `./gradlew obfuscate` | Runs ProGuard over the built jar (requires a full JDK 25 with `jmods`). |
| `./gradlew generateAuthConstants` | Explicitly regenerates the obfuscated secret constants. |

Build properties of note:

| Property | Effect |
| :--- | :--- |
| `respectSelfContained=true` | Bundles modules into the jar; disables auth. |
| `respectServerUrl` | Auth server base URL. |
| `respectSpkiPin` | TLS SPKI pin (see `server/scripts/spki-pin.ts`). |
| `respectServerPubkey` | Ed25519 public key for signature verification. |
| `respectModuleMasterKey` | Master key used to derive per-session module keys. |
| `respectSessionSalt` | HKDF salt for the session blob. |
| `respectProdTest` | Forces production-style startup in `runClient`. |

---

## Adding a Module

1. Create the class under `modules/src/main/java/kat/respect/b2/module/modules/<category>/`.

```java
package kat.respect.b2.module.modules.world;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;

public class NoJump extends Module {

    private final NumberSetting delay = new NumberSetting("Delay", "Ticks between jumps", 0, 0, 20, 1);

    private static final Minecraft mc = Minecraft.getInstance();

    public NoJump() {
        super("NoJump", "Prevents jumping", Category.WORLD);
        addSettings(delay);
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (!isEnabled() || mc.player == null) return;
        // module logic
    }
}
```

2. Register it in the `moduleMains` map in `modules/build.gradle`:

```groovy
'world.nojump' : 'kat.respect.b2.module.modules.world.NoJump',
```

3. Package and test:

```bash
./gradlew :modules:packageModules
./gradlew runClient
```

Modules extending `Module` are auto-subscribed to the event bus on enable. Settings
(`BooleanSetting`, `NumberSetting`, `RangeSetting`, `ModeSetting`, `EnumSetting`,
`ColorSetting`, `KeySetting`, `StringSetting`) drive the GUI automatically.

---

## Project Layout

```
.
├── src/main/java/kat/respect/b2/
│   ├── auth/         # login, sessions, crypto, HWID, DRM
│   ├── bridge/       # small adapters between core and modules
│   ├── command/      # .commands
│   ├── config/       # config serialization
│   ├── event/        # event bus and event types
│   ├── friend/       # friend list
│   ├── gui/          # ClickGUI, components, notifications
│   ├── keybind/      # module keybinds
│   ├── loader/       # remote / bundled / dev module loaders
│   ├── mixin/        # Minecraft mixins
│   ├── module/       # Module base, categories, settings, ModuleManager
│   ├── nanovg/       # vector drawing helpers
│   ├── render/       # custom instanced renderer + shaders
│   ├── rotation/     # rotation controllers and builders
│   └── util/         # packet, rotation, math, inventory, simulation utils
├── modules/          # per-module sources + packaging/deploy Gradle pipeline
├── server/           # Deno auth server, Discord bot, module store
├── docs/             # AUTH.md, DEPLOYMENT.md, MOBILE_GUI_METHOD.md
├── build.sh          # one-command client build
├── deploy.sh         # server + bot deployment
├── auth.sh           # tmux service manager (start/stop/status/logs)
└── proguard.pro      # obfuscation config
```

---

## Documentation

| Document | Contents |
| :--- | :--- |
| [`docs/AUTH.md`](docs/AUTH.md) | License system, crypto design, API surface, threat model, secrets checklist |
| [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) | Production deployment with tmux, Docker, and systemd |
| [`docs/MOBILE_GUI_METHOD.md`](docs/MOBILE_GUI_METHOD.md) | Custom rendering architecture, shaders, and GUI integration |

---

## License

Copyright (c) 2025 KaityXD
All rights reserved.

This software is not licensed for distribution, modification, or commercial use 
without explicit written permission from the author.
