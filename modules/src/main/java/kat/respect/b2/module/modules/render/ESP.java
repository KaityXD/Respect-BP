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
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * ESP — world-space box highlighting for players, mobs, animals, crystals,
 * item drops and tile entities (chests, shulkers, spawners, ...).
 *
 * Entity boxes follow their smoothed client-side position every frame;
 * tile entities are cached by a periodic chunk scan so rendering never
 * touches chunk data per-frame.
 */
public class ESP extends Module {

    // tile kinds — colors/toggles are indexed by ordinal
    private enum TileKind {
        CHEST("Chests", 0xFFE8B339), ENDER_CHEST("Ender Chests", 0xFFB339E8),
        SHULKER("Shulkers", 0xFFE87CA8), BARREL("Barrels", 0xFF8A6A45),
        HOPPER("Hoppers", 0xFF9B9B9B), DISPENSER("Dispensers", 0xFFB0B0B0),
        FURNACE("Furnaces", 0xFF808080), SPAWNER("Spawners", 0xFFFF4848);

        final String display;
        final int color;

        TileKind(String display, int color) {
            this.display = display;
            this.color = color;
        }
    }

    private final BooleanSetting showPlayers = new BooleanSetting("Players", "Highlight nearby players", true);
    private final BooleanSetting showHostiles = new BooleanSetting("Hostiles", "Highlight hostile mobs", true);
    private final BooleanSetting showAnimals = new BooleanSetting("Animals", "Highlight passive mobs", false);
    private final BooleanSetting showCrystals = new BooleanSetting("Crystals", "Highlight end crystals", true);
    private final BooleanSetting showItems = new BooleanSetting("Item Drops", "Highlight dropped items", false);
    private final BooleanSetting ignoreSelf = new BooleanSetting("Ignore Self", "Don't highlight yourself", true);
    private final BooleanSetting ignoreInvisible = new BooleanSetting("Ignore Invisible", "Don't highlight invisible entities", true);

    // stash-signal entity groups (Donut SMP: villagers/traders/llamas/pillagers
    // near hidden bases, drowned holding tridents, anything invisible)
    private final BooleanSetting showVillagers = new BooleanSetting("Villagers", "Highlight villagers + zombie villagers", false);
    private final BooleanSetting showTraders = new BooleanSetting("Traders", "Highlight wandering traders", false);
    private final BooleanSetting showLlamas = new BooleanSetting("Llamas", "Highlight llamas", false);
    private final BooleanSetting showPillagers = new BooleanSetting("Pillagers", "Highlight pillagers separately", false);
    private final BooleanSetting showDrownedTrident = new BooleanSetting("Drowned Trident", "Highlight drowned holding tridents", false);
    private final BooleanSetting showInvisible = new BooleanSetting("Invisible", "Highlight invisible entities", false);

    private final BooleanSetting filled = new BooleanSetting("Filled", "Draw translucent fill", true);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Draw opaque outline", true);
    private final BooleanSetting tracers = new BooleanSetting("Tracers", "Draw lines toward highlighted targets", false);
    private final NumberSetting range = new NumberSetting("Range", "Detection range in blocks", 128.0, 8.0, 256.0, 8.0);
    private final NumberSetting alpha = new NumberSetting("Fill Opacity", "Fill alpha (0-255)", 55.0, 0.0, 255.0, 5.0);

    private final ColorSetting playerColor = new ColorSetting("Player Color", "", 0xFFFF5555);
    private final ColorSetting hostileColor = new ColorSetting("Hostile Color", "", 0xFFFF5533);
    private final ColorSetting animalColor = new ColorSetting("Animal Color", "", 0xFF55FF55);
    private final ColorSetting crystalColor = new ColorSetting("Crystal Color", "", 0xFFFF55FF);
    private final ColorSetting itemColor = new ColorSetting("Item Color", "", 0xFFFFFF55);
    private final ColorSetting villagerColor = new ColorSetting("Villager Color", "", 0xFFB06050);
    private final ColorSetting traderColor = new ColorSetting("Trader Color", "", 0xFF55AAFF);
    private final ColorSetting llamaColor = new ColorSetting("Llama Color", "", 0xFFFFB060);
    private final ColorSetting pillagerColor = new ColorSetting("Pillager Color", "", 0xFFAA55AA);
    private final ColorSetting drownedColor = new ColorSetting("Drowned Color", "", 0xFF55FFAA);
    private final ColorSetting invisibleColor = new ColorSetting("Invisible Color", "", 0xFFFFFFFF);

