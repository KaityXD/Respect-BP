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
import kat.respect.b2.util.ChatUtils;
import kat.respect.b2.util.NotificationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * StashFinder — Donut SMP base/stash signal scanner.
 *
 * Budgeted per-tick sweep of the loaded world looking for the block patterns
 * hidden bases are built from: rotated (player-placed) deepslate, cobbled
 * deepslate, pistons, full beehives, grown sweet berry bushes, long dripstone
 * stalactites, light sources underground, and 1x1 vertical shafts (optionally
 * covered over by a block). Every hit renders as a through-wall box and can
 * notify once per find.
 */
public class StashFinder extends Module {

    private enum Kind {
        DEEPSLATE("Deepslate", 0xFF8A9BA8),
        ROTATED_DEEPSLATE("Rotated Deepslate", 0xFF66CCFF),
        COBBLED_DEEPSLATE("Cobbled Deepslate", 0xFFA8A8C0),
        PISTON("Pistons", 0xFFB48CE0),
        PISTON_HEAD("Piston Heads", 0xFF8060C0),
        BEEHIVE("Beehives", 0xFFFFD966),
        BERRY("Sweet Berries", 0xFFFF9CA8),
        DRIPSTONE("Dripstone", 0xFFCCBFA8),
        LIGHT("Light Sources", 0xFFFFFF88),
        VINE("Vines", 0xFF55CC55),
        SHAFT("1x1 Shafts", 0xFFFF5544),
        COVERED_SHAFT("Covered Shafts", 0xFFFFAA44);

        final String display;
        final int color;

        Kind(String display, int color) {
            this.display = display;
            this.color = color;
        }
    }

    private static final int MAX_BLOCKS = 800;
    private static final int MAX_SHAFTS = 150;
    private static final int SWEEP_BUDGET = 6000;

    private final BooleanSetting notify = new BooleanSetting("Notify", "Popup + chat on new finds", true);
    private final NumberSetting scanRadius = new NumberSetting("Scan Radius", "Sweep radius in chunks", 3.0, 1.0, 8.0, 1.0);
    private final NumberSetting minY = new NumberSetting("Min Y", "Lowest Y level scanned", -64.0, -64.0, 320.0, 16.0);
    private final NumberSetting maxY = new NumberSetting("Max Y", "Highest Y level scanned", 128.0, -64.0, 320.0, 16.0);
    private final BooleanSetting filled = new BooleanSetting("Filled", "Draw translucent fill", true);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Draw opaque outline", true);

    private final BooleanSetting stalactites = new BooleanSetting("Stalactites", "Dripstone hanging runs", true);
    private final NumberSetting minStalactite = new NumberSetting("Min Stalactite", "Minimum stalactite length", 4.0, 2.0, 16.0, 1.0);
    private final BooleanSetting stalagmites = new BooleanSetting("Stalagmites", "Dripstone rising runs", false);
    private final NumberSetting minStalagmite = new NumberSetting("Min Stalagmite", "Minimum stalagmite length", 8.0, 2.0, 16.0, 1.0);
    private final NumberSetting minHoney = new NumberSetting("Min Honey", "Beehive honey level (0-5)", 5.0, 0.0, 5.0, 1.0);
    private final NumberSetting minBerryAge = new NumberSetting("Min Berry Age", "Sweet berry growth stage (0-3)", 2.0, 0.0, 3.0, 1.0);
    private final NumberSetting minLight = new NumberSetting("Min Light", "Light source emission threshold", 8.0, 1.0, 15.0, 1.0);
    private final BooleanSetting excludeNaturalLight = new BooleanSetting("Exclude Natural", "Ignore lava/fire light sources", true);
    private final BooleanSetting waterCounts = new BooleanSetting("Count Water", "Treat water columns as shafts", true);
    private final NumberSetting minShaftDepth = new NumberSetting("Min Shaft Depth", "Minimum shaft depth", 4.0, 2.0, 32.0, 1.0);

    private final BooleanSetting[] kindToggles = new BooleanSetting[Kind.values().length];
    private final ColorSetting[] kindColors = new ColorSetting[Kind.values().length];

