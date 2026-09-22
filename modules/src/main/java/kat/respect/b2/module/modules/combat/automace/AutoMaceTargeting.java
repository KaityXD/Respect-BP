package kat.respect.b2.module.modules.combat.automace;

import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.AutoMace;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.util.CombatTargetUtil;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.TargetCache;
import kat.respect.b2.util.TargetSync;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class AutoMaceTargeting {

    private static final Minecraft mc = Minecraft.getInstance();

    private final AutoMace parent;

    public AutoMaceTargeting(AutoMace parent) {
        this.parent = parent;
    }

    public float[] applyGCDMouseFix(float currentYaw, float currentPitch, float targetYaw, float targetPitch) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;
        float finalYaw = currentYaw + Math.round((targetYaw - currentYaw) / gcd) * gcd;
        float finalPitch = currentPitch + Math.round((targetPitch - currentPitch) / gcd) * gcd;
        finalPitch = Math.max(-90.0F, Math.min(90.0F, finalPitch));
        return new float[]{finalYaw, finalPitch};
    }

    public float[] calculateAdvancedRotations(Player player, Entity entity) {
        if (player instanceof net.minecraft.client.player.LocalPlayer localPlayer && entity instanceof LivingEntity living) {
            return kat.respect.b2.module.modules.combat.HitFlick.calculateAim(localPlayer, living);
        }
        Vec3 eyes = player.getEyePosition();
        AABB box = entity.getBoundingBox();
        double x = Mth.clamp(eyes.x, box.minX, box.maxX);
        double y = Mth.clamp(eyes.y, box.minY, box.maxY);
        double z = Mth.clamp(eyes.z, box.minZ, box.maxZ);
        double diffX = x - eyes.x;
        double diffY = y - eyes.y;
        double diffZ = z - eyes.z;
        double horizontal = Math.sqrt(diffX * diffX + diffZ * diffZ);
        float yaw = (float) (Math.atan2(diffZ, diffX) * 180.0 / Math.PI) - 90.0f;
        float pitch = (float) -(Math.atan2(diffY, horizontal) * 180.0 / Math.PI);
        return new float[]{yaw, pitch};
    }

    public boolean isValidTarget(Entity entity) {
        return isValidTarget(entity, parent.getRange().getValue());
    }

    public boolean isAttackable(Entity entity) {
        return isAttackable(entity, parent.getRange().getValue());
    }

    public boolean isAttackable(Entity entity, double maxRange) {
        if (!isValidTarget(entity, maxRange)) return false;
        if (!(entity instanceof LivingEntity living)) return false;
        return !CombatTargetUtil.isObstructed(mc.player, living, parent.getObstruction().getValue(), maxRange);
    }

    public boolean isValidTarget(Entity entity, double maxRange) {
        if (entity == null || entity == mc.player || entity == mc.getCameraEntity()) return false;
        if (!(entity instanceof LivingEntity living) || !living.isAlive()) return false;
        if (mc.player.distanceTo(entity) > maxRange) return false;
        if (parent.getWebCheck().getValue() && CombatTargetUtil.inWeb(living)) return false;

        if (entity instanceof Player p) {
            if (!parent.getTargetPlayers().getValue()) return false;
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
            return true;
        } else {
            if (!parent.getTargetMobs().getValue()) return false;
            return true;
        }
    }

    public Entity findOptimalTarget() {
        if (parent.getSameTarget().getValue()) {
            Entity synced = TargetSync.get();
            if (isAttackable(synced, parent.getAimRange().getValue())) {
                TargetSync.set(synced);
                return synced;
            }
        }

        double bestMetric = Double.MAX_VALUE;
        Entity best = null;

        for (LivingEntity living : TargetCache.living()) {
            if (!isValidTarget(living, parent.getAimRange().getValue())) continue;
            if (!mc.player.hasLineOfSight(living)) continue;

            if (parent.getFov().getValue() < 360.0) {
                float[] rot = calculateAdvancedRotations(mc.player, living);
                float yawDiff = Math.abs(RotationHandler.getAngleDifference(rot[0], mc.player.getYRot()));
                float pitchDiff = Math.abs(rot[1] - mc.player.getXRot());
                if (Math.hypot(yawDiff, pitchDiff) > parent.getFov().getValue() / 2.0) continue;
            }

            double metricValue;
            switch (parent.getTargetPriority().getValue()) {
                case LOWEST_HP:
                    metricValue = living.getHealth();
                    break;
                case HIGHEST_HP:
                    metricValue = -living.getHealth();
                    break;
                case DISTANCE:
                default:
                    metricValue = mc.player.distanceToSqr(living);
                    break;
            }

            if (metricValue < bestMetric) {
                if (CombatTargetUtil.isObstructed(mc.player, living, parent.getObstruction().getValue(), parent.getAimRange().getValue())) {
                    continue;
                }
                bestMetric = metricValue;
                best = living;
            }
        }
        if (best != null) {
            TargetSync.set(best);
        }
        return best;
    }
}
