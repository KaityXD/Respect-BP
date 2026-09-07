package kat.respect.b2.module.modules.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.ChatUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/**
 * StorageESP — highlights chests, shulkers, barrels, spawners and other
 * storage/tile containers with per-type colors.
 *
 * Containers are found through the chunk block-entity map (cheap), and each
 * hit's geometry is derived from its live block state: chest-family boxes are
 * inset to the real model (lid space on top) and double chests merge into a
 * single box spanning both halves.
 */
public class StorageESP extends Module {

    public enum Style {
        OUTLINE, FULL
    }

    private enum Kind {
        CHEST("Chests", 0xFFFFAA00),
        TRAPPED("Trapped Chests", 0xFFFF0000),
        ENDER("Ender Chests", 0xFF7800FF),
        SHULKER("Shulkers", 0xFFFF44FF),
        BARREL("Barrels", 0xFF885500),
        SPAWNER("Spawners", 0xFF00FF00),
        HOPPER("Hoppers", 0xFF888888),
        FURNACE("Furnaces", 0xFF8C8C8C);

        final String display;
        final int color;

        Kind(String display, int color) {
            this.display = display;
            this.color = color;
        }
    }

    private static final int CHEST_INSET = 0x10;      // 0.0625 * 16
    private static final int CHEST_LID = 2;           // 0.125 * 16 (lid space on top)
    private static final int MAX_TILES = 6000;
    private static final int SCAN_INTERVAL_TICKS = 10;

    private final EnumSetting<Style> mode = new EnumSetting<>("Mode", "Outline only, or filled boxes", Style.OUTLINE);
    private final NumberSetting range = new NumberSetting("Range", "Detection range in blocks", 128.0, 16.0, 256.0, 8.0);
    private final NumberSetting alpha = new NumberSetting("Alpha", "Highlight opacity (0-255)", 200.0, 0.0, 255.0, 5.0);
    private final BooleanSetting tracers = new BooleanSetting("Tracers", "Draw lines toward containers", false);

    private final BooleanSetting[] kindToggles = new BooleanSetting[Kind.values().length];
    private final ColorSetting[] kindColors = new ColorSetting[Kind.values().length];

    private final Map<BlockPos, Kind> cache = new ConcurrentHashMap<>();
    private int scanTimer = 0;

    private static final Minecraft mc = Minecraft.getInstance();

