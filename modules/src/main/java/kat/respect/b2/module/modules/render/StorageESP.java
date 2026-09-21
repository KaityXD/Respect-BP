package kat.respect.b2.module.modules.render;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.util.ChatUtils;
import kat.respect.b2.util.ProjectionUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class StorageESP extends Module {

    public enum Style {
        GLASS, SOLID, OUTLINE
    }

    public enum Kind {
        CHEST("Chests", "Chest", 0xFFFFAA00),
        TRAPPED("Trapped Chests", "Trapped Chest", 0xFFFF0000),
        ENDER("Ender Chests", "Ender Chest", 0xFF7800FF),
        SHULKER("Shulkers", "Shulker Box", 0xFFFF44FF),
        BARREL("Barrels", "Barrel", 0xFF885500),
        SPAWNER("Spawners", "Spawner", 0xFF00FF00),
        HOPPER("Hoppers", "Hopper", 0xFF888888),
        FURNACE("Furnaces", "Furnace", 0xFF8C8C8C);

        final String title;
        final String label;
        final int color;

        Kind(String title, String label, int color) {
            this.title = title;
            this.label = label;
            this.color = color;
        }
    }

    private static final int MAX_TILES = 6000;
    private static final int SCAN_INTERVAL_TICKS = 10;

    private final EnumSetting<Style> style = new EnumSetting<>("Style", "Visual look of the 2D bounding box", Style.GLASS);
    private final BooleanSetting filled = new BooleanSetting("Filled", "Fill inside the box", true);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Draw the outer border", true);
    private final BooleanSetting corners = new BooleanSetting("Corners", "Draw tactical corner accents", true);
    private final BooleanSetting glow = new BooleanSetting("Glow", "Outer glow bloom around the box", true);
    private final BooleanSetting showName = new BooleanSetting("Names", "Render container name above the box", true);
    private final BooleanSetting showDistance = new BooleanSetting("Distance", "Render distance in meters", true);
    private final BooleanSetting tracers = new BooleanSetting("Tracers", "Draw lines from screen bottom to containers", false);

    private final NumberSetting range = new NumberSetting("Range", "Max detection range in blocks", 64.0, 8.0, 128.0, 4.0);
    private final NumberSetting fillOpacity = new NumberSetting("Fill Opacity", "Interior opacity for GLASS / SOLID", 0.35, 0.05, 1.0, 0.05);
    private final NumberSetting radius = new NumberSetting("Corner Radius", "Roundness of the box corners", 4.0, 0.0, 12.0, 1.0);

    private final BooleanSetting[] kindToggles = new BooleanSetting[Kind.values().length];
    private final ColorSetting[] kindColors = new ColorSetting[Kind.values().length];

    private final Map<BlockPos, Kind> cache = new ConcurrentHashMap<>();
    private int scanTimer = 0;

    private static final Minecraft mc = Minecraft.getInstance();

    private record ContainerEntry(float x, float y, float w, float h, int color, double dist, String name) {}

    public StorageESP() {
        super("StorageESP", "Highlights chests and storage containers through walls", Category.RENDER);
        for (Kind kind : Kind.values()) {
            boolean defOn = kind != Kind.HOPPER && kind != Kind.FURNACE;
            kindToggles[kind.ordinal()] = new BooleanSetting(kind.title, "", defOn);
            kindColors[kind.ordinal()] = new ColorSetting(kind.title + " Color", "", kind.color);
        }
        addSettings(style, filled, outline, corners, glow, showName, showDistance, tracers,
                range, fillOpacity, radius);
        addSettings(kindToggles);
        addSettings(kindColors);
    }

    private boolean kindOn(Kind kind) {
        return kindToggles[kind.ordinal()].getValue();
    }

    private ColorSetting kindColor(Kind kind) {
        return kindColors[kind.ordinal()];
    }

    @Override
    protected void onEnable() {
        cache.clear();
        scanTimer = 0;
    }

    @Override
    protected void onDisable() {
        cache.clear();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null || !isEnabled()) return;
        if (--scanTimer > 0) return;
        scanTimer = SCAN_INTERVAL_TICKS;
        try {
            scan();
        } catch (Throwable t) {
            ChatUtils.error("StorageESP scan: " + t);
        }
    }

    private void scan() {
        ClientLevel level = (ClientLevel) mc.level;
        int maxRadius = (int) Math.ceil(range.getValue());
        BlockPos center = mc.player.blockPosition();
        int chunkRadius = Math.min(maxRadius / 16 + 1, 8);
        double maxSq = (double) maxRadius * maxRadius;

        Map<BlockPos, Kind> fresh = new ConcurrentHashMap<>();
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int cx = (center.getX() >> 4) + dx;
                int cz = (center.getZ() >> 4) + dz;
                LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos pos = be.getBlockPos();
                    double px = pos.getX() + 0.5 - center.getX();
                    double py = pos.getY() + 0.5 - center.getY();
                    double pz = pos.getZ() + 0.5 - center.getZ();
                    if (px * px + py * py + pz * pz > maxSq) continue;
                    Kind kind = classify(be, pos);
                    if (kind != null) {
                        fresh.put(pos.immutable(), kind);
                        if (fresh.size() >= MAX_TILES) break;
                    }
                }
            }
        }
        cache.clear();
        cache.putAll(fresh);
    }

    private Kind classify(BlockEntity be, BlockPos pos) {
        if (be instanceof ChestBlockEntity) {
            BlockState state = mc.level.getBlockState(pos);
            return state.is(Blocks.TRAPPED_CHEST) ? Kind.TRAPPED : Kind.CHEST;
        }
        if (be instanceof EnderChestBlockEntity) return Kind.ENDER;
        if (be instanceof ShulkerBoxBlockEntity) return Kind.SHULKER;
        if (be instanceof BarrelBlockEntity) return Kind.BARREL;
        if (be instanceof SpawnerBlockEntity) return Kind.SPAWNER;
        if (be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity) return Kind.HOPPER;
        if (be instanceof AbstractFurnaceBlockEntity || be instanceof BrewingStandBlockEntity) return Kind.FURNACE;
        return null;
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (mc.getWindow() == null) return;
        render(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private void render(float screenW, float screenH) {
        if (!isEnabled() || mc.player == null || mc.level == null || mc.screen != null || cache.isEmpty()) return;

        double maxRange = range.getValue();
        double maxRangeSq = maxRange * maxRange;
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        float radiusValue = radius.getValue().floatValue();
        float opacity = fillOpacity.getValue().floatValue();

        List<ContainerEntry> visibleList = new ArrayList<>();

        for (Map.Entry<BlockPos, Kind> e : cache.entrySet()) {
            Kind kind = e.getValue();
            if (!kindOn(kind)) continue;
            BlockPos pos = e.getKey();

            double dx = pos.getX() + 0.5 - cam.x;
            double dy = pos.getY() + 0.5 - cam.y;
            double dz = pos.getZ() + 0.5 - cam.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > maxRangeSq) continue;
            double dist = Math.sqrt(distSq);

            BlockState state = mc.level.getBlockState(pos);
            boolean chestLike = kind == Kind.CHEST || kind == Kind.TRAPPED || kind == Kind.ENDER;
            double x0 = pos.getX();
            double y0 = pos.getY();
            double z0 = pos.getZ();
            double x1 = x0 + 1.0;
            double y1 = y0 + 1.0;
            double z1 = z0 + 1.0;
            String name = kind.label;

            if (chestLike && (kind == Kind.CHEST || kind == Kind.TRAPPED) && state.hasProperty(ChestBlock.TYPE)) {
                ChestType type = state.getValue(ChestBlock.TYPE);
                if (type != ChestType.SINGLE) {
                    BlockPos other = ChestBlock.getConnectedBlockPos(pos, state);
                    if (pos.asLong() > other.asLong()) {
                        // Skip second half so we only render the merged double chest once
                        continue;
                    }
                    BlockState otherState = mc.level.getBlockState(other);
                    if (isSameChestFamily(otherState, kind)) {
                        x0 = Math.min(x0, other.getX());
                        z0 = Math.min(z0, other.getZ());
                        x1 = Math.max(x1, other.getX() + 1.0);
                        z1 = Math.max(z1, other.getZ() + 1.0);
                        name = kind == Kind.TRAPPED ? "Double Trapped Chest" : "Double Chest";
                    }
                }
            }

            if (chestLike) {
                x0 += 0.0625;
                z0 += 0.0625;
                x1 -= 0.0625;
                z1 -= 0.0625;
                y1 -= 0.125;
            } else if (kind == Kind.FURNACE) {
                if (state.is(Blocks.BLAST_FURNACE)) name = "Blast Furnace";
                else if (state.is(Blocks.SMOKER)) name = "Smoker";
                else if (state.is(Blocks.BREWING_STAND)) name = "Brewing Stand";
            } else if (kind == Kind.HOPPER) {
                if (state.is(Blocks.DISPENSER)) name = "Dispenser";
                else if (state.is(Blocks.DROPPER)) name = "Dropper";
            }

            AABB box = new AABB(x0, y0, z0, x1, y1, z1);
            float[] rect = ProjectionUtil.projectBox(box);
            if (rect == null) continue;

            float x = rect[0];
            float y = rect[1];
            float w = rect[2] - rect[0];
            float h = rect[3] - rect[1];

            if (w < 1.0f || h < 1.0f) continue;
            if (x + w < 0 || y + h < 0 || x > screenW || y > screenH) continue;

            int color = kindColor(kind).getValue();
            visibleList.add(new ContainerEntry(x, y, w, h, color, dist, name));
        }

        if (visibleList.isEmpty()) return;

        // Sort back-to-front so nearest containers render on top
        visibleList.sort((a, b) -> Double.compare(b.dist, a.dist));

        // Limit maximum rendered containers to 256 for optimal performance
        int startIdx = Math.max(0, visibleList.size() - 256);

        for (int i = startIdx; i < visibleList.size(); i++) {
            ContainerEntry entry = visibleList.get(i);
            float fade = (float) Math.max(0.35, Math.min(1.0, 1.0 - entry.dist / (maxRange + 1.0)));

            if (tracers.getValue()) {
                NvgUtil.drawLine(screenW / 2f, screenH - 1f,
                        entry.x + entry.w / 2f, entry.y + entry.h, 1.5f,
                        NvgUtil.withAlpha(entry.color, Math.round(150 * fade)));
            }

            drawBox(entry.x, entry.y, entry.w, entry.h, entry.color, fade, opacity, radiusValue);
            drawLabel(entry.name, entry.x + entry.w / 2f, entry.y, entry.dist, fade);
        }
    }

    private void drawBox(float x, float y, float w, float h, int color, float fade, float opacity, float radius) {
        Style mode = style.getValue();

        if (glow.getValue()) {
            NvgUtil.drawShadow(x, y, w, h, radius, NvgUtil.withAlpha(color, Math.round(90 * fade)));
        }

        if (filled.getValue()) {
            if (mode == Style.GLASS) {
                int tint = NvgUtil.withAlpha(color, Math.round(opacity * 0.55f * fade));
                if (Renderer2D.isMobileActive()) {
                    NvgUtil.liquidGlass(x, y, w, h, radius, tint, 12.0f);
                } else {
                    NvgUtil.fillRounded(x, y, w, h, radius, tint);
                }
            } else if (mode == Style.SOLID) {
                int c1 = NvgUtil.withAlpha(color, Math.round(opacity * 0.8f * fade));
                int c2 = NvgUtil.withAlpha(color, Math.round(opacity * 0.15f * fade));
                NvgUtil.fillGradient(x, y, w, h, radius, c1, c2, true);
            }
        }

        if (outline.getValue()) {
            int border = mode == Style.OUTLINE
                    ? NvgUtil.withAlpha(color, Math.round(230 * fade))
                    : NvgUtil.withAlpha(0xFFFFFFFF, Math.round(70 * fade));
            NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, w + 1f, h + 1f, radius, 1.0f, border);
        }

        if (corners.getValue()) {
            drawCorners(x, y, w, h, NvgUtil.withAlpha(color, Math.round(255 * fade)));
        }
    }

    private void drawCorners(float x, float y, float w, float h, int color) {
        float length = Math.max(3f, Math.min(10f, Math.min(w, h) * 0.28f));
        float thickness = 1.6f;
        NvgUtil.drawLine(x, y, x + length, y, thickness, color);
        NvgUtil.drawLine(x, y, x, y + length, thickness, color);
        NvgUtil.drawLine(x + w, y, x + w - length, y, thickness, color);
        NvgUtil.drawLine(x + w, y, x + w, y + length, thickness, color);
        NvgUtil.drawLine(x, y + h, x + length, y + h, thickness, color);
        NvgUtil.drawLine(x, y + h, x, y + h - length, thickness, color);
        NvgUtil.drawLine(x + w, y + h, x + w - length, y + h, thickness, color);
        NvgUtil.drawLine(x + w, y + h, x + w, y + h - length, thickness, color);
    }

    private void drawLabel(String name, float centerX, float topY, double distance, float fade) {
        StringBuilder builder = new StringBuilder();
        if (showName.getValue()) {
            builder.append(name);
        }
        if (showDistance.getValue()) {
            if (builder.length() > 0) builder.append(' ');
            builder.append((int) Math.ceil(distance)).append('m');
        }
        if (builder.length() == 0) return;

        String text = builder.toString();
        float size = 9f;
        float textWidth = NvgUtil.textWidth(text, size);
        float x = centerX - textWidth / 2f;
        float y = topY - 12f;

        NvgUtil.drawText(text, x + 1f, y + 1f, size,
                NvgUtil.withAlpha(0x90000000, Math.round(255 * fade)), NvgUtil.ALIGN_LEFT_TOP);
        NvgUtil.drawText(text, x, y, size,
                NvgUtil.withAlpha(0xFFF0F0FA, Math.round(255 * fade)), NvgUtil.ALIGN_LEFT_TOP);
    }

    private boolean isSameChestFamily(BlockState state, Kind kind) {
        if (kind == Kind.CHEST) {
            return state.is(Blocks.CHEST);
        }
        if (kind == Kind.TRAPPED) {
            return state.is(Blocks.TRAPPED_CHEST);
        }
        return false;
    }
}
