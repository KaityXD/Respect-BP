package kat.respect.b2.gui.notification;

import kat.respect.b2.bridge.NotificationSettings;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.RenderUtil;
import kat.respect.b2.gui.entity.UIIcon;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.util.NotificationManager;
import kat.respect.b2.util.NotificationManager.Notification;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.*;

public final class NotificationRenderer {

    public static final NotificationRenderer INSTANCE = new NotificationRenderer();

    private static final float MARGIN = 14f;
    private static final float GAP = 8f;

    private static class ToastAnim {
        float slide = 0f;
        float alpha = 0f;
        float scale = 1f;
    }

    private final Map<Notification, ToastAnim> anims = new IdentityHashMap<>();

    private NotificationRenderer() {}

    public static void init() {
        EventBus.INSTANCE.subscribe(INSTANCE);
    }

    private boolean isModuleEnabled() {
        Module mod = ModuleManager.INSTANCE.getModuleByName("Notifications");
        return mod == null || mod.isEnabled();
    }

    private boolean isMobileActive() {
        String eng = NotificationSettings.engine.getValue();
        if ("Mobile (Shaders)".equalsIgnoreCase(eng)) return true;
        if ("Blaze3D (Vulkan)".equalsIgnoreCase(eng)) return false;
        return Renderer2D.isMobileActive();
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (!isModuleEnabled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow() == null) return;
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();
        render(screenW, screenH, event.getGraphics());
    }

    public void render(float screenW, float screenH, GuiGraphicsExtractor graphics) {
        List<Notification> list = NotificationManager.snapshot();
        if (list.isEmpty() && anims.isEmpty()) return;

        long now = System.currentTimeMillis();
        anims.keySet().removeIf(n -> !list.contains(n));

        int max = NotificationSettings.maxDisplay.getValueInt();
        int count = Math.min(list.size(), max);

        float dt = Math.max(0.001f, Math.min(0.1f, kat.respect.b2.gui.ClickGuiScreen.lastDt));
        String animMode = NotificationSettings.animation.getValue();
        String pos = NotificationSettings.position.getValue();
        float toastW = NotificationSettings.width.getValueFloat();

        boolean fromTop = pos.startsWith("Top");
        boolean fromLeft = pos.endsWith("Left");
        boolean isCenter = pos.endsWith("Center");

        float currentY = fromTop ? MARGIN : screenH - MARGIN;

        boolean useShaders = isMobileActive() && !Renderer2D.isForceVulkan();

        for (int i = 0; i < count; i++) {
            Notification n = list.get(i);
            ToastAnim anim = anims.computeIfAbsent(n, k -> new ToastAnim());

            long age = n.getAge(now);
            long remaining = n.durationMs() - age;
            float toastH = measureHeight(n, toastW);

            updateAnimation(anim, age, remaining, dt, animMode);
            if (anim.alpha < 0.01f) continue;

            float drawX = calculateX(screenW, toastW, pos, anim, animMode);
            float drawY = calculateY(currentY, toastH, fromTop, isCenter, anim, animMode);

            if (fromTop) {
                currentY += toastH + GAP;
            } else {
                currentY -= toastH + GAP;
            }

            if (useShaders) {
                renderSingleToastShaders(n, drawX, drawY, toastW, toastH, anim.alpha, anim.scale, age);
            } else if (graphics != null) {
                renderSingleToastBlaze3D(graphics, n, drawX, drawY, toastW, toastH, anim.alpha, age);
            }
        }
    }

    private void updateAnimation(ToastAnim anim, long age, long remaining, float dt, String mode) {
        if ("Fade Only".equalsIgnoreCase(mode)) {
            anim.slide = 1.0f;
            anim.scale = 1.0f;
            float inAlpha = (age < 250) ? (age / 250f) : 1.0f;
            float outAlpha = (remaining < 250) ? Math.max(0.0f, remaining / 250f) : 1.0f;
            anim.alpha = Math.max(0.0f, Math.min(1.0f, Math.min(inAlpha, outAlpha)));
        } else if ("Pop Bounce".equalsIgnoreCase(mode)) {
            float inAlpha = (age < 200) ? (age / 200f) : 1.0f;
            float outAlpha = (remaining < 250) ? Math.max(0.0f, remaining / 250f) : 1.0f;
            anim.alpha = Math.max(0.0f, Math.min(1.0f, Math.min(inAlpha, outAlpha)));
            anim.slide = 1.0f;

            if (age < 350) {
                float t = age / 350f;
                float overshoot = (float) (1.0 + 0.15 * Math.sin(t * Math.PI) * (1.0 - t));
                anim.scale = Math.max(0.6f, Math.min(1.1f, t * overshoot));
            } else if (remaining < 250) {
                float t = Math.max(0.0f, remaining / 250f);
                anim.scale = 0.85f + 0.15f * t;
            } else {
                anim.scale = 1.0f;
            }
        } else {
            anim.scale = 1.0f;
            float targetSlide = (remaining > 300) ? 1.0f : Math.max(0.0f, remaining / 300f);
            anim.slide += (targetSlide - anim.slide) * (1.0f - (float) Math.exp(-18.0 * dt));
            anim.alpha = Math.max(0.0f, Math.min(1.0f, anim.slide));
        }
    }