    private final Map<BlockPos, Kind> found = new ConcurrentHashMap<>();
    private final List<Shaft> shafts = new ArrayList<>();

    // sweep state
    private int sweepX0;
    private int sweepZ0;
    private int sweepCol = -1;
    private int sweepSection = -1;
    private int sweepOffset = 0;
    private int totalCols = 0;
    private int heightSections = 0;
    private int minSectionY = 0;
    private int pruneTimer = 0;
    private long lastNotifyAt = 0;

    private static final Minecraft mc = Minecraft.getInstance();

    public StashFinder() {
        super("StashFinder", "Scans for rotated deepslate, pistons, shafts and other Donut SMP stash signals", Category.RENDER);
        for (Kind kind : Kind.values()) {
            boolean defOn = kind != Kind.LIGHT && kind != Kind.PISTON_HEAD
                    && kind != Kind.COBBLED_DEEPSLATE && kind != Kind.DEEPSLATE && kind != Kind.VINE;
            kindToggles[kind.ordinal()] = new BooleanSetting(kind.display, "", defOn);
            kindColors[kind.ordinal()] = new ColorSetting(kind.display + " Color", "", kind.color);
        }
        addSettings(
                notify, scanRadius, minY, maxY, filled, outline,
                stalactites, minStalactite, stalagmites, minStalagmite,
                minHoney, minBerryAge, minLight, excludeNaturalLight,
                waterCounts, minShaftDepth);
        addSettings(kindToggles);
        addSettings(kindColors);
    }

    private boolean kindOn(Kind kind) {
        return kindToggles[kind.ordinal()].getValue();
    }

    @Override
    protected void onEnable() {
        found.clear();
        shafts.clear();
        sweepCol = -1;
    }

    @Override
    protected void onDisable() {
        found.clear();
        shafts.clear();
    }

