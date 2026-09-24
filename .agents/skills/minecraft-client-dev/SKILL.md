---
name: minecraft-client-dev
description: Write or modify code in the Respect v2 Fabric Minecraft client (Java 25, Minecraft 26.1.2). Covers adding modules, settings, event handlers, mixins and bridges, HUD/render overlays, silent rotations, packet helpers, notifications, commands, and config. Use whenever a task touches this client's framework (src/main/java/kat/respect/b2) or its modules (modules/src/main/java/...).
---

# Respect v2 — Minecraft Java Client Development

Use this skill for any code change inside this repository: new modules, new events,
mixins, bridges, HUD overlays, rotation work, packet helpers, GUI, commands, or config.

Two golden rules before writing anything:

1. **Framework vs. modules are separate compilation units.** Framework code lives in
   `src/main/java/kat/respect/b2/`. Feature modules live in
   `modules/src/main/java/kat/respect/b2/module/modules/<category>/` and compile with
   `compileOnly project(':')`. Modules may use framework APIs; **the framework and
   mixins must never import a `modules.*` class** — modules are loaded dynamically at
   runtime (sometimes from encrypted remote jars), so a direct reference breaks
   production loading. Communicate through a **bridge** instead.
2. **Match the surrounding style.** Java 25, 4-space indent, `mc` guard checks first,
   comments that explain *why* (anticheat/desync reasoning), not *what*.

## Environment

| Thing | Value |
| :--- | :--- |
| Minecraft | 26.1.2 (Loom 1.17, unobfuscated Mojang names) |
| Fabric Loader / API | 0.19.2 / 0.152.1+26.1.2 |
| Java | 25 (`options.release = 25`) |
| Entrypoint | `kat.respect.b2.RespectB2Mod` (`fabric.mod.json`) |
| Dev mode | auto-detected; force with `-Drespect.dev=true`, disable with `-Drespect.forceProd=true` |

## Where things live

```
src/main/java/kat/respect/b2/
  event/        Event, EventBus, @EventHandler, EventPriority, events/*
  module/       Module base, Category, ModuleManager, setting/*, mode/ModuleMode
  bridge/       static hooks the framework/mixins use to reach modules
  mixin/        Minecraft mixins + accessor interfaces
  gui/          ClickGUI, panels, NvgUtil (2D draw facade)
  render/       Renderer2D (Mobile / Blaze3D backends)
  rotation/     rotation controllers (RotationManager, *RotController)
  util/         PacketUtil, RotationHandler, MovementUtil, ProjectionUtil, ChatUtil, ...
  command/      .commands (Command + CommandManager)
  config/       ConfigManager / ConfigSerializer
modules/src/main/java/kat/respect/b2/module/modules/
  combat/ movement/ render/ world/ misc/ client/
```

## Adding a module

1. Put the class in the right category package, e.g.
   `modules/src/main/java/kat/respect/b2/module/modules/world/MyModule.java`.
2. Extend `Module` and register settings in the constructor.
3. Register the main class in the `moduleMains` map in `modules/build.gradle`:
   ```groovy
   'world.mymodule' : 'kat.respect.b2.module.modules.world.MyModule',
   ```
   The packaging task bundles only the main class, the main class' inner classes, and
   classes under a `<mainsimplelowercase>/` subpackage. Put helpers in a subpackage
   (e.g. `world/mymodule/`) or as inner classes so they get packaged.
4. Build and run:
   ```bash
   ./gradlew :modules:packageModules
   ./gradlew runClient
   ```

See `templates/Module.java` for a complete, copyable module.

Key `Module` API (see `module/Module.java`):

- `Module(String name, String description, Category category)` — the `name` is the GUI
  label and config key; keep it stable once shipped.
- `protected final Minecraft mc` is inherited, but many modules also declare their own
  `private static final Minecraft mc = Minecraft.getInstance();` — either is fine.
- `onEnable()` / `onDisable()` — override for setup/teardown (restore state you changed).
- `addSettings(...)` / `addPublicSettings(...)`, `getSetting(name)`, `isEnabled()`.
- Modules are auto-subscribed to the `EventBus` on enable and unsubscribed on disable —
  do not subscribe manually.

### Settings

All settings extend `Setting<T>`, drive the ClickGUI automatically, and serialize by
**name** (see `config/ConfigSerializer`), so never rename a setting after release.