    private final BooleanSetting[] tileToggles = new BooleanSetting[TileKind.values().length];
    private final ColorSetting[] tileColors = new ColorSetting[TileKind.values().length];

    /** Cached tile entities within scan range, refreshed periodically. */
    private final List<TilePos> tileCache = new ArrayList<>();
    private int scanCooldown = 0;
    private static final int SCAN_INTERVAL_TICKS = 20;
    private static final int MAX_TILES = 1500;

    private static final Minecraft mc = Minecraft.getInstance();

    // last-frame draw stats + error reporting (EventBus swallows exceptions, so
    // surface them to chat or ESP looks "completely broken" with no trace)
    private int lastFrameEntities = 0;
    private int lastFrameTiles = 0;
    private int lastFrameErrors = 0;
    private int statTimer = 0;
    private long lastErrorAt = 0;
    private boolean announcedDraw = false;

    public ESP() {
        super("ESP", "World-space highlights for players, mobs and tile entities", Category.RENDER);
        for (TileKind kind : TileKind.values()) {
            boolean defOn = kind != TileKind.HOPPER && kind != TileKind.DISPENSER;
            tileToggles[kind.ordinal()] = new BooleanSetting(kind.display, "", defOn);
            tileColors[kind.ordinal()] = new ColorSetting(kind.display + " Color", "", kind.color);
        }
        addSettings(
                showPlayers, showHostiles, showAnimals, showCrystals, showItems,
                showVillagers, showTraders, showLlamas, showPillagers, showDrownedTrident, showInvisible,
                ignoreSelf, ignoreInvisible,
                filled, outline, tracers, range, alpha,
                playerColor, hostileColor, animalColor, crystalColor, itemColor,
                villagerColor, traderColor, llamaColor, pillagerColor, drownedColor, invisibleColor);
        addSettings(tileToggles);
        addSettings(tileColors);
    }

    @Override
    protected void onEnable() {
        announcedDraw = false;
        lastFrameErrors = 0;
    }

    @Override
    protected void onDisable() {
        synchronized (tileCache) {
            tileCache.clear();
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null) return;
        if (--scanCooldown > 0) return;
        scanCooldown = SCAN_INTERVAL_TICKS;
        try {
            scanTiles();
        } catch (Throwable t) {
            reportError("tile scan: " + t);
        }
        if (--statTimer <= 0) {
            statTimer = 100;
            reportStats();
        }
    }

    private void reportError(String what) {
        long now = System.currentTimeMillis();
        if (now - lastErrorAt < 5000) return;
        lastErrorAt = now;
        lastFrameErrors++;
        System.err.println("[ESP] error: " + what);
        kat.respect.b2.util.ChatUtils.error("ESP: " + what);
    }

    /** Prints a short status line so enable/disable can be verified without visual feedback. */
    private void reportStats() {
        if (!isEnabled()) return;
        if (lastFrameEntities == 0 && lastFrameTiles == 0) {
            kat.respect.b2.util.ChatUtils.warn("ESP: nothing in range (" + range.getValue().intValue()
                    + " blocks, " + tileCache.size() + " tiles cached" + ")");
        }
    }

