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
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ChunkFinder — Donut SMP base signal at chunk granularity.
 *
 * Flags a whole chunk when it contains a fully-honeyed beehive or bee nest
 * (honey level 5 — never natural, so it marks an active base). Chunks are
 * re-checked continuously but only after they have been loaded for a while,
 * so streaming chunks can't cause false flags. Nearby flagged chunks merge
 * into one marker so a base doesn't spam markers. The marker is a flat
 * 16x16 quad at a fixed height so you can find the chunk while flying.
 */
public class ChunkFinder extends Module {

    private static final int MIN_CHUNK_AGE_TICKS = 200;
    private static final int CHUNKS_PER_TICK = 8;

    private final NumberSetting scanRadius = new NumberSetting("Scan Radius", "Scan radius in chunks", 8.0, 2.0, 16.0, 1.0);
    private final NumberSetting mergeRadius = new NumberSetting("Merge Radius", "Flagged chunks within this many chunks merge into one marker", 4.0, 1.0, 8.0, 1.0);
    private final NumberSetting markerY = new NumberSetting("Marker Y", "Height of the chunk marker quad", 55.0, -64.0, 319.0, 1.0);
    private final ColorSetting color = new ColorSetting("Color", "Marker color", 0xFF42E8FF);
    private final BooleanSetting notify = new BooleanSetting("Notify", "Popup when a new chunk is flagged", true);

    private final Set<Long> flagged = ConcurrentHashMap.newKeySet();
    private final Map<Long, Integer> firstLoadedTicks = new ConcurrentHashMap<>();
    private volatile Set<Long> displayChunks = Set.of();

    private int cursor = 0;
    private int tickCounter = 0;
    private int lastMergeRadius = -1;
    private boolean dirty = false;
    private long lastNotifyAt = 0;

    private static final Minecraft mc = Minecraft.getInstance();

    public ChunkFinder() {
        super("ChunkFinder", "Flags chunks containing fully-honeyed beehives and merges nearby ones into one marker", Category.RENDER);
        mergeRadius.onChange(v -> {
            dirty = true;
            lastMergeRadius = -1;
        });
        addSettings(scanRadius, mergeRadius, markerY, color, notify);
    }

    @Override
    protected void onEnable() {
        clear();
    }

    @Override
    protected void onDisable() {
        clear();
    }

    private void clear() {
        flagged.clear();
        firstLoadedTicks.clear();
        displayChunks = Set.of();
        cursor = 0;
        dirty = false;
    }

