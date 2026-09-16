# Refactoring Respect v2 with Vape v4 patterns

Reference implementation: the local Vape 4.21 recovery at `/home/kaity/Vape-v4`
(read-only). Treat it as *intent and structure*, not correctness — the recovered
tree contains dead code, inverted predicates and decompiler noise. Do not copy
the `wrapper`/`mapping`/version-constraint layers; this client targets one
Minecraft version.

## 0. Principles

1. **One owner per exclusive resource.** Rotation, attack, use-item and
   render passes get a priority claim instead of free-for-all statics.
2. **Values know where they belong.** Settings self-register with their module
   or the independent-settings manager; no god-registry call sites.
3. **Dependencies are declarative.** Visibility/activation is computed from
   value conditions and reused by both logic and GUI.
4. **State machines over ad-hoc timers.** Every combat feature is a small
   explicit state machine with a post-tick validation step.
5. **Human output comes from a shared executor.** Clicks, rotations and jitter
   are centralized so modules can't each reinvent (and desync) them.
6. **HUD and config are data-driven.** Elements are modules with a frame,
   serialized by name, positioned per profile or independently.

## 1. What not to port

- `gg.vape.wrapper.*` (~400 classes), `gg.vape.mapping.*`, `MappedClasses`,
  `ForgeVersion`, `MinecraftVersionConstraint`, `native/`.
- Legacy config migration (`keybinds` vs `keybinds_2`, legacy color scaling),
  `*SwitchMap` tables, `*Compat` methods, obfuscation-marker statics.
- `DelayedModuleToggleTask` (raw thread), `MouseRotationController.waitUntilComplete`
  (blocking sleep), AWT `Color` in core types.
- Off-thread click execution as implemented: Vape's `ClickerWorker` calls
  `KeyBinding.setKeyBindState/onTick` from a worker thread. We marshal onto the
  client thread instead.

## 2. Target architecture

```
core
├── module/         Module + SubModule + Category + ModuleManager
├── value/          Value<T> hierarchy (owner-routed, conditional, serialized)
├── control/        ModuleControlClaim + SharedModuleControlClaims
├── rotation/       RotationManager + controllers + claims  (partially exists)
├── combat/         AttackStrengthTracker, AttackPacketTimingTracker, ClickEngine
├── target/         TargetManager + filters + FriendManager/EnemyManager
├── hud/            HudModule + HudManager + HudEditor
├── config/         Profile + IndependentSettingsManager
└── event/          EventBus (exists)
modules (jars)
└── one jar per top-level module; SubModules live in the same jar
```

Shared code must live in core: per-module jars only package their own package
and subfolders (`modules/build.gradle:packageModules`).

## 3. Subsystems

### 3.1 Module / SubModule composition

Vape: `Mod` (lifecycle-tied event registration, binds, values, display info,
submodule list) + `SubModule<T>` (a `Mod` that is also a mode selection; events
gated by `isEnabled() && isSelectedSubModule()`). A parent `ModeValue` adopts
submodule values and swaps them on selection
(`module/Mod.java:265-295`, `module/SubModule.java:18-51`,
`value/ModeValue.java:93-131`).

Respect: flat `Module` with `Category`; no submodules. Multi-mode modules
(`Crystal`, `AutoMace`, `Blink`, …) branch on an `EnumSetting` in one file.

Plan:
- Add `SubModule` (core) that reuses `Module` and is gated by "parent enabled
  && selected".
- `ModeSetting`/`EnumSetting` selection disables the previous submodule and
  enables the next; submodule settings are shown under the parent in the GUI.
- Keep the one-jar-per-module packaging; submodules ship inside the parent jar.

### 3.2 Value / settings system

Vape (`value/Value.java:56-208,231-311`): owner-scoped auto-registration,
hierarchical ids with aliases, `ValueCondition`/`addDependentValues`, effective
reads (`BooleanValue.getEffectiveValue()`), validators, change listeners, JSON
per type, random ranges, `EntityTargetFilterValue`, snapshots.

Respect: `Setting<?>` subclasses with `setVisibility(Supplier<Boolean>)`,
serialized by name in `ConfigManager`.

