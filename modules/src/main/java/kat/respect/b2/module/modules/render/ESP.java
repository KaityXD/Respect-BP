package kat.respect.b2.module.modules.render;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.OverlayRenderEvent;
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
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.List;

public class ESP extends Module {

    public enum Style { GLASS, SOLID, OUTLINE }

    private static final NVGColor GRAD_C1 = NVGColor.create();
    private static final NVGColor GRAD_C2 = NVGColor.create();
    private static final NVGPaint GRAD_PAINT = NVGPaint.create();
    private static final NVGColor SHADOW_C = NVGColor.create();

    private final BooleanSetting showPlayers = new BooleanSetting("Players", "Highlight players", true);
    private final BooleanSetting showHostiles = new BooleanSetting("Hostiles", "Highlight hostile mobs", true);
    private final BooleanSetting showAnimals = new BooleanSetting("Animals", "Highlight passive mobs", false);
    private final BooleanSetting showItems = new BooleanSetting("Item Drops", "Highlight dropped items", false);
    private final BooleanSetting showCrystals = new BooleanSetting("Crystals", "Highlight end crystals", false);
    private final BooleanSetting showInvisible = new BooleanSetting("Invisible", "Highlight invisible entities", false);
    private final BooleanSetting ignoreSelf = new BooleanSetting("Ignore Self", "Don't highlight yourself", true);

    private final EnumSetting<Style> style = new EnumSetting<>("Style", "How the box is drawn", Style.GLASS);
    private final BooleanSetting filled = new BooleanSetting("Filled", "Draw a translucent fill", true);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Draw the box outline", true);
    private final BooleanSetting corners = new BooleanSetting("Corners", "Draw corner brackets", true);
    private final BooleanSetting glow = new BooleanSetting("Glow", "Soft glow around the box", false);
    private final BooleanSetting healthBar = new BooleanSetting("Health Bar", "Vertical health bar", true);
    private final BooleanSetting showName = new BooleanSetting("Name", "Show the entity name", true);
    private final BooleanSetting showDistance = new BooleanSetting("Distance", "Show distance in meters", false);
    private final BooleanSetting tracers = new BooleanSetting("Tracers", "Line from the crosshair to the target", false);

    private final NumberSetting range = new NumberSetting("Range", "Detection range in blocks", 96.0, 16.0, 256.0, 8.0);
    private final NumberSetting fillOpacity = new NumberSetting("Fill Opacity", "Fill strength", 70.0, 0.0, 255.0, 5.0);
    private final NumberSetting radius = new NumberSetting("Corner Radius", "Box corner rounding", 3.0, 0.0, 8.0, 0.5);

    private final ColorSetting playerColor = new ColorSetting("Player Color", "", 0xFF7C8CF8);
    private final ColorSetting hostileColor = new ColorSetting("Hostile Color", "", 0xFFFF5C5C);
    private final ColorSetting animalColor = new ColorSetting("Animal Color", "", 0xFF57E389);
    private final ColorSetting itemColor = new ColorSetting("Item Color", "", 0xFFFFC85C);
    private final ColorSetting crystalColor = new ColorSetting("Crystal Color", "", 0xFFE45CFF);
    private final ColorSetting invisibleColor = new ColorSetting("Invisible Color", "", 0xFFB9B9C9);

    private static final Minecraft mc = Minecraft.getInstance();

    public ESP() {
        super("ESP", "Shows players and mobs through walls", Category.RENDER);
        addSettings(showPlayers, showHostiles, showAnimals, showItems, showCrystals, showInvisible, ignoreSelf,
                style, filled, outline, corners, glow, healthBar, showName, showDistance, tracers,
                range, fillOpacity, radius,
                playerColor, hostileColor, animalColor, itemColor, crystalColor, invisibleColor);
    }

