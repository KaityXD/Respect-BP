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
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.StringSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BlockESP — finds and highlights configured blocks in the loaded world.
 *
 * A background sweep (run in small per-tick budgets so the client never
 * stalls) walks every loaded chunk around the player and caches matching
 * block positions; the render pass draws a translucent box per hit. Useful
 * for spotting ores, base blocks, TNT and anything else by id.
 */
public class BlockESP extends Module {

    private final BooleanSetting coal = new BooleanSetting("Coal", "Show coal ore", false);
    private final BooleanSetting iron = new BooleanSetting("Iron", "Show iron ore", false);
    private final BooleanSetting copper = new BooleanSetting("Copper", "Show copper ore", false);
    private final BooleanSetting gold = new BooleanSetting("Gold", "Show gold ore", false);
    private final BooleanSetting redstone = new BooleanSetting("Redstone", "Show redstone ore", false);
    private final BooleanSetting lapis = new BooleanSetting("Lapis", "Show lapis lazuli ore", false);
    private final BooleanSetting diamond = new BooleanSetting("Diamond", "Show diamond ore", true);
    private final BooleanSetting emerald = new BooleanSetting("Emerald", "Show emerald ore", false);
    private final BooleanSetting debris = new BooleanSetting("Ancient Debris", "Show ancient debris and netherite blocks", false);
    private final BooleanSetting netherGold = new BooleanSetting("Nether Gold", "Show nether gold ore", false);
    private final BooleanSetting quartz = new BooleanSetting("Quartz", "Show nether quartz ore", false);
    private final BooleanSetting gilded = new BooleanSetting("Gilded Blackstone", "Show gilded blackstone", false);
    private final BooleanSetting rawBlocks = new BooleanSetting("Raw Ore Blocks", "Show raw iron, copper and gold blocks", false);
    private final BooleanSetting spawners = new BooleanSetting("Spawners", "Show monster spawners", true);
    private final BooleanSetting chests = new BooleanSetting("Chests", "Show chests (incl. trapped + ender)", false);
    private final BooleanSetting shulkers = new BooleanSetting("Shulkers", "Show shulker boxes", false);
    private final BooleanSetting tnt = new BooleanSetting("TNT", "Show TNT blocks", false);
    private final StringSetting custom = new StringSetting("Custom Blocks",
            "Extra blocks by id, comma-separated (e.g. minecraft:netherite_block, minecraft:bedrock)", "");

    private final BooleanSetting filled = new BooleanSetting("Filled", "Draw translucent fill", true);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Draw opaque outline", true);
    private final ColorSetting color = new ColorSetting("Color", "Box color", 0xFFFF3030);
    private final NumberSetting scanRadius = new NumberSetting("Scan Radius", "Sweep radius around you in chunks", 3.0, 1.0, 8.0, 1.0);
    private final NumberSetting maxY = new NumberSetting("Max Y", "Highest Y level scanned", 64.0, -64.0, 320.0, 16.0);

    private static final int MAX_BLOCKS = 500;
    private static final int BUDGET_PER_TICK = 12000;

    private volatile Set<Block> wanted = Set.of();
    private final Map<BlockPos, Block> found = new ConcurrentHashMap<>();

    // sweep state
    private int sweepX0;
    private int sweepZ0;
    private int sweepCol = -1;
    private int sweepSection = -1;
    private int sweepOffset = 0;
    private int totalCols = 0;
    private int heightSections = 0;
    private int minSectionY = 0;

    private static final Minecraft mc = Minecraft.getInstance();

    public BlockESP() {
        super("BlockESP", "Scans the loaded world for chosen blocks and highlights them with world-space boxes", Category.RENDER);
        wire(coal, iron, copper, gold, redstone, lapis, diamond, emerald, debris, netherGold, quartz, gilded, rawBlocks);
        custom.onChange(s -> rebuild());
        addSettings(
                coal, iron, copper, gold, redstone, lapis, diamond, emerald, debris, netherGold, quartz, gilded, rawBlocks,
                spawners, chests, shulkers, tnt, custom,
                filled, outline, color, scanRadius, maxY);
    }

