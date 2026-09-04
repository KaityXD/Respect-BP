package kat.respect.b2.module.modules.world;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;

/**
 * FastPlace — Reduces or removes right-click delay for placing blocks and using items.
 */
public class FastPlace extends Module {

    public enum Mode {
        ALL,
        BLOCKS,
        CUSTOM
    }

    private final NumberSetting delay = new NumberSetting("Delay", "Delay in ticks between placements (0 = instant, vanilla = 4)", 0.0, 0.0, 4.0, 1.0);
    private final EnumSetting<Mode> mode = new EnumSetting<>("Filter Mode", "Which items fast place applies to", Mode.ALL);

    private final BooleanSetting blocks = new BooleanSetting("Blocks", "Apply to placeable blocks", true);
    private final BooleanSetting crystals = new BooleanSetting("End Crystals", "Apply to End Crystals", true);
    private final BooleanSetting expBottles = new BooleanSetting("Exp Bottles", "Apply to Bottles of Enchanting", true);
    private final BooleanSetting projectiles = new BooleanSetting("Projectiles", "Apply to Pearls, Snowballs, Eggs, Wind Charges", true);
    private final BooleanSetting potions = new BooleanSetting("Potions", "Apply to Splash & Lingering Potions", true);
    private final BooleanSetting fireworks = new BooleanSetting("Fireworks", "Apply to Firework Rockets", true);
    private final BooleanSetting spawnEggs = new BooleanSetting("Spawn Eggs", "Apply to Spawn Eggs", true);

    private static final Minecraft mc = Minecraft.getInstance();

    public FastPlace() {
        super("FastPlace", "Overrides client-side item usage and block placement tick limiters, dispatching use-item packets at maximum throughput within anti-cheat interaction thresholds", Category.WORLD);

        blocks.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        crystals.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        expBottles.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        projectiles.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        potions.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        fireworks.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        spawnEggs.setVisibility(() -> mode.getValue() == Mode.CUSTOM);

        addSettings(delay, mode, blocks, crystals, expBottles, projectiles, potions, fireworks, spawnEggs);
    }

    @Override
    protected void onDisable() {
        if (mc.player != null) {
            try {
                ((IMinecraftAccessor) mc).setRightClickDelay(4);
            } catch (Throwable ignored) {}
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (!isEnabled() || mc.player == null || mc.level == null) return;

        if (shouldFastPlace(mc.player.getMainHandItem()) || shouldFastPlace(mc.player.getOffhandItem())) {
            int targetDelay = delay.getValue().intValue();
            try {
                IMinecraftAccessor accessor = (IMinecraftAccessor) mc;
                if (accessor.getRightClickDelay() > targetDelay) {
                    accessor.setRightClickDelay(targetDelay);
                }
            } catch (Throwable ignored) {}
        }
    }

    private boolean shouldFastPlace(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Item item = stack.getItem();
        Mode currentMode = mode.getValue();

        if (currentMode == Mode.ALL) {
            return true;
        }

        if (currentMode == Mode.BLOCKS) {
            return item instanceof BlockItem;
        }

        // Mode.CUSTOM
        if (blocks.getValue() && item instanceof BlockItem) return true;
        if (crystals.getValue() && item.equals(Items.END_CRYSTAL)) return true;
        if (expBottles.getValue() && item.equals(Items.EXPERIENCE_BOTTLE)) return true;
        if (projectiles.getValue() && (item.equals(Items.ENDER_PEARL) || item.equals(Items.SNOWBALL) || item.equals(Items.EGG) || item.equals(Items.WIND_CHARGE))) return true;
        if (potions.getValue() && (item.equals(Items.SPLASH_POTION) || item.equals(Items.LINGERING_POTION))) return true;
        if (fireworks.getValue() && item.equals(Items.FIREWORK_ROCKET)) return true;
        if (spawnEggs.getValue() && item instanceof SpawnEggItem) return true;

        return false;
    }
}
