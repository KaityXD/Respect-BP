# CrystalAura implementation plan

Target: Minecraft 26.1.2 (official Mojang names, no remapping), Fabric, this repo.
Module id: `combat.crystalaura`
Class: `kat.respect.b2.module.modules.combat.CrystalAura`
Helpers: `kat.respect.b2.module.modules.combat.crystalaura.*`

This document is written so an implementation can be done without re-deriving the
codebase. Every API mentioned exists in this repo today unless marked *ADD*.

---

## 1. Hard mappings reference (26.1.2)

These are the exact names in this project. They differ from older tutorials.

| Concept | Exact class / method used here |
| :--- | :--- |
| Client | `net.minecraft.client.Minecraft.getInstance()`; fields `player`, `level`, `gameMode`, `hitResult`, `crosshairPickEntity`; `mc.getConnection()`, `mc.getWindow()`, `mc.getFps()` |
| Local player | `net.minecraft.client.player.LocalPlayer` |
| Level | `net.minecraft.client.multiplayer.ClientLevel` (`mc.level`) |
| Game mode | `net.minecraft.client.multiplayer.MultiPlayerGameMode` (`mc.gameMode`): `useItemOn(LocalPlayer, InteractionHand, BlockHitResult)`, `attack(Player, Entity)`, `isDestroying()`, `startDestroyBlock(BlockPos, Direction)`, `continueDestroyBlock(BlockPos, Direction)` |
| Identifiers | `net.minecraft.resources.Identifier` — **not** `ResourceLocation`; `Identifier.fromNamespaceAndPath`, `id.getPath()`; `ResourceKey#identifier()` (not `.location()`) |
| Blocks | `net.minecraft.world.level.block.Blocks.OBSIDIAN`, `BEDROCK`, `COBWEB`; `BlockState.is(Block)`, `.isAir()`, `.canBeReplaced()` |
| Block pos | `net.minecraft.core.BlockPos`, `BlockPos.containing(double,double,double)`, `BlockPos.betweenClosed(...)`, `BlockPos.MutableBlockPos` (reused — call `.immutable()` before storing) |
| Direction | `net.minecraft.core.Direction.UP`, `.getOpposite()`, `.getStepX()/getStepY()/getStepZ()` |
| Items | `net.minecraft.world.item.Items.END_CRYSTAL`, `Items.OBSIDIAN`; `ItemStack.is(Item)`, `.isEmpty()`, `.getItem()`, `.getCount()` |
| Crystal entity | `net.minecraft.world.entity.boss.enderdragon.EndCrystal`; AABB is 2×2 centered on the entity position |
| Entities | `Entity`: `getBoundingBox()`, `getEyePosition()`, `position()`, `getX/Y/Z()`, `distanceTo(Entity)`, `distanceToSqr(Vec3)`, `isAlive()`, `isRemoved()`, `isPickable()`, `getId()`, `blockPosition()`, `getDeltaMovement()` |
| Player extras | `getHealth()`, `getAbsorptionAmount()`, `getArmorValue()`, `getAttributeValue(Holder<Attribute>)`, `getInventory()`, `getUUID()`, `getGameProfile().name()`, `getMainHandItem()`, `getOffhandItem()`, `isUsingItem()`, `isFallFlying()`, `onGround()`, `swing(InteractionHand)`, `hasEffect(Holder<MobEffect>)`, `getEffect(Holder<MobEffect>)`, `isShiftKeyDown()` |
| Inventory slots | `mc.player.getInventory().getSelectedSlot()`, `.setSelectedSlot(int)`; `PacketUtils.setSelectedSlot(int)` sends the carried-item packet |
| Attribute holders | `net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS` (it is a `Holder`; used with `getAttributeValue`) |
| Effects | `net.minecraft.world.effect.MobEffects.WEAKNESS`, `STRENGTH`, `RESISTANCE`; `MobEffectInstance.getAmplifier()` |
| Enchantments | `net.minecraft.world.item.enchantment.Enchantments.BLAST_PROTECTION` / `PROTECTION` / `KNOCKBACK` are `ResourceKey<Enchantment>`; resolve via `mc.level.registryAccess().get(key)` → `Optional<Holder.Reference<Enchantment>>`; then `EnchantmentHelper.getItemEnchantmentLevel(holder, stack)` (pattern already used in `LungeAssist.java:335-341` and `HitFlick.java:337`) |
| Hit results | `net.minecraft.world.phys.BlockHitResult`, `EntityHitResult`, `Vec3`, `AABB`, `HitResult.Type`; `BlockHitResult(Vec3 location, Direction direction, BlockPos pos, boolean inside)` constructor (used in `PacketUtils.findNeighborPlacement`) |
| Rayclip (blocks) | `mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))` |
| Rayclip (entities) | `net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(Entity source, Vec3 from, Vec3 to, AABB searchBox, Predicate<Entity> predicate, double maxDistSq)` (see `RaytraceUtil.raycastEntity`) |
| Entity queries | `mc.level.getEntities((Entity) null, AABB)`; typed `mc.level.getEntities(EntityTypeTest.forClass(LivingEntity.class), aabb, predicate, outputList, limit)` |
| Position helpers | `Vec3.atCenterOf(BlockPos)`, `Vec3.atBottomCenterOf(BlockPos)` |
| Math | `net.minecraft.util.Mth.floor/clamp/wrapDegrees/lerp` |
| Packets | `net.minecraft.network.protocol.game.ServerboundUseItemOnPacket`, `ServerboundInteractPacket`, `ServerboundMovePlayerPacket.PosRot`, `ClientboundPlayerPositionPacket`, `ClientboundTeleportEntityPacket`, `ClientboundEntityPositionSyncPacket`, `ClientboundMoveEntityPacket` |
| Events | `kg.respect.b2.event.events.MotionEvent` (PRE/POST + setters), `TickEvent`, `PacketEvent` (`Direction.SEND/RECEIVE`, `cancel()`), `Render3DEvent`; subscribe with `@EventHandler`, modules auto-subscribe on enable |
| Debug render | `Render3DEvent` + `com.mojang.blaze3d.vertex.{BufferBuilder, ByteBufferBuilder, PoseStack, VertexConsumer}` + `net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()/lines()` (pattern in `JumpCircles`) |