    private void wire(BooleanSetting... settings) {
        for (BooleanSetting setting : settings) {
            setting.onChange(b -> rebuild());
        }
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
        if (spawners.getValue()) set.add(Blocks.SPAWNER);
        if (chests.getValue()) {
            set.add(Blocks.CHEST);
            set.add(Blocks.TRAPPED_CHEST);
            set.add(Blocks.ENDER_CHEST);
        }
        if (shulkers.getValue()) {
            for (Block block : BuiltInRegistries.BLOCK) {
                if (block instanceof net.minecraft.world.level.block.ShulkerBoxBlock) set.add(block);
            }
        }
        if (tnt.getValue()) set.add(Blocks.TNT);
        for (String rawId : custom.getValue().split(",")) {
            Identifier id = Identifier.tryParse(rawId.trim().toLowerCase(Locale.ROOT));
            if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
                Block block = BuiltInRegistries.BLOCK.getValue(id);
                if (block != null && block != Blocks.AIR) {
                    set.add(block);
                }
            }
        }
        wanted = set;
    }

    private static void add(Set<Block> set, BooleanSetting toggle, Block... blocks) {
        if (!toggle.getValue()) return;
        for (Block block : blocks) {
            if (block != null) set.add(block);
        }
    }

    @Override
    protected void onEnable() {
        rebuild();
        found.clear();
        sweepCol = -1;
    }

    @Override
    protected void onDisable() {
        found.clear();
    }

    // ------------------------------------------------------------------
    // Background sweep — walks the loaded world in small per-tick budgets
    // ------------------------------------------------------------------

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null || !isEnabled()) return;
        try {
            sweepTick();
        } catch (Throwable t) {
            kat.respect.b2.util.ChatUtils.error("BlockESP sweep: " + t);
            sweepCol = -1;
        }
    }

    private void sweepTick() {
        ClientLevel level = (ClientLevel) mc.level;
        BlockPos playerPos = mc.player.blockPosition();
        int chunkRadius = (int) scanRadius.getValue().doubleValue();
        int cols = chunkRadius * 2 + 1;
        int cx0 = (playerPos.getX() >> 4) - chunkRadius;
        int cz0 = (playerPos.getZ() >> 4) - chunkRadius;

        if (sweepCol < 0 || sweepX0 != cx0 || sweepZ0 != cz0) {
            sweepX0 = cx0;
            sweepZ0 = cz0;
            sweepCol = 0;
            sweepSection = 0;
            sweepOffset = 0;
            totalCols = cols * cols;
            heightSections = Math.max(1, (int) Math.ceil((maxY.getValue().doubleValue() - level.getMinY() + 1) / 16.0));
            heightSections = Math.min(heightSections, level.getSectionsCount());
            minSectionY = level.getMinSectionY();
        }

        if (wanted.isEmpty()) return;

        Set<Block> wantedNow = wanted;
        int budget = BUDGET_PER_TICK;
        int maxYSection = minSectionY + heightSections - 1;
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();

        while (budget > 0 && sweepCol < totalCols) {
            int col = sweepCol;
            int dx = col % cols;
            int dz = col / cols;
            int chunkX = (cx0 + dx) << 4;
            int chunkZ = (cz0 + dz) << 4;
            int sectionY = minSectionY + sweepSection;

            if (sweepSection >= heightSections) {
                sweepSection = 0;
                sweepOffset = 0;
                sweepCol++;
                continue;
            }
            if (sectionY > maxYSection) {
                sweepSection = 0;
                sweepOffset = 0;
                sweepCol++;
                continue;
            }

            LevelChunk chunk = level.getChunkSource().getChunk((chunkX >> 4), (chunkZ >> 4), ChunkStatus.FULL, false);
            if (chunk == null) {
                sweepSection = 0;
                sweepOffset = 0;
                sweepCol++;
                continue;
            }

            int sy = sectionY - minSectionY;
            while (budget > 0 && sweepOffset < 4096) {
                int off = sweepOffset++;
                int lx = off & 15;
                int lz = (off >> 4) & 15;
                int ly = (off >> 8) & 15;
                BlockState state = chunk.getBlockState(mutable.set(chunkX + lx, sectionY * 16 + ly, chunkZ + lz));
                budget--;
                if (wantedNow.contains(state.getBlock())) {
                    BlockPos pos = mutable.immutable();
                    if (found.size() < MAX_BLOCKS) {
                        found.put(pos, state.getBlock());
                    }
                }
            }
            if (sweepOffset >= 4096) {
                sweepOffset = 0;
                sweepSection++;
            }
        }

        if (sweepCol >= totalCols) {
            sweepCol = -1;
            pruneCache();
        }
    }

    /** Drops entries that moved out of range, then trims to the closest MAX_BLOCKS. */
    private void pruneCache() {
        if (mc.player == null) {
            found.clear();
            return;
        }
        double maxSq = Math.pow(scanRadius.getValue().doubleValue() * 16.0 + 32.0, 2);
        Iterator<Map.Entry<BlockPos, Block>> it = found.entrySet().iterator();
        List<Map.Entry<BlockPos, Block>> sorted = new ArrayList<>();
        while (it.hasNext()) {
            Map.Entry<BlockPos, Block> e = it.next();
            BlockPos p = e.getKey();
            double distSq = p.distToCenterSqr(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            if (distSq > maxSq) {
                it.remove();
            } else {
                sorted.add(e);
            }
        }
        if (sorted.size() > MAX_BLOCKS) {
            sorted.sort((a, b) -> Double.compare(
                    a.getKey().distToCenterSqr(mc.player.getX(), mc.player.getY(), mc.player.getZ()),
                    b.getKey().distToCenterSqr(mc.player.getX(), mc.player.getY(), mc.player.getZ())));
            while (sorted.size() > MAX_BLOCKS) {
                Map.Entry<BlockPos, Block> e = sorted.remove(sorted.size() - 1);
                found.remove(e.getKey());
            }
        }
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null || found.isEmpty()) return;
        if (!filled.getValue() && !outline.getValue()) return;

        try {
            Vec3 cam = mc.gameRenderer.getMainCamera().position();
            PoseStack.Pose pose = new PoseStack.Pose();
            RenderType quadType = filled.getValue() ? WorldXray.quads() : null;
            RenderType lineType = outline.getValue() ? WorldXray.lines() : null;
            VertexConsumer quad = quadType != null
                    ? new BufferBuilder(new ByteBufferBuilder(8192), quadType.mode(), quadType.format()) : null;
            VertexConsumer line = lineType != null
                    ? new BufferBuilder(new ByteBufferBuilder(8192), lineType.mode(), lineType.format()) : null;

            float r = color.getRed() / 255f;
            float g = color.getGreen() / 255f;
            float b = color.getBlue() / 255f;
            double renderSq = Math.pow(scanRadius.getValue().doubleValue() * 16.0 + 48.0, 2);
            int drawn = 0;

            for (Map.Entry<BlockPos, Block> e : found.entrySet()) {
                BlockPos p = e.getKey();
                if (p.distToCenterSqr(mc.player.getX(), mc.player.getY(), mc.player.getZ()) > renderSq) continue;
                double minX = p.getX() - cam.x - 0.002;
                double minY = p.getY() - cam.y - 0.002;
                double minZ = p.getZ() - cam.z - 0.002;
                double maxX = minX + 1.004;
                double maxYy = minY + 1.004;
                double maxZ = minZ + 1.004;

                if (quad != null) {
                    drawBoxFaces(pose, quad, minX, minY, minZ, maxX, maxYy, maxZ, r, g, b, 0.45f);
                }
                if (line != null) {
                    drawBoxEdges(pose, line, minX, minY, minZ, maxX, maxYy, maxZ, r, g, b, 1f);
                }
                drawn++;
            }

            if (quad != null && drawn > 0) quadType.draw(((BufferBuilder) quad).buildOrThrow());
            if (line != null && drawn > 0) lineType.draw(((BufferBuilder) line).buildOrThrow());
        } catch (Throwable t) {
            kat.respect.b2.util.ChatUtils.error("BlockESP render: " + t);
        }
    }

    private void drawBoxFaces(PoseStack.Pose pose, VertexConsumer c,
                              double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                              float r, float g, float b, float a) {
        quad(pose, c, minX, maxY, minZ, maxX, maxY, minZ, maxX, minY, minZ, minX, minY, minZ, r, g, b, a);
        quad(pose, c, minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);
        quad(pose, c, minX, maxY, minZ, minX, maxY, maxZ, minX, minY, maxZ, minX, minY, minZ, r, g, b, a);
        quad(pose, c, maxX, maxY, maxZ, maxX, maxY, minZ, maxX, minY, minZ, maxX, minY, maxZ, r, g, b, a);
        quad(pose, c, minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ, r, g, b, a);
        quad(pose, c, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a);
    }

    private void quad(PoseStack.Pose pose, VertexConsumer c,
                      double x1, double y1, double z1, double x2, double y2, double z2,
                      double x3, double y3, double z3, double x4, double y4, double z4,
                      float r, float g, float b, float a) {
        c.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a);
        c.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a);
        c.addVertex(pose, (float) x3, (float) y3, (float) z3).setColor(r, g, b, a);
        c.addVertex(pose, (float) x4, (float) y4, (float) z4).setColor(r, g, b, a);
    }

    private void drawBoxEdges(PoseStack.Pose pose, VertexConsumer c,
                              double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                              float r, float g, float b, float a) {
        double[][] corners = {
                {minX, minY, minZ}, {maxX, minY, minZ}, {maxX, minY, maxZ}, {minX, minY, maxZ},
                {minX, maxY, minZ}, {maxX, maxY, minZ}, {maxX, maxY, maxZ}, {minX, maxY, maxZ},
        };
        int[][] edges = {
                {0, 1}, {1, 2}, {2, 3}, {3, 0},
                {4, 5}, {5, 6}, {6, 7}, {7, 4},
                {0, 4}, {1, 5}, {2, 6}, {3, 7},
        };
        for (int[] edge : edges) {
            double[] a1 = corners[edge[0]];
            double[] a2 = corners[edge[1]];
            c.addVertex(pose, (float) a1[0], (float) a1[1], (float) a1[2]).setColor(r, g, b, a)
                    .setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
            c.addVertex(pose, (float) a2[0], (float) a2[1], (float) a2[2]).setColor(r, g, b, a)
                    .setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
        }
    }
}
