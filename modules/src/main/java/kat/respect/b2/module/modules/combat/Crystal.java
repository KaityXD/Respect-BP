package kat.respect.b2.module.modules.combat;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;

public final class Crystal extends Module {

    private final ModeSetting mode = new ModeSetting("Mode",
            "Fast = old packet-based logic. Mmc = legit mode: alternates real right/left clicks through the vanilla input pipeline with ping-aware pacing.", "Fast", "Fast", "Mmc");

    private final KeySetting activateKey = new KeySetting("Activate Key", GLFW.GLFW_MOUSE_BUTTON_RIGHT);

    private final NumberSetting placeDelay = new NumberSetting(
        "Place Delay",
        "Delay between placements",
        0,
        0,
        20,
        1
    );
    private final NumberSetting breakDelay = new NumberSetting(
        "Break Delay",
        "Delay between breaks",
        0,
        0,
        20,
        1
    );

    private final NumberSetting placeChance = new NumberSetting(
        "Place Chance",
        "Randomization place chance",
        100,
        0,
        100,
        1
    );
    private final NumberSetting breakChance = new NumberSetting(
        "Break Chance",
        "Randomization break chance",
        100,
        0,
        100,
        1
    );

    private final BooleanSetting stopOnKill = new BooleanSetting(
        "Stop on Kill",
        "Won't crystal if a dead player is nearby",
        false
    );
    private final BooleanSetting fakePunch = new BooleanSetting(
        "Fake Punch",
        "Hit blocks/entities if miss hitcrystal",
        false
    );
    private final BooleanSetting clickSimulation = new BooleanSetting(
        "Click Simulation",
        "Makes CPS HUD count clicks",
        false
    );
    private final BooleanSetting damageTick = new BooleanSetting(
        "Damage Tick",
        "Times crystals for perfect d-tap",
        false
    );
    private final BooleanSetting antiWeakness = new BooleanSetting(
        "Anti-Weakness",
        "Silently switch to sword on weakness",
        false
    );

    private final NumberSetting particleChance = new NumberSetting(
        "Particle Chance",
        "Block break particle chance",
        20,
        0,
        100,
        1
    );

    private int placeClock;
    private int breakClock;
    public boolean crystalling;

    // Mmc mode state machine: alternates real right/left clicks (vanilla input
    // pipeline) with ping-aware pacing so every action is click-backed.
    private enum MmcPhase { IDLE, WANT_PLACE, WAIT_PLACE, WANT_BREAK, WAIT_BREAK }
    private MmcPhase mmcPhase = MmcPhase.IDLE;
    private int mmcWaitTicks = 0;
    private BlockPos mmcBasePos = null;
    private Entity mmcCrystal = null;
    // True when Dtap drives the engine — Crystal's own tick handler stands down
    // so the state machine never advances twice per tick.
    private boolean externalDriver = false;

    public Crystal() {
        super("Crystal", "High-speed End Crystal combat engine with ping-synchronized placement pacing, anti-weakness slot management, and click-simulation pipelines designed to bypass GrimAC interact checks", Category.COMBAT);
        addSettings(
            mode,
            activateKey,
            placeDelay,
            breakDelay,
            placeChance,
            breakChance,
            stopOnKill,
            fakePunch,
            clickSimulation,
            damageTick,
            antiWeakness,
            particleChance
        );
        // Fake punch mining packets are bot behavior — never in legit Mmc mode.
        fakePunch.setVisibility(() -> !isMmcMode());
        particleChance.setVisibility(() -> !isMmcMode());
    }

    public boolean isMmcMode() {
        return mode.isMode("Mmc");
    }

    public void setExternalDriver(boolean driven) {
        externalDriver = driven;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        placeClock = 0;
        breakClock = 0;
        crystalling = false;
        mmcPhase = MmcPhase.IDLE;
        mmcWaitTicks = 0;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        placeClock = 0;
        breakClock = 0;
        crystalling = false;
        mmcPhase = MmcPhase.IDLE;
        mmcWaitTicks = 0;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (externalDriver) return; // Dtap drives the shared engine
        doCrystalLogic(false);
    }

    public void doTickLogic() {
        doCrystalLogic(true);
    }