Mapping gotchas:
- `mc.hitResult` is the **real** crosshair result and ignores silent rotation. Never use it for aura hit validation.
- `player.getViewVector(...)` uses the real (visible) rotation. With `RotationHandler` silent aim, compute look vectors from the silent angles instead.
- `Identifier` replaces `ResourceLocation`; `ResourceKey#location()` does not exist — use `identifier()`.
- `Blocks.COBWEB` is the correct holder; `WebBlock` also exists if type checks are preferred.

---

## 2. Conventions this repo imposes

1. **One jar per module.** `modules/build.gradle` has `moduleMains`; add
   `'combat.crystalaura' : 'kat.respect.b2.module.modules.combat.CrystalAura'`.
   `packageModules` includes the main class + `CrystalAura$*` + everything under
   the subfolder `crystalaura/`. Helpers must live there.
2. Anything shared (not in the module subfolder) must be added to **core**
   (`src/main/java/...`) and is available to all modules at runtime.
3. Settings persist automatically by **setting name** in `ConfigManager`
   (`respect/configs/*.json`). New settings are backward compatible; renamed
   settings lose values unless an alias system is added.
4. Attack modules run on `MotionEvent` PRE (`KillAura`, `AutoMace`, `HitFlick`)
   because that fires inside `LocalPlayerMixin.onAiStepPre` before the movement
   packet is built. Use that, not `TickEvent`, so silent rotations are applied
   to the same tick's `ServerboundMovePlayerPacket`.
5. `Module` gives you a protected `mc` field; `onEnable()`/`onDisable()` are the
   lifecycle hooks; `addSettings(...)` registers settings and the GUI.
6. Modules may reference classes from other module jars (`AntiBot`, `Teams`)
   because the runtime defines every module jar with the same
   `ModuleClassLoader`. Those classes must be part of the shipped module set;
   core utilities (`TargetCache`, `CombatTargetUtil`, `CrystalHelper`,
   `CrystalUtils`, `ExplosionUtils`) are always available.

---

## 3. File layout

```
modules/src/main/java/kat/respect/b2/module/modules/combat/
├── CrystalAura.java                     (module: settings, lifecycle, tick phases)
└── crystalaura/
    ├── CrystalTargeting.java            (target selection + validation)
    ├── CrystalSpotFinder.java           (base/crystal/obsidian candidate search)
    ├── CrystalDamage.java               (damage, exposure, reductions, safety)
    ├── CrystalAction.java               (enum PLACE_OBSIDIAN/PLACE_CRYSTAL/BREAK_CRYSTAL)
    ├── CrystalActionState.java          (enum IDLE/PLACE_OBSIDIAN/PLACE_CRYSTAL/BREAK_CRYSTAL)
    ├── CrystalCandidate.java            (record: action, positions, damage, efficiency, entity)
    └── CrystalRotation.java             (rotation target calculation + aim gating)
```

Add to `modules/build.gradle` `moduleMains` right under `combat.crystal`:

```groovy
'combat.crystalaura' : 'kat.respect.b2.module.modules.combat.CrystalAura',
```

---

## 4. Module skeleton

```java
public final class CrystalAura extends Module {

    public enum TargetMode { DISTANCE, LOWEST_HP, ANGLE }
    public enum Priority { BREAK_FIRST, PLACE_FIRST }   // action ordering
    public enum SwapMode { SILENT, OFFHAND }            // how items are equipped

    // target
    private final EnumSetting<TargetMode> targetMode;
    private final NumberSetting range;         // 1..6, default 4.5
    private final NumberSetting placeRange;    // 1..6, default 4.5
    private final NumberSetting breakRange;    // 1..6, default 4.5
    private final NumberSetting fov;           // 360 = off
    private final BooleanSetting sameTarget;
    private final BooleanSetting targetMobs;
    private final BooleanSetting webCheck;     // reuse CombatTargetUtil
    private final EnumSetting<CombatTargetUtil.Obstruction> obstruction;

    // placement
    private final BooleanSetting autoObsidian;
    private final NumberSetting placeDelay;    // ms range
    private final NumberSetting breakDelay;    // ms range
    private final NumberSetting minTargetDamage;   // HP
    private final NumberSetting minEfficiency;     // %
    private final NumberSetting maxSelfDamage;     // HP
    private final BooleanSetting antiSuicide;
    private final BooleanSetting predict;          // target velocity + knockback prediction
    private final BooleanSetting antiWeakness;
    private final BooleanSetting silentSwap;

    // legit / pacing
    private final BooleanSetting clickSimulation;
    private final BooleanSetting pauseOnEat;
    private final BooleanSetting stopOnKill;
    private final BooleanSetting resetOnTeleport;

    // render / debug
    private final BooleanSetting showCandidates;
    private final BooleanSetting debug;

    // state
    private CrystalActionState state;
    private CrystalCandidate current;
    private long nextActionAt;
    private boolean flushing;
    private int lastTeleportTick;
}
```