    // ------------------------------------------------------------------
    // Sweep
    // ------------------------------------------------------------------

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null || !isEnabled()) return;
        try {
            sweepTick();
        } catch (Throwable t) {
            ChatUtils.error("StashFinder sweep: " + t);
            sweepCol = -1;
        }
        if (--pruneTimer <= 0) {
            pruneTimer = 40;
            prune();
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
            int yFrom = Math.max(level.getMinY(), (int) Math.floor(minY.getValue().doubleValue()));
            int yTo = Math.min(level.getMaxY(), (int) Math.ceil(maxY.getValue().doubleValue()));
            minSectionY = level.getMinSectionY() + (yFrom - level.getMinY()) / 16;
            heightSections = Math.max(1, (yTo - yFrom + 1 + 15) / 16);
            heightSections = Math.min(heightSections, level.getSectionsCount());
        }

        if (totalCols == 0) return;

        int budget = SWEEP_BUDGET;
        boolean wantShafts = kindOn(Kind.SHAFT) || kindOn(Kind.COVERED_SHAFT);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        while (budget > 0 && sweepCol < totalCols) {
            int col = sweepCol;
            int dx = col % cols;
            int dz = col / cols;
            int chunkX = (cx0 + dx) << 4;
            int chunkZ = (cz0 + dz) << 4;

            if (sweepSection >= heightSections) {
                sweepSection = 0;
                sweepOffset = 0;
                sweepCol++;
                continue;
            }

            int sectionY = minSectionY + sweepSection;
            LevelChunk chunk = level.getChunkSource().getChunk(chunkX >> 4, chunkZ >> 4, ChunkStatus.FULL, false);
            if (chunk == null) {
                sweepSection = 0;
                sweepOffset = 0;
                sweepCol++;
                continue;
            }

            int baseY = sectionY * 16;
            while (budget > 0 && sweepOffset < 4096) {
                int off = sweepOffset++;
                int lx = off & 15;
                int lz = (off >> 4) & 15;
                int ly = (off >> 8) & 15;
                int y = baseY + ly;
                budget--;

                BlockState state = chunk.getBlockState(m.set(chunkX + lx, y, chunkZ + lz));
                // no immutable allocation unless something was actually found
                if (wantShafts) {
                    detectShaft(state, chunkX + lx, y, chunkZ + lz, level, m);
                }
                Kind kind = classify(state, chunkX + lx, y, chunkZ + lz, level, m);
                if (kind != null && kindOn(kind)) {
                    addFind(m.immutable(), kind);
                }
            }
            if (sweepOffset >= 4096) {
                sweepOffset = 0;
                sweepSection++;
            }
        }

        if (sweepCol >= totalCols) {
            sweepCol = -1;
        }
    }

    private void addFind(BlockPos pos, Kind kind) {
        if (found.size() >= MAX_BLOCKS) return;
        if (found.putIfAbsent(pos.immutable(), kind) == null) {
            notifyFind(kind, pos);
        }
    }

    // ------------------------------------------------------------------
    // Detection
    // ------------------------------------------------------------------

    private boolean passable(BlockState state) {
        if (state.isAir()) return true;
        return waterCounts.getValue() && !state.getFluidState().isEmpty();
    }

    /** True when the 4 horizontal neighbors of (x,y,z) are full solid blocks. */
    private boolean solidSideWalls(int x, int y, int z, ClientLevel level, BlockPos.MutableBlockPos m) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX();
            int nz = z + d.getStepZ();
            BlockState side = level.getBlockState(m.set(nx, y, nz));
            if (passable(side)) return false;
            if (!side.isRedstoneConductor(level, m)) return false;
        }
        return true;
    }

    /** Detects a 1x1 passable shaft starting at (x,y,z) (floor below is solid). */
    private void detectShaft(BlockState state, int x, int y, int z, ClientLevel level, BlockPos.MutableBlockPos m) {
        if (y >= maxY.getValue().intValue()) return;
        BlockState below = level.getBlockState(m.set(x, y - 1, z));
        if (passable(below)) return;
        if (!passable(state)) return;
        if (!solidSideWalls(x, y, z, level, m)) return;

        int depth = 1;
        int yy = y + 1;
        while (depth < 96 && yy < maxY.getValue().intValue()) {
            BlockState next = level.getBlockState(m.set(x, yy, z));
            if (!passable(next)) break;
            if (!solidSideWalls(x, yy, z, level, m)) break;
            depth++;
            yy++;
        }
        if (depth >= minShaftDepth.getValue().intValue()) {
            addShaft(x, y, z, depth);
        }
    }

    private void addShaft(int x, int baseY, int z, int depth) {
        BlockPos key = new BlockPos(x, baseY, z);
        synchronized (shafts) {
            for (Shaft s : shafts) {
                if (s.x == x && s.z == z && Math.abs(s.baseY - baseY) <= 2) return;
            }
            if (shafts.size() >= MAX_SHAFTS) return;
            boolean covered = false;
            int coverY = baseY + depth;
            if (mc.level != null) {
                BlockPos coverPos = new BlockPos(x, coverY, z);
                BlockState cover = mc.level.getBlockState(coverPos);
                if (!passable(cover) && cover.isRedstoneConductor(mc.level, coverPos)) {
                    covered = looksPlaced(cover, x, coverY, z);
                }
            }
            shafts.add(new Shaft(x, baseY, z, depth, covered));
            notifyFind(covered ? Kind.COVERED_SHAFT : Kind.SHAFT, key);
        }
    }

    /** Cover heuristic: common building blocks, or a lone block of its type. */
    private boolean looksPlaced(BlockState cover, int x, int y, int z) {
        String id = cover.getBlock().getDescriptionId().toLowerCase(Locale.ROOT);
        if (id.contains("cobblestone") || id.contains("stone_brick") || id.contains("plank")
                || id.contains("log") || id.contains("wool") || id.contains("concrete")
                || id.contains("terracotta") || id.contains("glass")) {
            return true;
        }
        int same = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState neighbor = mc.level.getBlockState(new BlockPos(x + d.getStepX(), y, z + d.getStepZ()));
            if (neighbor.getBlock() == cover.getBlock()) same++;
        }
        return same < 2;
    }

    private Kind classify(BlockState state, int x, int y, int z,
                          ClientLevel level, BlockPos.MutableBlockPos m) {
        Block b = state.getBlock();
        if (b == Blocks.DEEPSLATE) {
            if (state.hasProperty(BlockStateProperties.AXIS)
                    && state.getValue(BlockStateProperties.AXIS) != Direction.Axis.Y) {
                return Kind.ROTATED_DEEPSLATE;
            }
            // natural deepslate only exists below y=8 — anything above that was placed
            if (y >= 8 && y <= 128) {
                return Kind.DEEPSLATE;
            }
            return null;
        }
        if (b == Blocks.POLISHED_DEEPSLATE || b == Blocks.DEEPSLATE_BRICKS
                || b == Blocks.DEEPSLATE_TILES || b == Blocks.CHISELED_DEEPSLATE) {
            if (state.hasProperty(BlockStateProperties.AXIS)
                    && state.getValue(BlockStateProperties.AXIS) != Direction.Axis.Y) {
                return Kind.ROTATED_DEEPSLATE;
            }
            return null;
        }
        if (state.is(Blocks.COBBLED_DEEPSLATE)) return Kind.COBBLED_DEEPSLATE;
        if (state.is(Blocks.PISTON) || state.is(Blocks.STICKY_PISTON)) return Kind.PISTON;
        if (state.is(Blocks.PISTON_HEAD)) return Kind.PISTON_HEAD;
        if ((state.is(Blocks.BEEHIVE) || state.is(Blocks.BEE_NEST))
                && state.hasProperty(BeehiveBlock.HONEY_LEVEL)
                && state.getValue(BeehiveBlock.HONEY_LEVEL) >= minHoney.getValue().intValue()) {
            return Kind.BEEHIVE;
        }
        if (state.is(Blocks.SWEET_BERRY_BUSH)
                && state.hasProperty(SweetBerryBushBlock.AGE)
                && state.getValue(SweetBerryBushBlock.AGE) >= minBerryAge.getValue().intValue()) {
            return Kind.BERRY;
        }
        if (state.is(Blocks.POINTED_DRIPSTONE)) {
            return detectDripstone(state, x, y, z, level, m);
        }
        if (state.is(Blocks.VINE)) {
            BlockState below = level.getBlockState(m.set(x, y - 1, z));
            if (!below.isAir() && !below.is(Blocks.VINE)) {
                return Kind.VINE;
            }
            return null;
        }
        if (state.getLightEmission() >= minLight.getValue().intValue()) {
            if (excludeNaturalLight.getValue() && (state.is(Blocks.LAVA) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE))) {
                return null;
            }
            return Kind.LIGHT;
        }
        return null;
    }

    private Kind detectDripstone(BlockState state, int x, int y, int z,
                                 ClientLevel level, BlockPos.MutableBlockPos m) {
        if (!state.hasProperty(PointedDripstoneBlock.TIP_DIRECTION)) return null;
        Direction tip = state.getValue(PointedDripstoneBlock.TIP_DIRECTION);
        if (stalactites.getValue() && tip == Direction.DOWN) {
            int len = 1;
            int yy = y - 1;
            while (len < 40) {
                BlockState above = level.getBlockState(m.set(x, yy, z));
                if (above.is(Blocks.POINTED_DRIPSTONE)
                        && above.getValue(PointedDripstoneBlock.TIP_DIRECTION) == Direction.DOWN) {
                    len++;
                    yy--;
                } else {
                    break;
                }
            }
            if (len >= minStalactite.getValue().intValue()) {
                return Kind.DRIPSTONE;
            }
        }
        if (stalagmites.getValue() && tip == Direction.UP) {
            int len = 1;
            int yy = y + 1;
            while (len < 40) {
                BlockState below = level.getBlockState(m.set(x, yy, z));
                if (below.is(Blocks.POINTED_DRIPSTONE)
                        && below.getValue(PointedDripstoneBlock.TIP_DIRECTION) == Direction.UP) {
                    len++;
                    yy++;
                } else {
                    break;
                }
            }
            if (len >= minStalagmite.getValue().intValue()) {
                return Kind.DRIPSTONE;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Prune + notify
    // ------------------------------------------------------------------

    private void prune() {
        if (mc.player == null) {
            found.clear();
            shafts.clear();
            return;
        }
        double maxSq = Math.pow(scanRadius.getValue().doubleValue() * 16.0 + 32.0, 2);
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        found.entrySet().removeIf(e -> distSq(e.getKey(), px, py, pz) > maxSq);
        synchronized (shafts) {
            shafts.removeIf(s -> distSq(s.x + 0.5, s.baseY + s.depth / 2.0, s.z + 0.5, px, py, pz) > maxSq);
            if (shafts.size() > MAX_SHAFTS) {
                shafts.sort((a, b) -> Double.compare(
                        distSq(b.x + 0.5, b.baseY, b.z + 0.5, px, py, pz),
                        distSq(a.x + 0.5, a.baseY, a.z + 0.5, px, py, pz)));
                while (shafts.size() > MAX_SHAFTS) {
                    shafts.remove(shafts.size() - 1);
                }
            }
        }
    }

    private static double distSq(BlockPos pos, double x, double y, double z) {
        return distSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, x, y, z);
    }

    private static double distSq(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x1 - x2;
        double dy = y1 - y2;
        double dz = z1 - z2;
        return dx * dx + dy * dy + dz * dz;
    }

    private void notifyFind(Kind kind, BlockPos pos) {
        if (!notify.getValue() || mc.player == null) return;
        long now = System.currentTimeMillis();
        if (now - lastNotifyAt < 6000) return;
        lastNotifyAt = now;
        int dist = (int) Math.round(Math.sqrt(distSq(pos, mc.player.getX(), mc.player.getY(), mc.player.getZ())));
        String msg = kind.display + " at " + pos.getX() + " " + pos.getY() + " " + pos.getZ()
                + " (" + dist + "m)";
        NotificationManager.push("StashFinder", msg, NotificationManager.Type.INFO, 5000);
        ChatUtils.info("§e[StashFinder] §f" + msg);
    }

    // ------------------------------------------------------------------
    // Render
    // ------------------------------------------------------------------

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;
        boolean drawFilled = filled.getValue();
        boolean drawOutline = outline.getValue();
        if (!drawFilled && !drawOutline) return;

        try {
            Vec3 cam = mc.gameRenderer.getMainCamera().position();
            PoseStack.Pose pose = new PoseStack.Pose();
            RenderType quadType = drawFilled ? WorldXray.quads() : null;
            RenderType lineType = drawOutline ? WorldXray.lines() : null;
            VertexConsumer quad = quadType != null
                    ? new BufferBuilder(new ByteBufferBuilder(8192), quadType.mode(), quadType.format()) : null;
            VertexConsumer line = lineType != null
                    ? new BufferBuilder(new ByteBufferBuilder(8192), lineType.mode(), lineType.format()) : null;

            double maxSq = Math.pow(scanRadius.getValue().doubleValue() * 16.0 + 48.0, 2);
            double px = mc.player.getX();
            double py = mc.player.getY();
            double pz = mc.player.getZ();
            int drawn = 0;

            for (Map.Entry<BlockPos, Kind> e : found.entrySet()) {
                Kind kind = e.getValue();
                if (!kindOn(kind)) continue;
                if (distSq(e.getKey(), px, py, pz) > maxSq) continue;
                ColorSetting color = kindColors[kind.ordinal()];
                drawUnit(pose, quad, quadType != null, line, lineType != null, e.getKey(), cam, color, 0.4f);
                drawn++;
            }

            synchronized (shafts) {
                for (Shaft s : shafts) {
                    Kind kind = s.covered ? Kind.COVERED_SHAFT : Kind.SHAFT;
                    if (!kindOn(kind)) continue;
                    if (distSq(s.x + 0.5, s.baseY + s.depth / 2.0, s.z + 0.5, px, py, pz) > maxSq) continue;
                    ColorSetting color = kindColors[kind.ordinal()];
                    drawBoxFacesEdges(pose, quad, quadType != null, line, lineType != null,
                            s.x, s.baseY, s.z, s.x + 1, s.baseY + s.depth, s.z + 1, cam, color, 0.35f);
                    if (s.covered) {
                        drawBoxFacesEdges(pose, quad, quadType != null, line, lineType != null,
                                s.x, s.baseY + s.depth, s.z, s.x + 1, s.baseY + s.depth + 1, s.z + 1,
                                cam, color, 0.5f);
                    }
                    drawn++;
                }
            }

            if (quad != null && drawn > 0) quadType.draw(((BufferBuilder) quad).buildOrThrow());
            if (line != null && drawn > 0) lineType.draw(((BufferBuilder) line).buildOrThrow());
        } catch (Throwable t) {
            ChatUtils.error("StashFinder render: " + t);
        }
    }

    private void drawUnit(PoseStack.Pose pose, VertexConsumer quad, boolean q, VertexConsumer line, boolean l,
                          BlockPos p, Vec3 cam, ColorSetting color, float fillAlpha) {
        drawBoxFacesEdges(pose, quad, q, line, l,
                p.getX() - 0.002, p.getY() - 0.002, p.getZ() - 0.002,
                p.getX() + 1.002, p.getY() + 1.002, p.getZ() + 1.002,
                cam, color, fillAlpha);
    }

    private void drawBoxFacesEdges(PoseStack.Pose pose, VertexConsumer quad, boolean q, VertexConsumer line, boolean l,
                                   double x1, double y1, double z1, double x2, double y2, double z2,
                                   Vec3 cam, ColorSetting color, float fillAlpha) {
        float r = color.getRed() / 255f;
        float g = color.getGreen() / 255f;
        float b = color.getBlue() / 255f;
        float minX = (float) (x1 - cam.x);
        float minY = (float) (y1 - cam.y);
        float minZ = (float) (z1 - cam.z);
        float maxX = (float) (x2 - cam.x);
        float maxY = (float) (y2 - cam.y);
        float maxZ = (float) (z2 - cam.z);

        if (q) {
            quad(pose, quad, minX, maxY, minZ, maxX, maxY, minZ, maxX, minY, minZ, minX, minY, minZ, r, g, b, fillAlpha);
            quad(pose, quad, minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, fillAlpha);
            quad(pose, quad, minX, maxY, minZ, minX, maxY, maxZ, minX, minY, maxZ, minX, minY, minZ, r, g, b, fillAlpha);
            quad(pose, quad, maxX, maxY, maxZ, maxX, maxY, minZ, maxX, minY, minZ, maxX, minY, maxZ, r, g, b, fillAlpha);
            quad(pose, quad, minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ, r, g, b, fillAlpha);
            quad(pose, quad, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, fillAlpha);
        }
        if (l) {
            line(pose, line, minX, minY, minZ, maxX, minY, minZ, r, g, b, 1f);
            line(pose, line, maxX, minY, minZ, maxX, minY, maxZ, r, g, b, 1f);
            line(pose, line, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, 1f);
            line(pose, line, minX, minY, maxZ, minX, minY, minZ, r, g, b, 1f);
            line(pose, line, minX, maxY, minZ, maxX, maxY, minZ, r, g, b, 1f);
            line(pose, line, maxX, maxY, minZ, maxX, maxY, maxZ, r, g, b, 1f);
            line(pose, line, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, 1f);
            line(pose, line, minX, maxY, maxZ, minX, maxY, minZ, r, g, b, 1f);
            line(pose, line, minX, minY, minZ, minX, maxY, minZ, r, g, b, 1f);
            line(pose, line, maxX, minY, minZ, maxX, maxY, minZ, r, g, b, 1f);
            line(pose, line, maxX, minY, maxZ, maxX, maxY, maxZ, r, g, b, 1f);
            line(pose, line, minX, minY, maxZ, minX, maxY, maxZ, r, g, b, 1f);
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

    private void line(PoseStack.Pose pose, VertexConsumer c,
                      float x1, float y1, float z1, float x2, float y2, float z2,
                      float r, float g, float b, float a) {
        c.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
        c.addVertex(pose, x2, y2, z2).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
    }

    private static class Shaft {
        final int x;
        final int baseY;
        final int z;
        final int depth;
        final boolean covered;

        Shaft(int x, int baseY, int z, int depth, boolean covered) {
            this.x = x;
            this.baseY = baseY;
            this.z = z;
            this.depth = depth;
            this.covered = covered;
        }
    }
}
