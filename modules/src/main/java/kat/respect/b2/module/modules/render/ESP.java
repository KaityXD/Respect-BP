package kat.respect.b2.module.modules.render;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.util.ProjectionUtil;
import kat.respect.b2.util.TextUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ESP extends Module {

    public enum Style { GLASS, SOLID, OUTLINE }

    private final BooleanSetting showPlayers = new BooleanSetting("Players", "Highlight players", true);
    private final BooleanSetting showHostiles = new BooleanSetting("Hostiles", "Highlight hostile mobs", true);
    private final BooleanSetting showAnimals = new BooleanSetting("Animals", "Highlight passive mobs", false);
    private final BooleanSetting showItems = new BooleanSetting("Item Drops", "Highlight dropped items", false);
    private final BooleanSetting showCrystals = new BooleanSetting("Crystals", "Highlight end crystals", true);
    private final BooleanSetting showPearls = new BooleanSetting("Ender Pearls", "Highlight thrown ender pearls", true);
    private final BooleanSetting showPearlOwner = new BooleanSetting("Pearl Owner", "Show owner of thrown ender pearls", true);
    private final BooleanSetting showInvisible = new BooleanSetting("Invisibles", "Highlight invisible entities", true);
    private final BooleanSetting ignoreSelf = new BooleanSetting("Ignore Self", "Don't highlight the local player in freecam", true);

    private final EnumSetting<Style> style = new EnumSetting<>("Style", "Visual look of the 2D bounding box", Style.GLASS);
    private final BooleanSetting filled = new BooleanSetting("Filled", "Fill inside the box", true);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Draw the outer border", true);
    private final BooleanSetting corners = new BooleanSetting("Corners", "Draw tactical corner accents", true);
    private final BooleanSetting glow = new BooleanSetting("Glow", "Outer glow bloom around the box", true);
    private final BooleanSetting healthBar = new BooleanSetting("Health Bar", "Draw vertical health bar on the left", true);
    private final BooleanSetting showName = new BooleanSetting("Names", "Render entity name above the box", true);
    private final BooleanSetting showDistance = new BooleanSetting("Distance", "Render distance in meters", true);
    private final BooleanSetting tracers = new BooleanSetting("Tracers", "Draw lines from screen bottom to targets", false);

    private final NumberSetting range = new NumberSetting("Range", "Max render distance", 8.0, 128.0, 64.0, 4.0);
    private final NumberSetting fillOpacity = new NumberSetting("Fill Opacity", "Interior opacity for GLASS / SOLID", 0.05, 1.0, 0.45, 0.05);
    private final NumberSetting radius = new NumberSetting("Corner Radius", "Roundness of the box corners", 0.0, 12.0, 4.0, 1.0);

    private final ColorSetting playerColor = new ColorSetting("Player Color", "", 0xFF818CF8);
    private final ColorSetting hostileColor = new ColorSetting("Hostile Color", "", 0xFFFF5C5C);
    private final ColorSetting animalColor = new ColorSetting("Animal Color", "", 0xFF57E389);
    private final ColorSetting itemColor = new ColorSetting("Item Color", "", 0xFFFFC85C);
    private final ColorSetting crystalColor = new ColorSetting("Crystal Color", "", 0xFFE45CFF);
    private final ColorSetting pearlColor = new ColorSetting("Pearl Color", "", 0xFF2DD4BF);
    private final ColorSetting invisibleColor = new ColorSetting("Invisible Color", "", 0xFFB9B9C9);

    private final Map<Integer, Integer> pearlOwners = new ConcurrentHashMap<>();
    private final Map<Integer, String> pearlOwnerNames = new ConcurrentHashMap<>();

    private static final Minecraft mc = Minecraft.getInstance();

    public ESP() {
        super("ESP", "Shows players and mobs through walls", Category.RENDER);
        showPearlOwner.setVisibility(showPearls::getValue);
        pearlColor.setVisibility(showPearls::getValue);
        addSettings(showPlayers, showHostiles, showAnimals, showItems, showCrystals, showPearls, showPearlOwner, showInvisible, ignoreSelf,
                style, filled, outline, corners, glow, healthBar, showName, showDistance, tracers,
                range, fillOpacity, radius,
                playerColor, hostileColor, animalColor, itemColor, crystalColor, pearlColor, invisibleColor);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        pearlOwners.clear();
        pearlOwnerNames.clear();
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (event.isReceive() && event.getPacket() instanceof ClientboundAddEntityPacket packet) {
            if (packet.getType() == EntityType.ENDER_PEARL) {
                int ownerId = packet.getData();
                if (ownerId != 0) {
                    pearlOwners.put(packet.getId(), ownerId);
                    if (mc.level != null) {
                        Entity owner = mc.level.getEntity(ownerId);
                        if (owner != null) {
                            String name = (owner == mc.player) ? "You" : TextUtil.sanitize(owner.getName().getString());
                            pearlOwnerNames.put(packet.getId(), name);
                        }
                    }
                }
            }
        }
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (mc.getWindow() == null) return;
        render(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private void render(float screenW, float screenH) {
        if (!isEnabled() || mc.player == null || mc.level == null || mc.screen != null) return;

        if (!pearlOwners.isEmpty()) {
            pearlOwners.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        }
        if (!pearlOwnerNames.isEmpty()) {
            pearlOwnerNames.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        }

        float partialTick = ProjectionUtil.partialTick();
        double maxRange = range.getValue();
        List<Entity> entities = mc.level.getEntities((Entity) null,
                mc.player.getBoundingBox().inflate(maxRange), this::isTarget);
        if (entities.isEmpty()) return;

        float radiusValue = radius.getValue().floatValue();
        float opacity = fillOpacity.getValue().floatValue();

        for (Entity entity : entities) {
            if (entity == mc.player && ignoreSelf.getValue()) continue;
            if (entity.isInvisible() && !showInvisible.getValue() && entity != mc.player && !(entity instanceof ThrownEnderpearl)) continue;

            double distance = mc.player.distanceTo(entity);
            if (distance > maxRange) continue;

            float[] rect = ProjectionUtil.projectBox(ProjectionUtil.interpolatedBox(entity, partialTick));
            if (rect == null) continue;

            float x = rect[0];
            float y = rect[1];
            float w = rect[2] - rect[0];
            float h = rect[3] - rect[1];

            if (entity instanceof ThrownEnderpearl) {
                float minSize = 6.0f;
                if (w < minSize) {
                    float cx = x + w * 0.5f;
                    w = minSize;
                    x = cx - minSize * 0.5f;
                }
                if (h < minSize) {
                    float cy = y + h * 0.5f;
                    h = minSize;
                    y = cy - minSize * 0.5f;
                }
            }

            if (w < 1.0f || h < 1.0f) continue;
            if (x + w < 0 || y + h < 0 || x > screenW || y > screenH) continue;

            float fade = (float) Math.max(0.35, Math.min(1.0, 1.0 - distance / (maxRange + 1.0)));
            int color = colorFor(entity);

            if (tracers.getValue()) {
                NvgUtil.drawLine(screenW / 2f, screenH - 1f,
                        x + w / 2f, y + h, 1.5f, NvgUtil.withAlpha(color, Math.round(150 * fade)));
            }

            drawBox(x, y, w, h, color, fade, opacity, radiusValue);
            drawHealth(entity, x, y, h, fade);
            drawLabel(entity, x + w / 2f, y, color, distance, fade);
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

    private void drawHealth(Entity entity, float x, float y, float height, float fade) {
        if (!healthBar.getValue() || !(entity instanceof LivingEntity living)) return;

        float max = Math.max(1.0f, living.getMaxHealth());
        float ratio = Math.max(0.0f, Math.min(1.0f, living.getHealth() / max));
        float barW = 2.5f;
        float barX = x - barW - 2.5f;

        NvgUtil.fillRounded(barX, y, barW, height, barW * 0.5f,
                NvgUtil.withAlpha(0x99000000, Math.round(200 * fade)));

        float filled = height * ratio;
        int color = ratio > 0.66f ? 0xFF57E389 : ratio > 0.33f ? 0xFFF9C440 : 0xFFFF5C5C;
        NvgUtil.fillRounded(barX, y + height - filled, barW, filled, barW * 0.5f,
                NvgUtil.withAlpha(color, Math.round(255 * fade)));
    }

    private void drawLabel(Entity entity, float centerX, float topY, int color, double distance, float fade) {
        StringBuilder builder = new StringBuilder();
        if (showName.getValue()) {
            builder.append(displayName(entity));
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

    private String resolvePearlOwner(ThrownEnderpearl pearl) {
        Entity owner = pearl.getOwner();
        if (owner != null) {
            if (owner == mc.player) return "You";
            String name = TextUtil.sanitize(owner.getName().getString());
            pearlOwnerNames.put(pearl.getId(), name);
            return name;
        }

        String cachedName = pearlOwnerNames.get(pearl.getId());
        if (cachedName != null && !cachedName.isEmpty()) {
            return cachedName;
        }

        Integer ownerId = pearlOwners.get(pearl.getId());
        if (ownerId != null && ownerId != 0) {
            if (mc.player != null && ownerId == mc.player.getId()) {
                pearlOwnerNames.put(pearl.getId(), "You");
                return "You";
            }
            if (mc.level != null) {
                Entity resolved = mc.level.getEntity(ownerId);
                if (resolved != null) {
                    String name = (resolved == mc.player) ? "You" : TextUtil.sanitize(resolved.getName().getString());
                    pearlOwnerNames.put(pearl.getId(), name);
                    return name;
                }
            }
        }

        return null;
    }

    private String displayName(Entity entity) {
        if (entity instanceof ItemEntity item) {
            return TextUtil.sanitize(item.getItem().getHoverName().getString());
        }
        if (entity instanceof ThrownEnderpearl pearl) {
            if (showPearlOwner.getValue()) {
                String owner = resolvePearlOwner(pearl);
                if (owner != null && !owner.isEmpty()) {
                    return "Ender Pearl (" + owner + ")";
                }
            }
            return "Ender Pearl";
        }
        return TextUtil.sanitize(entity.getName().getString());
    }

    private boolean isTarget(Entity entity) {
        if (entity instanceof Player) return showPlayers.getValue();
        if (entity instanceof Monster && !(entity instanceof Animal)) return showHostiles.getValue();
        if (entity instanceof Animal) return showAnimals.getValue();
        if (entity instanceof ItemEntity) return showItems.getValue();
        if (entity instanceof EndCrystal) return showCrystals.getValue();
        if (entity instanceof ThrownEnderpearl) return showPearls.getValue();
        return false;
    }

    private int colorFor(Entity entity) {
        if (entity instanceof ThrownEnderpearl) return pearlColor.getValue();
        if (entity.isInvisible()) return invisibleColor.getValue();
        if (entity instanceof Player) return playerColor.getValue();
        if (entity instanceof Monster && !(entity instanceof Animal)) return hostileColor.getValue();
        if (entity instanceof Animal) return animalColor.getValue();
        if (entity instanceof ItemEntity) return itemColor.getValue();
        if (entity instanceof EndCrystal) return crystalColor.getValue();
        return 0xFFFFFFFF;
    }
}
