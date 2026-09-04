package kat.respect.b2.gui.notification;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.OverlayRenderEvent;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.entity.UIIcon;
import kat.respect.b2.util.NotificationManager;
import kat.respect.b2.util.NotificationManager.Notification;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.*;

/**
 * Modern floating toast notification overlay renderer.
 * Features slide-in/out animations, remaining time progress bars, and crisp type icons.
 * Works seamlessly across both NanoVG and Blaze3D renderers.
 */
public final class NotificationRenderer {

    public static final NotificationRenderer INSTANCE = new NotificationRenderer();

    private static final NVGColor SHARED_COL = NVGColor.create();
    private static final NVGPaint SHARED_PAINT = NVGPaint.create();

    private static final float TOAST_W = 220f;
    private static final float TOAST_H = 46f;
    private static final float TOAST_GAP = 8f;
    private static final float TOAST_MARGIN = 14f;

    // Track animation state per notification
    private static class ToastAnim {
        float slide = 0f;
        float alpha = 0f;
    }
    private final Map<Notification, ToastAnim> anims = new IdentityHashMap<>();

    private NotificationRenderer() {}

    public static void init() {
        EventBus.INSTANCE.subscribe(INSTANCE);
    }

    @EventHandler
    public void onOverlayRender(OverlayRenderEvent event) {
        render(event.getVg(), event.getScreenW(), event.getScreenH());
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        // Blaze3D rendering path (when NanoVG is inactive)
        if (!kat.respect.b2.render.Renderer2D.isNanoVGActive()) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            int screenW = mc.getWindow().getGuiScaledWidth();
            int screenH = mc.getWindow().getGuiScaledHeight();
            render(0L, screenW, screenH);
        }
    }

    public void render(long vg, float screenW, float screenH) {
        List<Notification> list = NotificationManager.snapshot();
        if (list.isEmpty() && anims.isEmpty()) return;

        long now = System.currentTimeMillis();
        // Prune dead animations
        anims.keySet().removeIf(n -> !list.contains(n));

        int count = list.size();
        for (int i = 0; i < count; i++) {
            Notification n = list.get(i);
            ToastAnim anim = anims.computeIfAbsent(n, k -> new ToastAnim());

            long age = n.getAge(now);
            long remaining = n.durationMs() - age;

            // Slide in smoothly
            float targetSlide = (remaining > 300) ? 1.0f : Math.max(0.0f, remaining / 300f);
            float dt = kat.respect.b2.gui.ClickGuiScreen.lastDt;
            anim.slide += (targetSlide - anim.slide) * (1.0f - (float) Math.exp(-16.0 * dt));
            anim.alpha = Math.max(0.0f, Math.min(1.0f, anim.slide));

            if (anim.alpha < 0.01f) continue;

            float drawX = screenW - TOAST_MARGIN - TOAST_W + (1.0f - anim.slide) * (TOAST_W + 20f);
            float drawY = screenH - TOAST_MARGIN - (i + 1) * (TOAST_H + TOAST_GAP);

            renderSingleToast(vg, n, drawX, drawY, anim.alpha, age);
        }
    }

    private void renderSingleToast(long vg, Notification n, float x, float y, float alpha, long age) {
        NVGColor col = SHARED_COL;

        int typeColor = switch (n.type()) {
            case SUCCESS -> 0xFF10B981; // Emerald
            case ERROR -> 0xFFEF4444;   // Crimson
            case WARNING -> 0xFFF59E0B; // Amber
            case INFO -> 0xFF8B5CF6;    // Violet
        };

        // Soft Drop Shadow
        int shadowCol = NvgUtil.withAlpha(0xFF000000, Math.round(70 * alpha));
        NvgUtil.drawShadow(vg, col, x, y, TOAST_W, TOAST_H, 8f, shadowCol);

        // Toast Glass Body
        int bgCol = NvgUtil.withAlpha(0xFF131120, Math.round(242 * alpha));
        NvgUtil.setColor(col, bgCol);
        NvgUtil.fillRounded(vg, col, x, y, TOAST_W, TOAST_H, 8f);

        // Subtle Border
        int borderCol = NvgUtil.withAlpha(0x28FFFFFF, Math.round(50 * alpha));
        NvgUtil.setColor(col, borderCol);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, TOAST_W + 1f, TOAST_H + 1f, 8f, 1.0f);

        // Left Accent Strip
        int stripCol = NvgUtil.withAlpha(typeColor, Math.round(255 * alpha));
        NvgUtil.setColor(col, stripCol);
        NvgUtil.fillRoundedVarying(vg, col, x, y, 3.5f, TOAST_H, 8f, 0f, 0f, 8f);

        // Type Icon (Check, Close, Warning, Info)
        float iconCx = x + 18f;
        float iconCy = y + 21f;
        switch (n.type()) {
            case SUCCESS -> UIIcon.drawCheck(vg, col, iconCx, iconCy, 12f, stripCol);
            case ERROR -> UIIcon.drawClose(vg, col, iconCx, iconCy, 11f, stripCol);
            case WARNING -> UIIcon.drawWarning(vg, col, iconCx, iconCy, 12f, stripCol);
            case INFO -> UIIcon.drawInfo(vg, col, iconCx, iconCy, 12f, stripCol);
        }

        // Title text
        float textX = x + 34f;
        int titleCol = NvgUtil.withAlpha(0xFFFFFFFF, Math.round(255 * alpha));
        NvgUtil.setColor(col, titleCol);
        NvgUtil.drawText(vg, col, n.title(), textX, y + 8f, 10.5f, NvgUtil.ALIGN_LEFT_TOP);

        // Message text
        int msgCol = NvgUtil.withAlpha(0xFF94A3B8, Math.round(230 * alpha));
        NvgUtil.setColor(col, msgCol);
        NvgUtil.drawText(vg, col, n.message(), textX, y + 23f, 8.5f, NvgUtil.ALIGN_LEFT_TOP);

        // Progress bar at the bottom
        float progress = Math.max(0.0f, Math.min(1.0f, 1.0f - (float) age / n.durationMs()));
        float barW = (TOAST_W - 8f) * progress;
        if (barW > 0) {
            float barY = y + TOAST_H - 2.5f;
            int barCol = NvgUtil.withAlpha(typeColor, Math.round(180 * alpha));
            NvgUtil.setColor(col, barCol);
            NvgUtil.fillRounded(vg, col, x + 4f, barY, barW, 1.5f, 1.0f);
        }
    }
}