Lifecycle:
- `onEnable`: reset state, clear `TargetSync` only if we set it, reset timers.
- `onDisable`: cancel silent rotation via `RotationHandler.clearSilent()` (only if
  we were the last writer — `RotationHandler` currently has no ownership; if the
  refactor lands, release the claim instead), restore the hotbar slot if we
  swapped with `silentSwap`, clear `current`.

Getters for the helper classes: `getPlaceRange().getValue()`, etc. Keep them
public like `KillAura`/`AutoMace` do.

---

## 5. Data model

```java
record CrystalCandidate(
        CrystalAction action,          // PLACE_OBSIDIAN | PLACE_CRYSTAL | BREAK_CRYSTAL
        BlockPos basePos,              // obsidian/bedrock base (or obsidian target)
        BlockPos clickPos,             // block actually clicked when placing
        Direction clickFace,           // face clicked
        Vec3 explosionCenter,          // where the explosion will be
        Entity crystal,                // non-null only for BREAK_CRYSTAL
        float targetDamage,
        float selfDamage,
        float efficiency)              // targetDamage / maxDamage
{}
```

`CrystalActionState`: `IDLE`, `PLACE_OBSIDIAN`, `PLACE_CRYSTAL`, `BREAK_CRYSTAL`.
`state != IDLE` means an action was executed and we are waiting for the world to
confirm it (crystal entity appeared / obsidian block appeared) before the next.

---

## 6. Tick flow (exact order)

All work happens in one `@EventHandler public void onMotion(MotionEvent event)`
with `event.getState() == MotionEvent.State.PRE`.

```
1. guards
   - !isEnabled() -> return
   - mc.player == null || mc.level == null || mc.screen != null -> clear + return
   - pauseOnEat && player.isUsingItem() -> return
   - stopOnKill && CrystalHelper.isDeadBodyNearby() -> return
   - player.isDeadOrDying() / player.isFallFlying() -> return
   - mc.gameMode == null || mc.gameMode.isDestroying() -> return

2. teleport reset
   - PacketEvent RECEIVE on ClientboundPlayerPositionPacket sets resetRequested=true
     (or check a tick-stamped flag set from onPacket)
   - if resetRequested: clear state, reset timers, resetRequested=false

3. target
   - target = CrystalTargeting.resolve(this, player)
   - if null: clear state and return

4. confirmation of the previous action (state != IDLE)
   - state == PLACE_OBSIDIAN  -> if level.getBlockState(basePos).is(Blocks.OBSIDIAN)
                                state = PLACE_CRYSTAL, current = candidate on same base
                                else state = IDLE, current = null
   - state == PLACE_CRYSTAL   -> if CrystalHelper.getCrystalOnBlock(basePos) != null
                                state = BREAK_CRYSTAL with that entity
                                else if now > actionDeadline: state = IDLE
   - state == BREAK_CRYSTAL   -> if crystal entity gone: state = IDLE
   - if state != IDLE: return (wait for confirmation, keeps one action in flight)

5. cooldown
   - if System.currentTimeMillis() < nextActionAt: return

6. search
   - find candidate via CrystalSpotFinder.find(this, target)
   - if none: return

7. rotate
   - CrystalRotation.aim(this, candidate) -> uses RotationHandler.setSilent(yaw, pitch, speed, PRIORITY_HIGH)
   - if not aimed within tolerance (and speed < fast threshold): return
     (rotation continues next ticks; action fires when aimed)

8. execute
   - switch (candidate.action)
       PLACE_OBSIDIAN / PLACE_CRYSTAL -> ensure item in hand, PacketUtils.placeBlock(hit)
       BREAK_CRYSTAL                  -> optional sword swap (antiWeakness), PacketUtils.attackEntity(crystal)
   - state = mapping of action
   - actionDeadline = now + 1000ms
   - nextActionAt = now + random(placeDelay|breakDelay)
   - if debug: log candidate
```

Attack through `PacketUtils` (entity id packets). Do **not** use `mc.hitResult`.

---

## 7. Target resolution (`CrystalTargeting`)

```java
static LivingEntity resolve(CrystalAura parent, LocalPlayer player) {
    // 1. shared target from other combat modules
    if (parent.getSameTarget().getValue()) {
        Entity synced = TargetSync.get();
        if (synced instanceof LivingEntity living && isValid(parent, player, living)) return living;
    }
    // 2. TargetCache (24-block cylinder, refreshed once per tick, lazy)
    LivingEntity best = null; double bestMetric = Double.MAX_VALUE;
    for (LivingEntity living : TargetCache.living()) {
        if (!isValid(parent, player, living)) continue;
        double metric = switch (parent.getTargetMode().getValue()) {
            case LOWEST_HP -> living.getHealth();
            case ANGLE     -> angleTo(player, living);   // degrees from silent yaw
            case DISTANCE  -> player.distanceToSqr(living);
        };
        if (metric < bestMetric) { bestMetric = metric; best = living; }
    }
    if (best != null) TargetSync.set(best);
    return best;
}

static boolean isValid(CrystalAura parent, LocalPlayer player, LivingEntity e) {
    if (e == null || e == player || !e.isAlive() || e.getHealth() <= 0) return false;
    if (e == mc.getCameraEntity()) return false;
    if (AntiBot.isBot(e)) return false;
    if (e instanceof Player p) {
        if (p.isCreative() || p.isSpectator()) return false;
        if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
        Teams teams = ModuleManager.INSTANCE.getModule(Teams.class);
        if (teams != null && teams.isTeammate(p)) return false;
    } else if (!parent.getTargetMobs().getValue()) return false;
    double limit = parent.getRange().getValue();
    if (player.distanceTo(e) > limit) return false;
    if (parent.getFov().getValue() < 360.0) {
        float diff = Math.abs(RotationHandler.getAngleDifference(
                angleTo(player, e), player.getYRot()));
        if (diff > parent.getFov().getValue() / 2f) return false;
    }
    if (parent.getWebCheck().getValue() && CombatTargetUtil.inWeb(e)) return false;
    return !CombatTargetUtil.isObstructed(player, e,
            parent.getObstruction().getValue(), limit);
}
```