    public void doCrystalLogic(boolean activeOverride) {
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        boolean dontPlace = placeClock != 0;
        boolean dontBreak = breakClock != 0;

        if (stopOnKill.getValue() && isDeadBodyNearby()) return;

        int randomInt = ThreadLocalRandom.current().nextInt(1, 101);

        if (dontPlace) placeClock--;
        if (dontBreak) breakClock--;

        if (mc.player.isUsingItem()) return;

        if (damageTick.getValue() && damageTickCheck()) return;

        if (!activeOverride) {
            if (activateKey.getValue() != GLFW.GLFW_KEY_UNKNOWN) {
                boolean isPressed = KeyUtils.isKeyPressed(activateKey.getValue());
                if (!isPressed) {
                    placeClock = 0;
                    breakClock = 0;
                    crystalling = false;
                    mmcPhase = MmcPhase.IDLE;
                    mmcWaitTicks = 0;
                    return;
                } else {
                    crystalling = true;
                }
            } else {
                crystalling = true;
            }
        } else {
            crystalling = true;
        }

        if (!mc.player.getMainHandItem().is(Items.END_CRYSTAL)) return;

        // Mmc mode: alternating real clicks through the vanilla pipeline, no
        // synthetic packets. Fast mode keeps the legacy logic untouched.
        if (isMmcMode()) {
            doMmcLogic();
            return;
        }

        // Loop optimizer mode: attack -> place -> repeat unconditionally instead of
        // the crystal/no-crystal state machine below.
        CrystalOptimizer optimizer = ModuleManager.INSTANCE.getModule(CrystalOptimizer.class);
        if (optimizer != null && optimizer.isEnabled() && optimizer.isLoopMode()) {
            optimizer.tickLoop();
            return;
        }

        HitResult target = mc.hitResult;
        if (target == null) return;

        if (target instanceof BlockHitResult hit) {
            if (hit.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = hit.getBlockPos();
                boolean isObsidian = mc.level
                    .getBlockState(pos)
                    .is(Blocks.OBSIDIAN);
                boolean isBedrock = mc.level
                    .getBlockState(pos)
                    .is(Blocks.BEDROCK);

                if (isObsidian || isBedrock) {
                    boolean isLeftPressed = PacketUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_LEFT) || mc.options.keyAttack.isDown();
                    boolean isRightPressed = PacketUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT) || mc.options.keyUse.isDown();
                    boolean isActivatePressed = KeyUtils.isKeyPressed(activateKey.getValue()) || activeOverride;

                    Entity existingCrystal = getCrystalOnBlock(pos);
                    if (existingCrystal != null) {
                        if (isLookingAtEntityHitbox(existingCrystal)) {
                            if ((isLeftPressed || isRightPressed || isActivatePressed) && !dontBreak && randomInt <= breakChance.getValue().intValue()) {
                                breakCrystalEntity(existingCrystal);
                                breakClock = breakDelay.getValue().intValue();
                            }
                        }
                    } else if ((isRightPressed || isActivatePressed) && !dontPlace && randomInt <= placeChance.getValue().intValue()) {
                        if (canPlaceCrystal(pos)) {
                            placeBlock(hit);
                            if (
                                fakePunch.getValue() &&
                                randomInt <= particleChance.getValue().intValue()
                            ) {
                                if (hit.getDirection() == Direction.UP) {
                                    mc.player.swing(InteractionHand.MAIN_HAND);
                                }
                            }
                            placeClock = placeDelay.getValue().intValue();
                        }
                    }
                }

                if (fakePunch.getValue()) {
                    if (
                        !dontBreak &&
                        randomInt <= breakChance.getValue().intValue()
                    ) {
                        if (!isObsidian && !isBedrock) {
                            mc.gameMode.startDestroyBlock(
                                pos,
                                hit.getDirection()
                            );
                            mc.player.swing(InteractionHand.MAIN_HAND);
                            mc.gameMode.continueDestroyBlock(
                                pos,
                                hit.getDirection()
                            );
                            breakClock = breakDelay.getValue().intValue();
                        }
                    }
                }
            }