| Type | Constructor | Value access |
| :--- | :--- | :--- |
| `BooleanSetting` | `(name, [desc], default)` | `getValue()` |
| `NumberSetting` | `(name, [desc], a, b, c, increment)` — min/max/initial are order-independent | `getValue()`, `getValueInt/Float/Long()` |
| `RangeSetting` | `(name, min, max, minValue, maxValue, increment)` | `getMinValue()`, `getMaxValue()`, `getRandomValue()` |
| `ModeSetting` | `(name, [desc/]default, String... modes)` | `getValue()`, `isMode("X")` |
| `EnumSetting<E>` | `(name, [desc], E default)` | `getValue()`, `is(E)` |
| `ColorSetting` | `(name, [desc], 0xAARRGGBB)` | `getValue()` (ARGB int) |
| `KeySetting` | `(name, [desc], GLFW key)` | `getValue()`, `isPressed()` |
| `StringSetting` | `(name, [desc], default)` | `getValue()` |

Setting helpers: `setVisibility(Supplier<Boolean>)` to show/hide conditionally (e.g.
`advanced.setVisibility(() -> mode.isMode("Advanced"))`), and
`onChange(Consumer<T>)` to react to edits.

## Event bus

Annotate a **public, single-parameter** method with `@EventHandler`; the parameter type
must extend `kat.respect.b2.event.Event`. Optional
`@EventHandler(priority = EventPriority.HIGHEST)`.

```java
@EventHandler
public void onMotion(MotionEvent event) {
    if (event.getState() != MotionEvent.State.PRE) return;
    if (!isEnabled() || mc.player == null || mc.level == null || mc.screen != null) return;
    // ...
}
```

Built-in events (`event/events/`):

| Event | Notes |
| :--- | :--- |
| `TickEvent` | `Phase.PRE` / `POST`; fired every client tick |
| `PlayerTickEvent` | player-tick granularity |
| `MotionEvent` | `State.PRE`/`POST`; cancellable; x/y/z + yaw/pitch with setters — the main movement hook |
| `PacketEvent` | `Direction.SEND`/`RECEIVE`; cancellable; `getPacket()` |
| `KeyEvent` / `MouseButtonEvent` | raw GLFW press/release |
| `Render2DEvent` | HUD overlays; `getGraphics()`, `getTickDelta()` |
| `Render3DEvent` | world-space render pass; `getTickDelta()` |
| `AttackEvent` (`LivingEntity`), `ClickAttackEvent`, `ItemUseEvent`, `KineticHitEvent` | gameplay hooks |
| `ModuleStateChangeEvent` | another module toggled |

`EventBus` also dispatches to listeners registered on **parent** event classes for
subclass events, and skips the rest of the chain once a cancellable event is cancelled.
Use `if (!isEnabled() || ...) return;` guards even though disabled modules are
unsubscribed — it keeps behaviour correct if code paths overlap.

## Common patterns

### Movement

Hook `MotionEvent` (PRE) and use `util/MovementUtil` (`isMoving`, `getMovementYaw`,
`withStrafe`) or `player.setDeltaMovement(...)`. Don't hard-snap Y — the codebase
deliberately preserves gravity/acceleration curves; comments explain why (see `Speed`).

### Silent rotations (server-side aim)

```java
RotationHandler.setSilent(yaw, pitch, speed, RotationHandler.PRIORITY_NORMAL);
float y = RotationHandler.getSilentYaw();
// on disable:
RotationHandler.clearSilent();
```

Priorities `PRIORITY_LOW/NORMAL/HIGH/HIGHEST` arbitrate when several modules fight for
rotation in the same tick. `speed >= 10` snaps instantly. Camera rendering is
interpolated separately (`getRenderYaw/Pitch`) — never read silent angles for on-screen
camera math.

### Sending packets / interacting

Use `util/PacketUtil` rather than touching the connection directly:
`send(Packet)`, `sendSwing()`, `sendRot(...)`, `sendUseItem(...)`, `placeBlock(hit)`,
`attackEntity(entity)`, `setSelectedSlot(slot)`, `sendChat(...)`. Inventory/menu clicks
through silent context are deliberately rate-limited (`InventoryUtil.tryAcquireSilentClick`);
preserve that throttle rather than bypassing it.

### Attacking (combat)

`mc.gameMode.attack(player, target)` followed by `player.swing(InteractionHand.MAIN_HAND)`.
Prefer the utilities in `util/CombatTargetUtil`, `TargetCache`, `TargetUtil` for target
selection, and respect `PacketUtil.lastSlotSwapGameTime()` (never attack on a swap tick).

### HUD / 2D overlays

