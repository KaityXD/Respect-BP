package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.crystaloptimizer.LoopOptimizerMode;
import kat.respect.b2.module.modules.combat.crystaloptimizer.RespectOptimizerMode;
import kat.respect.b2.module.modules.combat.crystaloptimizer.WalksyOptimizerMode;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.world.entity.Entity;

public final class CrystalOptimizer extends Module {

    private final ModeSetting mode = new ModeSetting("Mode", "Walksy", "Walksy", "Respect", "Loop");
    private final NumberSetting chance = new NumberSetting("Chance", "Chance percentage for fast crystal optimization", 100.0, 0.0, 100.0, 1.0);
    private final NumberSetting loopDelay = new NumberSetting("Loop Delay", "Ticks between break->place cycles in Loop mode", 0.0, 0.0, 20.0, 1.0);
    private final BooleanSetting noBobbing = new BooleanSetting("No Bobbing", "Disable item bobbing animation when placing crystals", true);
    private final BooleanSetting fastBreak = new BooleanSetting("Fast Break", "Instantly remove crystal entities client-side on attack", true);

    private final WalksyOptimizerMode walksyMode = new WalksyOptimizerMode(chance, fastBreak);
    private final RespectOptimizerMode respectMode = new RespectOptimizerMode();
    private final LoopOptimizerMode loopMode = new LoopOptimizerMode(loopDelay);

    public CrystalOptimizer() {
        super("CrystalOptimizer", "Optimizes crystal combat through client-side entity desync elimination, packet-level fast breaks, and server transaction-synchronized placement loops", Category.COMBAT);

        chance.setVisibility(() -> "Walksy".equals(mode.getValue()));
        fastBreak.setVisibility(() -> "Walksy".equals(mode.getValue()));
        loopDelay.setVisibility(() -> "Loop".equals(mode.getValue()));

        addSettings(mode, chance, noBobbing, fastBreak, loopDelay);
    }

    private boolean isWalksy() {
        return "Walksy".equals(mode.getValue());
    }

    private boolean isRespect() {
        return "Respect".equals(mode.getValue());
    }

    private boolean isLoop() {
        return "Loop".equals(mode.getValue());
    }

    /** True when Loop mode is active — Crystal runs its attack->place cycle instead of the state machine. */
    public boolean isLoopMode() {
        return isEnabled() && isLoop();
    }

    /** Executes one Loop-mode break->place cycle (called from Crystal.doCrystalLogic). */
    public void tickLoop() {
        if (isLoopMode()) {
            loopMode.tickLoop();
        }
    }

    @Override
    protected void onEnable() {
        if (isWalksy()) {
            walksyMode.onEnable(this);
        } else if (isRespect()) {
            respectMode.onEnable(this);
        } else {
            loopMode.onEnable(this);
        }
    }

    @Override
    protected void onDisable() {
        if (isWalksy()) {
            walksyMode.onDisable(this);
        } else if (isRespect()) {
            respectMode.onDisable(this);
        } else {
            loopMode.onDisable(this);
        }
    }

    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (!isEnabled() || mc.player == null) return;
        // Mmc mode drives real clicks through the vanilla pipeline — the optimizer's
        // packet cancelling would eat them. Fast mode keeps the optimization.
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
        }
        // Loop mode is driven from Crystal.doCrystalLogic, not here.
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (isWalksy()) {
            walksyMode.onPacket(event, this);
        } else if (isRespect()) {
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