`angleTo` must use the **silent** yaw when active:
`RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot()`,
and compute the yaw to the target via `RotationVectorMath.calculateRotation`.

Optional target memory (ADD to core or keep module-local): remember the last
target id for ~500–1000 ms if it is still alive/in range; do not re-acquire a
different target inside that window unless the remembered one dies.

---

## 8. Candidate search (`CrystalSpotFinder`)

Search order per tick: **existing crystals first, then crystal bases, then
obsidian placements**. Return the first valid crystal break; otherwise the best
scored placement.

### 8.1 Constants

```java
PLACE_RANGE  = parent.getPlaceRange()      // <= 6.0
BREAK_RANGE  = parent.getBreakRange()      // <= 6.0
CRYSTAL_POWER = 6.0f                       // crystal explosion "radius" value
MAX_CRYSTAL_DAMAGE = 7.0f * (2 * CRYSTAL_POWER) + 1.0f;  // 85.0 with our formula
```

### 8.2 Existing crystal break pass

```java
for (LivingEntity target : already resolved) {
    // collect crystals near target, cheap first
    AABB box = target.getBoundingBox().inflate(BREAK_RANGE);
    List<Entity> nearby = mc.level.getEntities((Entity) null, box);
    for (Entity e : nearby) {
        if (!(e instanceof EndCrystal crystal) || !crystal.isAlive()) continue;
        Vec3 center = crystal.position();                       // crystal center
        double eyeDist = player.getEyePosition().distanceTo(center);
        if (eyeDist > BREAK_RANGE) continue;
        if (!hasClearRay(player.getEyePosition(), center)) continue;   // block clip
        float dmg = CrystalDamage.toTarget(parent, target, center);
        if (dmg <= 0) continue;
        float self = CrystalDamage.toSelf(parent, player, center);
        if (!CrystalDamage.selfSafe(parent, player, self)) continue;
        float eff = dmg / MAX_CRYSTAL_DAMAGE;
        if (dmg < parent.getMinTargetDamage().getValue()) continue;
        // pick best by (target damage, then distance)
        best = new CrystalCandidate(BREAK_CRYSTAL, basePosOf(crystal), null, null,
                center, crystal, dmg, self, eff);
    }
}
if (best != null) return best;   // break always wins if safe
```

`basePosOf(crystal)` = `BlockPos.containing(center.x, center.y - 1, center.z)`.

`hasClearRay(from, to)`:
```java
HitResult hit = mc.level.clip(new ClipContext(from, to,
        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
return hit.getType() == HitResult.Type.MISS
        || hit.getLocation().distanceToSqr(from) >= to.distanceToSqr(from) - 0.01;
```

For extra safety (optional `strictAim`), verify the **silent look ray** hits the
crystal:
```java
RotationAngles a = new RotationAngles(silentYaw, silentPitch);
Vec3 look = RotationVectorMath.getLookVector(a);
Vec3 end = eye.add(look.scale(BREAK_RANGE));
AABB search = player.getBoundingBox().expandTowards(look.scale(BREAK_RANGE)).inflate(1.0);
EntityHitResult ehr = ProjectileUtil.getEntityHitResult(player, eye, end, search,
        en -> en instanceof EndCrystal, BREAK_RANGE * BREAK_RANGE);
return ehr != null && ehr.getEntity() == crystal;
```

### 8.3 Base placement pass

Iterate block positions around the target, not the player, within `PLACE_RANGE`:

```java
int cx = Mth.floor(target.getX());
int cz = Mth.floor(target.getZ());
int baseY = Mth.floor(target.getY());
int r = (int) Math.ceil(PLACE_RANGE);

for (int dy = -2; dy <= 1; dy++) {
    int y = baseY + dy;
    for (int dx = -r; dx <= r; dx++) {
        for (int dz = -r; dz <= r; dz++) {
            BlockPos base = new BlockPos(cx + dx, y, cz + dz);
            if (!CrystalUtils.canPlaceCrystalClient(base)) continue;  // obsidian/bedrock + 2 air + no entities
            Vec3 center = new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
            Vec3 eye = player.getEyePosition();
            if (eye.distanceTo(center) > PLACE_RANGE) continue;
            if (!hasClearRay(eye, center)) continue;

            float dmg = CrystalDamage.toTarget(parent, target, center);
            float self = CrystalDamage.toSelf(parent, player, center);
            if (dmg < parent.getMinTargetDamage().getValue()) continue;
            if (!CrystalDamage.selfSafe(parent, player, self)) continue;

            BlockHitResult hit = findPlacementHit(base, eye);   // see 8.6
            if (hit == null) continue;
            float eff = dmg / MAX_CRYSTAL_DAMAGE;
            if (eff * 100.0 < parent.getMinEfficiency().getValue()) continue;
            consider(new CrystalCandidate(PLACE_CRYSTAL, base, hit.getBlockPos(),
                    hit.getDirection(), center, null, dmg, self, eff));
        }
    }
}
```

