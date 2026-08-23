package kat.respect.b2.module.modules.client;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.gui.RenderUtil;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.module.setting.Setting;
import kat.respect.b2.module.setting.StringSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ArrayLists — a clean, sharp purple HUD.
 *
 * <p>Enabled modules stack in the top-right corner, right-aligned and sorted
 * by text length. Entries slide in from the right and fade when toggled. A
 * watermark sits top-left with the client name, version and live FPS.
 */
public class ArrayLists extends Module {

    private final BooleanSetting watermark = new BooleanSetting("Watermark", "Draws the client watermark", true);
    private final BooleanSetting watermarkBg = new BooleanSetting("Watermark Background", "Panel behind the watermark", true);
    private final BooleanSetting watermarkFps = new BooleanSetting("FPS in Watermark", "Shows the live FPS", true);
    private final BooleanSetting suffix = new BooleanSetting("Show Setting Info", "Shows the first setting value next to each module", true);
    private final ModeSetting sorting = new ModeSetting("Sorting", "How the arraylist is ordered", "Length", "Length", "Alphabetical", "Order");
    private final BooleanSetting animate = new BooleanSetting("Smooth Animation", "Slide and fade entries", true);
    private final BooleanSetting textShadow = new BooleanSetting("Text Shadow", true);
    private final NumberSetting marginX = new NumberSetting("Margin X", "Distance from the screen edges", 0.0, 60.0, 4.0, 1.0);
    private final NumberSetting marginY = new NumberSetting("Margin Y", "Distance from the top edge", 0.0, 200.0, 4.0, 1.0);
    private final NumberSetting spacing = new NumberSetting("Spacing", "Vertical gap between entries", 0.0, 6.0, 2.0, 1.0);
    private final ColorSetting color = new ColorSetting("Accent", "Highlight colour", 0xFFB79CFF);

    private final Map<Module, Float> anims = new HashMap<>();
    private long lastFrame = 0L;

    private static final int WM_BG = 0xC8141020;
    private static final int WM_BORDER = 0x18FFFFFF;
    private static final int DIM = 0xFF9B8FB0;

    public ArrayLists() {
        super("ArrayLists", "Clean purple HUD listing enabled modules", Category.INTERFACE);
        addSettings(watermark, watermarkBg, watermarkFps, suffix, sorting, animate, textShadow,
                marginX, marginY, spacing, color);
        setEnabled(true);
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) return;
        if (mc.screen instanceof ClickGuiScreen) return;

        GuiGraphicsExtractor g = event.getGraphics();
        int screenW = g.guiWidth();

        long now = System.currentTimeMillis();
        float dt = lastFrame == 0L ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;

        float mx = marginX.getValueFloat();
        float my = marginY.getValueFloat();

        float watermarkH = 0f;
        if (watermark.getValue()) {
            watermarkH = renderWatermark(g, mc, mx, my);
        }

