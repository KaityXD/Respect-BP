package kat.respect.b2.module.modules.combat;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * AutoDrain — drains water placed by opponents with an empty bucket.
 *
 * Listens to incoming block updates and detects newly placed water source
 * blocks placed by nearby players, ignoring generated world water (oceans,
 * rivers, lakes). Automatically rotates and collects the water with an empty
 * bucket (or fills it with a block / cobweb if no bucket).
 */
public class AutoDrain extends Module {

    private final NumberSetting range = new NumberSetting("Range", "Pickup reach in blocks (bucket raycast = 4.5 survival / 5.0 creative)", 4.5, 1.0, 5.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", "Targeting field of view limit in degrees (360 = anywhere)", 360.0, 5.0, 360.0, 5.0);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotation speed (same engine as KillAura; 10 = instant snap)", 10.0, 0.1, 10.0, 0.1);
    private final BooleanSetting thruWall = new BooleanSetting("Thru Wall", "Pick up water without line of sight (range-only check)", false);
    private final BooleanSetting enemyOnly = new BooleanSetting("Enemy Only", "Only target water placed near an enemy player (ignores natural/world water)", true);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", "Switch to an empty bucket in the hotbar", true);
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", "Restore the previous slot after picking up", true);
    private final BooleanSetting ignoreOwn = new BooleanSetting("Ignore Own", "Ignore water placed by yourself", true);
    private final NumberSetting cooldown = new NumberSetting("Cooldown", "Delay between pickups in ms", 300.0, 0.0, 2000.0, 25.0);
    private final BooleanSetting renderTarget = new BooleanSetting("Render Target", "Draw a marker on the water being drained", true);
    private final BooleanSetting fallback = new BooleanSetting("Fallback Place", "If no bucket, place a block on the water source (web on enemies inside it)", true);
    private final BooleanSetting webOnEnemies = new BooleanSetting("Web on Enemies", "Use cobweb instead of a block when an enemy is inside the water", true);
    private final EnumSetting<FallbackBlock> fallbackBlock = new EnumSetting<>("Fallback Block", "Block used to fill the water when no enemy is inside it", FallbackBlock.OAK_PLANKS);

    public enum FallbackBlock {
        OAK_PLANKS(Items.OAK_PLANKS),
        COBBLESTONE(Items.COBBLESTONE),
        OBSIDIAN(Items.OBSIDIAN),
        GLASS(Items.GLASS);

        private final Item item;

        FallbackBlock(Item item) {
            this.item = item;
        }

        public Item getItem() {
            return item;
        }
    }

    private static final Minecraft mc = Minecraft.getInstance();

    private static final long FRESH_WINDOW_MS = 3000L;
    private static final long IGNORE_OWN_WINDOW_MS = 1000L;

    /** Freshly placed water sources by players: pos -> placed timestamp. */
    private final Map<BlockPos, Long> knownWater = new HashMap<>();
    private final Map<BlockPos, Long> ignoredWater = new HashMap<>();

    private long ownWaterUntil = 0L;
    private long nextPickupAt = 0L;
    private long restoreAt = 0L;
    private int savedSlot = -1;
    private boolean switchSent = false;

    private BlockPos currentTarget = null;

    /** Ticks the current target has been aimed at (rotation must reach the server via a move packet first). */
    private int aimTicks = 0;

    public AutoDrain() {
        super("AutoDrain", "Neutralizes enemy defensive water flows via bucket retrieval or solid block replacement using packet-settled silent rotations that bypass GrimAC interact-order checks", Category.COMBAT);
        addSettings(range, fov, aimSpeed, thruWall, enemyOnly, autoSwitch, swapBack, ignoreOwn, cooldown, renderTarget, fallback, webOnEnemies, fallbackBlock);
    }

    @Override
    protected void onEnable() {
        knownWater.clear();
        ignoredWater.clear();
        ownWaterUntil = 0L;
        nextPickupAt = 0L;
        restoreAt = 0L;
        savedSlot = -1;
        switchSent = false;
        currentTarget = null;
    }