Ordering inside the pass: check the target's own column first (dy = -1, dx = 0, dz = 0),
then cells sorted by squared distance to the target. Early-exit once a candidate
with `efficiency >= 0.95` is found (optional).

### 8.4 Obsidian placement pass (only if `autoObsidian`)

For each cell `c` within `PLACE_RANGE` of the **target**, where `c` satisfies:

```java
BlockState s = mc.level.getBlockState(c);
boolean replaceable = s.isAir() || s.canBeReplaced();
boolean above1 = mc.level.getBlockState(c.above()).isAir()
              || mc.level.getBlockState(c.above()).canBeReplaced();
boolean above2 = mc.level.getBlockState(c.above(2)).isAir()
              || mc.level.getBlockState(c.above(2)).canBeReplaced();
if (!(replaceable && above1 && above2)) continue;
```

Find a support face to click:
```java
for (Direction d : new Direction[]{ Direction.UP, Direction.NORTH, ... }) {
    BlockPos support = c.relative(d);
    if (mc.level.getBlockState(support).isAir()) continue;
    if (mc.level.getBlockState(support).canBeReplaced()) continue;
    Direction clickFace = d.getOpposite();
    Vec3 hitVec = new Vec3(
        support.getX() + 0.5 + clickFace.getStepX() * 0.5,
        support.getY() + 0.5 + clickFace.getStepY() * 0.5,
        support.getZ() + 0.5 + clickFace.getStepZ() * 0.5);
    if (player.getEyePosition().distanceTo(hitVec) > PLACE_RANGE) continue;
    if (!hasClearRay(player.getEyePosition(), hitVec)) continue;
    hit = new BlockHitResult(hitVec, clickFace, support, false);
    break;
}
```
Prefer `Direction.UP` (click the top of the block below), then faces facing the
target. Score the resulting planned base as in 8.3 using
`center = c + (0.5, 1, 0.5)` and require `CrystalDamage.selfSafe`.

### 8.5 Scoring / selection

- Keep at most two best candidates: `bestBreak`, `bestPlace`.
- `bestPlace` comparison: higher `targetDamage` first, then higher `efficiency`,
  then smaller `eye.distanceTo(center)`.
- Prefer direct `PLACE_CRYSTAL` over `PLACE_OBSIDIAN` when both have equal damage
  (obsidian costs a block and a tick).
- Ignore any candidate whose `explosionCenter` is closer than 1.5 blocks to the
  player unless `dmg <= selfDamage` (self-trap prevention) — covered by 8.6.

### 8.6 Placement `BlockHitResult`

`CrystalUtils.canPlaceCrystalClient(base)` proves the space is free; the click
face only decides *where* the server sees the interaction. Prefer the face the
player is closest to and that passes `hasClearRay`:

```java
static BlockHitResult findPlacementHit(BlockPos base, Vec3 eye) {
    Direction[] order = { Direction.UP, Direction.DOWN, Direction.NORTH,
                          Direction.SOUTH, Direction.WEST, Direction.EAST };
    for (Direction face : order) {
        BlockPos neighbor = base.relative(face.getOpposite());
        if (mc.level.getBlockState(neighbor).isAir()) continue;
        Vec3 p = new Vec3(
            neighbor.getX() + 0.5 + face.getStepX() * 0.5,
            neighbor.getY() + 0.5 + face.getStepY() * 0.5,
            neighbor.getZ() + 0.5 + face.getStepZ() * 0.5);
        if (!hasClearRay(eye, p)) continue;
        return new BlockHitResult(p, face, neighbor, false);
    }
    return null;   // fall back to PacketUtils.placeBlock(currentBaseHit)
}
```

Note `PacketUtils.placeBlock(hit)` calls `findNeighborPlacement(hit)` internally,
so passing the base block itself with the correct face is acceptable.

---

## 9. Damage model (`CrystalDamage`)

Existing reusable code:
- `ExplosionUtils.getSeenPercent(Vec3 explosionCenter, AABB targetBox, Entity raycastContext)`
- `ExplosionUtils.getExplosionDamageTo(LivingEntity victim, Vec3 center, float radius)` —
  raw damage with exposure **and armor reduction already applied**.

For crystal power use `radius = 6.0f` (crystal explosion power 6.0; vanilla
formula uses `diameter = radius * 2`).

```java
static float toTarget(CrystalAura parent, LivingEntity target, Vec3 center) {
    return ExplosionUtils.getExplosionDamageTo(target, center, 6.0f);
}

static float toSelf(CrystalAura parent, LocalPlayer player, Vec3 center) {
    float dmg = ExplosionUtils.getExplosionDamageTo(player, center, 6.0f);
    return applySelfReductions(player, dmg);
}

static float applySelfReductions(LocalPlayer player, float damage) {
    if (player.hasEffect(MobEffects.RESISTANCE)) {
        int lvl = player.getEffect(MobEffects.RESISTANCE).getAmplifier() + 1;
        damage = Math.max(damage * (25 - 5 * lvl) / 25.0f, 0.0f);
    }
    int prot = 0;
    prot += enchantLevel(player.getInventory().getArmor(0), Enchantments.BLAST_PROTECTION) * 2;
    prot += enchantLevel(player.getInventory().getArmor(0), Enchantments.PROTECTION);
    // repeat for slots 1..3 (leggings/boots/helmet indices differ; iterate 0..3)
    if (prot > 0) damage *= (1.0f - Math.min(prot, 20) / 25.0f);
    return Math.max(damage, 0.0f);
}

static boolean selfSafe(CrystalAura parent, LocalPlayer player, float selfDamage) {
    float effective = player.getHealth() + player.getAbsorptionAmount();
    if (parent.getAntiSuicide().getValue() && effective <= selfDamage + 1.0f) return false;
    return selfDamage <= parent.getMaxSelfDamage().getValue();
}
```

