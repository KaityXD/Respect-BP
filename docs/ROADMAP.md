# Roadmap

Planned additions, roughly in priority order.

## Modules

- **AutoFish** (Misc) — automatically recast and reel when a bite is detected.
- **InventorySorter** (Misc) — sort/merge the player inventory and containers, optional auto-restock.
- **HUD suite** (Interface) — arraylist, watermark, target HUD, keystrokes, armor/potion status, coords/FPS/ping, radar, plus a drag/resize HUD editor.
- **CrystalAura** (Combat) — automatic obsidian/crystal placement and detonation.
- **Surround / AutoTrap / AutoCity / BedAura** (Combat).
- **AutoReconnect / AutoRespawn / AutoTool / FastBreak** (World/Movement).
- **Search / Tracers / Trajectories / HoleESP / LogoutSpots / Waypoints** (Render).
- **AntiVoid / AutoLog** (Movement/World).
- **MiddleClickFriend / MiddleClickPearl** (Misc).

## Commands

- `.toggle <module>`, `.bind <module> <key>`, `.search <query>`, enemy list.

## Infrastructure

- New GUI categories for `PLAYER`, `EXPLOIT`, `MACRO`, `HUD` (currently hidden in `PanelModeGui` and `ClickGuiScreen`).
- In-client update checker using the build webhook.
- Auth hardening: nonce-based `/api/auth/pending`, fail-closed secrets, leaf SPKI pinning.
