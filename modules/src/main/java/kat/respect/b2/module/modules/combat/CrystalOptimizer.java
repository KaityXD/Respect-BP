package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.combat.crystaloptimizer.RespectOptimizerMode;
import kat.respect.b2.module.modules.combat.crystaloptimizer.WalksyOptimizerMode;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.world.entity.Entity;

public final class CrystalOptimizer extends Module {

    private final ModeSetting mode = new ModeSetting("Mode", "Walksy", "Walksy", "Respect");
    private final NumberSetting chance = new NumberSetting("Chance", "Chance percentage for fast crystal optimization", 100.0, 0.0, 100.0, 1.0);
    private final BooleanSetting noBobbing = new BooleanSetting("No Bobbing", "Disable item bobbing animation when placing crystals", true);
    private final BooleanSetting fastBreak = new BooleanSetting("Fast Break", "Instantly remove crystal entities client-side on attack", true);

    private final WalksyOptimizerMode walksyMode = new WalksyOptimizerMode(chance, fastBreak);
    private final RespectOptimizerMode respectMode = new RespectOptimizerMode();

    public CrystalOptimizer() {
        super("CrystalOptimizer", "Optimizes crystal placement and removal", Category.COMBAT);

        chance.setVisibility(() -> "Walksy".equals(mode.getValue()));
        fastBreak.setVisibility(() -> "Walksy".equals(mode.getValue()));

        addSettings(mode, chance, noBobbing, fastBreak);
    }

    private boolean isWalksy() {
        return "Walksy".equals(mode.getValue());
    }

    private boolean isRespect() {
        return "Respect".equals(mode.getValue());
    }

    @Override
    protected void onEnable() {
        if (isWalksy()) {
            walksyMode.onEnable(this);
        } else {
            respectMode.onEnable(this);
        }
    }

    @Override
    protected void onDisable() {
        if (isWalksy()) {
            walksyMode.onDisable(this);
        } else {
            respectMode.onDisable(this);
        }
    }

    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (isWalksy()) {
            walksyMode.onItemUse(event);
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled() || mc.player == null || mc.level == null) return;
        if (isWalksy()) {
            walksyMode.onTick(event, this);
        } else {
            respectMode.onTick(event, this);
        }
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (isWalksy()) {
            walksyMode.onPacket(event, this);
        } else {
            respectMode.onPacket(event, this);
        }
    }

    public void optimizeBreak(Entity entity) {
        if (!isEnabled() || entity == null) return;
        if (isRespect()) {
            if (respectMode.canBreakCrystal() && respectMode.hasLineOfSight(entity)) {
                entity.discard();
                entity.setRemoved(Entity.RemovalReason.KILLED);
            }
        } else {
            entity.discard();
            entity.setRemoved(Entity.RemovalReason.KILLED);
        }
    }
}