Enchantment lookup helper (26.1.2 mapping):
```java
private static int enchantLevel(ItemStack stack, ResourceKey<Enchantment> key) {
    if (mc.level == null) return 0;
    return mc.level.registryAccess().get(key)
            .map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack))
            .orElse(0);
}
```
Armor slots: use `player.getInventory().getArmor(i)`? *ADD note*: if that method
does not exist in 26.1.2, iterate `player.getInventory().armor` if public, or
`player.getItemBySlot(EquipmentSlot.HEAD/CHEST/LEGS/FEET)`; check during
implementation and use the first that compiles. Prefer `getItemBySlot`:
`player.getItemBySlot(EquipmentSlot.HEAD)` etc. (standard Mojang name).

Also add `targetDamage > selfDamage + margin` as an optional safety rule
(`selfMargin` setting, default 0): only place/break if `dmg - self >= margin`.

---

## 10. Rotation and aim gating (`CrystalRotation`)

Current de-facto rotation API (used by KillAura/AutoMace/HitFlick) is
`RotationHandler`:

```java
static void aim(CrystalAura parent, CrystalCandidate c) {
    LocalPlayer player = mc.player;
    Vec3 eye = player.getEyePosition();
    Vec3 point = (c.action == BREAK_CRYSTAL)
            ? nearestPointOnBox(eye, c.crystal.getBoundingBox())   // RotationVectorMath
            : c.explosionCenter;
    RotationAngles angles = RotationVectorMath.getFixedRotation(
            eye, point, player.getYRot(), player.getXRot());
    float speed = parent.getAimSpeed().getValueFloat();   // 1..10, ADD setting
    RotationHandler.setSilent(angles.getYaw(), angles.getPitch(), speed,
            RotationHandler.PRIORITY_HIGH);
}

static boolean aimed(CrystalAura parent, CrystalCandidate c) {
    if (!RotationHandler.isSilentActive()) return false;
    RotationAngles want = targetAngles(c);
    float dy = Math.abs(RotationHandler.getAngleDifference(
            RotationHandler.getSilentYaw(), want.getYaw()));
    float dp = Math.abs(RotationHandler.getSilentPitch() - want.getPitch());
    return dy <= 12.0f && dp <= 12.0f;   // tolerant; speed 10 snaps in 1 tick
}
```

Rules:
- Do not execute until `aimed()` is true (or `aimSpeed >= 9.9`, which snaps).
- Never read `mc.hitResult`; compute ray candidates with the silent angles when
  strict aim validation is enabled.
- On disable or target loss, call `RotationHandler.clearSilent()` only if this
  module was the last writer (track an `ownsRotation` flag; core currently has no
  claim ownership — flag it for the phase-2 refactor in `VAPE-REFACTOR.md`).

---

## 11. Action execution (`CrystalActionHandler`)

Placement:
```java
// 1. ensure item
int crystalSlot = InventoryUtil.findItemWithPredicateInHotbar(
        stack -> stack.is(Items.END_CRYSTAL));
if (crystalSlot != -1) {
    int prev = player.getInventory().getSelectedSlot();
    if (prev != crystalSlot) player.getInventory().setSelectedSlot(crystalSlot);
    // swap back after the tick if silentSwap
} else if (player.getOffhandItem().is(Items.END_CRYSTAL)) {
    // place from offhand
}

// 2. send
PacketUtils.placeBlock(hit, hand);          // returns boolean
if (parent.getClickSimulation().getValue()) KeyUtils.simulateClick(mc.options.keyUse);
```

Breaking:
```java
if (parent.getAntiWeakness().getValue() && CrystalHelper.cantBreakCrystal()) {
    CrystalHelper.selectSword();            // switches to a sword/axe slot
}
PacketUtils.attackEntity(crystal);          // mc.gameMode.attack + swing
if (parent.getClickSimulation().getValue()) KeyUtils.simulateClick(mc.options.keyAttack);

CrystalOptimizer optimizer = ModuleManager.INSTANCE.getModule(CrystalOptimizer.class);
if (optimizer != null && optimizer.isEnabled()) optimizer.optimizeBreak(crystal);
```

Blink-style batching (optional, phase 2): mirror `HitFlick`'s held-packet list
and flush through `PacketDispatchGuard.send(...)` when the attack is issued.

Swap restoration: if `silentSwap` is on, record `savedSlot` and restore it in
`onMotion` POST or next PRE, mirroring `HitFlick`/`FastCrystalMode`.

---

## 12. Confirmation & timing

- `actionDeadline = now + 1000ms`; if confirmation fails, reset to `IDLE` and
  start `nextActionAt = now + 150ms` to avoid hot-looping.
- Delays use `NumberSetting` or `RangeSetting` in ms; roll a new random value
  every time an action executes: `ThreadLocalRandom.current().nextLong(min, max)`.
  Suggested: place 50–150 ms, break 50–150 ms; both configurable up to 1000 ms.
- Reset `nextActionAt` on teleport/state clear.
- Do not run two actions in the same tick. One in flight, max.

---

## 13. Pacing / legit / anti-flag