    @Override
    protected void onDisable() {
        if (savedSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(savedSlot);
        }
        savedSlot = -1;
        switchSent = false;
        restoreAt = 0L;
        currentTarget = null;
        RotationHandler.clearSilent();
    }

    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (!isEnabled() || !ignoreOwn.getValue() || mc.player == null) return;
        ItemStack stack = mc.player.getMainHandItem();
        if (stack.is(Items.WATER_BUCKET)) {
            ownWaterUntil = System.currentTimeMillis() + IGNORE_OWN_WINDOW_MS;
        }
    }

    /**
     * Listen to server block updates to detect newly placed water sources in real-time.
     * This avoids scanning chunk blocks, ensuring world-generated water is never targeted.
     */
    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || !event.isReceive() || mc.level == null || mc.player == null) return;
        Packet<?> packet = event.getPacket();
        if (packet instanceof ClientboundBlockUpdatePacket blockUpdate) {
            handleBlockUpdate(blockUpdate.getPos(), blockUpdate.getBlockState());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket sectionUpdate) {
            sectionUpdate.runUpdates(this::handleBlockUpdate);
        }
    }

    private void handleBlockUpdate(BlockPos pos, BlockState newState) {
        if (mc.level == null || mc.player == null) return;
        // Must be a water source or waterlogged block
        if (!newState.getFluidState().isSourceOfType(Fluids.WATER)) return;

        // If the world already had a water source here before this packet, it's not a fresh placement
        if (mc.level.getFluidState(pos).isSourceOfType(Fluids.WATER)) return;

        long now = System.currentTimeMillis();
        if (knownWater.containsKey(pos) || ignoredWater.containsKey(pos)) return;

        if (ignoreOwn.getValue() && now < ownWaterUntil) {
            ignoredWater.put(pos, now);
            return;
        }

        double maxDetectRange = range.getValue() + 5.0;
        if (mc.player.distanceToSqr(Vec3.atCenterOf(pos)) > maxDetectRange * maxDetectRange) return;

        if (enemyOnly.getValue() && !isPlacedByEnemy(pos)) {
            return;
        }

        knownWater.put(pos, now);
    }

    /**
     * Checks if the water block was placed within reach (~6.5 blocks) of an enemy player.
     */
    private boolean isPlacedByEnemy(BlockPos pos) {
        if (mc.level == null || mc.player == null) return false;
        Vec3 blockCenter = Vec3.atCenterOf(pos);
        Teams teams = ModuleManager.INSTANCE.getModule(Teams.class);

        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator()) continue;
            if (FriendManager.INSTANCE.isFriend(player.getGameProfile().name())) continue;
            if (teams != null && teams.isTeammate(player)) continue;
            if (AntiBot.isBot(player)) continue;

            // Opponent placement reach check (within ~6.5 blocks)
            if (player.distanceToSqr(blockCenter) <= 42.25) {
                return true;
            }
        }
        return false;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (!isEnabled() || event.getState() != MotionEvent.State.PRE) return;
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null) return;

        long now = System.currentTimeMillis();

        if (restoreAt != 0L && savedSlot != -1) {
            if (now >= restoreAt) {
                PacketUtils.setSelectedSlot(savedSlot);
                savedSlot = -1;
                switchSent = false;
                restoreAt = 0L;
            }
            return;
        }

        // Purge expired placements or blocks that are no longer water sources
        knownWater.entrySet().removeIf(e -> {
            BlockPos pos = e.getKey();
            if (!mc.level.getFluidState(pos).isSourceOfType(Fluids.WATER)) return true;
            return now - e.getValue() > FRESH_WINDOW_MS;
        });

        BlockPos target = findTarget(now);

        if (target == null) {
            currentTarget = null;
            aimTicks = 0;
            return;
        }

        // Decide the interaction first. With no bucket and nothing to fill the
        // water with there is nothing to do — don't even rotate toward it.
        Interaction interaction = resolveInteraction(target);
        if (interaction == null) {
            currentTarget = null;
            aimTicks = 0;
            return;
        }

        // Never rotate during the pickup cooldown — the camera should not sit on
        // the water between pickups.
        if (now < nextPickupAt) return;

        if (!target.equals(currentTarget)) {
            currentTarget = target;
            aimTicks = 0;
        }
        aimTicks++;

        // KillAura-style GCD-quantized silent rotation toward the interaction point
        float[] rotations = rotationsTo(interaction.aimPoint);
        float[] finalRotations = applyGCDMouseFix(player.getYRot(), player.getXRot(), rotations[0], rotations[1]);
        RotationHandler.setSilent(finalRotations[0], finalRotations[1], aimSpeed.getValue().floatValue());
        player.setYBodyRot(finalRotations[0]);

        // Click once the rotation has reached the server via a move packet
        // (aimTicks >= 2) and the silent rotation's ray actually hits the target
        // block. The raycast gate replaces a strict convergence check, so walking
        // around — which shifts the exact aim point by fractions of a block — can
        // no longer stall the drain forever.
        if (aimTicks < 2) return;
        if (!rayHitsBlock(interaction.hit.getBlockPos(), interaction.fluidClip)) return;

        Item item = interaction.item;
        boolean isBucket = interaction.isBucket;
        BlockHitResult hit = interaction.hit;

        // Same slot discipline as SafeAnchor: one slot packet per tick max.
        // Track whether a switch packet was actually sent so the swap-back
        // is only scheduled when one was, and never within the same tick.
        switchSent = false;
        int currentSlot = PacketUtils.getSelectedSlot();
        InteractionHand hand;
        if (autoSwitch.getValue()) {
            int slot = findItemSlot(item);
            if (slot != -1) {
                hand = InteractionHand.MAIN_HAND;
                if (slot != currentSlot) {
                    PacketUtils.setSelectedSlot(slot);
                    switchSent = true;
                }
                savedSlot = currentSlot;
            } else if (player.getOffhandItem().is(item)) {
                hand = InteractionHand.OFF_HAND;
                savedSlot = currentSlot;
            } else {
                return;
            }
        } else {
            hand = handWithItem(item);
            if (hand == null) return;
            savedSlot = currentSlot;
        }

        if (isBucket) {
            // Bucket pickup MUST go through ServerboundUseItemPacket — that is
            // the vanilla bucket path (BucketItem.use raycasts server-side from
            // the rotation in the packet). We pass the silent rotation so it
            // matches the rotation already sent via move packets (no Grim
            // BadPacketsJ mismatch), and because it is not a block-place
            // interaction it can never trigger liquid/air place flags.
            // Never useItemOn here: clicking the fluid source itself is what
            // anticheats flag as an invalid placement.
            PacketUtils.sendUseItem(hand, RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch());
            player.swing(hand);
        } else if (mc.gameMode != null && mc.gameMode.useItemOn(player, hand, hit).consumesAction()) {
            player.swing(hand);
        }
        knownWater.remove(target);
        currentTarget = null;
        aimTicks = 0;
        if (swapBack.getValue() && switchSent && savedSlot != -1) {
            restoreAt = System.currentTimeMillis() + 150L;
        } else {
            savedSlot = -1;
        }
        nextPickupAt = System.currentTimeMillis() + cooldown.getValue().longValue();
    }

    private BlockPos findTarget(long now) {
        if (mc.player == null || mc.level == null) return null;

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;

        for (Map.Entry<BlockPos, Long> entry : knownWater.entrySet()) {
            BlockPos pos = entry.getKey();
            long age = now - entry.getValue();
            if (age > FRESH_WINDOW_MS) continue;
            if (!mc.level.getFluidState(pos).isSourceOfType(Fluids.WATER)) continue;

            Vec3 center = Vec3.atCenterOf(pos);
            double dist = mc.player.distanceToSqr(center);
            double maxRangeSq = range.getValue() * range.getValue();
            if (dist > maxRangeSq) continue;

            if (fov.getValue() < 360.0) {
                float[] rotations = rotationsTo(center);
                float yawDiff = Math.abs(RotationHandler.getAngleDifference(rotations[0], mc.player.getYRot()));
                float pitchDiff = Math.abs(rotations[1] - mc.player.getXRot());
                if (Math.hypot(yawDiff, pitchDiff) > fov.getValue() / 2.0) continue;
            }

            if (!thruWall.getValue() && !hasSight(pos)) continue;

            if (dist < bestDist) {
                bestDist = dist;
                best = pos;
            }
        }

        return best;
    }

    private boolean hasSight(BlockPos pos) {
        if (mc.player == null || mc.level == null) return false;
        Vec3 eye = mc.player.getEyePosition();
        // Fluid.SOURCE_ONLY: the water source itself counts as the hit target,
        // otherwise the ray passes through water in open air and misses.
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eye, Vec3.atCenterOf(pos), ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, mc.player));
        return hit != null && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos);
    }

    // =====================================================================
    //  Item handling
    // =====================================================================

    /** Resolved interaction for a water source, or null when nothing usable. */
    private record Interaction(Item item, boolean isBucket, BlockHitResult hit,
                               ClipContext.Fluid fluidClip, Vec3 aimPoint) {
    }

    /**
     * Decide how to handle the water: bucket pickup, cobweb on enemies inside it,
     * or a solid block to destroy the source. Null when nothing usable — callers
     * must skip rotation entirely in that case.
     */
    private Interaction resolveInteraction(BlockPos target) {
        if (mc.level == null || mc.player == null) return null;

        if (findItemSlot(Items.BUCKET) != -1 || handWithItem(Items.BUCKET) != null) {
            return new Interaction(Items.BUCKET, true,
                    new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false),
                    ClipContext.Fluid.SOURCE_ONLY, Vec3.atCenterOf(target));
        }

        if (fallback.getValue()) {
            boolean enemyInWater = hasEnemyInWater(target);
            Item item;
            if (enemyInWater && webOnEnemies.getValue()
                    && (findItemSlot(Items.COBWEB) != -1 || handWithItem(Items.COBWEB) != null)) {
                item = Items.COBWEB;
            } else {
                item = fallbackBlock.getValue().getItem();
                if (findItemSlot(item) == -1 && handWithItem(item) == null) item = null;
            }
            if (item != null) {
                BlockHitResult hit = findPlacementHit(target);
                if (hit != null) {
                    return new Interaction(item, false, hit, ClipContext.Fluid.NONE, hit.getLocation());
                }
            }
        }
        return null;
    }

    /**
     * True when the current silent rotation's ray reaches the given block — the
     * client-side equivalent of the server's interaction raycast, used as the
     * click gate so walking offsets can't stall the drain.
     */
    private boolean rayHitsBlock(BlockPos pos, ClipContext.Fluid fluid) {
        if (mc.player == null || mc.level == null) return false;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 dir = lookDirection(RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch());
        Vec3 end = eye.add(dir.scale(range.getValue() + 1.0));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, fluid, mc.player));
        return hit != null && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos);
    }

    private Vec3 lookDirection(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cosPitch, -Math.sin(pitchRad), Math.cos(yawRad) * cosPitch);
    }

    private int findItemSlot(Item item) {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    private InteractionHand handWithItem(Item item) {
        if (mc.player == null) return null;
        if (mc.player.getMainHandItem().is(item)) {
            return InteractionHand.MAIN_HAND;
        }
        if (mc.player.getOffhandItem().is(item)) {
            return InteractionHand.OFF_HAND;
        }
        return null;
    }

    /** True when any enemy player's bounding box intersects the water block. */
    private boolean hasEnemyInWater(BlockPos pos) {
        if (mc.level == null || mc.player == null) return false;
        AABB box = new AABB(pos).inflate(0.25);
        for (Entity entity : mc.level.getEntities(mc.player, box,
                e -> e instanceof Player && e.isAlive() && e != mc.player)) {
            return true;
        }
        return false;
    }

    /**
     * Find a solid neighbor of the water block whose face points into it, so
     * a right-click places the block exactly on the water source (water is
     * replaceable). Null when nothing to click against.
     */
    private BlockHitResult findPlacementHit(BlockPos waterPos) {
        if (mc.level == null || mc.player == null) return null;
        Vec3 eye = mc.player.getEyePosition();
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = waterPos.relative(dir);
            BlockState state = mc.level.getBlockState(neighbor);
            if (state.isAir() || state.canBeReplaced()) continue;

            Direction face = dir.getOpposite();
            Vec3 faceCenter = Vec3.atCenterOf(neighbor).add(
                    face.getStepX() * 0.5,
                    face.getStepY() * 0.5,
                    face.getStepZ() * 0.5);
            if (eye.subtract(faceCenter).dot(new Vec3(face.getStepX(), face.getStepY(), face.getStepZ())) <= 0) continue;
            if (eye.distanceToSqr(faceCenter) > range.getValue() * range.getValue()) continue;

            return new BlockHitResult(faceCenter, face, neighbor, false);
        }
        return null;
    }

    // =====================================================================
    //  Rotation (KillAura engine math)
    // =====================================================================

    private float[] rotationsTo(Vec3 point) {
        Vec3 eyes = mc.player.getEyePosition();
        double dX = point.x - eyes.x;
        double dY = point.y - eyes.y;
        double dZ = point.z - eyes.z;
        double hyp = Math.sqrt(dX * dX + dZ * dZ);

        float yaw = (float) (Math.atan2(dZ, dX) * 180.0D / Math.PI) - 90.0F;
        float pitch = (float) -(Math.atan2(dY, hyp) * 180.0D / Math.PI);
        return new float[]{yaw, pitch};
    }

    private float[] applyGCDMouseFix(float currentYaw, float currentPitch, float targetYaw, float targetPitch) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;

        float finalYaw = currentYaw + Math.round((targetYaw - currentYaw) / gcd) * gcd;
        float finalPitch = currentPitch + Math.round((targetPitch - currentPitch) / gcd) * gcd;
        finalPitch = Math.max(-90.0F, Math.min(90.0F, finalPitch));

        return new float[]{finalYaw, finalPitch};
    }

    // =====================================================================
    //  Render
    // =====================================================================

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (!isEnabled() || !renderTarget.getValue() || currentTarget == null) return;
        if (mc.level == null || !mc.level.getFluidState(currentTarget).isSourceOfType(Fluids.WATER)) return;

        Vec3 cameraPos = mc.gameRenderer.getMainCamera().position();
        PoseStack.Pose pose = new PoseStack.Pose();
        var renderType = net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads();
        BufferBuilder builder = new BufferBuilder(new ByteBufferBuilder(256), renderType.mode(), renderType.format());

        double minX = currentTarget.getX() - cameraPos.x;
        double minY = currentTarget.getY() - cameraPos.y;
        double minZ = currentTarget.getZ() - cameraPos.z;
        double maxX = minX + 1.0;
        double maxY = minY + 1.0;
        double maxZ = minZ + 1.0;

        float r = 0.0F;
        float g = 1.0F;
        float b = 1.0F;
        float a = 0.35F;
        long pulse = (System.currentTimeMillis() % 1000L);
        float fade = 0.5F + 0.5F * (float) Math.sin(pulse / 1000.0 * Math.PI * 2.0);

        drawQuad(pose, builder, minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a * fade);
        drawQuad(pose, builder, minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, r, g, b, a * fade);
        drawQuad(pose, builder, maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, r, g, b, a * fade);
        drawQuad(pose, builder, maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, r, g, b, a * fade);
        drawQuad(pose, builder, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a * fade);
        drawQuad(pose, builder, minX, maxY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a * fade);

        renderType.draw(builder.buildOrThrow());
    }

    private void drawQuad(PoseStack.Pose pose, VertexConsumer consumer,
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
}