    private float calculateX(float screenW, float toastW, String pos, ToastAnim anim, String animMode) {
        float travel = (1.0f - anim.slide) * (toastW + 24f);
        if ("Fade Only".equalsIgnoreCase(animMode) || "Pop Bounce".equalsIgnoreCase(animMode)) {
            travel = 0f;
        }

        if (pos.endsWith("Center")) {
            return (screenW - toastW) / 2f;
        } else if (pos.endsWith("Left")) {
            return MARGIN - travel;
        } else {
            return screenW - MARGIN - toastW + travel;
        }
    }

    private float calculateY(float stackY, float toastH, boolean fromTop, boolean isCenter, ToastAnim anim, String animMode) {
        float baseY = fromTop ? stackY : stackY - toastH;
        if (isCenter && "Smooth Slide".equalsIgnoreCase(animMode)) {
            float travelY = (1.0f - anim.slide) * (toastH + 20f);
            return fromTop ? baseY - travelY : baseY + travelY;
        }
        return baseY;
    }

    private float measureHeight(Notification n, float toastW) {
        String mode = NotificationSettings.heightMode.getValue();
        if ("Standard (46px)".equalsIgnoreCase(mode)) return 46f;
        if ("Compact (34px)".equalsIgnoreCase(mode)) return 34f;

        boolean hasIcon = NotificationSettings.showIcons.getValue();
        float textW = toastW - (hasIcon ? 42f : 16f);
        int lines = Math.max(1, wrapLines(n.message(), textW).size());
        return Math.max(38f, 20f + lines * 13f);
    }

