package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.crystaloptimizer.LegitOptimizerMode;
import kat.respect.b2.module.modules.combat.crystaloptimizer.LoopOptimizerMode;
import kat.respect.b2.module.modules.combat.crystaloptimizer.RespectOptimizerMode;
import kat.respect.b2.module.modules.combat.crystaloptimizer.WalksyOptimizerMode;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.world.entity.Entity;

public final class CrystalOptimizer extends Module {

    private final ModeSetting mode = new ModeSetting("Mode", "Walksy", "Walksy", "Respect", "Loop", "Legit", "MMC");
    private final NumberSetting chance = new NumberSetting("Chance", "Chance percentage for fast crystal optimization", 100.0, 0.0, 100.0, 1.0);
    private final NumberSetting loopDelay = new NumberSetting("Loop Delay", "Ticks between break->place cycles in Loop mode", 0.0, 0.0, 20.0, 1.0);
    private final BooleanSetting noBobbing = new BooleanSetting("No Bobbing", "Disable item bobbing animation when placing crystals", true);
    private final BooleanSetting fastBreak = new BooleanSetting("Fast Break", "Instantly remove crystal entities client-side on attack", true);
    private final NumberSetting legitDelay = new NumberSetting("Legit Delay", "Pacing delay ticks between actions on MMC", 2.0, 1.0, 10.0, 1.0);
    private final NumberSetting legitReach = new NumberSetting("Legit Reach", "Strict reach limit for MMC checks", 3.0, 2.0, 4.0, 0.1);
    private final BooleanSetting antiDesync = new BooleanSetting("Anti Desync", "Wait for server entity removal confirmation to prevent MMC bans", true);
    private final BooleanSetting humanize = new BooleanSetting("Humanize", "Add natural human click jitter to evade heuristic detection", true);

    private final WalksyOptimizerMode walksyMode = new WalksyOptimizerMode(chance, fastBreak);
    private final RespectOptimizerMode respectMode = new RespectOptimizerMode();
    private final LoopOptimizerMode loopMode = new LoopOptimizerMode(loopDelay);
    private final LegitOptimizerMode legitMode = new LegitOptimizerMode(legitDelay, legitReach, antiDesync, humanize);

    public CrystalOptimizer() {
        super("CrystalOptimizer", "Optimizes crystal combat through client-side entity desync elimination, packet-level fast breaks, and server transaction-synchronized placement loops", Category.COMBAT);

        chance.setVisibility(() -> "Walksy".equals(mode.getValue()));
        fastBreak.setVisibility(() -> "Walksy".equals(mode.getValue()));
        loopDelay.setVisibility(() -> "Loop".equals(mode.getValue()));
        legitDelay.setVisibility(this::isLegit);
        legitReach.setVisibility(this::isLegit);
        antiDesync.setVisibility(this::isLegit);
        humanize.setVisibility(this::isLegit);

        addSettings(mode, chance, noBobbing, fastBreak, loopDelay, legitDelay, legitReach, antiDesync, humanize);
    }

    public boolean isWalksy() {
        return "Walksy".equals(mode.getValue());
    }

    public boolean isRespect() {
        return "Respect".equals(mode.getValue());
    }

    public boolean isLoop() {
        return "Loop".equals(mode.getValue());
    }

    public boolean isLegit() {
        return "Legit".equals(mode.getValue()) || "MMC".equals(mode.getValue());
    }

    public boolean isLoopMode() {
        return isEnabled() && isLoop();
    }

    public boolean isLegitMode() {
        return isEnabled() && isLegit();
    }

    public void tickLoop() {
        if (isLoopMode()) {
            loopMode.tickLoop();
        }
    }

    public void tickLegit() {
        if (isLegitMode()) {
            legitMode.tickLegit();
        }
    }

    @Override
    protected void onEnable() {
        if (isWalksy()) {
            walksyMode.onEnable(this);
        } else if (isRespect()) {
            respectMode.onEnable(this);
        } else if (isLoop()) {
            loopMode.onEnable(this);
        } else if (isLegit()) {
            legitMode.onEnable(this);
        }
    }

    @Override
    protected void onDisable() {
        if (isWalksy()) {
            walksyMode.onDisable(this);
        } else if (isRespect()) {
            respectMode.onDisable(this);
        } else if (isLoop()) {
            loopMode.onDisable(this);
        } else if (isLegit()) {
            legitMode.onDisable(this);
        }
    }

    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (!isEnabled() || mc.player == null) return;

        Crystal crystal = ModuleManager.INSTANCE.getModule(Crystal.class);
        if (crystal != null && crystal.isMmcMode()) return;
        if (isWalksy()) {
            walksyMode.onItemUse(event);
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled() || mc.player == null || mc.level == null) return;
        if (isWalksy()) {
            walksyMode.onTick(event, this);
        } else if (isRespect()) {
            respectMode.onTick(event, this);
        } else if (isLegit()) {
            legitMode.onTick(event, this);
        }
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (isWalksy()) {
            walksyMode.onPacket(event, this);
        } else if (isRespect()) {
            respectMode.onPacket(event, this);
        } else if (isLegit()) {
            legitMode.onPacket(event, this);
        }
    }

    public void optimizeBreak(Entity entity) {
        if (!isEnabled() || entity == null) return;
        if (isRespect()) {
            if (respectMode.canBreakCrystal()) {
                entity.discard();
                entity.setRemoved(Entity.RemovalReason.KILLED);
            }
        } else if (isLegit()) {
            legitMode.optimizeBreak(entity);
        } else {
            entity.discard();
            entity.setRemoved(Entity.RemovalReason.KILLED);
        }
    }
}
