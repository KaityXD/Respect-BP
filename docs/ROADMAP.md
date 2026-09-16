# Roadmap

Planned additions. The `Next up` items are the current priorities.

## Next up

### HUD suite (Interface)

`Render2DEvent`, the Mobile shader renderer and the `UIEntity` framework already exist, but `INTERFACE` only has ClickGUI today.

Architecture: a `HudElement` base (position, scale, anchor, background, enabled), a `HudManager` registry, and a `HudEditorScreen` (drag / resize / snap, right-click opens per-element settings). Positions persist in `respect/gui.json`; elements render from `Render2DEvent` (or `OverlayRenderEvent` when NanoVG is active).

Elements, priority order:

- **Arraylist** — done (`client.arraylists`): nametag-style translucent background, white shadowed text, ESP-style category-coloured outline, animated entries, watermark pill, auto setting-value info (Auto/Modes/Numbers/All) in a smaller font, and full style customization (colours, radius, outline width, padding, accent bar, text case, scale).
- **Watermark** — client name, version, FPS/ping, optional custom text.
- **TargetHUD** — current `TargetSync` target: name, health bar, armor, ping, distance.
- **Keystrokes** — WASD / LMB / RMB / space / shift, CPS counters.
- **Basic info** — coords, dimension, FPS, ping, speed, TPS, facing.
- **ArmorHUD** — equipped armor pieces with durability.
- **PotionHUD** — active effects with duration and amplifier.
- **CPS** — left/right clicks per second.
- **Radar** — top-down nearby entities (uses `TargetCache`).
- **EntityList** — nearby players with distance/health, friend colors.
- **InventoryPreview / TotemCounter / PearlCounter**.
- **Binds** — active module keybinds.
- Later: scoreboard replacement, custom tab list, combo counter, session stats.

### CrystalAura (Combat)

In-house implementation (`combat.crystalaura`) with a committed action state machine: one candidate is locked in and advanced obsidian → crystal → break until it completes or invalidates (no per-tick reselection), 10-tick target memory, stable knockback window for the `Hit Before Crystal` melee phase, d-tap break gating, auto-obsidian ground-only placement, and anti-spam guards while waiting for server confirmation. Design notes and mappings: [CRYSTAL-AURA-PLAN.md](CRYSTAL-AURA-PLAN.md).

- Auto-place obsidian under the target when no valid crystal base exists.
- Auto-place end crystals on obsidian/bedrock bases.
- Auto-detonate crystals to damage the target.
- Target selection through `TargetCache`, validated with the shared `Web Check` and `Obstruction` filters.
- Rotations through `RotationHandler`; silent rotations, legit/pacing modes (place/break delays, CPS caps, click simulation), anti-weakness and silent slot swap.
- Reuse `CrystalHelper`, `CrystalOptimizer` and `PacketUtils` rather than reimplementing placement.

## Modules

- **AutoFish** (Misc) — automatically recast and reel when a bite is detected.
- **InventorySorter** (Misc) — sort/merge the player inventory and containers, optional auto-restock.
- **Surround / AutoTrap / AutoCity / BedAura** (Combat).
- **AutoReconnect / AutoRespawn / AutoTool / FastBreak** (World/Movement).
- **Search / Tracers / Trajectories / HoleESP / LogoutSpots / Waypoints** (Render).
- **AntiVoid / AutoLog** (Movement/World).
- **MiddleClickFriend / MiddleClickPearl** (Misc).

## Commands

- `.toggle <module>`, `.bind <module> <key>`, `.search <query>`, enemy list.

## Infrastructure

- Full architecture refactor plan: see [VAPE-REFACTOR.md](VAPE-REFACTOR.md) (module/submodules, value conditions, rotation claims, combat pipeline, HUD frames, profiles, inventory queue).
- Migrate remaining entity scans (`Backtrack`, `AutoCart`, `RocketDiveHandler`, `MaceKiller`, `Dtap`) onto `TargetCache`.
- In-client update checker using the build webhook.
- Auth hardening: nonce-based `/api/auth/pending`, fail-closed secrets, leaf SPKI pinning.