    private List<String> wrapLines(String text, float maxW) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (NvgUtil.textWidth(candidate, 8.5f) > maxW && !current.isEmpty()) {
                lines.add(current.toString());
                current.setLength(0);
            }
            if (!current.isEmpty()) current.append(' ');
            current.append(word);
        }
        if (!current.isEmpty()) lines.add(current.toString());
        return lines;
    }

    private List<String> wrapLinesFont(String text, float maxW) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        Font font = Minecraft.getInstance().font;
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (font.width(candidate) > maxW && !current.isEmpty()) {
                lines.add(current.toString());
                current.setLength(0);
            }
            if (!current.isEmpty()) current.append(' ');
            current.append(word);
        }
        if (!current.isEmpty()) lines.add(current.toString());
        return lines;
    }

    private int accentFor(NotificationManager.Type type) {
        return switch (type) {
            case INFO -> NotificationSettings.infoColor.getValue();
            case SUCCESS -> NotificationSettings.successColor.getValue();
            case WARNING -> NotificationSettings.warningColor.getValue();
            case ERROR -> NotificationSettings.errorColor.getValue();
        };
    }

    private void renderSingleToastShaders(Notification n, float x, float y, float w, float h,
                                          float alpha, float scale, long age) {
        int accent = accentFor(n.type());
        String style = NotificationSettings.style.getValue();
        boolean isMobile = isMobileActive();
        boolean rounded = NotificationSettings.rounded.getValue();
        float radius = rounded ? Math.min(NotificationSettings.radius.getValueFloat(), Math.min(w / 2f, h / 2f)) : 0f;

        if ("Compact Pill".equalsIgnoreCase(style)) {
            radius = h / 2f;
        }

        if (NotificationSettings.shadow.getValue()) {
            int shadowCol = NvgUtil.withAlpha(0xFF000000, Math.round(75 * alpha));
            NvgUtil.drawShadow(x, y, w, h, radius, shadowCol);
        }

        int bgCol = NotificationSettings.background.getValue();

        if ("Mobile Glass".equalsIgnoreCase(style)) {
            if (isMobile || NotificationSettings.blurGlass.getValue()) {
                NvgUtil.liquidGlass(x, y, w, h, radius, NvgUtil.withAlpha(bgCol, Math.round(70 * alpha)), 14.0f);
            } else {
                NvgUtil.fillRounded(x, y, w, h, radius, NvgUtil.withAlpha(bgCol, Math.round(200 * alpha)));
            }
            NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, w + 1f, h + 1f, radius, 1.0f, NvgUtil.withAlpha(0x45FFFFFF, Math.round(65 * alpha)));

            float barX = x + (radius > 0 ? Math.min(radius, 6f) : 3f);
            NvgUtil.fillRounded(barX, y + 6f, 3f, h - 12f, 1.5f, NvgUtil.withAlpha(accent, Math.round(255 * alpha)));

        } else if ("Modern Toast".equalsIgnoreCase(style)) {
            NvgUtil.fillRounded(x, y, w, h, radius, NvgUtil.withAlpha(bgCol, Math.round(245 * alpha)));
            NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, w + 1f, h + 1f, radius, 1.0f, NvgUtil.withAlpha(0x28FFFFFF, Math.round(50 * alpha)));

            if (radius > 0) {
                NvgUtil.fillRoundedVarying(x, y, 4.0f, h, radius, 0f, 0f, radius, NvgUtil.withAlpha(accent, Math.round(255 * alpha)));
            } else {
                NvgUtil.fillRect(x, y, 4.0f, h, NvgUtil.withAlpha(accent, Math.round(255 * alpha)));
            }

        } else if ("Compact Pill".equalsIgnoreCase(style)) {
            if (isMobile || NotificationSettings.blurGlass.getValue()) {
                NvgUtil.liquidGlass(x, y, w, h, radius, NvgUtil.withAlpha(bgCol, Math.round(110 * alpha)), 12.0f);
            } else {
                NvgUtil.fillRounded(x, y, w, h, radius, NvgUtil.withAlpha(bgCol, Math.round(230 * alpha)));
            }
            NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, w + 1f, h + 1f, radius, 1.0f, NvgUtil.withAlpha(0x35FFFFFF, Math.round(60 * alpha)));

            float badgeR = (h - 10f) / 2f;
            float badgeCx = x + 5f + badgeR;
            float badgeCy = y + h / 2f;
            NvgUtil.fillCircle(badgeCx, badgeCy, badgeR, NvgUtil.withAlpha(accent, Math.round(45 * alpha)));
            NvgUtil.strokeCircle(badgeCx, badgeCy, badgeR, 1.0f, NvgUtil.withAlpha(accent, Math.round(180 * alpha)));

        } else {
            NvgUtil.fillRounded(x, y, w, h, radius, NvgUtil.withAlpha(0x55110F18, Math.round(160 * alpha)));
            NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, w + 1f, h + 1f, radius, 1.0f, NvgUtil.withAlpha(0x20FFFFFF, Math.round(40 * alpha)));
            NvgUtil.fillRounded(x + 2.5f, y + 4f, 2.0f, h - 8f, 1.0f, NvgUtil.withAlpha(accent, Math.round(240 * alpha)));
        }

        boolean showIcons = NotificationSettings.showIcons.getValue();
        float textX = x + (showIcons ? 34f : 14f);

        if (showIcons) {
            float iconCx = "Compact Pill".equalsIgnoreCase(style) ? (x + 5f + (h - 10f) / 2f) : (x + 18f);
            float iconCy = y + (h >= 44f ? 20f : h / 2f);
            int iconCol = NvgUtil.withAlpha(accent, Math.round(255 * alpha));
            switch (n.type()) {
                case SUCCESS -> UIIcon.drawCheck(iconCx, iconCy, 12f, iconCol);
                case ERROR -> UIIcon.drawClose(iconCx, iconCy, 11f, iconCol);
                case WARNING -> UIIcon.drawWarning(iconCx, iconCy, 12f, iconCol);
                case INFO -> UIIcon.drawInfo(iconCx, iconCy, 12f, iconCol);
            }
        }

        int titleCol = NvgUtil.withAlpha(NotificationSettings.textColor.getValue(), Math.round(255 * alpha));

        if (h <= 34f) {
            float titleY = y + (h - 10f) / 2f - 0.5f;
            NvgUtil.drawText(n.title() + " • " + n.message(), textX, titleY, 9.5f, titleCol, NvgUtil.ALIGN_LEFT_TOP);
        } else {
            float titleY = y + 8f;
            NvgUtil.drawText(n.title(), textX, titleY, 10.5f, titleCol, NvgUtil.ALIGN_LEFT_TOP);

            int subCol = NvgUtil.withAlpha(NotificationSettings.subtextColor.getValue(), Math.round(225 * alpha));

            float msgY = y + 23f;
            float maxTextW = w - (showIcons ? 40f : 20f);
            for (String line : wrapLines(n.message(), maxTextW)) {
                NvgUtil.drawText(line, textX, msgY, 8.5f, subCol, NvgUtil.ALIGN_LEFT_TOP);
                msgY += 12f;
            }
        }

        if (NotificationSettings.progressBar.getValue()) {
            float progress = Math.max(0.0f, Math.min(1.0f, 1.0f - (float) age / n.durationMs()));
            float barPad = "Compact Pill".equalsIgnoreCase(style) ? 14f : 4f;
            float barW = (w - barPad * 2f) * progress;
            if (barW > 0) {
                float barY = y + h - 2.5f;
                int barCol = NvgUtil.withAlpha(accent, Math.round(200 * alpha));
                NvgUtil.fillRounded(x + barPad, barY, barW, 1.5f, 1.0f, barCol);
            }
        }
    }

    private void renderSingleToastBlaze3D(GuiGraphicsExtractor graphics, Notification n, float x, float y,
                                          float w, float h, float alpha, long age) {
        Font font = Minecraft.getInstance().font;
        int accent = accentFor(n.type());
        int bgCol = NotificationSettings.background.getValue();
        boolean rounded = NotificationSettings.rounded.getValue();
        int radius = rounded ? Math.min(NotificationSettings.radius.getValueInt(), (int) Math.min(w / 2f, h / 2f)) : 0;
        String style = NotificationSettings.style.getValue();
        if ("Compact Pill".equalsIgnoreCase(style)) {
            radius = (int) (h / 2f);
        }

        int ix = (int) x;
        int iy = (int) y;
        int iw = (int) w;
        int ih = (int) h;

        if (NotificationSettings.shadow.getValue()) {
            int shadowCol = NvgUtil.withAlpha(0xFF000000, Math.round(75 * alpha));
            RenderUtil.drawShadow(graphics, ix, iy, iw, ih, Math.max(1, radius), shadowCol);
        }

        int cardBg = NvgUtil.withAlpha(bgCol, Math.round(240 * alpha));
        RenderUtil.fillRounded(graphics, ix, iy, iw, ih, radius, cardBg);

        int stripCol = NvgUtil.withAlpha(accent, Math.round(255 * alpha));
        RenderUtil.fillRounded(graphics, ix, iy, 4, ih, Math.min(2, radius), stripCol);

        boolean showIcons = NotificationSettings.showIcons.getValue();
        int textX = ix + (showIcons ? 32 : 12);

        if (showIcons) {
            String symbol = switch (n.type()) {
                case SUCCESS -> "✓";
                case ERROR -> "✕";
                case WARNING -> "⚠";
                case INFO -> "ℹ";
            };
            graphics.text(font, symbol, ix + 12, iy + (ih - 8) / 2, stripCol, false);
        }

        int titleCol = NvgUtil.withAlpha(NotificationSettings.textColor.getValue(), Math.round(255 * alpha));
        if (ih <= 34) {
            graphics.text(font, n.title() + " • " + n.message(), textX, iy + (ih - 8) / 2, titleCol, false);
        } else {
            graphics.text(font, n.title(), textX, iy + 8, titleCol, false);
            int subCol = NvgUtil.withAlpha(NotificationSettings.subtextColor.getValue(), Math.round(225 * alpha));
            int msgY = iy + 22;
            for (String line : wrapLinesFont(n.message(), iw - (showIcons ? 38 : 16))) {
                graphics.text(font, line, textX, msgY, subCol, false);
                msgY += 11;
            }
        }

        if (NotificationSettings.progressBar.getValue()) {
            float progress = Math.max(0.0f, Math.min(1.0f, 1.0f - (float) age / n.durationMs()));
            int barW = (int) ((iw - 8) * progress);
            if (barW > 0) {
                int barCol = NvgUtil.withAlpha(accent, Math.round(200 * alpha));
                RenderUtil.fillRounded(graphics, ix + 4, iy + ih - 3, barW, 2, 1, barCol);
            }
        }
    }
}
