package kat.respect.b2.module.modules.combat.crystalaura;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.modules.combat.CrystalAura;
import kat.respect.b2.module.setting.BooleanSetting;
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
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

public class CrystalAuraTargetSubModule {
    private static final Minecraft mc = Minecraft.getInstance();

    private static final Color DEFAULT_COLOR = new Color(255, 0, 0, 40);
    private static final Color SAFE_COLOR = new Color(0, 255, 255, 40);
    private static final Color PLACING_COLOR = new Color(0, 0, 255, 40);

    private final CrystalAura parent;
    private final RotationManager rotationManager = RotationManager.INSTANCE;
    private final RotationControlClaim rotationClaim = RotationManager.INSTANCE.rotationControlClaim;

    // Settings
    public final NumberSetting aimSpeed = new NumberSetting("Aim speed", "Aim rotation speed", 4.5, 1.0, 10.0, 0.1);
    public final BooleanSetting antiSuicide = new BooleanSetting("Anti suicide", "Prevents breaking if it will result in fatal damage", true);
    public final NumberSetting maxSelfDamage = new NumberSetting("Max self damage", "Maximum self damage allowed", 19.0, 0.0, 20.0, 1.0);
    public final RangeSetting delay = new RangeSetting("Delay", 0.0, 500.0, 0.0, 100.0, 1.0);
    public final ModeSetting optimizationMode = new ModeSetting("Optimization", "Controls crystal optimization behavior", "None", "None", "Rapid fire", "Predict");
    public final BooleanSetting placeObsidian = new BooleanSetting("Place obsidian", "Automatically places obsidian from hotbar when hovering a valid placement surface", false);
    public final BooleanSetting showTargetBlock = new BooleanSetting("Show target block", "Renders a highlight on the target obsidian block", true);

    // State
    private CrystalAuraActionState state = CrystalAuraActionState.IDLE;
    private AdaptiveRotationController rotationController;
    private BlockPos targetObsidian;
    private Entity trackedCrystal;
    private int crystalSlot = -1;
    private int obsidianSlot = -1;
    private int savedSlot = -1;
    private BlockPos obsidianSupport;
    private Direction obsidianFacing;
    private boolean obsidianPlaced;
    private int pendingRemoveEntityId = -1;
    private long lastActionTime = 0L;
    private long stateTime = 0L;

    public CrystalAuraTargetSubModule(CrystalAura parent) {
        this.parent = parent;
    }

    public void onEnable() {
        this.resetState();
    }

    public void onDisable() {
        this.releaseRotation();
        this.resetState();
    }

    public String getDetailedSuffix() {
        return "Manual";
    }

    public boolean isActivelyWorking() {
        return this.state != CrystalAuraActionState.IDLE && this.targetObsidian != null;
    }

    public BlockPos getTargetObsidian() {
        return this.targetObsidian;
    }

    public void resetState() {
        this.state = CrystalAuraActionState.IDLE;
        this.targetObsidian = null;
        this.trackedCrystal = null;
        this.crystalSlot = -1;
        this.savedSlot = -1;
        this.pendingRemoveEntityId = -1;
        this.resetObsidianState();
        this.lastActionTime = System.currentTimeMillis();
        this.stateTime = System.currentTimeMillis();
        RotationHandler.clearSilent();
    }

    private void resetObsidianState() {
        this.obsidianSlot = -1;
        this.obsidianSupport = null;
        this.obsidianFacing = null;
        this.obsidianPlaced = false;
    }

    private void setState(CrystalAuraActionState newState, String reason) {
        if (this.state == newState) {
            return;
        }
        this.state = newState;
        this.stateTime = System.currentTimeMillis();
        if (newState == CrystalAuraActionState.IDLE) {
            this.targetObsidian = null;
            this.trackedCrystal = null;
            this.crystalSlot = -1;
            this.releaseRotation();
        }
    }

    private void clearTracking(String reason) {
        this.releaseRotation();
        this.resetState();
    }