Plan:
- Keep `Setting<T>` as the base; add owner registration, `addDependentValue`,
  `getEffectiveValue`, aliases for renamed settings, change listeners, and
  persistence suppression for animated values.
- Add `RandomSetting` (RangeSetting exists) with burst/fatigue click timing for
  CPS, and `EntityTargetFilterSetting` (Players/Mobs/Peaceful/Neutral/
  IgnoreNaked/IgnoreInvisible/IgnoreBehindWalls) consumed by target selection.
- `ConfigManager` writes only non-default values and keeps old keys loading via
  aliases.

### 3.3 Rotation core

Vape (`rotation/RotationManager.java`, `MouseRotationController.java:171-215`,
`FixedRotationController.java:68-190`, `AdaptiveRotationController.java`,
`RotationControlClaim.java:14-52`):
- Controllers own pending deltas and apply movement as sensitivity-scaled
  integer mouse counts with fractional carry.
- Adaptive controllers support absolute and relative (view-relative) modes and
  graceful completion/hand-off.
- `RotationManager` brackets the player tick and motion update with the managed
  rotation, substitutes rotation for all interaction ray traces, corrects
  movement-direction yaw, handles server teleports, and schedules controller
  updates by wall-clock × sensitivity time scale.
- Claims have per-module priority and preemption (`HitFlick`/`CrystalAura` 6,
  `SilentAura` 5, scaffolds 6, Freecam 100).

Respect: `rotation/` already has `RotationManager`, adaptive/fixed/mouse
controllers, `RotationHandler` (static silent state), `RotationControlClaim`.
The refactor is to align semantics, not invent:
- Move all silent aim through `RotationManager` + controllers; delete the
  static `RotationHandler` fast path over time.
- Add mouse-step executor with fractional carry and sensitivity normalization.
- Add tick bracket + managed-rotation ray trace substitution so attacks/hits
  are evaluated under the silent rotation.
- Register priorities for every module that rotates; releases on disable.
- Keep the body-yaw/tilt behavior we already tuned (head clamp + backward
  flip) as the body-yaw layer of the manager.

### 3.4 Targeting, friends/enemies

Vape: per-module candidate loops with `isValidTarget` + `EntityTargetFilterValue`
+ comparators (distance/yaw/armor/health), target memory window, friend/enemy
managers with a persisted `targeted` flag and alias, and `TargetEntry` types
(`CrystalAuraPlacementSubModule.java:405-437,564-588`, `FriendManager.java`,
`EnemyManager.java`).

Respect: `TargetCache` (24-block cylinder, per-tick, lazy) + `TargetSync`.
Plan:
- Keep `TargetCache` as the scan source; add a `TargetManager` on top that owns
  per-module selection policy (`TargetPolicy`: priority, range, FOV, filter,
  friend/enemy, memory).
- Add `EnemyManager` and make `FriendManager` persistent (it is memory-only
  today) with a `targeted` flag and aliases; unify `{activity}`-style naming
  for the arraylist suffix once the value system lands.
- Add target memory (`lastTarget` for N ms) so brief occlusions don't drop the
  target; expose it to AutoMace and CrystalAura.

### 3.5 Combat pipeline

Vape:
- **Synthetic attack gate** (`input/AttackKeyController.requestSyntheticAttack`)
  — cancelable event every module goes through, so swap/flick/intercept modules
  can veto or replace attacks.
- **`AttackPacketTimingTracker`** — pairs outgoing attack packets with the
  target's hurt status/animation packets, exposes `expectedHurtTicks` for
  latency-aware vulnerability checks (used by HitFlick "select hits", WTap).
- **`AttackStrengthTracker`/`TrackedPlayerAttackState`** — opponent health
  prediction (recorded damage applied on hurt packet, regen/fall/splash).
- **`ClickEngine`/`ClickerWorker`** — shared click policy (CPS range, item
  limits, hold/release split, click-time jitter).
- Attack modules = tick pipeline: acquire target → validate → rotate → attack
  → post-tick validation; state machine per feature.

