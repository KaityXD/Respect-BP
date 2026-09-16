package kat.respect.b2.module.modules.combat.killaura;

import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.AntiBot;
import kat.respect.b2.module.modules.combat.KillAura;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.util.CombatTargetUtil;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.TargetCache;
import kat.respect.b2.util.TargetSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class AuraTargetFinder {

    private static final Minecraft mc = Minecraft.getInstance();

    private final KillAura parent;

    public AuraTargetFinder(KillAura parent) {
        this.parent = parent;
    }

    public boolean isValidTarget(LocalPlayer player, LivingEntity entity) {
        return isValidTarget(player, entity, parent.getRange().getValue());
    }

    public boolean isValidTarget(LocalPlayer player, LivingEntity entity, double maxRangeLimit) {
        if (entity == null || !entity.isAlive() || entity.getHealth() <= 0 || entity == player || entity == mc.getCameraEntity()) {
            return false;
        }

        if (AntiBot.isBot(entity)) {
            return false;
        }

        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) {
                return false;
            }
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) {
                return false;
            }
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) {
                return false;
            }
        }

        if (entity instanceof Villager && !parent.getTargetsMobs().getValue()) {
            return false;
        }

        if (!parent.getTargetsMobs().getValue() && !(entity instanceof Player)) {
            return false;
        }

        if (parent.getWebCheck().getValue() && CombatTargetUtil.inWeb(entity)) {
            return false;
        }

        double dist = player.distanceTo(entity);
        boolean canSee = player.hasLineOfSight(entity);
        double limit = canSee ? maxRangeLimit : parent.getWallRange().getValue();

        return dist <= limit;
    }

    public boolean isAttackable(LocalPlayer player, LivingEntity entity, double maxRangeLimit) {
        if (!isValidTarget(player, entity, maxRangeLimit)) return false;
        return !CombatTargetUtil.isObstructed(player, entity, parent.getObstruction().getValue(), maxRangeLimit);
    }

    public LivingEntity findOptimalTarget(LocalPlayer player, Level level) {
        kat.respect.b2.module.modules.combat.CrystalAura crystalAura = kat.respect.b2.module.ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.combat.CrystalAura.class);
        if (crystalAura != null && crystalAura.isEnabled()) {
            LivingEntity caTarget = crystalAura.getCurrentTarget();
            if (caTarget != null && isValidTarget(player, caTarget, parent.getLookRange().getValue())) {
                TargetSync.set(caTarget);
                return caTarget;
            }
        }

        if (parent.getSameTarget().getValue()) {
            Entity synced = TargetSync.get();
            if (synced instanceof LivingEntity living && isAttackable(player, living, parent.getRange().getValue())) {
                TargetSync.set(living);
                return living;
            }
        }

        double maxLookRange = parent.getLookRange().getValue();
        LivingEntity best = null;
        double bestValue = Double.MAX_VALUE;

        for (LivingEntity living : TargetCache.living()) {
            if (!isValidTarget(player, living, maxLookRange)) continue;

            double metricValue = 0;
            switch (parent.getTargetPriority().getValue()) {
                case LOWEST_HP:
                    metricValue = living.getHealth();
                    break;
                case HIGHEST_HP:
                    metricValue = -living.getHealth();
                    break;
                case DISTANCE:
                default:
                    metricValue = player.distanceTo(living);
                    break;
            }

            if (metricValue < bestValue) {
                if (CombatTargetUtil.isObstructed(player, living, parent.getObstruction().getValue(), maxLookRange)) {
                    continue;
                }
                bestValue = metricValue;
                best = living;
            }
        }

        if (best != null) {
            TargetSync.set(best);
        }

        return best;
    }

    public float[] applyGCDMouseFix(float currentYaw, float currentPitch, float targetYaw, float targetPitch) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;

        float finalYaw = currentYaw + Math.round((targetYaw - currentYaw) / gcd) * gcd;
        float finalPitch = currentPitch + Math.round((targetPitch - currentPitch) / gcd) * gcd;
        finalPitch = Math.max(-90.0F, Math.min(90.0F, finalPitch));

        return new float[]{finalYaw, finalPitch};
    }

    public float[] calculateAdvancedRotations(LocalPlayer player, LivingEntity entity) {
        AABB boundingBox = entity.getBoundingBox();
        Vec3 eyes = player.getEyePosition();

        Vec3 targetPoint = null;

        switch (parent.getTargetPointMode().getValue()) {
            case CENTER:
                targetPoint = new Vec3(
                        entity.getX(),
                        entity.getY() + (entity.getBbHeight() / 2.0D),
                        entity.getZ()
                );
                break;

            case NEAREST_VECTOR:
                float currentYaw = RotationHandler.isSilentActive()
                        ? RotationHandler.getSilentYaw()
                        : player.getYRot();
                float currentPitch = RotationHandler.isSilentActive()
                        ? RotationHandler.getSilentPitch()
                        : player.getXRot();

                float f = Mth.cos(-currentYaw * 0.017453292F - (float) Math.PI);
                float f1 = Mth.sin(-currentYaw * 0.017453292F - (float) Math.PI);
                float f2 = -Mth.cos(-currentPitch * 0.017453292F);
                float f3 = Mth.sin(-currentPitch * 0.017453292F);

                Vec3 lookVec = new Vec3(f1 * f2, f3, f * f2);

                double maxT = parent.getLookRange().getValue();
                double step = maxT / 15.0;
                double bestDistSq = Double.MAX_VALUE;

                for (int i = 0; i <= 15; i++) {
                    double t = i * step;
                    Vec3 rayPoint = eyes.add(lookVec.scale(t));

                    double clampedX = Math.max(boundingBox.minX, Math.min(rayPoint.x, boundingBox.maxX));
                    double clampedY = Math.max(boundingBox.minY, Math.min(rayPoint.y, boundingBox.maxY));
                    double clampedZ = Math.max(boundingBox.minZ, Math.min(rayPoint.z, boundingBox.maxZ));

                    Vec3 boxPoint = new Vec3(clampedX, clampedY, clampedZ);

                    double dSq = rayPoint.distanceToSqr(boxPoint);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        targetPoint = boxPoint;
                    }
                }
                break;

            case CLOSEST:
            default:
                double minX = Math.max(boundingBox.minX, Math.min(eyes.x, boundingBox.maxX));
                double minY = Math.max(boundingBox.minY, Math.min(eyes.y, boundingBox.maxY));
                double minZ = Math.max(boundingBox.minZ, Math.min(eyes.z, boundingBox.maxZ));

                targetPoint = new Vec3(minX, minY, minZ);
                break;
        }

        if (targetPoint == null || !player.hasLineOfSight(entity)) {
            targetPoint = new Vec3(
                    entity.getX(),
                    entity.getY() + (entity.getBbHeight() * 0.75D),
                    entity.getZ()
            );
        }

        double diffX = targetPoint.x - eyes.x;
        double diffY = targetPoint.y - eyes.y;
        double diffZ = targetPoint.z - eyes.z;
        double hypotenuse = Math.sqrt(diffX * diffX + diffZ * diffZ);

        float yaw = (float) (Math.atan2(diffZ, diffX) * 180.0D / Math.PI) - 90.0F;
        float pitch = (float) -(Math.atan2(diffY, hypotenuse) * 180.0D / Math.PI);

        return new float[]{yaw, pitch};
    }
}