    public StorageESP() {
        super("StorageESP", "Highlights chests, barrels, shulkers, spawners and other storage blocks", Category.RENDER);
        for (Kind kind : Kind.values()) {
            boolean defOn = kind != Kind.HOPPER && kind != Kind.FURNACE;
            kindToggles[kind.ordinal()] = new BooleanSetting(kind.display, "", defOn);
            kindColors[kind.ordinal()] = new ColorSetting(kind.display + " Color", "", kind.color);
        }
        addSettings(mode, range, alpha, tracers);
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

    // ------------------------------------------------------------------
    // Scan (block-entity map per chunk — cheap)
    // ------------------------------------------------------------------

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
        int radius = (int) Math.ceil(range.getValue().doubleValue());
        BlockPos center = mc.player.blockPosition();
        int chunkRadius = Math.min(radius / 16 + 1, 8);
        double maxSq = (double) radius * radius;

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
        // hopper colored class also covers dispensers, furnace covers brewing stands
        if (be instanceof ChestBlockEntity) {
            BlockState state = mc.level.getBlockState(pos);
            return state.is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST) ? Kind.TRAPPED : Kind.CHEST;
        }
        if (be instanceof EnderChestBlockEntity) return Kind.ENDER;
        if (be instanceof ShulkerBoxBlockEntity) return Kind.SHULKER;
        if (be instanceof BarrelBlockEntity) return Kind.BARREL;
        if (be instanceof SpawnerBlockEntity) return Kind.SPAWNER;
        if (be instanceof HopperBlockEntity) return Kind.HOPPER;
        if (be instanceof DispenserBlockEntity) return Kind.HOPPER;
        if (be instanceof AbstractFurnaceBlockEntity) return Kind.FURNACE;
        if (be instanceof BrewingStandBlockEntity) return Kind.FURNACE;
        return null;
    }

    // ------------------------------------------------------------------
    // Render
    // ------------------------------------------------------------------

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null || cache.isEmpty()) return;
        try {
            Vec3 cam = mc.gameRenderer.getMainCamera().position();
            PoseStack.Pose pose = new PoseStack.Pose();
            boolean filled = mode.getValue() == Style.FULL;
            RenderType quadType = filled ? WorldXray.quads() : null;
            RenderType lineType = WorldXray.lines();
            VertexConsumer quad = quadType != null
                    ? new BufferBuilder(new ByteBufferBuilder(8192), quadType.mode(), quadType.format()) : null;
            VertexConsumer line = new BufferBuilder(new ByteBufferBuilder(8192), lineType.mode(), lineType.format());

            float alphaF = alpha.getValue().floatValue() / 255f;
            int drawn = 0;

            for (Map.Entry<BlockPos, Kind> e : cache.entrySet()) {
                Kind kind = e.getValue();
                if (!kindOn(kind)) continue;
                BlockPos pos = e.getKey();
                BlockState state = mc.level.getBlockState(pos);
                float r = kindColor(kind).getRed() / 255f;
                float g = kindColor(kind).getGreen() / 255f;
                float b = kindColor(kind).getBlue() / 255f;

                // chest family: inset box + double-chest merge from live state
                boolean chestLike = kind == Kind.CHEST || kind == Kind.TRAPPED || kind == Kind.ENDER;
                double x0 = pos.getX();
                double y0 = pos.getY();
                double z0 = pos.getZ();
                double x1 = x0 + 1;
                double y1 = y0 + 1;
                double z1 = z0 + 1;

                if (chestLike && (kind == Kind.CHEST || kind == Kind.TRAPPED)
                        && state.hasProperty(ChestBlock.TYPE)) {
                    ChestType type = state.getValue(ChestBlock.TYPE);
                    if (type != ChestType.SINGLE) {
                        BlockPos other = ChestBlock.getConnectedBlockPos(pos, state);
                        BlockState otherState = mc.level.getBlockState(other);
                        if (isSameChestFamily(otherState, kind) && state.getValue(ChestBlock.FACING) == otherState.getValue(ChestBlock.FACING)
                                && otherState.hasProperty(ChestBlock.TYPE)
                                && otherState.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                            if (pos.asLong() > other.asLong()) continue; // drawn from the lower half
                            x0 = Math.min(x0, other.getX());
                            z0 = Math.min(z0, other.getZ());
                            x1 = Math.max(x1, other.getX() + 1);
                            z1 = Math.max(z1, other.getZ() + 1);
                        }
                    }
                }
                if (chestLike) {
                    // real chest model: inset on x/z and drop the lid space on top
                    x0 += 0.0625;
                    z0 += 0.0625;
                    x1 -= 0.0625;
                    z1 -= 0.0625;
                    y1 -= 0.125;
                }

                drawBox(pose, quad, quadType != null, line, x0, y0, z0, x1, y1, z1, cam, r, g, b, alphaF, filled);

                if (tracers.getValue()) {
                    Vec3 center = new Vec3((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2);
                    Vec3 start = cam.add(camForward().scale(0.35));
                    line.addVertex(pose, (float) (start.x - cam.x), (float) (start.y - cam.y), (float) (start.z - cam.z))
                            .setColor(r, g, b, 0.7f).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(1.15f);
                    line.addVertex(pose, (float) (center.x - cam.x), (float) (center.y - cam.y), (float) (center.z - cam.z))
                            .setColor(r, g, b, 0.7f).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(1.15f);
                }
                drawn++;
            }

            if (quad != null && drawn > 0) quadType.draw(((BufferBuilder) quad).buildOrThrow());
            if (drawn > 0) lineType.draw(((BufferBuilder) line).buildOrThrow());
        } catch (Throwable t) {
            ChatUtils.error("StorageESP render: " + t);
        }
    }

    private boolean isSameChestFamily(BlockState state, Kind kind) {
        if (kind == Kind.CHEST) {
            return state.is(net.minecraft.world.level.block.Blocks.CHEST);
        }
        if (kind == Kind.TRAPPED) {
            return state.is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST);
        }
        return false;
    }

    private Vec3 camForward() {
        float yaw = (float) Math.toRadians(mc.player.getYRot());
        return new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    private void drawBox(PoseStack.Pose pose, VertexConsumer quad, boolean q, VertexConsumer line,
                         double x0, double y0, double z0, double x1, double y1, double z1,
                         Vec3 cam, float r, float g, float b, float a, boolean filled) {
        float minX = (float) (x0 - cam.x);
        float minY = (float) (y0 - cam.y);
        float minZ = (float) (z0 - cam.z);
        float maxX = (float) (x1 - cam.x);
        float maxY = (float) (y1 - cam.y);
        float maxZ = (float) (z1 - cam.z);
        float inset = filled ? -0.002f : 0f;
        minX += inset;
        minY += inset;
        minZ += inset;
        maxX -= inset;
        maxY -= inset;
        maxZ -= inset;

        if (filled && q) {
            quad(pose, quad, minX, maxY, minZ, maxX, maxY, minZ, maxX, minY, minZ, minX, minY, minZ, r, g, b, a);
            quad(pose, quad, minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);
            quad(pose, quad, minX, maxY, minZ, minX, maxY, maxZ, minX, minY, maxZ, minX, minY, minZ, r, g, b, a);
            quad(pose, quad, maxX, maxY, maxZ, maxX, maxY, minZ, maxX, minY, minZ, maxX, minY, maxZ, r, g, b, a);
            quad(pose, quad, minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ, r, g, b, a);
            quad(pose, quad, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a);
        } else {
            edge(pose, line, minX, minY, minZ, maxX, minY, minZ, r, g, b, a);
            edge(pose, line, maxX, minY, minZ, maxX, minY, maxZ, r, g, b, a);
            edge(pose, line, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a);
            edge(pose, line, minX, minY, maxZ, minX, minY, minZ, r, g, b, a);
            edge(pose, line, minX, maxY, minZ, maxX, maxY, minZ, r, g, b, a);
            edge(pose, line, maxX, maxY, minZ, maxX, maxY, maxZ, r, g, b, a);
            edge(pose, line, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);
            edge(pose, line, minX, maxY, maxZ, minX, maxY, minZ, r, g, b, a);
            edge(pose, line, minX, minY, minZ, minX, maxY, minZ, r, g, b, a);
            edge(pose, line, maxX, minY, minZ, maxX, maxY, minZ, r, g, b, a);
            edge(pose, line, maxX, minY, maxZ, maxX, maxY, maxZ, r, g, b, a);
            edge(pose, line, minX, minY, maxZ, minX, maxY, maxZ, r, g, b, a);
        }
    }

    private void quad(PoseStack.Pose pose, VertexConsumer c,
                      float x1, float y1, float z1, float x2, float y2, float z2,
                      float x3, float y3, float z3, float x4, float y4, float z4,
                      float r, float g, float b, float a) {
        c.addVertex(pose, x1, y1, z1).setColor(r, g, b, a);
        c.addVertex(pose, x2, y2, z2).setColor(r, g, b, a);
        c.addVertex(pose, x3, y3, z3).setColor(r, g, b, a);
        c.addVertex(pose, x4, y4, z4).setColor(r, g, b, a);
    }

    private void edge(PoseStack.Pose pose, VertexConsumer c,
                      float x1, float y1, float z1, float x2, float y2, float z2,
                      float r, float g, float b, float a) {
        c.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
        c.addVertex(pose, x2, y2, z2).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
    }
}
