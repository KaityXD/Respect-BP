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
        return kat.respect.b2.module.modules.combat.HitFlick.calculateAim(player, entity);
    }
}