            if (hit.getType() == HitResult.Type.MISS && fakePunch.getValue()) {
                if (
                    !dontBreak && randomInt <= breakChance.getValue().intValue()
                ) {
                    mc.player.swing(InteractionHand.MAIN_HAND);
                    breakClock = breakDelay.getValue().intValue();
                }
            }
        }

        randomInt = ThreadLocalRandom.current().nextInt(1, 101);

        if (target instanceof EntityHitResult entityHit) {
            if (!dontBreak && randomInt <= breakChance.getValue().intValue()) {
                Entity entity = entityHit.getEntity();
                boolean validEntity =
                    entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube;
                if (!validEntity) return;
                if (!hasLineOfSight(entity)) return;

                breakCrystalEntity(entity);
                breakClock = breakDelay.getValue().intValue();
            }
        }
    }

    /**
     * Mmc mode — legit-looking crystal play. Actions are REAL clicks queued
     * through the vanilla input pipeline (handleKeybinds processes them this
     * tick) whenever the crosshair is on the obsidian (place) or on the crystal
     * (break); when the crosshair is on the obsidian directly under the crystal
     * — the vanilla pick reports the crystal entity there, and a manual left
     * click would mine the block — the break goes out as a normal direct attack
     * on the crystal instead. The engine alternates right (place) / left (break)
     * with ping-aware pacing: after placing it waits for the crystal to spawn
     * client-side (the server registered the place) before breaking, and after
     * breaking it waits for the despawn before placing again.
     */
    private void doMmcLogic() {
        if (!resolveMmcTarget()) return;

        Entity crystal = mmcCrystal;
        int randomInt = ThreadLocalRandom.current().nextInt(1, 101);

        switch (mmcPhase) {
            case IDLE, WANT_PLACE -> {
                if (crystal != null && crystal.isAlive()) {
                    mmcPhase = MmcPhase.WANT_BREAK;
                    return;
                }
                if (randomInt > placeChance.getValue().intValue()) return;
                if (placeClock > 0) {
                    placeClock--;
                    return;
                }
                if (isCrystalDyingUnderCrosshair()) {
                    // Just broke it, despawn packet hasn't arrived yet — the server
                    // already processed the break (packet order), so place straight
                    // away instead of stalling a full ping RTT on the despawn. This
                    // is what a legit spam-clicker's next right click does.
                    PacketUtils.placeBlock(new BlockHitResult(
                        Vec3.atCenterOf(mmcBasePos), Direction.UP, mmcBasePos, false
                    ));
                } else {
                    if (!canPlaceCrystal(mmcBasePos)) return;
                    // Only click when the crosshair is actually on the base block.
                    if (!(mc.hitResult instanceof BlockHitResult bh)
                            || !bh.getBlockPos().equals(mmcBasePos)) {
                        return;
                    }
                    // Real right click -> vanilla places the crystal on the obsidian.
                    KeyUtils.simulateClick(mc.options.keyUse);
                }
                placeClock = placeDelay.getValue().intValue();
                mmcPhase = MmcPhase.WAIT_PLACE;
                // Timeout only — the cycle proceeds the tick the spawn arrives.
                mmcWaitTicks = Math.max(3, getPingTicks() + 2) + ThreadLocalRandom.current().nextInt(0, 2);
            }
            case WAIT_PLACE -> {
                if (crystal != null && crystal.isAlive()) {
                    mmcPhase = MmcPhase.WANT_BREAK;
                    return;
                }
                if (mmcWaitTicks > 0) {
                    mmcWaitTicks--;
                    return;
                }
                mmcPhase = MmcPhase.WANT_PLACE; // place never landed, click again
            }
            case WANT_BREAK -> {
                if (crystal == null || !crystal.isAlive()) {
                    mmcPhase = MmcPhase.WANT_PLACE;
                    return;
                }
                if (!hasLineOfSight(crystal)) return;
                if (mc.player.distanceToSqr(crystal) > 6.5 * 6.5) return; // out of reach, wait
                if (randomInt > breakChance.getValue().intValue()) return;
                if (breakClock > 0) {
                    breakClock--;
                    return;
                }
                if (mc.hitResult instanceof EntityHitResult eh && eh.getEntity() == crystal) {
                    // Crosshair on the crystal -> real left click hits it.
                    KeyUtils.simulateClick(mc.options.keyAttack);
                } else {
                    // Crosshair on the obsidian under the crystal: a manual click
                    // would mine the block, so attack the crystal directly.
                    PacketUtils.attackEntity(crystal);
                }
                breakClock = breakDelay.getValue().intValue();
                mmcPhase = MmcPhase.WAIT_BREAK;
                mmcWaitTicks = Math.max(2, getPingTicks()) + ThreadLocalRandom.current().nextInt(0, 2);
            }
            case WAIT_BREAK -> {
                // Always wait out the gap (the human click rhythm between attack
                // and next place) even if the despawn already arrived — placing
                // 1 tick after the attack is faster than any real clicker.
                if (mmcWaitTicks > 0) {
                    mmcWaitTicks--;
                    return;
                }
                mmcPhase = MmcPhase.WANT_PLACE;
            }
        }
    }

    /** True when the crosshair is on a just-broken crystal still despawning on this base. */
    private boolean isCrystalDyingUnderCrosshair() {
        if (!(mc.hitResult instanceof EntityHitResult entityHit)) return false;
        Entity entity = entityHit.getEntity();
        if (!(entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube)) return false;
        if (entity.isAlive()) return false;
        return entity.blockPosition().below().equals(mmcBasePos);
    }

    /**
     * Resolves the current crosshair target: either the crystal entity (vanilla
     * picks the entity in front of the obsidian face) or the obsidian/bedrock
     * base block itself. Stores the base block and the crystal on it.
     */
    private boolean resolveMmcTarget() {
        HitResult target = mc.hitResult;
        if (target instanceof EntityHitResult entityHit) {
            Entity entity = entityHit.getEntity();
            if (!(entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube)) {
                return resetMmcTarget();
            }
            BlockPos pos = entity.blockPosition().below();
            if (!isValidMmcBase(pos)) {
                return resetMmcTarget();
            }
            mmcBasePos = pos;
            mmcCrystal = entity;
            return true;
        }
        if (target instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            if (!isValidMmcBase(pos)) {
                return resetMmcTarget();
            }
            mmcBasePos = pos;
            mmcCrystal = getCrystalOnBlock(pos);
            return true;
        }
        return resetMmcTarget();
    }

    private boolean isValidMmcBase(BlockPos pos) {
        if (mc.level == null) return false;
        return mc.level.getBlockState(pos).is(Blocks.OBSIDIAN)
            || mc.level.getBlockState(pos).is(Blocks.BEDROCK);
    }

    private boolean resetMmcTarget() {
        mmcBasePos = null;
        mmcCrystal = null;
        mmcPhase = MmcPhase.IDLE;
        mmcWaitTicks = 0;
        return false;
    }

    /** Rounded ping in ticks (ceil(ping / 50)), min 1. */
    private int getPingTicks() {
        if (mc.getConnection() == null || mc.player == null) return 1;
        PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        if (info == null) return 1;
        return Math.max(1, (info.getLatency() + 49) / 50);
    }

    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (isMmcMode()) return; // Mmc mode places through real clicks — never block vanilla use
        if (mc.player.getMainHandItem().is(Items.END_CRYSTAL)) {
            if (
                mc.hitResult instanceof BlockHitResult hit &&
                hit.getType() == HitResult.Type.BLOCK
            ) {
                BlockPos pos = hit.getBlockPos();
                if (
                    mc.level.getBlockState(pos).is(Blocks.OBSIDIAN) ||
                    mc.level.getBlockState(pos).is(Blocks.BEDROCK)
                ) {
                    event.cancel();
                }
            }
        }
    }

    public Entity getCrystalOnBlock(BlockPos pos) {
        if (mc.level == null) return null;
        BlockPos up = pos.above();
        List<Entity> entities = mc.level.getEntities(
            null,
            new AABB(
                up.getX(),
                up.getY(),
                up.getZ(),
                up.getX() + 1.0,
                up.getY() + 2.0,
                up.getZ() + 1.0
            )
        );
        for (Entity e : entities) {
            if ((e instanceof EndCrystal || e instanceof Slime || e instanceof MagmaCube) && e.isAlive()) {
                return e;
            }
        }
        return null;
    }

    public boolean isLookingAtEntityHitbox(Entity entity) {
        if (mc.player == null || mc.level == null || entity == null) return false;
        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 lookVec = mc.player.getViewVector(1.0F);
        Vec3 reachVec = eyePos.add(lookVec.scale(4.5));
        AABB box = entity.getBoundingBox();
        java.util.Optional<Vec3> clip = box.clip(eyePos, reachVec);
        if (clip.isEmpty()) return false;

        Vec3 hitVec = clip.get();

        BlockHitResult blockHit = mc.level.clip(new ClipContext(
            eyePos,
            hitVec,
            ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE,
            mc.player
        ));

        if (blockHit.getType() != HitResult.Type.MISS) {
            if (blockHit.getLocation().distanceToSqr(eyePos) < hitVec.distanceToSqr(eyePos) - 0.01) {
                return false;
            }
        }

        return true;
    }

    public boolean hasLineOfSight(Entity entity) {
        if (mc.player == null || mc.level == null || entity == null) return false;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 entityCenter = entity.getBoundingBox().getCenter();
        Vec3 entityTop = new Vec3(entityCenter.x, entity.getBoundingBox().maxY - 0.1, entityCenter.z);
        Vec3 entityBottom = new Vec3(entityCenter.x, entity.getBoundingBox().minY + 0.1, entityCenter.z);

        return isPointVisible(eyePos, entityCenter) || isPointVisible(eyePos, entityTop) || isPointVisible(eyePos, entityBottom);
    }

    private boolean isPointVisible(Vec3 eyePos, Vec3 targetPos) {
        BlockHitResult result = mc.level.clip(new ClipContext(
            eyePos,
            targetPos,
            ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE,
            mc.player
        ));
        return result.getType() == HitResult.Type.MISS || result.getLocation().distanceToSqr(eyePos) >= targetPos.distanceToSqr(eyePos) - 0.05;
    }

    private void breakCrystalEntity(Entity entity) {
        if (entity == null || !entity.isAlive()) return;

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        if (antiWeakness.getValue() && cantBreakCrystal()) {
            selectSword();
        }

        hitEntity(entity);

        CrystalOptimizer optimizer = ModuleManager.INSTANCE.getModule(CrystalOptimizer.class);
        if (optimizer != null && optimizer.isEnabled()) {
            optimizer.optimizeBreak(entity);
        }

        if (antiWeakness.getValue()) {
            mc.player.getInventory().setSelectedSlot(prevSlot);
        }
    }

    private boolean canPlaceCrystal(BlockPos pos) {
        BlockPos up = pos.above();
        if (!mc.level.getBlockState(up).isAir()) return false;
        List<Entity> list = mc.level.getEntities(
            null,
            new AABB(
                up.getX(),
                up.getY(),
                up.getZ(),
                up.getX() + 1.0,
                up.getY() + 2.0,
                up.getZ() + 1.0
            )
        );
        return list.isEmpty();
    }

    private boolean isDeadBodyNearby() {
        return mc.level
            .players()
            .parallelStream()
            .filter(e -> e != mc.player)
            .filter(e -> e.distanceToSqr(mc.player) <= 36)
            .anyMatch(LivingEntity::isDeadOrDying);
    }

    private boolean cantBreakCrystal() {
        if (mc.player == null) return false;
        MobEffectInstance weakness = mc.player.getEffect(MobEffects.WEAKNESS);
        MobEffectInstance strength = mc.player.getEffect(MobEffects.STRENGTH);
        return !(
            weakness == null ||
            (strength != null &&
                strength.getAmplifier() > weakness.getAmplifier()) ||
            isTool(mc.player.getMainHandItem())
        );
    }

    private boolean isTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return (
            stack.is(ItemTags.SWORDS) ||
            stack.is(ItemTags.AXES) ||
            stack.is(ItemTags.PICKAXES) ||
            stack.is(ItemTags.SHOVELS) ||
            stack.is(ItemTags.HOES)
        );
    }

    private boolean damageTickCheck() {
        return mc.level
            .players()
            .parallelStream()
            .filter(e -> e != mc.player)
            .filter(e -> e.distanceToSqr(mc.player) < 36)
            .filter(e -> e.getLastHurtByMob() == null)
            .filter(e -> !e.onGround())
            .anyMatch(e -> e.hurtTime >= 2);
    }

    private void selectSword() {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(ItemTags.SWORDS)) {
                PacketUtils.setSelectedSlot(i);
                return;
            }
        }
    }

    private void placeBlock(BlockHitResult hit) {
        PacketUtils.placeBlock(hit);
    }

    private void hitEntity(Entity entity) {
        PacketUtils.attackEntity(entity);
    }
}
