package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * Built-in combat fail-safes shared by all modules.
 *
 * Manual input always wins: while the player is mining, eating/drinking or
 * otherwise busy, modules must back off and let the player's own packets
 * through. Rotation checks guard the two places anticheats flag the hardest:
 *
 *  - rotation break: attacking an entity your sent rotation is not looking at
 *  - rotation place: clicking a block face your sent rotation cannot reach
 *    ("player rotation did not match the block place")
 *
 * The "active rotation" is the silent rotation when one is held (that is what
 * the server last saw via rewritten move packets), otherwise the player's
 * real rotation.
 */
public final class CombatFailsafe {

    private static final Minecraft mc = Minecraft.getInstance();

    /** Default max deviation (degrees) before a place is considered unsafe. */
    public static final double PLACE_ANGLE_TOLERANCE = 35.0;
    /** Default max deviation (degrees) before a break/attack is considered unsafe. */
    public static final double BREAK_ANGLE_TOLERANCE = 20.0;

    private CombatFailsafe() {}

    /** Left mouse button held (attack input) regardless of focus. */
    public static boolean isAttackHeld() {
        return mc.options != null
                && (mc.options.keyAttack.isDown()
                || PacketUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_LEFT));
    }

    /**
     * Player is manually mining: attack held with the crosshair on a
     * breakable block within reach. This is also true on the very first
     * click of a mine, before {@code MultiPlayerGameMode.isDestroying()}
     * turns true, and for insta-mine blocks where it never stays true.
     */
    public static boolean isManualMining() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return false;
        if (!isAttackHeld()) return false;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return false;
        BlockState state = mc.level.getBlockState(hit.getBlockPos());
        if (state.isAir()) return false;
        if (mc.player.getEyePosition().distanceTo(hit.getLocation()) > 5.0) return false;
        return state.getDestroySpeed(mc.level, hit.getBlockPos()) > 0.0F;
    }

    /** True while the client is destroying a block or the player is manually mining. */
    public static boolean isMining() {
        return (mc.gameMode != null && mc.gameMode.isDestroying()) || isManualMining();
    }

    /**
     * True while the player is actively using an item AND the use is genuine
     * manual input (the use key is physically held) — e.g. eating, drinking,
     * blocking. Module-initiated uses (AutoMace equipping the chestplate to
     * swap off the elytra, a firework rocket, ...) intentionally do NOT count:
     * armor use keeps {@code isUsingItem()} true for a full second, which would
     * stall the entire combat flow after every equip. Same-tick packet
     * collisions with module uses are handled by the tick-based
     * {@code PacketUtils.useItemThisTick()} instead.
     */
    public static boolean isUsingItem() {
        if (mc.player == null || !mc.player.isUsingItem()) return false;
        return mc.options != null && mc.options.keyUse.isDown();
    }

    /** Yaw/pitch required to look from the player's eyes at the given point. */
    public static float[] rotationTo(Vec3 point) {
        if (mc.player == null || point == null) return new float[]{0f, 0f};
        Vec3 eye = mc.player.getEyePosition();
        Vec3 difference = point.subtract(eye);
        double horizontal = Math.sqrt(difference.x * difference.x + difference.z * difference.z);
        float yaw = (float) Math.toDegrees(Math.atan2(difference.z, difference.x)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Math.atan2(difference.y, horizontal));
        return new float[]{yaw, pitch};
    }

    /** Returns true if a silent rotation is actively held or being tracked. */
    public static boolean isSilentActiveOrHeld() {
        return RotationHandler.isSilentHeld() || RotationHandler.isSilentActive() || ServerRotationHandler.isHasSilentRotation();
    }

    /** The rotation the server currently believes the player has. */
    public static float[] activeRotation() {
        if (RotationHandler.isSilentHeld() || RotationHandler.isSilentActive()) {
            return new float[]{RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch()};
        }
        if (ServerRotationHandler.isHasSilentRotation()) {
            return new float[]{ServerRotationHandler.getServerYaw(), ServerRotationHandler.getServerPitch()};
        }
        if (mc.player != null) {
            return new float[]{mc.player.getYRot(), mc.player.getXRot()};
        }
        return new float[]{0f, 0f};
    }

    /** Converts yaw and pitch (in Minecraft degrees) into a 3D unit look vector. */
    public static Vec3 getLookVector(float yaw, float pitch) {
        float yawRad = (float) Math.toRadians(yaw);
        float pitchRad = (float) Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cosPitch, -Math.sin(pitchRad), Math.cos(yawRad) * cosPitch);
    }

    /** Calculates the true 3D angle (in degrees) between a rotation (yaw/pitch) and a target 3D world point from player eye. */
    public static double angleTo(float yaw, float pitch, Vec3 point) {
        if (mc.player == null || point == null) return 180.0;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 toPoint = point.subtract(eye);
        double distSq = toPoint.lengthSqr();
        if (distSq < 1e-6) return 0.0;

        Vec3 look = getLookVector(yaw, pitch);
        Vec3 dir = toPoint.scale(1.0 / Math.sqrt(distSq));
        double dot = net.minecraft.util.Mth.clamp(look.dot(dir), -1.0, 1.0);
        return Math.toDegrees(Math.acos(dot));
    }

    /**
     * Calculates the minimum 3D angular deviation (in degrees) between a rotation
     * (yaw/pitch) and any point on the target entity's bounding box.
     * Returns 0.0 if the look ray directly intersects the hitbox.
     */
    public static double angleToEntity(float yaw, float pitch, Entity target) {
        if (mc.player == null || target == null) return 180.0;
        Vec3 eye = mc.player.getEyePosition();
        net.minecraft.world.phys.AABB bb = target.getBoundingBox();

        // 1. Ray-box intersection: if look ray directly intersects the expanded hitbox, deviation is 0.0
        Vec3 look = getLookVector(yaw, pitch);
        Vec3 reachEnd = eye.add(look.scale(10.0));
        java.util.Optional<Vec3> clip = bb.inflate(0.1).clip(eye, reachEnd);
        if (clip.isPresent()) {
            return 0.0;
        }

        // 2. Sample multiple critical points on the hitbox (center, top/head, bottom)
        Vec3 center = bb.getCenter();
        double bestAngle = angleTo(yaw, pitch, center);
        bestAngle = Math.min(bestAngle, angleTo(yaw, pitch, new Vec3(center.x, bb.maxY, center.z)));
        bestAngle = Math.min(bestAngle, angleTo(yaw, pitch, new Vec3(center.x, bb.minY, center.z)));

        // 3. Closest point on AABB to eye position
        Vec3 closestToEye = new Vec3(
                net.minecraft.util.Mth.clamp(eye.x, bb.minX, bb.maxX),
                net.minecraft.util.Mth.clamp(eye.y, bb.minY, bb.maxY),
                net.minecraft.util.Mth.clamp(eye.z, bb.minZ, bb.maxZ)
        );
        bestAngle = Math.min(bestAngle, angleTo(yaw, pitch, closestToEye));

        // 4. Closest point on AABB to the projected look ray
        double distToCenter = eye.distanceTo(center);
        Vec3 rayPoint = eye.add(look.scale(distToCenter));
        Vec3 closestToRay = new Vec3(
                net.minecraft.util.Mth.clamp(rayPoint.x, bb.minX, bb.maxX),
                net.minecraft.util.Mth.clamp(rayPoint.y, bb.minY, bb.maxY),
                net.minecraft.util.Mth.clamp(rayPoint.z, bb.minZ, bb.maxZ)
        );
        bestAngle = Math.min(bestAngle, angleTo(yaw, pitch, closestToRay));

        return bestAngle;
    }

    /**
     * True when the active rotation does not point at the entity (deviation to
     * the hitbox exceeds {@code maxAngleDeg}). While this is true the
     * attack packet would not match the server-side rotation — skip the hit
     * and let manual input fall through until the aim converges.
     *
     * Only meaningful while a silent rotation is held: that is when the server
     * saw a rotation that differs from where the action points. Without a held
     * silent rotation the server sees the player's real rotation and the
     * packet carries the same real rotation, so a mismatch is impossible —
     * modules that do not drive rotation (Crystal, Anchor, ...) must never be
     * gated by this check.
     */
    public static boolean rotationBreakMismatch(Entity target, double maxAngleDeg) {
        if (mc.player == null || target == null) return true;
        if (!isSilentActiveOrHeld()) return false;
        float[] active = activeRotation();
        return angleToEntity(active[0], active[1], target) > maxAngleDeg;
    }

    public static boolean rotationBreakMismatch(Entity target) {
        return rotationBreakMismatch(target, BREAK_ANGLE_TOLERANCE);
    }

    /**
     * True when the active rotation does not point at the placement point
     * (deviation exceeds {@code maxAngleDeg}). Placing while looking
     * elsewhere is exactly what "player rotation did not match the block
     * place" flags — skip the place until the aim converges.
     *
     * Like {@link #rotationBreakMismatch(Entity)}, this only applies while a
     * silent rotation is held — non-rotation modules (Crystal, Anchor, ...)
     * are never gated.
     */
    public static boolean rotationPlaceMismatch(BlockHitResult hit, double maxAngleDeg) {
        if (mc.player == null || hit == null) return true;
        if (!isSilentActiveOrHeld()) return false;
        float[] active = activeRotation();
        return angleTo(active[0], active[1], hit.getLocation()) > maxAngleDeg;
    }

    public static boolean rotationPlaceMismatch(BlockHitResult hit) {
        return rotationPlaceMismatch(hit, PLACE_ANGLE_TOLERANCE);
    }
}