    private boolean isRightButtonDown() {
        return PacketUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT) || mc.options.keyUse.isDown();
    }

    private boolean isHoldingCrystal(LocalPlayer player) {
        return player != null && this.parent.isEndCrystal(player.getMainHandItem());
    }

    private boolean isValidBaseBlock(Level level, BlockPos pos) {
        return pos != null && this.parent.isCrystalBaseBlock(level.getBlockState(pos));
    }

    private boolean canPlaceCrystalAbove(Level level, BlockPos baseBlock) {
        if (baseBlock == null || level == null) return false;
        BlockPos above = baseBlock.above();
        BlockPos secondAbove = baseBlock.above(2);
        BlockState s1 = level.getBlockState(above);
        BlockState s2 = level.getBlockState(secondAbove);
        if (!s1.isAir() || !s2.isAir()) {
            return false;
        }
        AABB placementBox = new AABB(baseBlock.getX(), baseBlock.getY() + 1, baseBlock.getZ(),
                baseBlock.getX() + 1.0, baseBlock.getY() + 3.0, baseBlock.getZ() + 1.0);
        List<Entity> entities = level.getEntities((Entity) null, placementBox, e -> e.isAlive() || e instanceof EndCrystal);
        return entities.isEmpty();
    }

    private Entity findCrystalAbove(Level level, BlockPos baseBlock) {
        if (baseBlock == null || level == null) return null;
        AABB searchBox = new AABB(baseBlock.getX(), baseBlock.getY() + 1, baseBlock.getZ(),
                baseBlock.getX() + 1.0, baseBlock.getY() + 3.0, baseBlock.getZ() + 1.0);
        List<Entity> crystals = level.getEntities((Entity) null, searchBox, e -> e instanceof EndCrystal);
        return crystals.isEmpty() ? null : crystals.get(0);
    }

    private boolean hasCrystalPlacementSpace(Level level, BlockPos placementTarget) {
        if (placementTarget == null || level == null) return false;
        BlockState targetState = level.getBlockState(placementTarget);
        BlockState aboveState = level.getBlockState(placementTarget.above());
        BlockState secondAboveState = level.getBlockState(placementTarget.above(2));
        return (targetState.isAir() || targetState.canBeReplaced())
                && (aboveState.isAir() || aboveState.canBeReplaced())
                && (secondAboveState.isAir() || secondAboveState.canBeReplaced());
    }

    private HitResult rayTraceScreenCenter(LocalPlayer player, Level level) {
        Camera camera = mc.gameRenderer.getMainCamera();
        float yaw = camera.yRot();
        float pitch = camera.xRot();
        Vec3 eyePosition = player.getEyePosition();
        float yawCosine = (float) Math.cos(-yaw * (Math.PI / 180.0) - Math.PI);
        float yawSine = (float) Math.sin(-yaw * (Math.PI / 180.0) - Math.PI);
        float pitchCosine = (float) -Math.cos(-pitch * (Math.PI / 180.0));
        float pitchSine = (float) Math.sin(-pitch * (Math.PI / 180.0));
        float directionX = yawSine * pitchCosine;
        float directionY = pitchSine;
        float directionZ = yawCosine * pitchCosine;
        double reach = 5.0;
        Vec3 endPosition = eyePosition.add((double) directionX * reach, (double) directionY * reach, (double) directionZ * reach);
        return level.clip(new ClipContext(eyePosition, endPosition, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
    }

    private boolean acquireHoveredTarget(LocalPlayer player, Level level, HitResult crosshairHit) {
        if (crosshairHit == null || crosshairHit.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        BlockHitResult blockHit = (BlockHitResult) crosshairHit;
        BlockPos hoveredPosition = blockHit.getBlockPos();
        if (this.isValidBaseBlock(level, hoveredPosition)) {
            this.crystalSlot = player.getInventory().getSelectedSlot();
            Entity crystal = this.findCrystalAbove(level, hoveredPosition);
            this.targetObsidian = hoveredPosition;
            if (crystal != null) {
                this.trackedCrystal = crystal;
                this.setState(CrystalAuraActionState.BREAKING_CRYSTAL, "found crystal above hovered obsidian");
            } else if (this.canPlaceCrystalAbove(level, hoveredPosition)) {
                this.setState(CrystalAuraActionState.PLACING_CRYSTAL, "hovered obsidian valid for crystal placement");
            } else {
                this.targetObsidian = null;
                return false;
            }
            return true;
        }
        if (!this.placeObsidian.getValue()) {
            return false;
        }
        int availableObsidianSlot = this.parent.findObsidianSlot(player);
        if (availableObsidianSlot == -1) {
            return false;
        }
        if (level.getBlockState(hoveredPosition).isAir() || level.getBlockState(hoveredPosition).canBeReplaced()) {
            return false;
        }
        Direction facing = blockHit.getDirection();
        BlockPos placementTarget = hoveredPosition.relative(facing);
        if (!this.hasCrystalPlacementSpace(level, placementTarget)) {
            return false;
        }
        this.crystalSlot = player.getInventory().getSelectedSlot();
        this.obsidianSlot = availableObsidianSlot;
        this.obsidianSupport = hoveredPosition;
        this.obsidianFacing = facing;
        this.obsidianPlaced = false;
        this.targetObsidian = placementTarget;
        this.setState(CrystalAuraActionState.PLACING_OBSIDIAN, "placing obsidian on hovered surface");
        return true;
    }

    private void switchHoveredTarget(LocalPlayer player, Level level, HitResult crosshairHit) {
        if (this.state == CrystalAuraActionState.IDLE || !this.placeObsidian.getValue()
                || crosshairHit == null || crosshairHit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        BlockHitResult blockHit = (BlockHitResult) crosshairHit;
        BlockPos hoveredPosition = blockHit.getBlockPos();
        boolean hoveringTarget = this.targetObsidian != null && hoveredPosition.equals(this.targetObsidian);
        boolean hoveringSupport = this.state == CrystalAuraActionState.PLACING_OBSIDIAN && this.obsidianSupport != null
                && hoveredPosition.equals(this.obsidianSupport);
        if (hoveringTarget || hoveringSupport) {
            return;
        }
        int currentCrystalSlot = this.crystalSlot;
        if (this.isValidBaseBlock(level, hoveredPosition)) {
            Entity crystal = this.findCrystalAbove(level, hoveredPosition);
            if (crystal == null && !this.canPlaceCrystalAbove(level, hoveredPosition)) {
                return;
            }
            this.releaseRotation();
            this.resetObsidianState();
            this.trackedCrystal = crystal;
            this.crystalSlot = currentCrystalSlot;
            this.targetObsidian = hoveredPosition;
            this.setState(crystal != null ? CrystalAuraActionState.BREAKING_CRYSTAL : CrystalAuraActionState.PLACING_CRYSTAL,
                    crystal != null ? "switched to new obsidian target (crystal found)" : "switched to new obsidian target");
            return;
        }
        int availableObsidianSlot = this.parent.findObsidianSlot(player);
        if (level.getBlockState(hoveredPosition).canBeReplaced() || availableObsidianSlot == -1) {
            return;
        }
        Direction facing = blockHit.getDirection();
        BlockPos placementTarget = hoveredPosition.relative(facing);
        if (!this.hasCrystalPlacementSpace(level, placementTarget)) {
            return;
        }
        this.releaseRotation();
        this.resetObsidianState();
        this.trackedCrystal = null;
        this.crystalSlot = currentCrystalSlot;
        this.obsidianSlot = availableObsidianSlot;
        this.obsidianSupport = hoveredPosition;
        this.obsidianFacing = facing;
        this.obsidianPlaced = false;
        this.targetObsidian = placementTarget;
        this.setState(CrystalAuraActionState.PLACING_OBSIDIAN, "switched to new obsidian placement target");
    }

    public void onMotion(MotionEvent event) {
        if (event.getState() == MotionEvent.State.PRE) {
            this.onMotionPre(event);
        } else if (event.getState() == MotionEvent.State.POST) {
            this.onMotionPost(event);
        }
    }

    public void onTick(TickEvent event) {
        // Handled via onMotion PRE/POST for accurate silent rotation and packet sync
    }

    public void onPostTick(TickEvent event) {
        // Handled via onMotionPost
    }

    public void onMotionPre(MotionEvent event) {
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.screen != null) {
            this.clearTracking("world/player/screen invalid");
            return;
        }
        if (!this.isRightButtonDown()) {
            if (this.state != CrystalAuraActionState.IDLE || this.targetObsidian != null || this.trackedCrystal != null) {
                this.clearTracking("right click released");
            }
            return;
        }
        if (!this.isHoldingCrystal(player) && this.state != CrystalAuraActionState.PLACING_OBSIDIAN) {
            if (this.state != CrystalAuraActionState.IDLE || this.targetObsidian != null || this.trackedCrystal != null) {
                this.clearTracking("not holding crystal");
            }
            return;
        }
        HitResult crosshairHit = this.rayTraceScreenCenter(player, level);
        if (this.state == CrystalAuraActionState.IDLE && !this.acquireHoveredTarget(player, level, crosshairHit)) {
            return;
        }
        if (this.targetObsidian != null && this.state != CrystalAuraActionState.PLACING_OBSIDIAN) {
            BlockState targetState = level.getBlockState(this.targetObsidian);
            if (!this.parent.isCrystalBaseBlock(targetState)) {
                this.clearTracking("target obsidian no longer valid base block");
                return;
            }
        }
        this.switchHoveredTarget(player, level, crosshairHit);
        if (this.state != CrystalAuraActionState.PLACING_OBSIDIAN && !this.isHoldingCrystal(player)) {
            this.clearTracking("lost held crystal");
            return;
        }
        if (this.state != CrystalAuraActionState.PLACING_OBSIDIAN) {
            this.crystalSlot = player.getInventory().getSelectedSlot();
        }

        if (this.state != CrystalAuraActionState.IDLE && this.targetObsidian != null) {
            Vec3 eyePosition = player.getEyePosition();
            if (this.state == CrystalAuraActionState.BREAKING_CRYSTAL && this.trackedCrystal != null && this.trackedCrystal.isAlive()) {
                Vec3 crystalCenter = this.trackedCrystal.getBoundingBox().getCenter();
                this.aimAt(eyePosition, crystalCenter);
            } else if (this.state == CrystalAuraActionState.BREAKING_CRYSTAL) {
                Vec3 expectedCrystalPosition = Vec3.atCenterOf(this.targetObsidian).add(0.0, 1.0, 0.0);
                this.aimAt(eyePosition, expectedCrystalPosition);
            } else if (this.state == CrystalAuraActionState.PLACING_CRYSTAL) {
                float curYaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot();
                float curPitch = RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot();
                Vec3 hitPoint = ClutchPlacementPathUtils.findBestPlacementHitPoint(
                        player, level, eyePosition, this.targetObsidian, Direction.UP, curYaw, curPitch);
                if (hitPoint == null) {
                    hitPoint = Vec3.atCenterOf(this.targetObsidian).add(0.0, 0.5, 0.0);
                }
                this.aimAt(eyePosition, hitPoint);
            } else if (this.state == CrystalAuraActionState.PLACING_OBSIDIAN && this.obsidianSupport != null && this.obsidianFacing != null) {
                float curYaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot();
                float curPitch = RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot();
                Vec3 hitPoint = ClutchPlacementPathUtils.findBestPlacementHitPoint(
                        player, level, eyePosition, this.obsidianSupport, this.obsidianFacing, curYaw, curPitch);
                if (hitPoint == null) {
                    hitPoint = Vec3.atCenterOf(this.obsidianSupport).add(
                            this.obsidianFacing.getStepX() * 0.5,
                            this.obsidianFacing.getStepY() * 0.5,
                            this.obsidianFacing.getStepZ() * 0.5);
                }
                this.aimAt(eyePosition, hitPoint);
            }
        }

        switch (this.state) {
            case BREAKING_CRYSTAL -> this.handleBreakingCrystal(player, level);
            case PLACING_CRYSTAL -> this.handlePlacingCrystal(player, level);
            case PLACING_OBSIDIAN -> this.handlePlacingObsidian(player, level);
        }
    }

    public void onMotionPost(MotionEvent event) {
        Level level = mc.level;
        if (this.pendingRemoveEntityId != -1 && level != null) {
            Entity pending = level.getEntity(this.pendingRemoveEntityId);
            if (pending != null) {
                pending.remove(Entity.RemovalReason.KILLED);
            }
            this.pendingRemoveEntityId = -1;
        }
    }

    private void aimAt(Vec3 eyePosition, Vec3 targetPosition) {
        if (!this.rotationClaim.isOwnedBy(this.parent) && !this.rotationClaim.acquire(this.parent, true)) {
            return;
        }
        LocalPlayer player = mc.player;
        float refYaw = player != null ? player.getYRot() : 0.0f;
        RotationAngles targetRotation = RotationVectorMath.calculateRotation(eyePosition, targetPosition, refYaw, false);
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
        net.minecraft.world.phys.EntityHitResult entityHit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
                player, eyePosition, endPosition, searchBox, e -> e instanceof EndCrystal && e.isAlive(), reach * reach);

        if (entityHit != null) {
            if (blockHit == null || blockHit.getType() == HitResult.Type.MISS
                    || eyePosition.distanceToSqr(entityHit.getLocation()) < eyePosition.distanceToSqr(blockHit.getLocation())) {
                return entityHit;
            }
        }
        return blockHit;
    }

    private void handlePlacingObsidian(LocalPlayer player, Level level) {
        if (this.obsidianSupport == null || this.obsidianFacing == null) {
            this.clearTracking("obsidian placement data lost");
            return;
        }
        if (this.obsidianSlot == -1 || !this.parent.isObsidian(player.getInventory().getItem(this.obsidianSlot))) {
            this.obsidianSlot = this.parent.findObsidianSlot(player);
            if (this.obsidianSlot == -1) {
                this.clearTracking("lost obsidian from hotbar");
                return;
            }
        }
        BlockState currentBlock = level.getBlockState(this.targetObsidian);
        if (!currentBlock.isAir() && !currentBlock.canBeReplaced()) {
            if (this.parent.isCrystalBaseBlock(currentBlock)) {
                this.obsidianSupport = null;
                this.obsidianFacing = null;
                this.obsidianPlaced = false;
                if (this.crystalSlot != -1) {
                    player.getInventory().setSelectedSlot(this.crystalSlot);
                }
                this.setState(CrystalAuraActionState.PLACING_CRYSTAL, "obsidian placed successfully");
            } else {
                this.clearTracking("unexpected block at obsidian placement position");
            }
            return;
        }
        if (!this.rotationClaim.isOwnedBy(this.parent) && !this.rotationClaim.acquire(this.parent, true)) {
            return;
        }
        mc.options.keyUse.setDown(false);
        if (player.getInventory().getSelectedSlot() != this.obsidianSlot) {
            if (this.savedSlot == -1) {
                this.savedSlot = player.getInventory().getSelectedSlot();
            }
            player.getInventory().setSelectedSlot(this.obsidianSlot);
        }
        HitResult crosshairHit = this.rayTraceCrosshair(player, level);
        if (crosshairHit instanceof BlockHitResult blockHit) {
            if (blockHit.getBlockPos().equals(this.obsidianSupport) && blockHit.getDirection() == this.obsidianFacing) {
                mc.options.keyAttack.setDown(false);
                KeyUtils.simulateClick(mc.options.keyUse);
                PacketUtils.placeBlock(blockHit);
                this.obsidianPlaced = true;
            }
        }
    }

    private void handlePlacingCrystal(LocalPlayer player, Level level) {
        if (!this.canPlaceCrystalAbove(level, this.targetObsidian)) {
            this.clearTracking("target obsidian no longer has valid crystal placement space");
            return;
        }
        long requiredDelay = (long) this.delay.getRandomValue();
        if (System.currentTimeMillis() - this.lastActionTime < requiredDelay) {
            mc.options.keyUse.setDown(false);
            return;
        }
        Entity existingCrystal = this.findCrystalAbove(level, this.targetObsidian);
        if (existingCrystal != null) {
            this.trackedCrystal = existingCrystal;
            this.setState(CrystalAuraActionState.BREAKING_CRYSTAL, "crystal already exists while placing");
            return;
        }
        if (!this.rotationClaim.isOwnedBy(this.parent) && !this.rotationClaim.acquire(this.parent, true)) {
            return;
        }
        if (player.getInventory().getSelectedSlot() != this.crystalSlot) {
            if (this.savedSlot == -1) {
                this.savedSlot = player.getInventory().getSelectedSlot();
            }
            player.getInventory().setSelectedSlot(this.crystalSlot);
        }
        HitResult crosshairHit = this.rayTraceCrosshair(player, level);
        if (crosshairHit != null && crosshairHit.getType() == HitResult.Type.ENTITY) {
            Entity hitEntity = ((net.minecraft.world.phys.EntityHitResult) crosshairHit).getEntity();
            if (hitEntity instanceof EndCrystal) {
                this.trackedCrystal = hitEntity;
                this.setState(CrystalAuraActionState.BREAKING_CRYSTAL, "spoofed mouse-over hit crystal while placing");
                return;
            }
        }
        if (crosshairHit instanceof BlockHitResult blockHit) {
            if (blockHit.getBlockPos().equals(this.targetObsidian)) {
                mc.options.keyAttack.setDown(false);
                KeyUtils.simulateClick(mc.options.keyUse);
                PacketUtils.placeBlock(blockHit);
                this.setState(CrystalAuraActionState.BREAKING_CRYSTAL, "placement click sent, waiting for crystal");
            }
        }
    }

    private void handleBreakingCrystal(LocalPlayer player, Level level) {
        if (this.trackedCrystal == null || !this.trackedCrystal.isAlive()) {
            this.trackedCrystal = null;
            Entity crystal = this.findCrystalAbove(level, this.targetObsidian);
            if (crystal != null) {
                this.trackedCrystal = crystal;
            } else {
                this.setState(CrystalAuraActionState.PLACING_CRYSTAL, "crystal missing above obsidian");
                this.lastActionTime = System.currentTimeMillis();
                return;
            }
        }
        Vec3 crystalPosition = this.trackedCrystal.position();
        if (!this.parent.isSelfDamageSafe(crystalPosition, ExplosionType.CRYSTAL, player, level,
                this.antiSuicide.getValue(), this.maxSelfDamage.getValue())) {
            this.clearTracking("unsafe self damage while breaking crystal");
            return;
        }
        if (!this.rotationClaim.isOwnedBy(this.parent) && !this.rotationClaim.acquire(this.parent, true)) {
            return;
        }
        mc.options.keyUse.setDown(false);
        HitResult crosshairHit = this.rayTraceCrosshair(player, level);
        if (crosshairHit instanceof net.minecraft.world.phys.EntityHitResult ehr
                && ehr.getEntity() instanceof EndCrystal crystal) {
            mc.options.keyAttack.setDown(false);
            if (this.optimizationMode.isMode("Rapid fire")) {
                KeyUtils.simulateClick(mc.options.keyUse);
            }
            KeyUtils.simulateClick(mc.options.keyAttack);
            PacketUtils.attackEntity(crystal);
        }
    }

    public void onPacketSend(PacketEvent event) {
        if (!event.isSend() || event.isCancelled()) return;
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return;

        if (event.getPacket() instanceof ServerboundInteractPacket packet) {
            if (this.state == CrystalAuraActionState.BREAKING_CRYSTAL && this.trackedCrystal != null) {
                if (this.optimizationMode.isMode("Predict")) {
                    this.pendingRemoveEntityId = this.trackedCrystal.getId();
                }
                this.trackedCrystal = null;
                this.setState(CrystalAuraActionState.PLACING_CRYSTAL, "attack packet sent");
                this.lastActionTime = System.currentTimeMillis();
            }
        }
    }

    public void onRender3D(Render3DEvent event) {
        if (!this.showTargetBlock.getValue()) return;
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || this.state == CrystalAuraActionState.IDLE
                || this.targetObsidian == null || !this.isRightButtonDown()) {
            return;
        }

        Color renderColor = this.computeRenderColor(player, level);
        drawBlockHighlight(this.targetObsidian, renderColor);
    }

    private Color computeRenderColor(LocalPlayer player, Level level) {
        if (this.targetObsidian == null) {
            return DEFAULT_COLOR;
        }
        if (this.state == CrystalAuraActionState.PLACING_OBSIDIAN) {
            return PLACING_COLOR;
        }
        if (!this.isHoldingCrystal(player)) {
            return DEFAULT_COLOR;
        }
        BlockState blockState = level.getBlockState(this.targetObsidian);
        if (!this.parent.isCrystalBaseBlock(blockState)) {
            return DEFAULT_COLOR;
        }
        if (this.state == CrystalAuraActionState.PLACING_CRYSTAL && !this.canPlaceCrystalAbove(level, this.targetObsidian)) {
            return DEFAULT_COLOR;
        }
        Vec3 explosionPosition = this.state == CrystalAuraActionState.BREAKING_CRYSTAL && this.trackedCrystal != null && this.trackedCrystal.isAlive()
                ? this.trackedCrystal.position()
                : Vec3.atCenterOf(this.targetObsidian).add(0.0, 0.5, 0.0);
        if (!this.parent.isSelfDamageSafe(explosionPosition, ExplosionType.CRYSTAL, player, level,
                this.antiSuicide.getValue(), this.maxSelfDamage.getValue())) {
            return DEFAULT_COLOR;
        }
        return SAFE_COLOR;
    }

    public static void drawBlockHighlight(BlockPos pos, Color color) {
        if (pos == null || color == null) return;
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().position();
        PoseStack.Pose pose = new PoseStack.Pose();
        var renderType = RenderTypes.debugQuads();
        BufferBuilder builder = new BufferBuilder(new ByteBufferBuilder(256), renderType.mode(), renderType.format());

        double minX = pos.getX() - cameraPos.x;
        double minY = pos.getY() - cameraPos.y;
        double minZ = pos.getZ() - cameraPos.z;
        double maxX = minX + 1.0;
        double maxY = minY + 1.0;
        double maxZ = minZ + 1.0;

        float r = color.getRed() / 255.0f;
        float g = color.getGreen() / 255.0f;
        float b = color.getBlue() / 255.0f;
        float a = color.getAlpha() / 255.0f;

        drawQuad(pose, builder, minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);
        drawQuad(pose, builder, minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, r, g, b, a);
        drawQuad(pose, builder, maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, r, g, b, a);
        drawQuad(pose, builder, maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, r, g, b, a);
        drawQuad(pose, builder, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a);
        drawQuad(pose, builder, minX, maxY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);

        renderType.draw(builder.buildOrThrow());
    }

    private static void drawQuad(PoseStack.Pose pose, VertexConsumer consumer,
                                 double x1, double y1, double z1,
                                 double x2, double y2, double z2,
                                 double x3, double y3, double z3,
                                 double x4, double y4, double z4,
                                 float r, float g, float b, float a) {
        consumer.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) x3, (float) y3, (float) z3).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) x4, (float) y4, (float) z4).setColor(r, g, b, a);
    }

    private void releaseRotation() {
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
        if (this.savedSlot != -1) {
            LocalPlayer player = mc.player;
            if (player != null) {
                player.getInventory().setSelectedSlot(this.savedSlot);
            }
            this.savedSlot = -1;
        }
    }
}
