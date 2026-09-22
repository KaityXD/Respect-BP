package kat.respect.b2.module.modules.combat.automace;

import kat.respect.b2.event.events.KineticHitEvent;
import kat.respect.b2.module.modules.combat.AutoMace;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;

public class SpearDtapHandler {

    private static final Minecraft mc = Minecraft.getInstance();
    private static final long DTAP_SELF_FEEDBACK_GUARD_MS = 300L;

    private final AutoMace parent;
    private final ShieldBreakHandler shieldBreakHandler;
    private final AutoMaceTargeting targeting;

    private boolean dtapArmed = false;
    private int dtapOriginalSlot = -1;
    private int dtapSwapBackTick = 0;
    private long dtapNoArmUntil = 0L;

    public SpearDtapHandler(AutoMace parent, ShieldBreakHandler shieldBreakHandler, AutoMaceTargeting targeting) {
        this.parent = parent;
        this.shieldBreakHandler = shieldBreakHandler;
        this.targeting = targeting;
    }

    public void onMotionPre() {
        if (dtapSwapBackTick > 0) {
            dtapSwapBackTick--;
            if (dtapSwapBackTick == 0 && dtapOriginalSlot != -1) {
                PacketUtils.setSelectedSlot(dtapOriginalSlot);
                dtapOriginalSlot = -1;
            }
        }

        if (dtapArmed) {
            dtapArmed = false;
            executeDtapMace();
        }
    }

    public void onKineticHit(KineticHitEvent event) {
        if (!parent.getSpearDtap().getValue()) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (dtapArmed || dtapSwapBackTick > 0) return;

        if (!parent.getRocketDiveHandler().isIdle() || parent.isMaceHit() || shieldBreakHandler.getSlamState() != 0) return;

        if (System.currentTimeMillis() < dtapNoArmUntil) return;
        boolean holdsSpear = mc.player.getMainHandItem().is(ItemTags.SPEARS)
                || mc.player.getOffhandItem().is(ItemTags.SPEARS);
        if (!holdsSpear) return;

        dtapOriginalSlot = PacketUtils.getSelectedSlot();
        dtapArmed = true;
    }

    private void executeDtapMace() {
        if (mc.player == null || mc.level == null || mc.gameMode == null || dtapOriginalSlot == -1) {
            dtapOriginalSlot = -1;
            return;
        }
        int maceSlot = findDtapMaceSlot();
        if (maceSlot == -1) return;
        Entity target = findDtapTarget();
        if (target == null) return;

        if (target instanceof net.minecraft.world.entity.LivingEntity living) {
            float[] aim = kat.respect.b2.module.modules.combat.HitFlick.calculateAim(mc.player, living);
            if (parent.getMode().getValue() == AutoMace.Mode.SILENT) {
                kat.respect.b2.util.RotationHandler.setSilent(aim[0], aim[1], 10.0f, kat.respect.b2.util.RotationHandler.PRIORITY_HIGHEST);
            } else {
                float gcd = 0.05f;
                if (mc.options != null && mc.options.sensitivity() != null) {
                    float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
                    gcd = sens * sens * sens * 1.2F;
                    if (gcd < 0.001f) gcd = 0.001f;
                }
                float finalYaw = mc.player.getYRot() + Math.round((aim[0] - mc.player.getYRot()) / gcd) * gcd;
                float finalPitch = mc.player.getXRot() + Math.round((aim[1] - mc.player.getXRot()) / gcd) * gcd;
                finalPitch = net.minecraft.util.Mth.clamp(finalPitch, -90.0F, 90.0F);
                mc.player.setYRot(finalYaw);
                mc.player.setXRot(finalPitch);
                mc.player.yRotO = finalYaw;
                mc.player.xRotO = finalPitch;
            }
        }

        PacketUtils.setSelectedSlot(maceSlot);
        parent.executeAttack(target);
        dtapNoArmUntil = System.currentTimeMillis() + DTAP_SELF_FEEDBACK_GUARD_MS;
        dtapSwapBackTick = 1;
    }

    private int findDtapMaceSlot() {
        boolean useDensity = mc.player.fallDistance >= parent.getDensityThreshold().getValue().floatValue();
        int primary = useDensity ? shieldBreakHandler.findEnchantedMaceSlot("density") : shieldBreakHandler.findEnchantedMaceSlot("breach");
        int secondary = useDensity ? shieldBreakHandler.findEnchantedMaceSlot("breach") : shieldBreakHandler.findEnchantedMaceSlot("density");
        return primary != -1 ? primary : (secondary != -1 ? secondary : shieldBreakHandler.findAnyMaceSlot());
    }

    private Entity findDtapTarget() {
        Entity cross = mc.crosshairPickEntity;
        if (targeting.isValidTarget(cross, parent.getRange().getValue())) return cross;
        return targeting.findOptimalTarget();
    }

    public void reset() {
        dtapArmed = false;
        dtapOriginalSlot = -1;
        dtapSwapBackTick = 0;
        dtapNoArmUntil = 0L;
    }

    public void onDisable() {
        if (dtapSwapBackTick > 0 && dtapOriginalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(dtapOriginalSlot);
        }
        reset();
    }
}