        renderArraylist(g, mc, screenW, my + (watermarkH > 0f ? watermarkH + 4f : 0f), dt);
    }

    // ---- watermark -------------------------------------------------------------

    private float renderWatermark(GuiGraphicsExtractor g, Minecraft mc, float x, float y) {
        Font font = mc.font;

        String main = "RESPECT";
        String ver = " b2.0";
        String fps = watermarkFps.getValue() ? " · " + mc.getFps() + " fps" : "";

        int w1 = font.width(main);
        int w2 = font.width(ver);
        int w3 = font.width(fps);

        float pad = 6f;
        float totalW = pad * 2f + w1 + w2 + w3;
        float totalH = font.lineHeight + 8f;
        int accent = color.getValue();

        if (watermarkBg.getValue()) {
            RenderUtil.fillRect(g, (int) x, (int) y, (int) totalW, (int) totalH, WM_BG);
            RenderUtil.fillRect(g, (int) x, (int) y, 2, (int) totalH, accent);
            RenderUtil.fillRect(g, (int) x, (int) y, (int) totalW, 1, WM_BORDER);
            RenderUtil.fillRect(g, (int) x, (int) (y + totalH - 1), (int) totalW, 1, WM_BORDER);
            RenderUtil.fillRect(g, (int) (x + totalW - 1), (int) y, 1, (int) totalH, WM_BORDER);
        }

        float ty = y + 4f;
        g.text(font, main, (int) (x + pad), (int) ty, 0xFFFFFFFF, false);
        g.text(font, ver, (int) (x + pad + w1), (int) ty, accent, false);
        if (!fps.isEmpty()) {
            g.text(font, fps, (int) (x + pad + w1 + w2), (int) ty, DIM, false);
        }
        return totalH;
    }

    // ---- arraylist --------------------------------------------------------------

    private void renderArraylist(GuiGraphicsExtractor g, Minecraft mc, int screenW, float startY, float dt) {
        Font font = mc.font;

        List<Module> order = ModuleManager.INSTANCE.getModules();
        float rate = animate.getValue() ? 1f - (float) Math.exp(-12.0 * dt) : 1f;

        List<Entry> entries = new ArrayList<>();
        for (Module mod : order) {
            if ("ClickGUI".equalsIgnoreCase(mod.getName())) continue;

            float target = mod.isEnabled() ? 1f : 0f;
            float anim = anims.getOrDefault(mod, 0f);
            if (!animate.getValue()) {
                anim = target;
            } else if (anim != target) {
                anim += (target - anim) * rate;
                if (Math.abs(target - anim) < 0.004f) anim = target;
            }
            anims.put(mod, anim);

            if (target == 0f && anim <= 0.004f) {
                anims.remove(mod);
                continue;
            }
            if (anim <= 0.004f) continue;

            String name = mod.getName();
            String info = suffix.getValue() ? infoOf(mod) : null;
            int labelW = font.width(name) + (info == null ? 0 : font.width(" " + info));
            entries.add(new Entry(mod, name, info, labelW, anim));
        }

        switch (sorting.getValue()) {
            case "Alphabetical" -> entries.sort(Comparator.comparing(e -> e.mod.getName(), String.CASE_INSENSITIVE_ORDER));
            case "Order" -> { /* keep module registration order */ }
            default -> entries.sort(Comparator.comparingInt((Entry e) -> e.width).reversed());
        }

        int accent = color.getValue();
        float rowH = font.lineHeight + spacing.getValueFloat();
        float y = startY;
        boolean shadow = textShadow.getValue();

        for (Entry e : entries) {
            float alpha = e.anim;
            float slide = animate.getValue() ? (1f - easeOut(e.anim)) * 24f : 0f;

            int nameW = font.width(e.name);
            float x = screenW - marginX.getValueFloat() - e.width + slide;
            int alpha8 = (int) (alpha * 255f);
            int nameColor = (alpha8 << 24) | 0xFFFFFF;
            int infoColor = (alpha8 << 24) | (accent & 0x00FFFFFF);

            g.text(font, e.name, (int) x, (int) y, nameColor, shadow);
            if (e.info != null) {
                g.text(font, " " + e.info, (int) (x + nameW), (int) y, infoColor, shadow);
            }
            y += rowH;
        }
    }

    private float easeOut(float t) {
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    /** The first visible, presentable setting value (e.g. "4.5" for Reach). */
    private String infoOf(Module mod) {
        for (Setting<?> s : mod.getSettings()) {
            if (!s.isVisible()) continue;
            if (s instanceof BooleanSetting || s instanceof KeySetting || s instanceof ColorSetting) continue;
            if (s instanceof NumberSetting ns) return formatNum(ns.getValue());
            if (s instanceof ModeSetting ms) return ms.getValue();
            if (s instanceof EnumSetting<?> es) return es.getValue().name();
            if (s instanceof StringSetting ss) return ss.getValue();
            if (s instanceof RangeSetting rs) return formatNum(rs.getMinValue()) + "-" + formatNum(rs.getMaxValue());
        }
        return null;
    }

    private String formatNum(double v) {
        return v == Math.round(v) ? String.valueOf((long) v) : String.format("%.1f", v);
    }

    private record Entry(Module mod, String name, String info, int width, float anim) {
    }
}