Draw through `gui/NvgUtil` (a facade over `render/Renderer2D`). Colors are ARGB ints.

```java
@EventHandler
public void onRender2D(Render2DEvent event) {
    if (!isEnabled() || mc.player == null || mc.screen != null) return;
    int w = mc.getWindow().getGuiScaledWidth();
    int h = mc.getWindow().getGuiScaledHeight();
    NvgUtil.fillRounded(10, 10, 120, 20, 4, NvgUtil.withAlpha(color.getValue(), 200));
    NvgUtil.drawText("Label", 14, 14, 9f, 0xFFFFFFFF, NvgUtil.ALIGN_LEFT_TOP);
}
```

Useful calls: `fillRect/fillRounded/fillRoundedVarying/fillGradient`, `strokeRect/strokeRounded`,
`fillCircle/strokeCircle/drawLine/drawShadow`, `drawText/drawTextShadow/textWidth`,
`save()/restore()`, `scissor()`/`resetScissor()`, `liquidGlass(...)` (glass effect, only when
`Renderer2D.isMobileActive()`), `loadTexture/drawImage`. Color helpers: `withAlpha`, `brighten`,
`darken`, `lerpColor`.

### World-space / ESP overlays

Project world coordinates to screen with `util/ProjectionUtil`:
`worldToScreen(x,y,z)` (returns `{sx, sy, depth}` or `null` if behind camera),
`projectBox(AABB)`, `interpolatedBox(entity, partialTick)`, `partialTick()`. See the `ESP`
module for the full pattern (project box → cull offscreen → draw with `NvgUtil`).

### Notifications & chat

- `util/NotificationManager.push(title, message, NotificationManager.Type.SUCCESS, durationMs)`.
- `util/ChatUtil.info/warn/error/send` for client chat feedback. `ChatUtils` is deprecated —
  use `ChatUtil`.

## Mixins & bridges

Mixins live in `src/main/java/kat/respect/b2/mixin/` and **must be listed** in the
`client` array of `src/main/resources/respectb2.mixins.json`. Use `@Inject`/`@At`;
accessor interfaces are named `IThingAccessor` and are also listed in the JSON. Keep all
mixin logic defensive — wrap risky calls in `try/catch` as the existing mixins do.

Because the framework can't reference module classes, expose a **bridge** when a mixin
needs module state:

1. Add `kat/respect/b2/bridge/MyBridge.java` with a nested `Hook` interface and static
   `register/unregister` + a query method (model it on `XRayBridge`).
2. Have the module implement `MyBridge.Hook` and call `MyBridge.register(this)` in
   `onEnable()` / `unregister(this)` in `onDisable()`.
3. Call the bridge from the mixin (or framework code).

Templates: `templates/Mixin.java`, `templates/Bridge.java`.

## Commands & GUI

- New chat command: extend `command/Command` (`Command(name, description, syntax, aliases...)`,
  implement `execute(String[] args)`) and register it in `CommandManager.init()`.
- GUI work centres on `gui/ClickGuiScreen`, `CategoryPanel`, `ModuleButton`,
  `SettingComponent`, `GuiTheme`. Settings render automatically, so most modules need no
  GUI code at all.

## Config

`ConfigSerializer` handles every built-in setting type automatically; settings and keys
save/load by name under `<game dir>/respect/configs/`, autosaving every 60s and on
shutdown. Only add custom (de)serialization if you introduce a non-setting persisted
field, and bump/guard against older configs.

## Build & verify

```bash
./gradlew build                       # compile framework
./gradlew :modules:packageModules     # package one jar per module + manifest.json
./gradlew runClient                   # dev client (depends on packageModules)
./gradlew :modules:deployModules      # copy packaged modules into server/modules/
```

Prefer the narrowest compile/test that exercises your change (`:modules:compileJava` for a
module, `build` for framework edits) before claiming success.

## Pitfalls checklist

- [ ] Framework/mixin code never imports `kat.respect.b2.module.modules.*` — use a bridge.
- [ ] New mixins are added to `respectb2.mixins.json`.
- [ ] New module registered in `moduleMains`; helper classes placed so they get packaged.
- [ ] Guard every handler: `isEnabled()`, `mc.player`, `mc.level`, and `mc.screen != null`
      for anything that sends input or draws.
- [ ] Clear silent rotations, restore changed player/camera/options state in `onDisable()`.
- [ ] Don't rename published setting names (breaks saved configs) or module names.
- [ ] Preserve packet-cadence throttles and movement curves; don't add instant Y snaps.
