package kat.respect.b2.module.modules.render;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.StringSetting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * XRay — sees through the world. Blocks that aren't listed lose every rendered
 * face, listed blocks always draw, so ores show through stone. Every ore can be
 * toggled independently, extra blocks can be added by id, and Fullbright lamps
 * the world while it's on.
 */
public class XRay extends Module implements kat.respect.b2.bridge.XRayBridge.Hook {

    private final BooleanSetting coal = new BooleanSetting("Coal", "Show coal ore", true);
    private final BooleanSetting iron = new BooleanSetting("Iron", "Show iron ore", true);
    private final BooleanSetting copper = new BooleanSetting("Copper", "Show copper ore", true);
    private final BooleanSetting gold = new BooleanSetting("Gold", "Show gold ore", true);
    private final BooleanSetting redstone = new BooleanSetting("Redstone", "Show redstone ore", true);
    private final BooleanSetting lapis = new BooleanSetting("Lapis", "Show lapis lazuli ore", true);
    private final BooleanSetting diamond = new BooleanSetting("Diamond", "Show diamond ore", true);
    private final BooleanSetting emerald = new BooleanSetting("Emerald", "Show emerald ore", true);
    private final BooleanSetting debris = new BooleanSetting("Ancient Debris", "Show ancient debris and netherite blocks", true);
    private final BooleanSetting netherGold = new BooleanSetting("Nether Gold", "Show nether gold ore", true);
    private final BooleanSetting quartz = new BooleanSetting("Quartz", "Show nether quartz ore", true);
    private final BooleanSetting gilded = new BooleanSetting("Gilded Blackstone", "Show gilded blackstone", false);
    private final BooleanSetting rawBlocks = new BooleanSetting("Raw Ore Blocks", "Show raw iron, copper and gold blocks", true);
    private final StringSetting custom = new StringSetting("Custom Blocks",
            "Extra blocks by id, comma-separated (e.g. minecraft:spawner, minecraft:tnt)", "");
    private final BooleanSetting fullbright = new BooleanSetting("Fullbright", "Max out brightness while enabled", true);

    private volatile Set<Block> visible = Set.of();
    private double lastGamma = 1.0;

    public XRay() {
        super("XRay", "Modifies client-side block face culling masks and occlusion pipelines to locate concealed ores without dispatching suspicious block interaction packets to server anti-xray systems", Category.RENDER);
        wire(coal, iron, copper, gold, redstone, lapis, diamond, emerald, debris, netherGold, quartz, gilded, rawBlocks);
        custom.onChange(s -> rebuild());
        addSettings(coal, iron, copper, gold, redstone, lapis, diamond, emerald, debris,
                netherGold, quartz, gilded, rawBlocks, custom, fullbright);
    }

    private void wire(BooleanSetting... settings) {
        for (BooleanSetting setting : settings) {
            setting.onChange(b -> rebuild());
        }
    }

    @Override
    protected void onEnable() {
        lastGamma = mc.options.gamma().get();
        rebuild();
        kat.respect.b2.bridge.XRayBridge.register(this);
        requestRenderReload();
    }

    @Override
    protected void onDisable() {
        kat.respect.b2.bridge.XRayBridge.unregister(this);
        try {
            mc.options.gamma().set(lastGamma);
        } catch (Throwable ignored) {
        }
        requestRenderReload();
    }

    /**
     * Face culling is baked into the section meshes, so the world must be
     * recompiled for a toggle or a visible-set change to take effect.
     */
    private void requestRenderReload() {
        try {
            if (mc.level != null && mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
        } catch (Throwable ignored) {
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || !isEnabled() || mc.player == null || mc.level == null) return;
        if (fullbright.getValue()) {
            try {
                mc.options.gamma().set(1.0);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public boolean isVisible(BlockState state) {
        return visible.contains(state.getBlock());
    }

    private void rebuild() {
        Set<Block> set = new HashSet<>();
        add(set, coal, Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE);
        add(set, iron, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE);
        add(set, copper, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE);
        add(set, gold, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE);
        add(set, redstone, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE);
        add(set, lapis, Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE);
        add(set, diamond, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE);
        add(set, emerald, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
        add(set, debris, Blocks.ANCIENT_DEBRIS, Blocks.NETHERITE_BLOCK);
        add(set, netherGold, Blocks.NETHER_GOLD_ORE);
        add(set, quartz, Blocks.NETHER_QUARTZ_ORE);
        add(set, gilded, Blocks.GILDED_BLACKSTONE);
        add(set, rawBlocks, Blocks.RAW_IRON_BLOCK, Blocks.RAW_COPPER_BLOCK, Blocks.RAW_GOLD_BLOCK);
        for (String rawId : custom.getValue().split(",")) {
            Identifier id = Identifier.tryParse(rawId.trim().toLowerCase(Locale.ROOT));
            if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
                Block block = BuiltInRegistries.BLOCK.getValue(id);
                if (block != null && block != Blocks.AIR) {
                    set.add(block);
                }
            }
        }
        visible = set;
        if (isEnabled()) {
            requestRenderReload();
        }
    }

    private static void add(Set<Block> set, BooleanSetting toggle, Block... blocks) {
        if (!toggle.getValue()) return;
        for (Block block : blocks) {
            if (block != null) set.add(block);
        }
    }
}