Respect: each module implements its own timing (`lastAttackTime`/`nextAttackDelayMs`
in `KillAura`, `AutoMace`, `HitFlick`) and attacks directly through
`PacketUtils`/`gameMode.attack`.

Plan:
- Add `AttackRequestEvent` + `SyntheticAttack` helper; route every module's
  attack through it.
- Add `AttackTimingTracker` (RTT/hurt ticks) and use it in HitFlick/Criticals/
  AutoMace vulnerability checks.
- Add a shared `ClickEngine` (client-thread scheduled; no worker thread) with
  CPS models, item limits and click jitter.
- Rewrite `KillAura`/`AimAssist`/`AutoMace`/`HitFlick` onto the pipeline.

### 3.6 HitFlick v2 (why ours is a "lame version")

Ours: trigger key + `MotionEvent`, `RotationHandler.setSilent` to a flick yaw,
one-tick hold, packet `blink` variant, CPS gate.

Vape's (`module/combat/HitFlick.java` + `hitflick/`):
- Explicit state machine `IDLE → FLICKING_AWAY → ATTACKING → IDLE` with tick
  waits and angle thresholds (`hasReachedFlickRotation` ≤6° or 5 ticks).
- Flick is a **yaw offset inside the adaptive controller**
  (`setYawOffset(flickAngle)`), not a separate rotation target; offset
  randomized, normalized, inverted when strafing with the push direction.
- Per-state **speed overrides** (`HitFlickAdaptiveRotationController.getSpeed`).
- Attack interception: physical and synthetic attack requests are cancelled
  and re-issued from the state machine, with blink holding outgoing packets and
  flushing them with the attack (`PacketDispatchGuard`).
- Movement suppression: sprint cancel, forced keys, forward-movement override.
- Vulnerability check via `AttackPacketTimingTracker`, optional "select hits"
  chance roll.
Plan (order): attack gate → timing tracker → Adaptive controller with yaw
offset → state machine → blink flush → movement overrides.

### 3.7 CrystalAura

Vape: Auto/Manual submodules, candidate state machine
(`CrystalAuraAction`/`ActionState`/`ActionCandidate`), target modes, efficiency
scoring (`damage/maxDamage` + `minEfficiency`), placement facing preference,
reach leniency toward movement, target movement + knockback prediction, ghost
crystal removal ("Predict"), rotation claim priority 6.

Respect: manual `Crystal`, `CrystalOptimizer`, `CrystalHelper`, `ExplosionUtils`,
`CombatTargetUtil`, `TargetCache`, rotation classes.

Plan: as previously noted — `CrystalAura` module with `crystalaura/` helpers
(`CrystalTargeting`, `CrystalSpotFinder`, `CrystalActionHandler`) using the
candidate state machine, efficiency scoring, facing preference, and a light
knockback/velocity prediction. Manual mode becomes a submodule.

### 3.8 HUD framework

Vape (`ui/click/frame/impl/hud/`): `HudModule` (name/group/icon/frame class),
`HudModuleFrameBase` (editor chrome, drag, selection, save),
`HudModuleConfigFrameBase` (module binding + blur + anchored settings popup),
`HudModuleConfigFrame` (sliding settings), `ActiveModuleStackFrame` (module
stack above crosshair), frame persistence by name (`{title,x,y,visible,pinned}`),
HUD editor with preview fallbacks.

Respect: `ArrayLists` is a standalone module drawing from `Render2DEvent`/
`OverlayRenderEvent`; no HUD editor, no per-element config frames.

Plan:
- `HudModule`/`HudElement` base with position/scale/anchor/background and a
  `HudManager` registry; `HudEditorScreen` with drag/snap and gear popups.
- Port `ArrayLists`, `NameTags`(renderer), then add watermark/target HUD/
  keystrokes/armor/potion/info as elements.
- Persist element positions in `gui.json` (or per-profile once profiles land),
  keyed by element id.
- Fix the Vape anti-pattern: module enable state must drive element visibility
  via a state-change listener, not only through GUI toggles.

### 3.9 Config / profiles

Vape (`config/Profile.java`, `IndependentSettingsManager.java`): profiles hold
modules/favorites/values/macros/search/frames; independent settings hold
everything global (friend/enemy lists, cleaner presets, frames when
`framePositionsPerProfile` is off); snapshots/diffs for the editor.

