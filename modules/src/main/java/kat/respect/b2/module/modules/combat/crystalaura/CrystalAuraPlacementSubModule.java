package kat.respect.b2.module.modules.combat.crystalaura;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.CrystalAura;
import kat.respect.b2.module.modules.combat.KillAura;
import kat.respect.b2.module.modules.combat.SilentAura;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.rotation.AdaptiveRotationController;
import kat.respect.b2.rotation.RotationAngles;
import kat.respect.b2.rotation.RotationControlClaim;
import kat.respect.b2.rotation.RotationManager;
import kat.respect.b2.rotation.RotationVectorMath;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.ServerRotationHandler;
import kat.respect.b2.util.TargetSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class CrystalAuraPlacementSubModule {
    private static final Minecraft mc = Minecraft.getInstance();

    private static final Color ATTACK_COLOR = new Color(255, 0, 0, 40);
    private static final Color PLACE_CRYSTAL_COLOR = new Color(0, 255, 255, 40);
    private static final Color OBSIDIAN_COLOR = new Color(0, 0, 255, 40);
    private static final long TARGET_MEMORY_MS = 1200L;

    private final CrystalAura parent;
    private final RotationManager rotationManager = RotationManager.INSTANCE;
    private final RotationControlClaim rotationClaim = RotationManager.INSTANCE.rotationControlClaim;

    // Settings matching Vape v4 Auto mode
    public final ModeSetting targetMode = new ModeSetting("Target Mode", "How targets will be prioritized", "Distance", "Distance", "Yaw", "Armor", "Health");
    public final BooleanSetting targetPlayers = new BooleanSetting("Players", true);
    public final BooleanSetting targetMobs = new BooleanSetting("Mobs", false);
    public final BooleanSetting targetPassives = new BooleanSetting("Passives", false);
    public final NumberSetting range = new NumberSetting("Range", "Range to check for targets", 4.5, 0.0, 6.0, 0.1);
    public final NumberSetting maxAngle = new NumberSetting("Max angle", "Angle at which targets will be acquired and aimed at (from cursor)", 120.0, 1.0, 360.0, 5.0);
    public final NumberSetting aimSpeed = new NumberSetting("Aim speed", "Aim rotation speed", 4.5, 1.0, 10.0, 0.1);
    public final NumberSetting minEfficiency = new NumberSetting("Min efficiency", "Minimum damage efficiency (%) for placing and breaking crystals", 50.0, 0.0, 100.0, 1.0);
    public final RangeSetting activationDelay = new RangeSetting("Delay", 0.0, 500.0, 0.0, 100.0, 1.0);
    public final BooleanSetting antiSuicide = new BooleanSetting("Anti suicide", "Prevents placing/breaking if it will result in fatal damage", true);
    public final NumberSetting maxSelfDamage = new NumberSetting("Max self damage", "Maximum self damage allowed", 19.0, 0.0, 20.0, 1.0);
    public final BooleanSetting autoObsidian = new BooleanSetting("Auto obsidian", "Automatically places obsidian to place crystals", false);
    public final ModeSetting optimizationMode = new ModeSetting("Optimization", "Controls crystal optimization behavior", "None", "None", "Rapid fire", "Predict");
    public final NumberSetting rapidMinEfficiency = new NumberSetting("Rapid min efficiency", "Minimum damage efficiency (%) to trigger rapid fire", 50.0, 0.0, 100.0, 1.0);
    public final BooleanSetting predictAttackVelocity = new BooleanSetting("Predict attack velocity", "Predicts target movement when calculating damage after successfully attacking", true);
    public final BooleanSetting centerScreen = new BooleanSetting("Center screen", "Renders crystal info on the center of your screen", true);
    public final BooleanSetting showTarget = new BooleanSetting("Show target", false);
    public final ColorSetting targetColor = new ColorSetting("Target color", new Color(255, 40, 255, 100).getRGB());
    public final ColorSetting attackColorSetting = new ColorSetting("Attack color", new Color(169, 0, 255, 255).getRGB());

    // Runtime state
    private LivingEntity target;
    private LivingEntity lastTarget;
    private long lastTargetTime;
    private CrystalAuraActionCandidate currentAction;
    private AdaptiveRotationController rotationController;
    private int crystalSlot = -1;
    private int previousSlot = -1;
    private boolean placementSent;
    private boolean attacked;
    private boolean attackedLastTick;
    private boolean lowEfficiency;
    private String statusLabel;
    private int pendingRemoveEntityId = -1;
    private long lastDelayReset = 0L;
    private long lastKnockbackAttackTime = 0L;

    public CrystalAuraPlacementSubModule(CrystalAura parent) {
        this.parent = parent;
    }

    public void onEnable() {
        this.reset();
    }

    public void onDisable() {
        this.releaseControl();
    }

    public String getDetailedSuffix() {
        if (this.currentAction != null) {
            return this.currentAction.getAction().toString();
        }
        return "";
    }

    public String getStatusLabel() {
        return this.statusLabel;
    }

    public LivingEntity getTarget() {
        return this.target;
    }

    public CrystalAuraActionCandidate getCurrentAction() {
        return this.currentAction;
    }

    public boolean isActivelyWorking() {
        return this.target != null && (this.currentAction != null || System.currentTimeMillis() - this.lastKnockbackAttackTime < 800L);
    }

    public BlockPos getTargetObsidianPos() {
        if (this.currentAction != null && this.currentAction.directionalPosition != null) {
            return this.currentAction.directionalPosition.toBlockPos();
        }
        return null;
    }

    public void reset() {
        this.rememberTarget(this.target);
        this.target = null;
        this.currentAction = null;
        this.placementSent = false;
        this.attackedLastTick = false;
        this.attacked = false;
        this.lastDelayReset = System.currentTimeMillis();
        RotationHandler.clearSilent();
        if (this.rotationController != null) {
            this.rotationController.setClampStepToRemaining(true);
            this.rotationController.setScaleAxesProportionally(true);
            this.rotationController.setTolerance(0.0f);
            this.rotationController.setSpeed(5.0f);
            RotationManager.INSTANCE.releaseController(this.rotationController);
        }
        if (this.previousSlot != -1) {
            LocalPlayer player = mc.player;
            if (player != null) {
                player.getInventory().setSelectedSlot(this.previousSlot);
            }
            this.previousSlot = -1;
        }
        if (this.rotationManager.getActiveController() == null
                || this.rotationManager.getActiveController() != this.rotationController
                || (this.rotationController != null && !this.rotationController.shouldRetainAfterCompletion() && this.rotationController.isComplete())) {
            this.rotationController = null;
            this.rotationClaim.release(this.parent);
        }
    }

    public void releaseControl() {
        RotationHandler.clearSilent();
        if (this.rotationController != null) {
            RotationManager.INSTANCE.releaseController(this.rotationController);
            if (this.rotationManager.getActiveController() == this.rotationController) {
                this.rotationController.setRetainAfterCompletion(false);
                this.rotationController.setComplete(true);
                this.rotationController.setRelativeMode(true);
            }
            this.rotationController = null;
        }
        this.rotationClaim.release(this.parent);
        if (this.previousSlot != -1) {
            LocalPlayer player = mc.player;
            if (player != null) {
                player.getInventory().setSelectedSlot(this.previousSlot);
            }
            this.previousSlot = -1;
        }
        this.target = null;
        this.currentAction = null;
        this.placementSent = false;
        this.attackedLastTick = false;
        this.attacked = false;
        this.lastDelayReset = System.currentTimeMillis();
    }

    private void rememberTarget(LivingEntity target) {
        if (target != null && target.isAlive()) {
            this.lastTarget = target;
            this.lastTargetTime = System.currentTimeMillis();
        }
    }

    public LivingEntity getActiveTarget() {
        if (this.isAlive(this.target)) {
            this.rememberTarget(this.target);
            return this.target;
        }
        LivingEntity active = this.isAlive(this.lastTarget) && System.currentTimeMillis() - this.lastTargetTime <= TARGET_MEMORY_MS
                ? this.lastTarget : null;
        if (active == null) {
            this.lastTarget = null;
        }
        return active;
    }

    private boolean isAlive(LivingEntity entity) {
        return entity != null && entity.isAlive() && entity.getHealth() > 0.0f;
    }

    private boolean isInRange(LivingEntity target, LocalPlayer player) {
        return player.distanceTo(target) <= this.range.getValue();
    }

    private float getAngleToEntity(LocalPlayer player, LivingEntity entity) {
        double dx = entity.getX() - player.getX();
        double dz = entity.getZ() - player.getZ();
        float targetYaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        return Math.abs(Mth.wrapDegrees(targetYaw - player.getYRot()));
    }

    public boolean isValidTarget(LivingEntity target, LocalPlayer player) {
        if (target == null || target.equals(player) || !target.isAlive() || target.getHealth() <= 0.0f) {
            return false;
        }
        if (!this.isInRange(target, player)) {
            return false;
        }
        if (this.getAngleToEntity(player, target) > this.maxAngle.getValue().intValue() / 2.0f) {
            return false;
        }
        if (FriendManager.INSTANCE.isFriend(target.getName().getString())) {
            return false;
        }
        if (target instanceof Player && !this.targetPlayers.getValue()) {
            return false;
        }
        if (target instanceof Monster && !this.targetMobs.getValue()) {
            return false;
        }
        if ((target instanceof Animal || target instanceof net.minecraft.world.entity.ambient.AmbientCreature) && !this.targetPassives.getValue()) {
            return false;
        }
        return true;
    }

    private void updateTarget(LocalPlayer player, Level level) {
        if (this.parent.shouldPause()) {
            return;
        }
        if (this.parent.killauraSync.getValue()) {
            if (KillAura.target != null && this.isValidTarget(KillAura.target, player)) {
                this.target = KillAura.target;
                this.rememberTarget(this.target);
                TargetSync.set(this.target);
                return;
            }
            if (SilentAura.target != null && this.isValidTarget(SilentAura.target, player)) {
                this.target = SilentAura.target;
                this.rememberTarget(this.target);
                TargetSync.set(this.target);
                return;
            }
        }

        List<LivingEntity> candidates = new ArrayList<>();
        List<Entity> loadedEntities = level.getEntities((Entity) null, player.getBoundingBox().inflate(this.range.getValue()));
        for (Entity entity : loadedEntities) {
            if (entity instanceof LivingEntity living && this.isValidTarget(living, player)) {
                candidates.add(living);
            }
        }
        String mode = this.targetMode.getValue();
        switch (mode) {
            case "Yaw" -> candidates.sort(Comparator.comparingDouble(e -> this.getAngleToEntity(player, e)));
            case "Distance" -> candidates.sort(Comparator.comparingDouble(player::distanceTo));
            case "Armor" -> candidates.sort(Comparator.comparingDouble(LivingEntity::getArmorValue));
            case "Health" -> candidates.sort(Comparator.comparingDouble(e -> e.getHealth() + e.getAbsorptionAmount()));
            default -> candidates.sort(Comparator.comparingDouble(player::distanceTo));
        }
        if (!candidates.isEmpty()) {
            LivingEntity selected = candidates.get(0);
            this.target = selected;
            this.rememberTarget(selected);
            TargetSync.set(selected);
        } else {
            this.reset();
        }
    }

    public void onMotion(MotionEvent event) {
        if (event.getState() == MotionEvent.State.PRE) {
            this.onMotionPre(event);
        } else if (event.getState() == MotionEvent.State.POST) {
            this.onMotionPost(event);
        }
    }

    public void onTick(TickEvent event) {
        // Ticks handled during MotionEvent PRE/POST for accurate packet and head-sync timing
    }

    public void onMotionPre(MotionEvent event) {
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.screen != null) {
            this.reset();
            return;
        }
        if (this.attacked && this.attackedLastTick) {
            this.attacked = false;
        }
        this.attackedLastTick = this.attacked;

        this.crystalSlot = this.parent.findCrystalSlot(player);
        if (this.crystalSlot == -1) {
            this.statusLabel = "no crystal";
            this.reset();
            return;
        }

        this.validateCurrentAction(player, level);
        this.updateTarget(player, level);
        if (this.target == null) {
            this.lowEfficiency = false;
            this.statusLabel = "no target";
            this.reset();
            return;
        }

        // Netherite KB Sword attack before placing obsidian
        if (this.parent.knockbackNetherite.getValue() && CrystalAura.isFullNetherite(this.target)) {
            long now = System.currentTimeMillis();
            if (now - this.lastKnockbackAttackTime > 1200L) {
                int kbSlot = CrystalAura.findKnockbackSwordSlot(player);
                if (kbSlot != -1 && player.distanceTo(this.target) <= 4.2) {
                    Vec3 targetCenter = this.target.getEyePosition();
                    RotationAngles rots = RotationVectorMath.calculateRotation(player.getEyePosition(), targetCenter, player.getYRot(), false);
                    RotationHandler.setSilent(rots.getYaw(), rots.getPitch(), this.aimSpeed.getValue().floatValue(), RotationHandler.PRIORITY_HIGH);
                    if (player.getInventory().getSelectedSlot() != kbSlot) {
                        player.getInventory().setSelectedSlot(kbSlot);
                    }
                    mc.gameMode.attack(player, this.target);
                    player.swing(InteractionHand.MAIN_HAND);
                    this.lastKnockbackAttackTime = now;
                    return;
                }
            }
        }

        // Melee attack target with weapon if KillAura / SilentAura is not active
        if (this.parent.meleeAttack.getValue() && this.target != null) {
            double dist = player.distanceTo(this.target);
            if (dist <= 3.8) {
                KillAura ka = (KillAura) ModuleManager.INSTANCE.getModule(KillAura.class);
                SilentAura sa = (SilentAura) ModuleManager.INSTANCE.getModule(SilentAura.class);
                boolean auraActive = (ka != null && ka.isEnabled()) || (sa != null && sa.isEnabled());
                if (!auraActive && player.getAttackStrengthScale(0.5f) >= 0.95f) {
                    int weaponSlot = CrystalAura.findWeaponSlot(player);
                    if (weaponSlot != -1) {
                        Vec3 targetCenter = this.target.getEyePosition();
                        RotationAngles rots = RotationVectorMath.calculateRotation(player.getEyePosition(), targetCenter, player.getYRot(), false);
                        RotationHandler.setSilent(rots.getYaw(), rots.getPitch(), this.aimSpeed.getValue().floatValue(), RotationHandler.PRIORITY_HIGH);
                        if (player.getInventory().getSelectedSlot() != weaponSlot) {
                            if (this.previousSlot == -1) {
                                this.previousSlot = player.getInventory().getSelectedSlot();
                            }
                            player.getInventory().setSelectedSlot(weaponSlot);
                        }
                        if (mc.gameMode != null) {
                            mc.gameMode.attack(player, this.target);
                            player.swing(InteractionHand.MAIN_HAND);
                        }
                    }
                }
            }
        }

        boolean delayElapsed = System.currentTimeMillis() - this.lastDelayReset >= (long) this.activationDelay.getRandomValue();
        if (this.currentAction == null && delayElapsed) {
            this.currentAction = this.findAction(player, level, 4.0, false);
            if (this.currentAction == null) {
                this.reset();
                if (this.statusLabel == null) {
                    this.statusLabel = "no candidate";
                }
                return;
            }
            this.lowEfficiency = false;
            this.statusLabel = null;
            if (this.currentAction.requiresObsidianPlacement) {
                this.currentAction.setAction(CrystalAuraAction.PLACING_OBSIDIAN);
            } else {
                this.currentAction.setAction(CrystalAuraAction.PLACING_CRYSTAL);
            }
        }

        if (this.currentAction == null) {
            return;
        }

        if (!this.rotationClaim.isOwnedBy(this.parent) && !this.rotationClaim.acquire(this.parent, true)) {
            this.statusLabel = "aim lock";
            return;
        }

        // Aim at action during PRE motion so silent rotation is set before sendPosition
        this.aimAtAction(player);

        CrystalAuraAction actionType = this.currentAction.getAction();
        int requiredSlot;
        if (actionType == CrystalAuraAction.PLACING_OBSIDIAN) {
            requiredSlot = this.parent.findObsidianSlot(player);
            if (requiredSlot == -1) {
                this.statusLabel = "no obby";
                this.invalidateAction();
                return;
            }
        } else {
            requiredSlot = this.crystalSlot;
        }

        if (player.getInventory().getSelectedSlot() != requiredSlot) {
            if (this.previousSlot == -1) {
                this.previousSlot = player.getInventory().getSelectedSlot();
            }
            player.getInventory().setSelectedSlot(requiredSlot);
        }

        this.validateAction(player, level);
    }

    public void onPostTick(TickEvent event) {
        // Post ticks handled via onMotionPost
    }

    public void onMotionPost(MotionEvent event) {
        Level level = mc.level;
        LocalPlayer player = mc.player;
        if (this.pendingRemoveEntityId != -1 && level != null) {
            Entity entity = level.getEntity(this.pendingRemoveEntityId);
            if (entity != null) {
                entity.remove(Entity.RemovalReason.KILLED);
            }
            this.pendingRemoveEntityId = -1;
        }
        if (level == null || player == null || this.currentAction == null || !this.placementSent) {
            return;
        }

        CrystalAuraAction action = this.currentAction.getAction();
        if (action == CrystalAuraAction.PLACING_OBSIDIAN) {
            DirectionalPosition actionPosition = this.currentAction.directionalPosition;
            Direction facing = actionPosition.getFacing();
            BlockPos placedPosition = actionPosition.toBlockPos().relative(facing);
            BlockState blockState = level.getBlockState(placedPosition);
            if (this.parent.isCrystalBaseBlock(blockState)) {
                this.currentAction.setAction(CrystalAuraAction.PLACING_CRYSTAL);
                this.currentAction.directionalPosition = new DirectionalPosition(placedPosition, Direction.UP);
                this.aimAtAction(player);
                this.placementSent = false;
            } else {
                this.currentAction = null;
                this.placementSent = false;
            }
        } else if (action == CrystalAuraAction.PLACING_CRYSTAL) {
            DirectionalPosition actionPosition = this.currentAction.directionalPosition;
            BlockPos basePos = actionPosition.toBlockPos();
            AABB crystalBox = new AABB(basePos.getX(), basePos.getY() + 1.0, basePos.getZ(),
                    basePos.getX() + 1.0, basePos.getY() + 3.0, basePos.getZ() + 1.0);
            List<Entity> crystals = level.getEntities((Entity) null, crystalBox, e -> e instanceof EndCrystal);
            if (!crystals.isEmpty()) {
                this.currentAction.setAction(CrystalAuraAction.ATTACKING_CRYSTAL);
                this.currentAction.setTargetEntity(crystals.get(0));
                this.placementSent = false;
            } else {
                Vec3 eyePosition = player.getEyePosition();
                Vec3 interactionPoint = this.parent.getInteractionPoint(this.currentAction.directionalPosition);
                if (eyePosition.distanceTo(interactionPoint) > 3.0) {
                    Vec3 currentPlayerPosition = new Vec3(player.getX(), interactionPoint.y, player.getZ());
                    Vec3 previousPlayerPosition = new Vec3(player.xo, interactionPoint.y, player.zo);
                    if (currentPlayerPosition.distanceTo(interactionPoint) > previousPlayerPosition.distanceTo(interactionPoint)) {
                        this.currentAction = null;
                        this.placementSent = false;
                    }
                }
            }
        }
    }

    private void aimAtAction(LocalPlayer player) {
        if (!this.rotationClaim.isOwnedBy(this.parent) && !this.rotationClaim.acquire(this.parent, true)) {
            return;
        }

        Vec3 eyePosition = player.getEyePosition();
        DirectionalPosition actionPosition = this.currentAction.directionalPosition;
        Direction facing = actionPosition.getFacing();
        Vec3 targetPoint;
        if (this.currentAction.getAction() == CrystalAuraAction.ATTACKING_CRYSTAL) {
            BlockPos basePos = actionPosition.toBlockPos();
            AABB crystalBox = new AABB(basePos.getX(), basePos.getY() + 1.0, basePos.getZ(),
                    basePos.getX() + 1.0, basePos.getY() + 3.0, basePos.getZ() + 1.0);
            List<Entity> crystals = player.level().getEntities((Entity) null, crystalBox, e -> e instanceof EndCrystal);
            boolean hasPlacementPath = ClutchPlacementPathUtils.isBlockFaceVisible(eyePosition, player.level(), basePos, facing);
            targetPoint = !crystals.isEmpty() && !hasPlacementPath
                    ? crystals.get(0).getBoundingBox().getCenter()
                    : new Vec3((double) basePos.getX() + 0.5, (double) basePos.getY() + 1.05, (double) basePos.getZ() + 0.5);
        } else {
            Vec3 placementHitPoint = ClutchPlacementPathUtils.findBestPlacementHitPoint(
                    player, player.level(), eyePosition, actionPosition.toBlockPos(), facing, player.getYRot(), player.getXRot());
            targetPoint = placementHitPoint != null ? placementHitPoint : this.parent.getInteractionPoint(actionPosition);
        }
        RotationAngles targetRotation = RotationVectorMath.calculateRotation(eyePosition, targetPoint, player.getYRot(), false);
        RotationHandler.setSilent(targetRotation.getYaw(), targetRotation.getPitch(), this.aimSpeed.getValue().floatValue(), RotationHandler.PRIORITY_HIGH);
    }

    public HitResult rayTraceCrosshair(LocalPlayer player, Level level) {
        float yaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot();
        float pitch = RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot();
        Vec3 eyePosition = player.getEyePosition();
        Vec3 lookVec = ServerRotationHandler.getRotationVector(pitch, yaw);
        double reach = 4.5;
        Vec3 endPosition = eyePosition.add(lookVec.scale(reach));
        BlockHitResult blockHit = level.clip(new ClipContext(eyePosition, endPosition,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));

        AABB searchBox = player.getBoundingBox().expandTowards(lookVec.scale(reach)).inflate(1.0);
        EntityHitResult entityHit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
                player, eyePosition, endPosition, searchBox, e -> e instanceof EndCrystal && e.isAlive(), reach * reach);

        if (entityHit != null) {
            if (blockHit == null || blockHit.getType() == HitResult.Type.MISS
                    || eyePosition.distanceToSqr(entityHit.getLocation()) < eyePosition.distanceToSqr(blockHit.getLocation())) {
                return entityHit;
            }
        }
        return blockHit;
    }

    private void validateCurrentAction(LocalPlayer player, Level level) {
        if (this.currentAction == null) {
            return;
        }
        CrystalAuraAction actionType = this.currentAction.getAction();
        DirectionalPosition actionPosition = this.currentAction.directionalPosition;
        Vec3 eyePosition = player.getEyePosition();

        if (actionType == CrystalAuraAction.PLACING_OBSIDIAN || actionType == CrystalAuraAction.PLACING_CRYSTAL) {
            if (actionType == CrystalAuraAction.PLACING_CRYSTAL) {
                BlockPos basePos = actionPosition.toBlockPos();
                AABB crystalBox = new AABB(basePos.getX(), basePos.getY() + 0.99, basePos.getZ(),
                        basePos.getX() + 1.0, basePos.getY() + 3.0, basePos.getZ() + 1.0);
                List<Entity> crystals = level.getEntities((Entity) null, crystalBox, e -> e instanceof EndCrystal);
                if (!crystals.isEmpty()) {
                    this.currentAction.setAction(CrystalAuraAction.ATTACKING_CRYSTAL);
                    this.currentAction.setTargetEntity(crystals.get(0));
                }
            }
            if (this.currentAction.getAction() != CrystalAuraAction.ATTACKING_CRYSTAL
                    && !this.hasPlacementPath(player, level, eyePosition, actionPosition)) {
                this.statusLabel = "out range";
                this.invalidateAction();
            }
        }

        if (this.currentAction != null && this.currentAction.getAction() == CrystalAuraAction.ATTACKING_CRYSTAL) {
            Entity crystal = this.currentAction.getTargetEntity();
            if (crystal == null || !crystal.isAlive()) {
                this.invalidateAction();
            } else {
                BlockPos baseBlock = actionPosition.toBlockPos();
                Direction facing = actionPosition.getFacing();
                Vec3 interactionPoint = this.parent.getInteractionPoint(actionPosition);
                BlockHitResult rayTrace = level.clip(new ClipContext(eyePosition, interactionPoint,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                if (ClutchPlacementPathUtils.isBlockFaceVisible(eyePosition, level, baseBlock, facing)
                        && rayTrace.getType() == HitResult.Type.BLOCK && !rayTrace.getBlockPos().equals(baseBlock)) {
                    this.statusLabel = "blocked";
                    this.invalidateAction();
                }
                Vec3 crystalCenter = crystal.getBoundingBox().getCenter();
                if (eyePosition.distanceTo(crystalCenter) > 3.5) {
                    this.statusLabel = "out range";
                    this.invalidateAction();
                }
            }
        }

        if (this.currentAction != null && this.currentAction.getAction() == CrystalAuraAction.PLACING_CRYSTAL) {
            BlockPos baseBlock = actionPosition.toBlockPos();
            BlockState baseState = level.getBlockState(baseBlock);
            if (!this.parent.isCrystalBaseBlock(baseState)) {
                this.statusLabel = "no place";
                this.invalidateAction();
            }
        }
    }

    private void validateAction(LocalPlayer player, Level level) {
        if (this.currentAction == null) {
            return;
        }
        HitResult crosshairHit = this.rayTraceCrosshair(player, level);
        CrystalAuraAction action = this.currentAction.getAction();
        DirectionalPosition actionPosition = this.currentAction.directionalPosition;
        Vec3 eyePosition = player.getEyePosition();
        Vec3 interactionPoint = this.parent.getInteractionPoint(actionPosition);
        if (eyePosition.distanceTo(interactionPoint) > 4.5) {
            this.invalidateAction();
            return;
        }

        if (action == CrystalAuraAction.PLACING_OBSIDIAN) {
            BlockPos supportPos = actionPosition.toBlockPos();
            AABB placementBox = new AABB(supportPos.getX(), supportPos.getY() + 1, supportPos.getZ(),
                    supportPos.getX() + 1.0, supportPos.getY() + 2.0, supportPos.getZ() + 1.0);
            List<Entity> entities = level.getEntities((Entity) null, placementBox, e -> e.isAlive() || e instanceof EndCrystal);
            if (!entities.isEmpty()) {
                this.invalidateAction();
                return;
            }
            if (crosshairHit instanceof BlockHitResult blockHit && blockHit.getBlockPos().equals(supportPos) && blockHit.getDirection() == actionPosition.getFacing()) {
                this.clickUseItem(blockHit);
            } else {
                float yaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot();
                float pitch = RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot();
                RotationAngles targetRot = RotationVectorMath.calculateRotation(eyePosition, interactionPoint, yaw, false);
                float dy = Math.abs(RotationHandler.getAngleDifference(yaw, targetRot.getYaw()));
                float dp = Math.abs(pitch - targetRot.getPitch());
                if (dy <= 35.0f && dp <= 35.0f) {
                    BlockHitResult hit = new BlockHitResult(interactionPoint, actionPosition.getFacing(), supportPos, false);
                    this.clickUseItem(hit);
                } else if (!ClutchPlacementPathUtils.isBlockFaceVisible(eyePosition, level, supportPos, actionPosition.getFacing())
                        && !this.hasComputedPlacementHit(player, level, eyePosition, actionPosition)) {
                    this.invalidateAction();
                }
            }
            return;
        }

        if (action == CrystalAuraAction.PLACING_CRYSTAL) {
            BlockPos basePos = actionPosition.toBlockPos();
            AABB crystalBox = new AABB(basePos.getX(), basePos.getY() + 1, basePos.getZ(),
                    basePos.getX() + 1.0, basePos.getY() + 3.0, basePos.getZ() + 1.0);
            List<Entity> entities = level.getEntities((Entity) null, crystalBox, e -> true);
            if (!entities.isEmpty() && this.wouldIntersect(this.target, actionPosition.toBlockPos(), player, level)) {
                Entity crystal = null;
                for (Entity e : entities) {
                    if (e instanceof EndCrystal) {
                        crystal = e;
                        break;
                    }
                }
                if (crystal != null && entities.size() == 1) {
                    this.currentAction.setAction(CrystalAuraAction.ATTACKING_CRYSTAL);
                    this.currentAction.setTargetEntity(crystal);
                } else {
                    this.invalidateAction();
                }
                return;
            }
            if (crosshairHit instanceof BlockHitResult blockHit && blockHit.getBlockPos().equals(basePos)) {
                this.clickUseItem(blockHit);
            } else if (crosshairHit instanceof EntityHitResult ehr && ehr.getEntity() instanceof EndCrystal crystal) {
                this.currentAction.setAction(CrystalAuraAction.ATTACKING_CRYSTAL);
                this.currentAction.setTargetEntity(crystal);
                action = CrystalAuraAction.ATTACKING_CRYSTAL;
            } else {
                float yaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot();
                float pitch = RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot();
                RotationAngles targetRot = RotationVectorMath.calculateRotation(eyePosition, interactionPoint, yaw, false);
                float dy = Math.abs(RotationHandler.getAngleDifference(yaw, targetRot.getYaw()));
                float dp = Math.abs(pitch - targetRot.getPitch());
                if (dy <= 35.0f && dp <= 35.0f) {
                    BlockHitResult hit = new BlockHitResult(interactionPoint, Direction.UP, basePos, false);
                    this.clickUseItem(hit);
                } else if (!this.hasPlacementPath(player, level, eyePosition, actionPosition)) {
                    this.invalidateAction();
                }
            }
        }

        if (action == CrystalAuraAction.ATTACKING_CRYSTAL) {
            if (!this.isAlive(this.target)) {
                this.invalidateAction();
                return;
            }
            Entity crystalToHit = null;
            if (crosshairHit instanceof EntityHitResult ehr && ehr.getEntity() instanceof EndCrystal crystal && crystal.isAlive()) {
                crystalToHit = crystal;
            } else if (this.currentAction.getTargetEntity() instanceof EndCrystal crystal && crystal.isAlive()) {
                crystalToHit = crystal;
            } else {
                BlockPos basePos = actionPosition.toBlockPos();
                AABB crystalBox = new AABB(basePos.getX(), basePos.getY() + 1.0, basePos.getZ(),
                        basePos.getX() + 1.0, basePos.getY() + 3.0, basePos.getZ() + 1.0);
                List<Entity> crystals = level.getEntities((Entity) null, crystalBox, e -> e instanceof EndCrystal && e.isAlive());
                if (!crystals.isEmpty()) {
                    crystalToHit = crystals.get(0);
                }
            }

            if (crystalToHit != null) {
                mc.options.keyAttack.setDown(false);
                if (this.optimizationMode.isMode("Rapid fire")
                        && this.currentAction.getDamage() >= this.rapidMinEfficiency.getValue() / 100.0) {
                    KeyUtils.simulateClick(mc.options.keyUse);
                }
                KeyUtils.simulateClick(mc.options.keyAttack);
                PacketUtils.attackEntity(crystalToHit);
                player.swing(InteractionHand.MAIN_HAND);
                this.attacked = true;
                this.lastDelayReset = System.currentTimeMillis();
            }
        }
    }

    private void clickUseItem(BlockHitResult hit) {
        mc.options.keyAttack.setDown(false);
        KeyUtils.simulateClick(mc.options.keyUse);
        PacketUtils.placeBlock(hit);
        this.placementSent = true;
    }

    private boolean hasPlacementPath(LocalPlayer player, Level level, Vec3 eyePosition, DirectionalPosition actionPosition) {
        BlockPos pos = actionPosition.toBlockPos();
        Direction facing = actionPosition.getFacing();
        return ClutchPlacementPathUtils.isBlockFaceVisible(eyePosition, level, pos, facing)
                && ClutchPlacementPathUtils.findBestPlacementHitPoint(player, level, eyePosition, pos, facing,
                this.rotationManager.getManagedYaw(), this.rotationManager.getManagedPitch()) != null;
    }

    private boolean hasComputedPlacementHit(LocalPlayer player, Level level, Vec3 eyePosition, DirectionalPosition actionPosition) {
        return ClutchPlacementPathUtils.findBestPlacementHitPoint(player, level, eyePosition,
                actionPosition.toBlockPos(), actionPosition.getFacing(),
                this.rotationManager.getManagedYaw(), this.rotationManager.getManagedPitch()) != null;
    }

    private void invalidateAction() {
        this.currentAction = null;
        this.placementSent = false;
    }

    private CrystalAuraActionCandidate findAction(LocalPlayer player, Level level, double searchRange, boolean includeObsidian) {
        int playerY = Mth.floor(player.getY());
        CrystalAuraActionCandidate currentLevelAction = this.findActionAtYLevel(player, level, searchRange, includeObsidian, playerY);
        if (currentLevelAction != null) {
            return currentLevelAction;
        }
        String currentLevelStatus = this.statusLabel;
        CrystalAuraActionCandidate upperLevelAction = this.findActionAtYLevel(player, level, searchRange, includeObsidian, playerY + 1);
        if (upperLevelAction != null) {
            return upperLevelAction;
        }
        if (this.statusPriority(currentLevelStatus) > this.statusPriority(this.statusLabel)) {
            this.statusLabel = currentLevelStatus;
        }
        return null;
    }

    private int statusPriority(String status) {
        if (status == null) return 0;
        return switch (status) {
            case "low eff" -> 6;
            case "blocked", "out range", "no place" -> 5;
            case "no candidate" -> 4;
            case "no placement block" -> 3;
            case "no target" -> 2;
            default -> 1;
        };
    }

    private CrystalAuraActionCandidate findActionAtYLevel(LocalPlayer player, Level level, double searchRange,
                                                          boolean renderCandidates, int searchY) {
        if (this.target == null) {
            this.lowEfficiency = false;
            this.statusLabel = null;
            return null;
        }
        Vec3 eyePosition = player.getEyePosition();
        int playerBlockX = Mth.floor(player.getX());
        int playerBlockZ = Mth.floor(player.getZ());
        CrystalAuraActionCandidate bestDirectPlacement = null;
        CrystalAuraActionCandidate bestObsidianPlacement = null;
        boolean foundCrystalBase = false;
        float bestDirectEfficiency = 0.0f;
        float bestObsidianEfficiency = 0.0f;
        double minimumEfficiency = this.minEfficiency.getValue() / 100.0;
        double collisionMargin = 0.1;
        CrystalAuraPlacementSearchState searchState = new CrystalAuraPlacementSearchState();

        int obsidianSlot = this.parent.findObsidianSlot(player);
        boolean canPlaceObsidian = this.autoObsidian.getValue() && obsidianSlot != -1;
        if (this.autoObsidian.getValue() && !canPlaceObsidian) {
            searchState.markNoPlacement();
        } else if (!this.autoObsidian.getValue()) {
            int radius = (int) searchRange;
            for (int x = playerBlockX - radius; x <= playerBlockX + radius && !foundCrystalBase; ++x) {
                for (int z = playerBlockZ - radius; z <= playerBlockZ + radius && !foundCrystalBase; ++z) {
                    BlockState state = level.getBlockState(new BlockPos(x, searchY, z));
                    if (this.parent.isCrystalBaseBlock(state)) {
                        foundCrystalBase = true;
                    }
                }
            }
        }

        double playerX = player.getX();
        double playerZ = player.getZ();
        double targetOffsetX = this.target.getX() - playerX;
        double targetOffsetZ = this.target.getZ() - playerZ;
        boolean targetIsClose = player.distanceTo(this.target) <= 1.75;
        int radius = (int) searchRange;

        for (int searchPass = 0; searchPass < 2; ++searchPass) {
            boolean onlySearchTowardTarget = searchPass == 0 && !targetIsClose;
            for (int x = playerBlockX - radius; x <= playerBlockX + radius; ++x) {
                for (int z = playerBlockZ - radius; z <= playerBlockZ + radius; ++z) {
                    if (x == playerBlockX && z == playerBlockZ) {
                        continue;
                    }
                    double candidateOffsetX = x - playerX;
                    double candidateOffsetZ = z - playerZ;
                    if (onlySearchTowardTarget
                            && targetOffsetX * candidateOffsetX + targetOffsetZ * candidateOffsetZ < 0.0) {
                        continue;
                    }

                    AABB crystalSearchBox = new AABB(
                            x - collisionMargin, searchY + 1.0, z - collisionMargin,
                            x + 1.0 + collisionMargin, searchY + 3.0, z + 1.0 + collisionMargin);
                    List<Entity> crystals = level.getEntities((Entity) null, crystalSearchBox, e -> e instanceof EndCrystal);
                    for (Entity crystal : crystals) {
                        Vec3 crystalPosition = crystal.position();
                        if (eyePosition.distanceTo(crystalPosition) > 4.0
                                || crystal.getX() < x || crystal.getX() > x + 1.0
                                || crystal.getZ() < z || crystal.getZ() > z + 1.0
                                || !this.parent.isSelfDamageSafe(crystalPosition, ExplosionType.CRYSTAL, player, level,
                                this.antiSuicide.getValue(), this.maxSelfDamage.getValue())) {
                            continue;
                        }
                        float efficiency = this.computeDamageEfficiency(this.target, ExplosionType.CRYSTAL, crystalPosition, player, level);
                        Vec3 nearestCrystalPoint = crystal.getBoundingBox().getCenter();
                        if (eyePosition.distanceTo(nearestCrystalPoint) > 3.5) {
                            Vec3 currentPlayerPosition = new Vec3(player.getX(), nearestCrystalPoint.y, player.getZ());
                            Vec3 previousPlayerPosition = new Vec3(player.xo, nearestCrystalPoint.y, player.zo);
                            if (currentPlayerPosition.distanceTo(nearestCrystalPoint) >= previousPlayerPosition.distanceTo(nearestCrystalPoint)) {
                                searchState.markOutOfRange();
                                continue;
                            }
                        }
                        CrystalAuraActionCandidate candidate = new CrystalAuraActionCandidate(
                                ExplosionType.CRYSTAL, new DirectionalPosition(x, searchY, z, Direction.UP.get3DDataValue()),
                                crystalPosition, efficiency, 0.0);
                        candidate.setAction(CrystalAuraAction.ATTACKING_CRYSTAL);
                        candidate.setTargetEntity(crystal);
                        return candidate;
                    }

                    BlockPos candidatePos = new BlockPos(x, searchY, z);
                    BlockState candidateState = level.getBlockState(candidatePos);
                    boolean hasCrystalBase = this.parent.isCrystalBaseBlock(candidateState);
                    if (hasCrystalBase) {
                        foundCrystalBase = true;
                    }
                    BlockPos blockAbove = candidatePos.above();
                    BlockState blockAboveState = level.getBlockState(blockAbove);
                    if (!blockAboveState.isAir() && !blockAboveState.canBeReplaced()) {
                        searchState.markBlocked();
                        continue;
                    }
                    boolean needsObsidian = canPlaceObsidian && (candidateState.isAir() || candidateState.canBeReplaced());
                    if (!hasCrystalBase && !needsObsidian) {
                        continue;
                    }

                    int xOffset = x - playerBlockX;
                    int zOffset = z - playerBlockZ;
                    int xFacingIndex = xOffset > 0 ? 5 : (xOffset < 0 ? 4 : -1);
                    int zFacingIndex = zOffset > 0 ? 3 : (zOffset < 0 ? 2 : -1);
                    int[] preferredFacingIndices = new int[]{0, xFacingIndex, zFacingIndex};
                    BlockPos clickedBlock = null;
                    Direction placementFacing = null;
                    if (needsObsidian) {
                        for (int facingIndex : preferredFacingIndices) {
                            if (facingIndex == -1) continue;
                            Direction direction = Direction.from3DDataValue(facingIndex);
                            BlockPos adjacentBlock = candidatePos.relative(direction);
                            BlockState adjacentBlockType = level.getBlockState(adjacentBlock);
                            if (adjacentBlockType.isAir() || adjacentBlockType.canBeReplaced() || !candidateState.isAir()) {
                                continue;
                            }
                            clickedBlock = adjacentBlock;
                            placementFacing = direction.getOpposite();
                            break;
                        }
                    } else {
                        clickedBlock = candidatePos;
                        for (int facingIndex : preferredFacingIndices) {
                            if (facingIndex == -1) continue;
                            Direction direction = Direction.from3DDataValue(facingIndex);
                            BlockPos oppositeBlock = clickedBlock.relative(direction.getOpposite());
                            BlockState clickedBlockType = level.getBlockState(clickedBlock);
                            BlockState oppositeBlockType = level.getBlockState(oppositeBlock);
                            if (clickedBlockType.isAir() || !oppositeBlockType.isAir()) {
                                continue;
                            }
                            placementFacing = direction.getOpposite();
                            break;
                        }
                    }
                    if (placementFacing == null) {
                        searchState.markNoPlacement();
                        continue;
                    }

                    DirectionalPosition explosionPosition = new DirectionalPosition(x, searchY, z, placementFacing.get3DDataValue());
                    DirectionalPosition clickPosition = new DirectionalPosition(clickedBlock.getX(), clickedBlock.getY(), clickedBlock.getZ(), placementFacing.get3DDataValue());
                    Vec3 interactionPoint = this.parent.getInteractionPoint(explosionPosition);
                    if (eyePosition.distanceTo(interactionPoint) > 4.0) {
                        Vec3 currentPlayerPosition = new Vec3(player.getX(), interactionPoint.y, player.getZ());
                        Vec3 previousPlayerPosition = new Vec3(player.xo, interactionPoint.y, player.zo);
                        if (currentPlayerPosition.distanceTo(interactionPoint) < previousPlayerPosition.distanceTo(interactionPoint)) {
                            continue;
                        }
                        searchState.markOutOfRange();
                        continue;
                    }

                    if (hasCrystalBase) {
                        float efficiency = this.computeDamageEfficiency(this.target, ExplosionType.CRYSTAL, interactionPoint, player, level);
                        if (efficiency > 0.0f && efficiency < minimumEfficiency) {
                            searchState.markLowEfficiency();
                        }
                        if (!this.parent.isSelfDamageSafe(interactionPoint, ExplosionType.CRYSTAL, player, level,
                                this.antiSuicide.getValue(), this.maxSelfDamage.getValue())
                                || efficiency < minimumEfficiency || efficiency <= bestDirectEfficiency) {
                            continue;
                        }
                        AABB placementBox = new AABB(
                                x - collisionMargin, searchY + 1.0, z - collisionMargin,
                                x + 1.0 + collisionMargin, searchY + 2.0, z + 1.0 + collisionMargin);
                        List<Entity> collidingEntities = level.getEntities((Entity) null, placementBox, Entity::isAlive);
                        if (!collidingEntities.isEmpty()) {
                            searchState.markBlocked();
                            continue;
                        }
                        if (!ClutchPlacementPathUtils.isBlockFaceVisible(eyePosition, level, candidatePos, placementFacing)) {
                            searchState.markOutOfRange();
                            continue;
                        }
                        Vec3 placementHit = ClutchPlacementPathUtils.findBestPlacementHitPoint(
                                player, level, eyePosition, candidatePos, placementFacing,
                                this.rotationManager.getManagedYaw(), this.rotationManager.getManagedPitch());
                        if (placementHit == null || eyePosition.distanceTo(placementHit) > searchRange) {
                            searchState.markOutOfRange();
                            continue;
                        }
                        bestDirectEfficiency = efficiency;
                        bestDirectPlacement = new CrystalAuraActionCandidate(
                                ExplosionType.CRYSTAL, clickPosition, interactionPoint, efficiency, 0.0);
                        continue;
                    }

                    BlockPos supportPos = new BlockPos(x, searchY - 1, z);
                    BlockState supportState = level.getBlockState(supportPos);
                    if (supportState.isAir() || supportState.canBeReplaced()) {
                        searchState.markNoPlacement();
                        continue;
                    }
                    Vec3 crystalPlacementPoint = interactionPoint.add(0.0, 1.0, 0.0);
                    if (eyePosition.distanceTo(crystalPlacementPoint) > 4.0) {
                        Vec3 currentPlayerPosition = new Vec3(player.getX(), crystalPlacementPoint.y - 1.0, player.getZ());
                        Vec3 previousPlayerPosition = new Vec3(player.xo, crystalPlacementPoint.y - 1.0, player.zo);
                        if (currentPlayerPosition.distanceTo(crystalPlacementPoint) >= previousPlayerPosition.distanceTo(crystalPlacementPoint)) {
                            searchState.markOutOfRange();
                            continue;
                        }
                    }

                    float efficiency = this.computeDamageEfficiency(this.target, ExplosionType.CRYSTAL, interactionPoint, player, level);
                    boolean safeDamage = this.parent.isSelfDamageSafe(interactionPoint, ExplosionType.CRYSTAL, player, level,
                            this.antiSuicide.getValue(), this.maxSelfDamage.getValue());
                    boolean obsidianReachable = ClutchPlacementPathUtils.isBlockFaceVisible(eyePosition, level, candidatePos, Direction.UP);
                    if (obsidianReachable) {
                        Vec3 obsidianHit = ClutchPlacementPathUtils.findBestPlacementHitPoint(
                                player, level, eyePosition, candidatePos, Direction.UP,
                                this.rotationManager.getManagedYaw(), this.rotationManager.getManagedPitch());
                        obsidianReachable = obsidianHit != null && eyePosition.distanceTo(obsidianHit) <= searchRange;
                    }
                    if (efficiency > 0.0f && efficiency < minimumEfficiency) {
                        searchState.markLowEfficiency();
                    }
                    if (!safeDamage || efficiency < minimumEfficiency || efficiency <= bestObsidianEfficiency || !obsidianReachable) {
                        continue;
                    }
                    AABB placementBox = new AABB(
                            x - collisionMargin, searchY + 1.0, z - collisionMargin,
                            x + 1.0 + collisionMargin, searchY + 2.0, z + 1.0 + collisionMargin);
                    List<Entity> collidingEntities = level.getEntities((Entity) null, placementBox, Entity::isAlive);
                    if (!collidingEntities.isEmpty() || this.wouldIntersect(this.target, candidatePos, player, level)) {
                        searchState.markBlocked();
                        continue;
                    }
                    if (!ClutchPlacementPathUtils.isBlockFaceVisible(eyePosition, level, supportPos, placementFacing)) {
                        searchState.markOutOfRange();
                        continue;
                    }
                    Vec3 supportHit = ClutchPlacementPathUtils.findBestPlacementHitPoint(
                            player, level, eyePosition, supportPos, placementFacing,
                            this.rotationManager.getManagedYaw(), this.rotationManager.getManagedPitch());
                    if (supportHit == null || eyePosition.distanceTo(supportHit) > searchRange) {
                        searchState.markOutOfRange();
                        continue;
                    }
                    bestObsidianEfficiency = efficiency;
                    bestObsidianPlacement = new CrystalAuraActionCandidate(
                            ExplosionType.CRYSTAL,
                            new DirectionalPosition(supportPos, placementFacing.get3DDataValue()),
                            interactionPoint, efficiency, 0.0);
                    bestObsidianPlacement.requiresObsidianPlacement = true;
                }
            }
            if (bestDirectPlacement != null || bestObsidianPlacement != null || (searchPass == 0 && targetIsClose)) {
                break;
            }
        }

        CrystalAuraActionCandidate result = bestDirectPlacement != null ? bestDirectPlacement : bestObsidianPlacement;
        this.lowEfficiency = result == null && searchState.lowEfficiency;
        this.statusLabel = result == null
                ? (searchState.lowEfficiency ? "low eff"
                : (searchState.blocked ? "blocked"
                : (searchState.outOfRange ? "out range"
                : (searchState.noPlacement
                ? (this.autoObsidian.getValue() && obsidianSlot == -1 ? "no obsidian" : "no place")
                : (!this.autoObsidian.getValue() && !foundCrystalBase ? "no placement block" : "no candidate")))))
                : null;
        return result;
    }

    private float computeDamageEfficiency(LivingEntity target, ExplosionType explosionType, Vec3 explosionPosition,
                                          LocalPlayer player, Level level) {
        Vec3 targetPos = target.position();
        double motionX = target.getX() - target.xo;
        double motionY = target.getY() - target.yo;
        double motionZ = target.getZ() - target.zo;
        if (this.predictAttackVelocity.getValue() && this.attacked && target.equals(this.target)) {
            float attackVerticalVelocity = 0.4f;
            motionY = target.onGround() ? Math.min(0.4, motionY / 2.0 + attackVerticalVelocity) : attackVerticalVelocity;
        }
        for (int i = 0; i < 3; i++) {
            targetPos = targetPos.add(motionX, motionY, motionZ);
            motionY = (motionY - 0.08) * 0.98;
            motionX *= 0.91;
            motionZ *= 0.91;
        }

        float explosionDiameter = explosionType.getExplosionPower() * 2.0f;
        double explosionX = explosionPosition.x;
        double explosionY = explosionPosition.y;
        double explosionZ = explosionPosition.z;
        int minimumX = Mth.floor(explosionX - (double) explosionDiameter - 1.0);
        int maximumX = Mth.floor(explosionX + (double) explosionDiameter + 1.0);
        int minimumY = Mth.floor(explosionY - (double) explosionDiameter - 1.0);
        int maximumY = Mth.floor(explosionY + (double) explosionDiameter + 1.0);
        int minimumZ = Mth.floor(explosionZ - (double) explosionDiameter - 1.0);
        int maximumZ = Mth.floor(explosionZ + (double) explosionDiameter + 1.0);
        boolean insideExplosionBounds = targetPos.x >= minimumX && targetPos.x <= maximumX
                && targetPos.y >= minimumY && targetPos.y <= maximumY
                && targetPos.z >= minimumZ && targetPos.z <= maximumZ;
        if (insideExplosionBounds) {
            double normalizedDistance = Math.sqrt(targetPos.distanceToSqr(explosionPosition)) / (double) explosionDiameter;
            if (normalizedDistance <= 1.0) {
                float blockDensity = CrystalAura.calculateBlockDensity(explosionPosition, target, level);
                double damageScale = 8.0;
                float maximumDamage = (float) (damageScale * (double) explosionDiameter + 1.0);
                double impact = (1.0 - normalizedDistance) * (double) blockDensity;
                float damage = (float) ((impact * impact + impact) / 2.0 * damageScale * (double) explosionDiameter + 1.0);
                return damage / maximumDamage;
            }
        }
        return -1.0f;
    }

    private boolean wouldIntersect(LivingEntity target, BlockPos crystalBase, LocalPlayer player, Level level) {
        AABB crystalBox = new AABB(crystalBase.getX(), crystalBase.getY() + 1.0, crystalBase.getZ(),
                crystalBase.getX() + 1.0, crystalBase.getY() + 3.0, crystalBase.getZ() + 1.0);
        if (target.getBoundingBox().intersects(crystalBox)) {
            return true;
        }
        double motionX = target.getX() - target.xo;
        double motionY = target.getY() - target.yo;
        double motionZ = target.getZ() - target.zo;
        if (this.predictAttackVelocity.getValue() && this.attacked && target.equals(this.target)) {
            float attackVerticalVelocity = 0.4f;
            motionY = target.onGround() ? Math.min(0.4, motionY / 2.0 + attackVerticalVelocity) : attackVerticalVelocity;
            double playerDeltaX = player.getX() - target.getX();
            double playerDeltaZ = player.getZ() - target.getZ();
            double horizontalDistance = Math.sqrt(playerDeltaX * playerDeltaX + playerDeltaZ * playerDeltaZ);
            if (horizontalDistance > 1e-4) {
                motionX = motionX / 2.0 - playerDeltaX / horizontalDistance * 0.3;
                motionZ = motionZ / 2.0 - playerDeltaZ / horizontalDistance * 0.3;
            }
        }
        AABB predictedBox = target.getBoundingBox();
        for (int i = 0; i < 3; i++) {
            predictedBox = predictedBox.move(motionX, motionY, motionZ);
            motionY = (motionY - 0.08) * 0.98;
            motionX *= 0.91;
            motionZ *= 0.91;
            if (predictedBox.intersects(crystalBox)) {
                return true;
            }
        }
        return false;
    }

    public void onPacketSend(PacketEvent event) {
        if (!event.isSend() || event.isCancelled()) return;
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return;

        if (event.getPacket() instanceof ServerboundInteractPacket) {
            if (this.currentAction != null && this.currentAction.getAction() == CrystalAuraAction.ATTACKING_CRYSTAL) {
                Entity attackedEntity = this.currentAction.getTargetEntity();
                if (this.predictAttackVelocity.getValue() && attackedEntity instanceof Player) {
                    this.attacked = true;
                }
                if (attackedEntity instanceof EndCrystal) {
                    if (this.optimizationMode.isMode("Predict")) {
                        this.pendingRemoveEntityId = attackedEntity.getId();
                    }
                    this.currentAction = null;
                    this.placementSent = false;
                }
            }
        }
        if (event.getPacket() instanceof ServerboundUseItemOnPacket) {
            if (this.currentAction != null) {
                CrystalAuraAction action = this.currentAction.getAction();
                if (action == CrystalAuraAction.PLACING_OBSIDIAN || action == CrystalAuraAction.PLACING_CRYSTAL) {
                    this.placementSent = true;
                }
            }
        }
    }

    public void onRender3D(Render3DEvent event) {
        if (this.currentAction != null && this.currentAction.directionalPosition != null) {
            Color color = this.currentAction.getAction() == CrystalAuraAction.ATTACKING_CRYSTAL ? ATTACK_COLOR
                    : (this.currentAction.getAction() == CrystalAuraAction.PLACING_CRYSTAL ? PLACE_CRYSTAL_COLOR : OBSIDIAN_COLOR);
            CrystalAuraTargetSubModule.drawBlockHighlight(this.currentAction.directionalPosition.toBlockPos(), color);
        }

        LivingEntity activeTarget = this.getActiveTarget();
        if (this.showTarget.getValue() && activeTarget != null && mc.screen == null) {
            Color ringColor = this.currentAction != null && this.currentAction.getAction() == CrystalAuraAction.ATTACKING_CRYSTAL
                    ? new Color(this.attackColorSetting.getValue(), true)
                    : new Color(this.targetColor.getValue(), true);
            CrystalAuraTargetSubModule.drawBlockHighlight(activeTarget.blockPosition(), ringColor);
        }
    }
}