    // ------------------------------------------------------------------
    // Scan
    // ------------------------------------------------------------------

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null || !isEnabled()) return;
        try {
            scanTick();
        } catch (Throwable t) {
            ChatUtils.error("ChunkFinder scan: " + t);
            dirty = true;
        }
    }

    private void scanTick() {
        ClientLevel level = (ClientLevel) mc.level;
        tickCounter++;
        int radius = (int) scanRadius.getValue().doubleValue();
        int cols = radius * 2 + 1;
        int total = cols * cols;

        int pcx = mc.player.chunkPosition().x();
        int pcz = mc.player.chunkPosition().z();

        // prune flags + age entries that left the scanned area
        if (tickCounter % 100 == 0) {
            flagged.removeIf(key -> {
                int dx = Math.abs(chunkX(key) - pcx);
                int dz = Math.abs(chunkZ(key) - pcz);
                return dx > radius || dz > radius;
            });
            firstLoadedTicks.entrySet().removeIf(e -> {
                int dx = Math.abs(chunkX(e.getKey()) - pcx);
                int dz = Math.abs(chunkZ(e.getKey()) - pcz);
                return dx > radius || dz > radius;
            });
        }

        int scanned = 0;
        while (scanned < CHUNKS_PER_TICK) {
            int index = cursor;
            cursor = (cursor + 1) % total;
            int dx = index % cols - radius;
            int dz = index / cols - radius;
            int cx = pcx + dx;
            int cz = pcz + dz;
            long key = chunkKey(cx, cz);
            scanned++;

            LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
            if (chunk == null) {
                continue;
            }

            int firstSeen = firstLoadedTicks.computeIfAbsent(key, k -> tickCounter);
            if (tickCounter - firstSeen < MIN_CHUNK_AGE_TICKS) {
                continue;
            }

            boolean honey = chunkHasFullHive(chunk);
            if (honey) {
                if (flagged.add(key)) {
                    dirty = true;
                    notifyFlag(cx, cz);
                }
            } else if (flagged.remove(key)) {
                dirty = true;
            }
        }

        if (dirty) {
            rebuildDisplay();
            dirty = false;
        }
    }

    /** Beehives/bee nests are block entities, so the check is cheap per chunk. */
    private boolean chunkHasFullHive(LevelChunk chunk) {
        for (var entry : chunk.getBlockEntities().entrySet()) {
            if (!(entry.getValue() instanceof BeehiveBlockEntity)) continue;
            BlockState state = chunk.getBlockState(entry.getKey());
            if (state.hasProperty(BeehiveBlock.HONEY_LEVEL)
                    && state.getValue(BeehiveBlock.HONEY_LEVEL) == 5) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Cluster merge
    // ------------------------------------------------------------------

    private void rebuildDisplay() {
        int merge = mergeRadius.getValue().intValue();
        if (merge != lastMergeRadius) {
            lastMergeRadius = merge;
        }
        Set<Long> out = new HashSet<>();
        Set<Long> visited = new HashSet<>();
        for (long start : flagged) {
            if (!visited.add(start)) continue;
            ArrayDeque<Long> queue = new ArrayDeque<>();
            queue.add(start);
            long sumX = chunkX(start);
            long sumZ = chunkZ(start);
            int count = 1;
            while (!queue.isEmpty()) {
                long cur = queue.poll();
                int cx = chunkX(cur);
                int cz = chunkZ(cur);
                for (int ox = -merge; ox <= merge; ox++) {
                    for (int oz = -merge; oz <= merge; oz++) {
                        if (ox == 0 && oz == 0) continue;
                        long nk = chunkKey(cx + ox, cz + oz);
                        if (flagged.contains(nk) && visited.add(nk)) {
                            queue.add(nk);
                            sumX += cx + ox;
                            sumZ += cz + oz;
                            count++;
                        }
                    }
                }
            }
            out.add(chunkKey((int) Math.round((double) sumX / count), (int) Math.round((double) sumZ / count)));
        }
        displayChunks = Set.copyOf(out);
    }

    private void notifyFlag(int cx, int cz) {
        if (!notify.getValue()) return;
        long now = System.currentTimeMillis();
        if (now - lastNotifyAt < 8000) return;
        lastNotifyAt = now;
        String msg = "Full hive chunk at X " + (cx * 16 + 8) + " Z " + (cz * 16 + 8);
        NotificationManager.push("ChunkFinder", msg, NotificationManager.Type.INFO, 6000);
        ChatUtils.info("§e[ChunkFinder] §f" + msg);
    }

    // ------------------------------------------------------------------
    // Render
    // ------------------------------------------------------------------

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        Set<Long> chunks = displayChunks;
        if (chunks.isEmpty() || mc.level == null || mc.player == null) return;

        try {
            Vec3 cam = mc.gameRenderer.getMainCamera().position();
            PoseStack.Pose pose = new PoseStack.Pose();
            RenderType quadType = WorldXray.quads();
            RenderType lineType = WorldXray.lines();
            VertexConsumer quad = new BufferBuilder(new ByteBufferBuilder(4096), quadType.mode(), quadType.format());
            VertexConsumer line = new BufferBuilder(new ByteBufferBuilder(4096), lineType.mode(), lineType.format());

            int y = markerY.getValue().intValue();
            double maxSq = Math.pow(scanRadius.getValue().doubleValue() * 16.0 + 32.0, 2);
            float r = color.getRed() / 255f;
            float g = color.getGreen() / 255f;
            float b = color.getBlue() / 255f;
            int drawn = 0;

            for (long key : chunks) {
                int cx = chunkX(key);
                int cz = chunkZ(key);
                double centerX = cx * 16 + 8;
                double centerZ = cz * 16 + 8;
                double dx = centerX - mc.player.getX();
                double dz = centerZ - mc.player.getZ();
                if (dx * dx + dz * dz > maxSq) continue;

                float minX = (float) (cx * 16 - cam.x);
                float minZ = (float) (cz * 16 - cam.z);
                float maxX = minX + 16.0f;
                float maxZ = minZ + 16.0f;
                float my = (float) (y - cam.y);

                quad.addVertex(pose, minX, my, minZ).setColor(r, g, b, 0.75f);
                quad.addVertex(pose, minX, my, maxZ).setColor(r, g, b, 0.75f);
                quad.addVertex(pose, maxX, my, maxZ).setColor(r, g, b, 0.75f);
                quad.addVertex(pose, maxX, my, minZ).setColor(r, g, b, 0.75f);

                edge(pose, line, minX, my, minZ, minX, my, maxZ, r, g, b, 1f);
                edge(pose, line, minX, my, maxZ, maxX, my, maxZ, r, g, b, 1f);
                edge(pose, line, maxX, my, maxZ, maxX, my, minZ, r, g, b, 1f);
                edge(pose, line, maxX, my, minZ, minX, my, minZ, r, g, b, 1f);
                drawn++;
            }

            if (drawn > 0) {
                quadType.draw(((BufferBuilder) quad).buildOrThrow());
                lineType.draw(((BufferBuilder) line).buildOrThrow());
            }
        } catch (Throwable t) {
            ChatUtils.error("ChunkFinder render: " + t);
        }
    }

    private void edge(PoseStack.Pose pose, VertexConsumer c,
                      float x1, float y1, float z1, float x2, float y2, float z2,
                      float r, float g, float b, float a) {
        c.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
        c.addVertex(pose, x2, y2, z2).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
    }

    private static long chunkKey(int cx, int cz) {
        return (long) cx << 32 | (cz & 0xFFFFFFFFL);
    }

    private static int chunkX(long key) {
        return (int) (key >> 32);
    }

    private static int chunkZ(long key) {
        return (int) key;
    }
}
