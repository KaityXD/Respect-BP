package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.AntiBot;
import kat.respect.b2.module.modules.combat.KillAura;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.MovementUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * TargetStrafe — port of LiquidBounce's ModuleTargetStrafe (Motion mode).
 * While a target is locked (KillAura's target, or the nearest enemy), the player's
 * horizontal motion is redirected along the orbit tangent around the target, circling
 * it at the configured range. Left/right keys steer the orbit direction and a wall
 * collision flips it. The next orbit point is validated against collisions so the
 * strafe does not push the player into a wall.
 */
public final class TargetStrafe extends Module {

    private final NumberSetting range = new NumberSetting("Range", 2.95, 0.0, 8.0, 0.05);
    private final NumberSetting followRange = new NumberSetting("Follow Range", 4.0, 0.0, 10.0, 0.5);
    private final BooleanSetting controlDirection = new BooleanSetting("Control Direction", true);
    private final BooleanSetting requireKillAura = new BooleanSetting("Require KillAura", true);
    private final BooleanSetting checkCollision = new BooleanSetting("Collision Check", true);

    private static final Minecraft mc = Minecraft.getInstance();

    private int direction = 1;

    public TargetStrafe() {
        super("TargetStrafe", "Orbits around combat targets via dynamic tangential movement vectors and collision avoidance to exploit opponent blind spots while preserving movement packet validity", Category.MOVEMENT);
        addSettings(range, followRange, controlDirection, requireKillAura, checkCollision);
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) return;
        if (!MovementUtil.isMoving(mc.player)) return;
        if (mc.player.isPassenger() || mc.player.isFallFlying()) return;

        LivingEntity target = resolveTarget();
        if (target == null || target.isRemoved() || !target.isAlive()) return;

        Vec3 playerPos = mc.player.position();
        Vec3 targetPos = target.position();
        double distance = Math.sqrt(
                (targetPos.x - playerPos.x) * (targetPos.x - playerPos.x)
                        + (targetPos.z - playerPos.z) * (targetPos.z - playerPos.z));
        if (distance > followRange.getValue()) return;

        if (mc.player.horizontalCollision) {
            direction = -direction;
        }

        if (controlDirection.getValue() && mc.player.input != null) {
            if (mc.player.input.keyPresses.left()) {
                direction = -1;
            } else if (mc.player.input.keyPresses.right()) {
                direction = 1;
            }
        }

        double speed = MovementUtil.horizontalSpeed(mc.player);
        float strafeYaw = (float) Math.toDegrees(Math.atan2(targetPos.z - playerPos.z, targetPos.x - playerPos.x));

        // Encirclement: close the gap to the orbit radius while circling.
        float rangeF = range.getValueFloat();
        double encirclement = Math.max(-speed, distance - rangeF);
        double yaw = Math.toRadians(strafeYaw - 90.0);
        double encX = -Math.sin(yaw) * encirclement;
        double encZ = Math.cos(yaw) * encirclement;
        double strafeX = -Math.sin(Math.toRadians(strafeYaw)) * speed * direction;
        double strafeZ = Math.cos(Math.toRadians(strafeYaw)) * speed * direction;

        Vec3 strafeVec = new Vec3(encX + strafeX, 0.0, encZ + strafeZ);
        if (checkCollision.getValue() && !isPointSafe(playerPos.add(strafeVec))) {
            direction = -direction;
            return;
        }

        float moveYaw = (float) Math.toDegrees(Math.atan2(-strafeVec.x, strafeVec.z));
        mc.player.setDeltaMovement(MovementUtil.withStrafe(
                mc.player.getDeltaMovement(), speed, 1.0, moveYaw
        ));
    }

    private LivingEntity resolveTarget() {
        if (!requireKillAura.getValue() || !isModuleEnabled()) {
            return findNearestEnemy();
        }
        LivingEntity killAuraTarget = KillAura.target;
        return killAuraTarget != null && killAuraTarget.isAlive() ? killAuraTarget : findNearestEnemy();
    }

    private boolean isModuleEnabled() {
        Module killAura = ModuleManager.INSTANCE.getModule(KillAura.class);
        return killAura != null && killAura.isEnabled();
    }

    private LivingEntity findNearestEnemy() {
        if (mc.level == null) return null;
        LivingEntity nearest = null;
        double bestSq = followRange.getValue() * followRange.getValue();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(living)) continue;
            double distSq = mc.player.distanceToSqr(entity);
            if (distSq <= bestSq) {
                bestSq = distSq;
                nearest = living;
            }
        }
        return nearest;
    }

    /** The orbit point must not collide with the world around the player. */
    private boolean isPointSafe(Vec3 point) {
        AABB box = mc.player.getDimensions(mc.player.getPose()).makeBoundingBox(point)
                .inflate(0.1, 0.0, 0.1);
        return mc.level.noCollision(mc.player, box);
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (entity == null || entity == mc.player || !entity.isAlive()) return false;
        if (AntiBot.isBot(entity)) return false;
        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }
}