Respect: `ConfigManager` writes whole config JSONs + `gui.json`; no profile
diffing or scoping.

Plan:
- Add `Profile` objects with dirty tracking and non-default-only serialization;
  keep the existing file layout compatible.
- Split settings into profile vs independent scopes (owner-based registration).
- Optional cloud sync through the existing auth server later.

### 3.10 Inventory actions

Vape: staged `InventoryClickBuilder` (`window().slot().<action>().build()`),
semantic `InventoryClickQueue` recipes (move/swap/shift/drop), per-module queues
drained while a container is open, and `InventoryActionModule` arbitration so
only one module touches the container (`inventory/`, `InventoryManager.java:80-96`,
`ModManager.isOtherInventoryActionActive`).

Respect: `InventoryUtil` static helpers; modules interact inline.

Plan: add `InventoryAction`/`InventoryClickBuilder`/`InventoryClickQueue` +
`InventoryActionModule` arbitration in core; port `InvItems`, `AutoInventoryTotem`,
`AutoPotRefill` and future AutoArmor/Sorter to it.

## 4. Migration map

| Respect today | Vape reference | Action |
| :--- | :--- | :--- |
| `Module` flat | `Mod` + `SubModule` | add SubModule base + mode adoption |
| `Setting<?>`, `setVisibility` | `Value<T>`, conditions, aliases | extend base, add owner routing |
| `RotationHandler` static | `RotationManager` + controllers + claims | make controllers sole silent path |
| `TargetCache`/`TargetSync` | target loop + filter value + memory | add `TargetManager` policy layer |
| `FriendManager` (memory) | `FriendManager`/`EnemyManager` | persist, add enemy list + `targeted` |
| per-module CPS timers | `ClickEngine` + click timing | shared client-thread click executor |
| `HitFlick` v1 | `HitFlick` + `hitflick/` | state machine + yaw offset + blink flush |
| `KillAura`/`AimAssist`/`AutoMace` | `SilentAura`/`KillAura` pipeline | attack gate + PID aim + timing tracker |
| `Crystal`/`CrystalOptimizer` | `CrystalAura` candidate machine | new CrystalAura, manual as submodule |
| `ArrayLists` standalone | `HudModule` + frames + editor | HUD framework, move module to element |
| `ConfigManager` files | `Profile` + independent settings | profiles, dirty diffs, scopes |
| `InventoryUtil` inline | `InventoryClick*` + arbitration | staged click queue in core |

## 5. Phased plan

1. **Foundation** — `SubModule`, value conditions/aliases/effective values, control
   claims, rotate every rotating module through claims.
2. **Rotation** — mouse-step executor, managed tick bracket, ray-trace substitution,
   relative/adaptive completion, movement-direction correction, teleport reconciliation.
3. **Targeting** — `TargetManager` policy over `TargetCache`, persistent friend/enemy
   lists, filters, memory; port AutoMace/KillAura/AimAssist to it.
4. **Combat** — attack gate, `AttackTimingTracker`, `ClickEngine`, rewrite
   KillAura/AimAssist/AutoMace; HitFlick v2; CrystalAura.
5. **HUD** — framework + editor, port ArrayLists/NameTags/Notifications, add elements.
6. **Config/Inventory** — profiles/scopes, staged inventory clicks, cleaner.
7. **Cleanup** — delete static rotation fast path, per-module timers, duplicated scans.

## 6. Guardrails

- Never block the client thread; no worker-thread key synthesis.
- Always release claims/controllers in `onDisable`, including deferred teardown
  paths (Vape's `SilentAura` defers disable while owning the controller).
- Wrap managed-rotation mutation in try/finally.
- Don't port inverted predicates or dead code (`EnemyManager.findTargetedEnemy`,
  `HudModuleConfigFrameBase.updateSnapping`) — verify behavior before porting.
- Keep core free of `java.awt`/wrapper types; use the client's color/int types.
- Preserve our packaging rule: shared code in core, per-module helpers in the
  module's subfolder.