- `pauseOnEat`: skip the whole tick while `player.isUsingItem()`.
- `stopOnKill`: `CrystalHelper.isDeadBodyNearby()`.
- `predict`: when executing a break, predict the target's position 1–2 ticks
  ahead using `entity.getDeltaMovement()` and require the predicted position to
  still be inside the damage radius; when placing, aim at the predicted position
  (overrides `target.getX()/Y/Z()` with `+ deltaMovement*t`).
- Humanization: delay jitter (above), optional `placeChance`/`breakChance`
  percentages (like the manual `Crystal` module already has), and vary the aim
  speed slightly per action (`speed * (0.95 + random*0.1)`).
- Never execute a break when `CrystalHelper.damageTickCheck()` timing would look
  scripted if a d-tap module is enabled — expose `respectDamageTick` boolean to
  defer by one tick (mirrors manual Crystal's `damageTick` setting).
- `resetOnTeleport`: receive `ClientboundPlayerPositionPacket` -> clear state.

---

## 14. Settings table (exact defaults)

| Name | Type | Default | Range/Values |
| :--- | :--- | :--- | :--- |
| Mode | EnumSetting | AUTO | AUTO, MANUAL |
| Target Mode | EnumSetting | DISTANCE | DISTANCE, LOWEST_HP, ANGLE |
| Range | NumberSetting | 4.5 | 1.0–6.0 step 0.1 |
| Place Range | NumberSetting | 4.5 | 1.0–6.0 step 0.1 |
| Break Range | NumberSetting | 4.5 | 1.0–6.0 step 0.1 |
| Aim Speed | NumberSetting | 6.0 | 1.0–10.0 step 0.1 |
| FOV | NumberSetting | 360 | 5–360 step 5 |
| Same Target | Boolean | false | |
| Mobs | Boolean | false | |
| Web Check | Boolean | true | |
| Obstruction | EnumSetting | CRYSTALS | OFF, CRYSTALS, ALL |
| Auto Obsidian | Boolean | true | |
| Place Delay | RangeSetting | 50–150 ms | 0–1000 step 10 |
| Break Delay | RangeSetting | 50–150 ms | 0–1000 step 10 |
| Min Target Damage | NumberSetting | 6.0 | 0–20 step 0.5 |
| Min Efficiency | NumberSetting | 0 | 0–100 step 1 |
| Max Self Damage | NumberSetting | 10.0 | 0–36 step 0.5 |
| Anti Suicide | Boolean | true | |
| Self Margin | NumberSetting | 0.0 | 0–10 step 0.5 |
| Predict | Boolean | true | |
| Anti Weakness | Boolean | true | |
| Silent Swap | Boolean | true | |
| Click Simulation | Boolean | false | |
| Pause On Eat | Boolean | true | |
| Stop On Kill | Boolean | true | |
| Reset On Teleport | Boolean | true | |
| Show Candidates | Boolean | false | |
| Debug | Boolean | false | |

`RangeSetting` signature: `new RangeSetting("Place Delay", 0, 1000, 50, 150, 10)`
(order: min, max, minValue, maxValue, increment).

---

## 15. Debug overlay & logging

`@EventHandler public void onRender3D(Render3DEvent event)` when
`showCandidates` is on, following `JumpCircles`'s pattern:

- Draw a `RenderTypes.lines()` box for every considered candidate:
  - green = PLACE_CRYSTAL, blue = PLACE_OBSIDIAN, red = BREAK_CRYSTAL.
- Draw the chosen candidate's `explosionCenter` with a small crosshair.
- Colors used consistently: green `0xFF55FF55`, blue `0xFF5599FF`, red `0xFFFF5555`.

Template:
```java
PoseStack.Pose pose = new PoseStack.Pose();
RenderType type = RenderTypes.lines();
VertexConsumer lines = new BufferBuilder(new ByteBufferBuilder(1536), type.mode(), type.format());
Vec3 cam = mc.gameRenderer.getMainCamera().position();
lines.addVertex(pose, (float)(minX - cam.x), (float)(minY - cam.y), (float)(minZ - cam.z)).setColor(r,g,b,a);
...
type.draw(((BufferBuilder) lines).buildOrThrow());
```
Guard all of it with `showCandidates.getValue()` and a null check on `mc.level`.

Debug logging: `System.out.println("[crystalaura] " + action + " base=" + base
+ " dmg=" + dmg + " self=" + self + " eff=" + eff)` behind `debug`.

---

## 16. Edge cases

| Case | Behavior |
| :--- | :--- |
| No crystals in hotbar/offhand | clear state, skip (setting to auto-search offhand) |
| No obsidian for auto placement | skip obsidian candidates, still place on existing bases |
| Target dies mid-action | clear state immediately |
| Crystal entity disappears before break | state → IDLE next tick |
| Server teleport | clear state + reset timers (if `resetOnTeleport`) |
| Player takes damage / low HP | `selfSafe` re-evaluated every action; no new actions |
| Player in freecam/GUI | guards return; `RotationHandler` is not touched |
| World change | `onDisable`-like reset; override `onWorldChange` not available in modules — hook `PacketEvent RECEIVE` for respawn/join or rely on null-level guards |
| `canPlaceCrystalClient` true but raycast blocked | skip candidate, try next |
| Crystal placed by another module on same base | confirmation pass picks it up as `BREAK_CRYSTAL` |
| CrystalOptimizer enabled | call `optimizeBreak`; do not run own double-break logic |

---

## 17. Testing plan

1. `./gradlew build` then `./gradlew runClient` (dev mode skips auth).
2. Open ClickGUI → HUD → Combat, enable **CrystalAura**, confirm settings render
   (EnumSetting lists, RangeSetting, colors) and persist after `.config save test`.
3. Singleplayer, give yourself obsidian + end crystals (`/give`). Place a target
   (zombie or second player), walk within 4 blocks:
   - `Show Candidates` must draw green boxes over all valid bases and red over
     existing crystals.
   - Expect: obsidian placed (if enabled), then a crystal on it next tick, then
     the crystal broken, with delays between actions.
4. Verify damage numbers: enable `Debug`; the logged `dmg` must match a manual
   crystal explosion on the same target (±1). Check self damage never exceeds
   `Max Self Damage` and anti-suicide blocks fatal placements.
5. Weakness test: `/effect give @s weakness 10 2`, confirm a sword is silently
   swapped for the break and restored afterwards.
6. Teleport test: `/tp @s ~ ~10 ~` while an action is pending; state must clear
   without spamming actions.
7. Interop test: enable `KillAura` + `AutoMace` + `CrystalAura` with
   `Same Target` on both; confirm only one module rotates at a time (until the
   rotation-claim refactor lands, use `Aim Speed` values and check visual
   ordering).
8. `CrystalOptimizer` Loop + Legit: no duplicate break packets in `Debug`.
9. Disable mid-action: no stuck silent rotation, no lingering hotbar swap.
10. Regression: manual `Crystal` and `CrystalOptimizer` still work unchanged.

---

## 18. Implementation order (checklist)

| Step | Deliverable | Approx LOC |
| :--- | :--- | :--- |
| 1 | `CrystalAura.java` skeleton + settings + registration | 220 |
| 2 | `CrystalDamage` (reuse `ExplosionUtils`, self reductions, safety) | 120 |
| 3 | `CrystalTargeting` (TargetCache + filters + same target) | 120 |
| 4 | `CrystalSpotFinder` base pass + placement hit | 220 |
| 5 | `CrystalRotation` (silent aim + aimed check) | 80 |
| 6 | `CrystalActionHandler` (swaps, place, break, optimizer hook) | 160 |
| 7 | State machine + timers + confirmation | 120 |
| 8 | Debug render + logging | 90 |
| 9 | Predict + anti-weakness + pacing polish | 100 |
| 10 | Manual submodule (`Mode.MANUAL` hover behavior) | 180 |

Total ~1400 LOC including helpers; expect the module jar to contain only these
classes (packaging rule).

---

## 19. Do not do

- Do not swing/attack with `mc.hitResult`; it is the visible crosshair and
  ignores silent rotation.
- Do not use `player.getViewVector` for aura rays under silent aim.
- Do not call `mc.level.getEntities` in per-candidate loops without a bounding
  box around the candidate; use `TargetCache` for living entities and `getEntities`
  only on small boxes for crystals.
- Do not break crystals without `hasClearRay` and a range check; do not place
  when `CrystalUtils.canPlaceCrystalClient` fails.
- Do not ignore `CrystalHelper.damageTickCheck` if timing modules are on.
- Do not leave the silent rotation or a swapped hotbar slot set when the module
  or the target goes away.
- Do not persist transient state (current candidate, timers) in settings.
- Do not place the module class outside `combat` or helpers outside the
  `crystalaura/` subfolder unless they belong in core.

---

## 20. Existing helper quick reference

```java
// kat.respect.b2.util.CrystalUtils
canPlaceCrystalClient(BlockPos)                 // obsidian/bedrock + 2 air + no entities
canPlaceCrystalClientAssumeObsidian(BlockPos)

// kat.respect.b2.module.modules.combat.crystal.CrystalHelper
getCrystalOnBlock(BlockPos)                     // returns crystal/slime/magma above base
isLookingAtEntityHitbox(Entity)                 // uses real view vector — avoid under silent
hasLineOfSight(Entity)                          // clip eye→center/top/bottom
canPlaceCrystal(BlockPos)                       // air + no entities (no base check)
isDeadBodyNearby()
cantBreakCrystal()                              // weakness vs strength/tool check
selectSword()                                   // PacketUtils.setSelectedSlot(sword)
getPingTicks()

// kat.respect.b2.util.ExplosionUtils
getSeenPercent(Vec3 center, AABB box, Entity ctx)
getExplosionDamageTo(LivingEntity victim, Vec3 center, float radius)  // armor applied

// kat.respect.b2.util.PacketUtils
placeBlock(BlockHitResult) / placeBlock(BlockHitResult, InteractionHand)
attackEntity(Entity)
sendUseItemOn(BlockHitResult, InteractionHand)
setSelectedSlot(int)
send(Packet<?>)

// kat.respect.b2.util.CombatTargetUtil
inWeb(Entity)
isObstructed(Entity self, Entity target, Obstruction mode, double reach)

// kat.respect.b2.util.TargetCache
living() / players() / horizontalDistanceSq(Entity) / inRange(Entity)

// kat.respect.b2.util.TargetSync
get() / set(Entity) / isCurrent(Entity) / clear()

// kat.respect.b2.util.RotationHandler
setSilent(float yaw, float pitch, float speed, int priority)
getSilentYaw() / getSilentPitch() / isSilentActive() / clearSilent()
getAngleDifference(float a, float b)

// kat.respect.b2.rotation.RotationVectorMath
getFixedRotation(Vec3 eye, Vec3 target, float currentYaw, float currentPitch) // RotationAngles
getLookVector(RotationAngles)

// kat.respect.b2.util.InventoryUtil
findItemWithPredicateInHotbar(Predicate<ItemStack>) -> int
swapItem(Predicate<Item>) -> boolean
swap(Item) -> boolean
```