    private static double distSq(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x1 - x2;
        double dy = y1 - y2;
        double dz = z1 - z2;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Periodically scans loaded chunks around the player for interesting tile entities. */
    private void scanTiles() {
        int radius = Math.max(16, (int) Math.ceil(range.getValue().doubleValue()));
        BlockPos center = mc.player.blockPosition();
        List<TilePos> fresh = new ArrayList<>();
        double maxDistSq = radius * radius;

        int chunkRadius = Math.min(radius / 16 + 2, 8);
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int cx = (center.getX() >> 4) + dx;
                int cz = (center.getZ() >> 4) + dz;
                LevelChunk chunk = ((ClientLevel) mc.level).getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (distSq(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5) > maxDistSq) continue;
                    TileKind kind = classifyTile(entry.getValue());
                    if (kind != null) {
                        if (fresh.size() >= MAX_TILES) {
                            return;
                        }
                        fresh.add(new TilePos(pos.immutable(), kind));
                    }
                }
            }
        }

        synchronized (tileCache) {
            tileCache.clear();
            tileCache.addAll(fresh);
        }
    }

    private TileKind classifyTile(BlockEntity be) {
        if (be instanceof ChestBlockEntity) return TileKind.CHEST;
        if (be instanceof EnderChestBlockEntity) return TileKind.ENDER_CHEST;
        if (be instanceof ShulkerBoxBlockEntity) return TileKind.SHULKER;
        if (be instanceof BarrelBlockEntity) return TileKind.BARREL;
        if (be instanceof HopperBlockEntity) return TileKind.HOPPER;
        if (be instanceof DispenserBlockEntity) return TileKind.DISPENSER;
        if (be instanceof AbstractFurnaceBlockEntity) return TileKind.FURNACE;
        if (be instanceof SpawnerBlockEntity) return TileKind.SPAWNER;
        return null;
    }

    private boolean tileVisible(TileKind kind) {
        return tileToggles[kind.ordinal()].getValue();
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;
        boolean drawFilled = filled.getValue();
        boolean drawOutline = outline.getValue();
        boolean drawTracers = tracers.getValue();
        if (!drawFilled && !drawOutline && !drawTracers) return;
        if (!anyTarget()) return;

        try {
            renderFrame(drawFilled, drawOutline, drawTracers);
        } catch (Throwable t) {
            reportError("render: " + t);
        }
    }

    private void renderFrame(boolean drawFilled, boolean drawOutline, boolean drawTracers) {
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        PoseStack.Pose pose = new PoseStack.Pose();

        RenderType quadType = drawFilled ? WorldXray.quads() : null;
        RenderType lineType = (drawOutline || drawTracers) ? WorldXray.lines() : null;
        VertexConsumer quad = drawFilled
                ? new BufferBuilder(new ByteBufferBuilder(4096), quadType.mode(), quadType.format()) : null;
        VertexConsumer line = lineType != null
                ? new BufferBuilder(new ByteBufferBuilder(4096), lineType.mode(), lineType.format()) : null;

        int drawnEntities = 0;
        int drawnTiles = 0;
        // tracer starts just off the eye so it reads as a screen-center line
        Vec3 tracerAnchor = cam.add(playerLookVec().scale(0.5));

        if (hasEntityTargets()) {
            drawnEntities = renderEntities(cam, pose, quad, drawFilled, line, drawOutline, drawTracers, tracerAnchor);
        }
        synchronized (tileCache) {
            drawnTiles = renderTiles(cam, pose, quad, line, drawOutline);
        }
        lastFrameEntities = drawnEntities;
        lastFrameTiles = drawnTiles;

        if (!announcedDraw && drawnEntities + drawnTiles > 0) {
            announcedDraw = true;
            kat.respect.b2.util.ChatUtils.info("ESP: drawing " + drawnEntities + " entities, "
                    + drawnTiles + " tiles");
        }

        boolean anyDrawn = drawnEntities + drawnTiles > 0;
        boolean linesUsed = anyDrawn && (drawOutline || (drawTracers && drawnEntities > 0));

        if (quad != null && drawFilled && anyDrawn) {
            quadType.draw(((BufferBuilder) quad).buildOrThrow());
        }
        if (line != null && linesUsed) {
            lineType.draw(((BufferBuilder) line).buildOrThrow());
        }
    }

    private Vec3 playerLookVec() {
        float yaw = (float) Math.toRadians(mc.player.getYRot());
        float pitch = (float) Math.toRadians(mc.player.getXRot());
        double x = -Math.sin(yaw) * Math.cos(pitch);
        double y = -Math.sin(pitch);
        double z = Math.cos(yaw) * Math.cos(pitch);
        return new Vec3(x, y, z);
    }

    private boolean anyTarget() {
        return showPlayers.getValue() || showHostiles.getValue() || showAnimals.getValue()
                || showCrystals.getValue() || showItems.getValue() || anyTileOn();
    }

    private boolean anyTileOn() {
        for (BooleanSetting s : tileToggles) {
            if (s.getValue()) return true;
        }
        return false;
    }

    private boolean hasEntityTargets() {
        return showPlayers.getValue() || showHostiles.getValue() || showAnimals.getValue()
                || showCrystals.getValue() || showItems.getValue();
    }

    // ------------------------------------------------------------------
    // Entities
    // ------------------------------------------------------------------

    private int renderEntities(Vec3 cam, PoseStack.Pose pose, VertexConsumer quad, boolean drawFilled,
                               VertexConsumer line, boolean drawOutline, boolean drawTracers, Vec3 tracerAnchor) {
        double radius = range.getValue().doubleValue();
        Player self = mc.player;
        if (radius > 256) radius = 256;
        List<Entity> entities = mc.level.getEntities(
                (Entity) null,
                self.getBoundingBox().inflate(radius),
                e -> isTarget(e));

        int drawn = 0;
        for (Entity e : entities) {
            if (self.distanceTo(e) > radius) continue;

            // invisible entities render with their own highlight when enabled
            boolean invisible = e.isInvisible() && e != self;
            if (e == self && ignoreSelf.getValue()) continue;

            boolean player = e instanceof Player;
            boolean villager = e instanceof net.minecraft.world.entity.npc.villager.Villager
                    || e instanceof net.minecraft.world.entity.monster.zombie.ZombieVillager;
            boolean trader = e instanceof net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
            boolean llama = e instanceof net.minecraft.world.entity.animal.equine.Llama;
            boolean pillager = e instanceof net.minecraft.world.entity.monster.illager.Pillager;
            boolean drownedTrident = e instanceof net.minecraft.world.entity.monster.zombie.Drowned d
                    && (d.getMainHandItem().is(net.minecraft.world.item.Items.TRIDENT)
                    || d.getOffhandItem().is(net.minecraft.world.item.Items.TRIDENT));
            boolean hostile = e instanceof Monster && !(e instanceof Animal);
            boolean animal = e instanceof Animal;
            boolean crystal = e instanceof EndCrystal;
            boolean item = e instanceof ItemEntity;

            ColorSetting color;
            boolean drawAsInvisible = invisible && showInvisible.getValue();
            if (drawAsInvisible) {
                color = invisibleColor;
            } else if (villager) {
                if (!showVillagers.getValue()) continue;
                color = villagerColor;
            } else if (trader) {
                if (!showTraders.getValue()) continue;
                color = traderColor;
            } else if (llama) {
                if (!showLlamas.getValue()) continue;
                color = llamaColor;
            } else if (pillager) {
                if (!showPillagers.getValue()) continue;
                color = pillagerColor;
            } else if (drownedTrident) {
                if (!showDrownedTrident.getValue()) continue;
                color = drownedColor;
            } else if (player) {
                if (ignoreInvisible.getValue() && e.isInvisible()) continue;
                color = playerColor;
            } else if (hostile) {
                color = hostileColor;
            } else if (animal) {
                color = animalColor;
            } else if (crystal) {
                color = crystalColor;
            } else if (item) {
                color = itemColor;
            } else {
                continue;
            }

            AABB box = e.getBoundingBox().inflate(0.02);
            float r = color.getRed() / 255f;
            float g = color.getGreen() / 255f;
            float b = color.getBlue() / 255f;
            float a = alpha.getValue().floatValue() / 255f;

            if (drawFilled && quad != null) {
                drawBoxFaces(pose, quad, box, cam, r, g, b, a);
            }
            if (drawOutline && line != null) {
                drawBoxEdges(pose, line, box, cam, r, g, b, 1f);
            }
            if (drawTracers && line != null) {
                drawTracer(pose, line, tracerAnchor, box.getCenter(), cam, r, g, b, 0.9f);
            }
            drawn++;
        }
        return drawn;
    }

    private boolean isTarget(Entity e) {
        if (e instanceof net.minecraft.world.entity.npc.villager.Villager
                || e instanceof net.minecraft.world.entity.monster.zombie.ZombieVillager) return showVillagers.getValue();
        if (e instanceof net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader) return showTraders.getValue();
        if (e instanceof net.minecraft.world.entity.animal.equine.Llama) return showLlamas.getValue();
        if (e instanceof net.minecraft.world.entity.monster.illager.Pillager) return showPillagers.getValue();
        if (e instanceof net.minecraft.world.entity.monster.zombie.Drowned d
                && (d.getMainHandItem().is(net.minecraft.world.item.Items.TRIDENT)
                || d.getOffhandItem().is(net.minecraft.world.item.Items.TRIDENT))) return showDrownedTrident.getValue();
        if (e instanceof Player) return showPlayers.getValue();
        if (e instanceof EndCrystal) return showCrystals.getValue();
        if (e instanceof ItemEntity) return showItems.getValue();
        if (e instanceof Monster && !(e instanceof Animal)) return showHostiles.getValue();
        if (e instanceof Animal) return showAnimals.getValue();
        return false;
    }

    // ------------------------------------------------------------------
    // Tile entities
    // ------------------------------------------------------------------

    private int renderTiles(Vec3 cam, PoseStack.Pose pose, VertexConsumer quad,
                            VertexConsumer line, boolean drawOutline) {
        Player self = mc.player;
        double maxDist = range.getValue().doubleValue() + 16.0;
        double maxDistSq = maxDist * maxDist;
        int drawn = 0;

        synchronized (tileCache) {
            Iterator<TilePos> it = tileCache.iterator();
            while (it.hasNext()) {
                TilePos t = it.next();
                if (distSq(t.pos.getX() + 0.5, t.pos.getY() + 0.5, t.pos.getZ() + 0.5,
                        self.getX(), self.getY(), self.getZ()) > maxDistSq) {
                    it.remove();
                    continue;
                }
                TileKind kind = t.kind;
                if (!tileVisible(kind)) continue;
                ColorSetting color = tileColors[kind.ordinal()];
                float r = color.getRed() / 255f;
                float g = color.getGreen() / 255f;
                float b = color.getBlue() / 255f;
                float a = alpha.getValue().floatValue() / 255f;

                double minX = t.pos.getX() - cam.x - 0.002;
                double minY = t.pos.getY() - cam.y - 0.002;
                double minZ = t.pos.getZ() - cam.z - 0.002;
                double maxX = minX + 1.004;
                double maxY = minY + 1.004;
                double maxZ = minZ + 1.004;

                if (quad != null) {
                    drawUnitBoxFaces(pose, quad, minX, minY, minZ, maxX, maxY, maxZ, r, g, b, a);
                }
                if (drawOutline && line != null) {
                    drawUnitBoxEdges(pose, line, minX, minY, minZ, maxX, maxY, maxZ, r, g, b, 1f);
                }
                drawn++;
            }
        }
        return drawn;
    }

    // ------------------------------------------------------------------
    // Geometry helpers — vertices are camera-relative world space
    // ------------------------------------------------------------------

    private void drawBoxFaces(PoseStack.Pose pose, VertexConsumer c, AABB box, Vec3 cam,
                              float r, float g, float b, float a) {
        float minX = (float) (box.minX - cam.x);
        float minY = (float) (box.minY - cam.y);
        float minZ = (float) (box.minZ - cam.z);
        float maxX = (float) (box.maxX - cam.x);
        float maxY = (float) (box.maxY - cam.y);
        float maxZ = (float) (box.maxZ - cam.z);
        drawUnitBoxFaces(pose, c, minX, minY, minZ, maxX, maxY, maxZ, r, g, b, a);
    }

    private void drawBoxEdges(PoseStack.Pose pose, VertexConsumer c, AABB box, Vec3 cam,
                              float r, float g, float b, float a) {
        float minX = (float) (box.minX - cam.x);
        float minY = (float) (box.minY - cam.y);
        float minZ = (float) (box.minZ - cam.z);
        float maxX = (float) (box.maxX - cam.x);
        float maxY = (float) (box.maxY - cam.y);
        float maxZ = (float) (box.maxZ - cam.z);
        drawUnitBoxEdges(pose, c, minX, minY, minZ, maxX, maxY, maxZ, r, g, b, a);
    }

    /** Six translucent quad faces of a box (x1..x2, y1..y2, z1..z2). */
    private void drawUnitBoxFaces(PoseStack.Pose pose, VertexConsumer c,
                                  double minX, double minY, double minZ,
                                  double maxX, double maxY, double maxZ,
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

    /** 12 line segments along the box edges. */
    private void drawUnitBoxEdges(PoseStack.Pose pose, VertexConsumer c,
                                  double minX, double minY, double minZ,
                                  double maxX, double maxY, double maxZ,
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

    private void drawTracer(PoseStack.Pose pose, VertexConsumer c, Vec3 from, Vec3 to, Vec3 cam,
                            float r, float g, float b, float a) {
        c.addVertex(pose, (float) (from.x - cam.x), (float) (from.y - cam.y), (float) (from.z - cam.z)).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
        c.addVertex(pose, (float) (to.x - cam.x), (float) (to.y - cam.y), (float) (to.z - cam.z)).setColor(r, g, b, a).setNormal(0.0f, 1.0f, 0.0f).setLineWidth(2.0f);
    }

    private static class TilePos {
        final BlockPos pos;
        final TileKind kind;

        TilePos(BlockPos pos, TileKind kind) {
            this.pos = pos;
            this.kind = kind;
        }
    }
}