    @EventHandler
    public void onOverlay(OverlayRenderEvent event) {
        render(event.getVg(), event.getScreenW(), event.getScreenH());
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (Renderer2D.isNanoVGActive()) return;
        if (mc.getWindow() == null) return;
        render(0L, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private void render(long vg, float screenW, float screenH) {
        if (!isEnabled() || mc.player == null || mc.level == null || mc.screen != null) return;

        float partialTick = ProjectionUtil.partialTick();
        double maxRange = range.getValue();
        List<Entity> entities = mc.level.getEntities((Entity) null,
                mc.player.getBoundingBox().inflate(maxRange), this::isTarget);
        if (entities.isEmpty()) return;

        float radiusValue = radius.getValue().floatValue();
        float opacity = fillOpacity.getValue().floatValue();

        for (Entity entity : entities) {
            if (entity == mc.player && ignoreSelf.getValue()) continue;
            if (entity.isInvisible() && !showInvisible.getValue() && entity != mc.player) continue;

            double distance = mc.player.distanceTo(entity);
            if (distance > maxRange) continue;

            float[] rect = ProjectionUtil.projectBox(ProjectionUtil.interpolatedBox(entity, partialTick));
            if (rect == null) continue;

            float x = rect[0];
            float y = rect[1];
            float w = rect[2] - rect[0];
            float h = rect[3] - rect[1];
            if (w < 1.0f || h < 1.0f) continue;
            if (x + w < 0 || y + h < 0 || x > screenW || y > screenH) continue;

            float fade = (float) Math.max(0.35, Math.min(1.0, 1.0 - distance / (maxRange + 1.0)));
            int color = colorFor(entity);

            if (tracers.getValue()) {
                NvgUtil.drawLine(vg, screenW / 2f, screenH - 1f,
                        x + w / 2f, y + h, 1.5f, NvgUtil.withAlpha(color, Math.round(150 * fade)));
            }

            drawBox(vg, x, y, w, h, color, fade, opacity, radiusValue);
            drawHealth(vg, entity, x, y, h, fade);
            drawLabel(vg, entity, x + w / 2f, y, color, distance, fade);
        }
    }

    private void drawBox(long vg, float x, float y, float w, float h, int color, float fade, float opacity, float radius) {
        Style mode = style.getValue();

        if (glow.getValue()) {
            NvgUtil.setColor(SHADOW_C, NvgUtil.withAlpha(color, Math.round(90 * fade)));
            NvgUtil.drawShadow(vg, SHADOW_C, x, y, w, h, radius, NvgUtil.withAlpha(color, Math.round(90 * fade)));
        }

        if (filled.getValue()) {
            if (mode == Style.GLASS) {
                int tint = NvgUtil.withAlpha(color, Math.round(opacity * 0.55f * fade));
                if (Renderer2D.isMobileActive()) {
                    NvgUtil.liquidGlass(vg, x, y, w, h, radius, tint, 12.0f);
                } else {
                    NvgUtil.fillRounded(vg, x, y, w, h, radius, tint);
                }
            } else if (mode == Style.SOLID) {
                NvgUtil.setColor(GRAD_C1, NvgUtil.withAlpha(color, Math.round(opacity * 0.8f * fade)));
                NvgUtil.setColor(GRAD_C2, NvgUtil.withAlpha(color, Math.round(opacity * 0.15f * fade)));
                NvgUtil.fillGradient(vg, GRAD_PAINT, GRAD_C1, GRAD_C2, x, y, w, h, radius, true);
            }
        }

        if (outline.getValue()) {
            int border = mode == Style.OUTLINE
                    ? NvgUtil.withAlpha(color, Math.round(230 * fade))
                    : NvgUtil.withAlpha(0xFFFFFFFF, Math.round(70 * fade));
            NvgUtil.strokeRounded(vg, x - 0.5f, y - 0.5f, w + 1f, h + 1f, radius, 1.0f, border);
        }

        if (corners.getValue()) {
            drawCorners(vg, x, y, w, h, NvgUtil.withAlpha(color, Math.round(255 * fade)));
        }
    }

    private void drawCorners(long vg, float x, float y, float w, float h, int color) {
        float length = Math.max(3f, Math.min(10f, Math.min(w, h) * 0.28f));
        float thickness = 1.6f;
        NvgUtil.drawLine(vg, x, y, x + length, y, thickness, color);
        NvgUtil.drawLine(vg, x, y, x, y + length, thickness, color);
        NvgUtil.drawLine(vg, x + w, y, x + w - length, y, thickness, color);
        NvgUtil.drawLine(vg, x + w, y, x + w, y + length, thickness, color);
        NvgUtil.drawLine(vg, x, y + h, x + length, y + h, thickness, color);
        NvgUtil.drawLine(vg, x, y + h, x, y + h - length, thickness, color);
        NvgUtil.drawLine(vg, x + w, y + h, x + w - length, y + h, thickness, color);
        NvgUtil.drawLine(vg, x + w, y + h, x + w, y + h - length, thickness, color);
    }

    private void drawHealth(long vg, Entity entity, float x, float y, float height, float fade) {
        if (!healthBar.getValue() || !(entity instanceof LivingEntity living)) return;

        float max = Math.max(1.0f, living.getMaxHealth());
        float ratio = Math.max(0.0f, Math.min(1.0f, living.getHealth() / max));
        float barW = 2.5f;
        float barX = x - barW - 2.5f;

        NvgUtil.fillRounded(vg, barX, y, barW, height, barW * 0.5f,
                NvgUtil.withAlpha(0x99000000, Math.round(200 * fade)));

        float filled = height * ratio;
        int color = ratio > 0.66f ? 0xFF57E389 : ratio > 0.33f ? 0xFFF9C440 : 0xFFFF5C5C;
        NvgUtil.fillRounded(vg, barX, y + height - filled, barW, filled, barW * 0.5f,
                NvgUtil.withAlpha(color, Math.round(255 * fade)));
    }

    private void drawLabel(long vg, Entity entity, float centerX, float topY, int color, double distance, float fade) {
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
        float textWidth = NvgUtil.textWidth(vg, text, size);
        float x = centerX - textWidth / 2f;
        float y = topY - 12f;

        NvgUtil.drawText(vg, text, x + 1f, y + 1f, size,
                NvgUtil.withAlpha(0x90000000, Math.round(255 * fade)), NvgUtil.ALIGN_LEFT_TOP);
        NvgUtil.drawText(vg, text, x, y, size,
                NvgUtil.withAlpha(0xFFF0F0FA, Math.round(255 * fade)), NvgUtil.ALIGN_LEFT_TOP);
    }

    private String displayName(Entity entity) {
        if (entity instanceof ItemEntity item) {
            return kat.respect.b2.util.TextUtil.sanitize(item.getItem().getHoverName().getString());
        }
        return kat.respect.b2.util.TextUtil.sanitize(entity.getName().getString());
    }

    private boolean isTarget(Entity entity) {
        if (entity instanceof Player) return showPlayers.getValue();
        if (entity instanceof Monster && !(entity instanceof Animal)) return showHostiles.getValue();
        if (entity instanceof Animal) return showAnimals.getValue();
        if (entity instanceof ItemEntity) return showItems.getValue();
        if (entity instanceof EndCrystal) return showCrystals.getValue();
        return false;
    }

    private int colorFor(Entity entity) {
        if (entity.isInvisible()) return invisibleColor.getValue();
        if (entity instanceof Player) return playerColor.getValue();
        if (entity instanceof Monster && !(entity instanceof Animal)) return hostileColor.getValue();
        if (entity instanceof Animal) return animalColor.getValue();
        if (entity instanceof ItemEntity) return itemColor.getValue();
        if (entity instanceof EndCrystal) return crystalColor.getValue();
        return 0xFFFFFFFF;
    }
}
