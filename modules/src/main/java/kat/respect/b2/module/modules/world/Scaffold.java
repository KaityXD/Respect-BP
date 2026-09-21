package kat.respect.b2.module.modules.world;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public class Scaffold extends Module {

    public enum Mode {
        BLATANT, LEGIT
    }

    public enum RotMode {
        SILENT, CAMERA
    }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Scaffolding mode: BLATANT = full speed bridging, LEGIT = eagle/ninja fastbridge", Mode.BLATANT);
    private final EnumSetting<RotMode> rotMode = new EnumSetting<>("Rotation Mode", "SILENT = packet rotations only, CAMERA = realistic client view rotation", RotMode.SILENT);
    private final NumberSetting rotSpeed = new NumberSetting("Rotation Speed", "Degrees per second while aiming (CAMERA mode)", 180.0, 30.0, 360.0, 5.0);
    private final BooleanSetting autoBlock = new BooleanSetting("Auto Block", "Automatically selects placeable blocks from hotbar", true);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restores original hotbar slot when disabled", true);
    private final BooleanSetting tower = new BooleanSetting("Tower", "Rapidly place blocks upwards while holding jump", true);
    private final NumberSetting towerSpeed = new NumberSetting("Tower Speed", "Vertical jump motion while towering", 0.42, 0.30, 0.60, 0.02);
    private final BooleanSetting safeWalk = new BooleanSetting("Safe Walk", "Prevents walking off the edge if no block is placed", true);
    private final BooleanSetting raytrace = new BooleanSetting("Raytrace", "Only place when crosshair intersects the target face (Vape bypass)", true);
    private final BooleanSetting pitchCheck = new BooleanSetting("Pitch Check", "Only activate when aiming downward towards bridging angles", false);
    private final NumberSetting minPitch = new NumberSetting("Min Pitch", "Minimum pitch required when Pitch Check is enabled", 45.0, 0.0, 90.0, 5.0);
    private final NumberSetting delay = new NumberSetting("Delay", "Ticks between block placements", 0.0, 0.0, 5.0, 1.0);
    private final NumberSetting sneakDelay = new NumberSetting("Sneak Delay", "Milliseconds to wait before un-sneaking at edge in Legit mode", 80.0, 0.0, 400.0, 10.0);
    private final BooleanSetting swing = new BooleanSetting("Swing", "Swing hand when placing blocks", true);

    private static final Minecraft mc = Minecraft.getInstance();

    private record PlacementTarget(BlockPos supportBlock, Direction placeFace, Vec3 aimPoint) {}

    private final AdaptiveRotationEngine rotationEngine = new AdaptiveRotationEngine();
    private final TimerUtil placeTimer = new TimerUtil();
    private final TimerUtil sneakTimer = new TimerUtil();
    private int originalSlot = -1;
    private boolean isSneaking = false;
    private PlacementTarget currentTarget = null;

    public Scaffold() {
        super("Scaffold", "Automatically places blocks under you while walking or bridging", Category.WORLD);

        rotMode.setVisibility(() -> mode.getValue() == Mode.BLATANT);
        rotSpeed.setVisibility(() -> mode.getValue() == Mode.BLATANT && rotMode.getValue() == RotMode.CAMERA);
        tower.setVisibility(() -> mode.getValue() == Mode.BLATANT);
        towerSpeed.setVisibility(() -> mode.getValue() == Mode.BLATANT && tower.getValue());
        raytrace.setVisibility(() -> mode.getValue() == Mode.BLATANT);
        minPitch.setVisibility(pitchCheck::getValue);
        sneakDelay.setVisibility(() -> mode.getValue() == Mode.LEGIT);

        addSettings(mode, rotMode, rotSpeed, autoBlock, swapBack, tower, towerSpeed,
                safeWalk, raytrace, pitchCheck, minPitch, delay, sneakDelay, swing);
    }

    @Override
    protected void onEnable() {
        originalSlot = -1;
        isSneaking = false;
        currentTarget = null;
        rotationEngine.reset();
        placeTimer.reset();
        sneakTimer.reset();
    }

    @Override
    protected void onDisable() {
        RotationHandler.clearSilent();
        rotationEngine.reset();
        releaseSneak();
        if (swapBack.getValue() && originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        originalSlot = -1;
        currentTarget = null;
        if (mc.options != null) {
            mc.options.keyUse.setDown(false);
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (!isEnabled() || mc.player == null || mc.level == null || mc.screen != null) {
            releaseSneak();
            return;
        }

        if (mode.getValue() == Mode.LEGIT) {
            handleLegitScaffold();
        } else {
            // Vape-style input claim: prevent user from placing blocks or using items the other way while bridging
            mc.options.keyUse.setDown(false);
            mc.options.keyUse.consumeClick();

            // SafeWalk fallback in blatant mode if over edge and cannot place
            if (safeWalk.getValue() && mc.player.onGround() && isOverEdge()) {
                if (currentTarget == null || !hasUsableBlocks()) {
                    mc.options.keyShift.setDown(true);
                    isSneaking = true;
                } else {
                    releaseSneak();
                }
            } else {
                releaseSneak();
            }
        }
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (!isEnabled() || mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null) {
            currentTarget = null;
            RotationHandler.clearSilent();
            return;
        }

        if (mode.getValue() == Mode.BLATANT) {
            handleBlatantScaffold();
        }
    }

    private void handleLegitScaffold() {
        if (pitchCheck.getValue() && mc.player.getXRot() < minPitch.getValue().floatValue()) {
            releaseSneak();
            return;
        }

        if (!hasUsableBlocks() && !isHoldingBlock()) {
            releaseSneak();
            return;
        }

        if (!isMovingBridgingDirection()) {
            releaseSneak();
            return;
        }

        if (isOverEdge()) {
            mc.options.keyShift.setDown(true);
            isSneaking = true;
            sneakTimer.reset();

            if (mc.options.keyUse.isDown()) {
                mc.options.keyUse.consumeClick();
                tryLegitPlace();
            }
        } else {
            if (isSneaking && sneakTimer.delay(sneakDelay.getValue().floatValue())) {
                releaseSneak();
            }
        }
    }

    private void tryLegitPlace() {
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            BlockState state = mc.level.getBlockState(pos);
            if (!state.isAir() && !state.canBeReplaced() && !isBlacklistedBlock(state.getBlock())) {
                ensureBlockSelected();
                if (placeTimer.delay(delay.getValue().floatValue() * 50f)) {
                    if (PacketUtils.placeBlock(hit)) {
                        placeTimer.reset();
                        if (swing.getValue()) mc.player.swing(InteractionHand.MAIN_HAND);
                    }
                }
            }
        }
    }

    private void handleBlatantScaffold() {
        if (pitchCheck.getValue() && mc.player.getXRot() < minPitch.getValue().floatValue()) {
            RotationHandler.clearSilent();
            currentTarget = null;
            return;
        }

        if (!ensureBlockSelected()) {
            RotationHandler.clearSilent();
            currentTarget = null;
            return;
        }

        currentTarget = findPlacementTarget();
        if (currentTarget == null) {
            RotationHandler.clearSilent();
            return;
        }

        aimTowards(currentTarget.aimPoint());

        BlockHitResult hit = rayTracePlacement(currentTarget.supportBlock(), currentTarget.placeFace());
        if (hit == null && !raytrace.getValue()) {
            hit = new BlockHitResult(currentTarget.aimPoint(), currentTarget.placeFace(), currentTarget.supportBlock(), false);
        }

        if (hit != null) {
            if (placeTimer.delay(delay.getValue().floatValue() * 50f)) {
                if (PacketUtils.placeBlock(hit)) {
                    placeTimer.reset();
                    if (swing.getValue()) {
                        mc.player.swing(InteractionHand.MAIN_HAND);
                    }
                }
            }
        }
    }

    private PlacementTarget findPlacementTarget() {
        if (mc.player == null || mc.level == null) return null;

        // Towering when jump is held
        if (tower.getValue() && mode.getValue() == Mode.BLATANT && mc.options.keyJump.isDown() && !mc.player.horizontalCollision) {
            BlockPos currentFeet = BlockPos.containing(mc.player.getX(), mc.player.getY() - 0.2, mc.player.getZ());
            if (isPassable(currentFeet)) {
                BlockPos below = currentFeet.below();
                if (mc.level.getBlockState(below).isFaceSturdy(mc.level, below, Direction.UP)) {
                    if (mc.player.onGround()) {
                        mc.player.setDeltaMovement(mc.player.getDeltaMovement().x, towerSpeed.getValue(), mc.player.getDeltaMovement().z);
                    }
                    Vec3 aim = computeAimPoint(below, Direction.UP);
                    return new PlacementTarget(below, Direction.UP, aim);
                }
            }
        }

        double py = mc.player.getY() - 0.5;
        BlockPos feetPos = BlockPos.containing(mc.player.getX(), py, mc.player.getZ());

        // 1. Direct feet check if over edge
        if (isPassable(feetPos)) {
            PlacementTarget target = findSupportForBlock(feetPos);
            if (target != null) return target;
        }

        // 2. Ahead in movement direction
        Direction moveDir = getMovementDirection();
        if (moveDir != null) {
            BlockPos aheadPos = feetPos.relative(moveDir);
            if (isPassable(aheadPos)) {
                double dist = getDistanceToEdge(moveDir);
                if (dist < 0.75) {
                    PlacementTarget target = findSupportForBlock(aheadPos);
                    if (target != null) return target;
                }
            }
        }

        // 3. Fallback to any nearby open horizontal edge
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = feetPos.relative(dir);
            if (isPassable(neighbor) && getDistanceToEdge(dir) < 0.5) {
                PlacementTarget target = findSupportForBlock(neighbor);
                if (target != null) return target;
            }
        }

        return null;
    }

    private PlacementTarget findSupportForBlock(BlockPos placePos) {
        if (mc.level == null) return null;

        Direction moveDir = getMovementDirection();
        List<Direction> checkOrder = new ArrayList<>();

        if (moveDir != null) {
            checkOrder.add(moveDir.getOpposite());
        }
        checkOrder.add(Direction.DOWN);
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            if (!checkOrder.contains(dir)) checkOrder.add(dir);
        }
        if (!checkOrder.contains(Direction.UP)) checkOrder.add(Direction.UP);

        for (Direction dir : checkOrder) {
            BlockPos support = placePos.relative(dir);
            Direction face = dir.getOpposite();
            BlockState state = mc.level.getBlockState(support);
            if (!state.isAir() && !state.canBeReplaced() && state.isFaceSturdy(mc.level, support, face)) {
                Vec3 aim = computeAimPoint(support, face);
                return new PlacementTarget(support, face, aim);
            }
        }
        return null;
    }

    private Vec3 computeAimPoint(BlockPos pos, Direction face) {
        Vec3 center = Vec3.atCenterOf(pos);
        if (face == null) return center;

        double x = center.x + face.getStepX() * 0.5;
        double y = center.y + face.getStepY() * 0.5;
        double z = center.z + face.getStepZ() * 0.5;

        // Vape sub-voxel placement offsets
        if (face.getAxis().isHorizontal()) {
            y -= 0.15;
            x -= face.getStepX() * 0.05;
            z -= face.getStepZ() * 0.05;
        }
        return new Vec3(x, y, z);
    }

    private double getDistanceToEdge(Direction dir) {
        if (mc.player == null) return 1.0;
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        int bx = Mth.floor(px);
        int bz = Mth.floor(pz);

        return switch (dir) {
            case NORTH -> pz - bz;
            case SOUTH -> (bz + 1.0) - pz;
            case WEST -> px - bx;
            case EAST -> (bx + 1.0) - px;
            default -> 1.0;
        };
    }

    private Direction getMovementDirection() {
        if (mc.player == null) return null;

        Vec3 motion = mc.player.getDeltaMovement();
        double mx = motion.x;
        double mz = motion.z;

        if (Math.abs(mx) > 0.04 || Math.abs(mz) > 0.04) {
            if (Math.abs(mx) > Math.abs(mz)) {
                return mx > 0 ? Direction.EAST : Direction.WEST;
            } else {
                return mz > 0 ? Direction.SOUTH : Direction.NORTH;
            }
        }

        if (mc.player.input != null) {
            float forward = 0;
            float strafe = 0;
            if (mc.options.keyUp.isDown()) forward += 1;
            if (mc.options.keyDown.isDown()) forward -= 1;
            if (mc.options.keyLeft.isDown()) strafe += 1;
            if (mc.options.keyRight.isDown()) strafe -= 1;

            if (forward != 0 || strafe != 0) {
                float angle = mc.player.getYRot();
                if (forward < 0) angle += 180f;
                else if (forward == 0) {
                    if (strafe > 0) angle -= 90f;
                    else if (strafe < 0) angle += 90f;
                }
                return getDirectionFromYaw(angle);
            }
        }

        return getDirectionFromYaw(mc.player.getYRot() + 180f);
    }

    private Direction getDirectionFromYaw(float yaw) {
        float normalized = (yaw % 360f + 360f) % 360f;
        if (normalized >= 45f && normalized < 135f) {
            return Direction.WEST;
        } else if (normalized >= 135f && normalized < 225f) {
            return Direction.NORTH;
        } else if (normalized >= 225f && normalized < 315f) {
            return Direction.EAST;
        } else {
            return Direction.SOUTH;
        }
    }

    private boolean isMovingBridgingDirection() {
        if (mc.player == null || mc.player.input == null) return false;
        if (mc.player.input.keyPresses != null && mc.player.input.keyPresses.backward()) return true;
        if (mc.player.input.getMoveVector() != null && mc.player.input.getMoveVector().y < 0) return true;
        return mc.options.keyDown.isDown() || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown();
    }

    private boolean isOverEdge() {
        if (mc.player == null || mc.level == null) return false;

        Vec3 move = mc.player.getDeltaMovement();
        double edgeDist = 0.2;
        double offsetX = move.x != 0 ? Math.signum(move.x) * edgeDist : 0;
        double offsetZ = move.z != 0 ? Math.signum(move.z) * edgeDist : 0;

        double y = mc.player.getY() - 0.5;
        BlockPos currentFeet = BlockPos.containing(mc.player.getX(), y, mc.player.getZ());
        BlockPos edgeFeet = BlockPos.containing(mc.player.getX() + offsetX, y, mc.player.getZ() + offsetZ);

        return isPassable(currentFeet) || isPassable(edgeFeet);
    }

    private boolean isPassable(BlockPos pos) {
        if (mc.level == null) return true;
        BlockState state = mc.level.getBlockState(pos);
        return state.isAir() || state.canBeReplaced() || state.getCollisionShape(mc.level, pos).isEmpty();
    }

    private void releaseSneak() {
        if (isSneaking) {
            if (!isUserPhysicallySneaking() && mc.options != null) {
                mc.options.keyShift.setDown(false);
            }
            isSneaking = false;
        }
    }

    private boolean isUserPhysicallySneaking() {
        if (mc.options == null) return false;
        InputConstants.Key key = KeyUtils.keyOf(mc.options.keyShift);
        return key != null && KeyUtils.isKeyPressed(key.getValue());
    }

    private boolean ensureBlockSelected() {
        if (mc.player == null) return false;
        ItemStack held = mc.player.getMainHandItem();
        if (isUsableBlock(held)) return true;

        if (!autoBlock.getValue()) return false;

        int slot = findBlockHotbarSlot();
        if (slot == -1) return false;

        if (originalSlot == -1) {
            originalSlot = PacketUtils.getSelectedSlot();
        }
        PacketUtils.setSelectedSlot(slot);
        return true;
    }

    private boolean hasUsableBlocks() {
        if (mc.player == null) return false;
        if (isUsableBlock(mc.player.getMainHandItem())) return true;
        return findBlockHotbarSlot() != -1;
    }

    private boolean isHoldingBlock() {
        if (mc.player == null) return false;
        return isUsableBlock(mc.player.getMainHandItem()) || isUsableBlock(mc.player.getOffhandItem());
    }

    private int findBlockHotbarSlot() {
        if (mc.player == null) return -1;
        int bestSlot = -1;
        int maxCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (isUsableBlock(stack)) {
                if (stack.getCount() > maxCount) {
                    maxCount = stack.getCount();
                    bestSlot = i;
                }
            }
        }
        return bestSlot;
    }

    private BlockHitResult rayTracePlacement(BlockPos targetPos, Direction expectedFace) {
        if (mc.player == null || mc.level == null || targetPos == null) return null;

        Vec3 eyes = mc.player.getEyePosition();
        Vec3 lookVec;
        if (rotMode.getValue() == RotMode.SILENT && RotationHandler.isSilentActive()) {
            float yaw = RotationHandler.getSilentYaw();
            float pitch = RotationHandler.getSilentPitch();
            float f = -Mth.cos(-pitch * Mth.DEG_TO_RAD);
            float f1 = Mth.sin(-pitch * Mth.DEG_TO_RAD);
            float f2 = -Mth.sin(-yaw * Mth.DEG_TO_RAD);
            float f3 = Mth.cos(-yaw * Mth.DEG_TO_RAD);
            lookVec = new Vec3(f2 * f, f1, f3 * f);
        } else {
            lookVec = mc.player.getLookAngle();
        }

        double reach = mc.player.blockInteractionRange() + 0.5;
        Vec3 end = eyes.add(lookVec.scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        if (hit.getType() != HitResult.Type.BLOCK) return null;
        if (!hit.getBlockPos().equals(targetPos)) return null;
        if (expectedFace != null && hit.getDirection() != expectedFace) return null;

        return hit;
    }

    private void aimTowards(Vec3 point) {
        if (point == null || mc.player == null) return;
        if (rotMode.getValue() == RotMode.SILENT) {
            float[] rots = rotationsTo(point);
            RotationHandler.setSilent(rots[0], rots[1], 20.0f, RotationHandler.PRIORITY_HIGHEST);
            return;
        }

        float engineSpeed = Mth.clamp((float) (rotSpeed.getValue() / 36.0 * 9.5), 0.1f, 9.5f);
        rotationEngine
                .setSpeed(engineSpeed)
                .setTolerance(1.0f)
                .setClampStepToRemaining(true)
                .setScaleAxesProportionally(true)
                .setAccelerationMode(AdaptiveRotationEngine.AccelerationMode.CUBIC)
                .setJitterEnabled(false);
        rotationEngine.setWorldTarget(point.x, point.y, point.z);

        int iterations = Math.max(10, Math.round(rotSpeed.getValue().floatValue() * 6.0f));
        rotationEngine.update(iterations);

        mc.player.setYRot(rotationEngine.getCurrentYaw());
        mc.player.yRotO = rotationEngine.getPreviousYaw();
        mc.player.setXRot(rotationEngine.getCurrentPitch());
        mc.player.xRotO = rotationEngine.getPreviousPitch();
    }

    private float[] rotationsTo(Vec3 point) {
        Vec3 eyes = mc.player.getEyePosition();
        double dx = point.x - eyes.x;
        double dy = point.y - eyes.y;
        double dz = point.z - eyes.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        float pitch = (float) -(Math.atan2(dy, dist) * 180.0 / Math.PI);
        return new float[]{Mth.wrapDegrees(yaw), Mth.clamp(pitch, -90.0f, 90.0f)};
    }

    public static boolean isBlacklistedBlock(Block block) {
        if (block == null) return true;
        if (block instanceof FallingBlock) return true;
        if (block instanceof ChestBlock
                || block instanceof EnderChestBlock
                || block instanceof BarrelBlock
                || block instanceof ShulkerBoxBlock
                || block instanceof CraftingTableBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof AnvilBlock
                || block instanceof HopperBlock
                || block instanceof DispenserBlock
                || block instanceof DropperBlock
                || block instanceof EnchantingTableBlock
                || block instanceof BrewingStandBlock
                || block instanceof BeaconBlock
                || block instanceof LoomBlock
                || block instanceof CartographyTableBlock
                || block instanceof GrindstoneBlock
                || block instanceof StonecutterBlock
                || block instanceof SmithingTableBlock
                || block instanceof LecternBlock
                || block instanceof DoorBlock
                || block instanceof TrapDoorBlock
                || block instanceof FenceGateBlock
                || block instanceof LeverBlock
                || block instanceof ButtonBlock
                || block instanceof NoteBlock
                || block instanceof RepeaterBlock
                || block instanceof ComparatorBlock
                || block instanceof DaylightDetectorBlock
                || block instanceof BedBlock
                || block instanceof RespawnAnchorBlock
                || block instanceof BellBlock
                || block instanceof JukeboxBlock
                || block instanceof CakeBlock
                || block instanceof TntBlock) {
            return true;
        }
        if (block instanceof TorchBlock
                || block instanceof LanternBlock
                || block instanceof LadderBlock
                || block instanceof WebBlock
                || block instanceof CarpetBlock
                || block instanceof FlowerBlock
                || block instanceof SaplingBlock
                || block instanceof MushroomBlock
                || block instanceof BaseRailBlock
                || block instanceof PressurePlateBlock) {
            return true;
        }
        return false;
    }

    public static boolean isUsableBlock(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (!(stack.getItem() instanceof BlockItem blockItem)) return false;
        Block block = blockItem.getBlock();
        if (isBlacklistedBlock(block)) return false;
        return block.defaultBlockState().isSolid();
    }
}
