package kat.respect.b2.module.modules.misc;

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
import kat.respect.b2.util.NotificationManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Notifications — custom popups for anything. Client code and other modules
 * push entries through {@link NotificationManager}; this module renders them
 * in a corner with slide-in and fade animations. Position, size, duration,
 * colors and style are all configurable.
 *
 * Drawing goes through {@link NvgUtil}: on the NanoVG (OpenGL) renderer the
 * popups are drawn in the pre-flip overlay pass exactly like the ClickGUI,
 * and on the Blaze3D (Vulkan / mobile) renderer in the HUD extraction pass.
 */
public final class Notifications extends Module {

    public enum Position {
        TOP_RIGHT, TOP_LEFT, BOTTOM_RIGHT, BOTTOM_LEFT
    }

    private final EnumSetting<Position> position = new EnumSetting<>("Position", Position.TOP_RIGHT);
    private final NumberSetting duration = new NumberSetting("Duration", "Seconds a popup stays", 4.0, 2.0, 10.0, 0.5);
    private final NumberSetting maxDisplay = new NumberSetting("Max Display", "Popups on screen at once", 4.0, 1.0, 8.0, 1.0);
    private final NumberSetting width = new NumberSetting("Width", "Popup width in pixels", 200.0, 120.0, 360.0, 5.0);
    private final BooleanSetting rounded = new BooleanSetting("Rounded", "Rounded corners", true);
    private final NumberSetting radius = new NumberSetting("Radius", "Corner radius when rounded", 6.0, 0.0, 12.0, 1.0);
    private final BooleanSetting shadow = new BooleanSetting("Shadow", "Soft drop shadow", true);
    private final BooleanSetting icon = new BooleanSetting("Icon", "Type-colored bar on the left edge", true);
    private final ColorSetting background = new ColorSetting("Background", "Popup surface color", 0xD0151520);
    private final ColorSetting textColor = new ColorSetting("Text", "Title and message color", 0xFFFFFFFF);
    private final ColorSetting infoColor = new ColorSetting("Info Color", 0xFF9D6BFF);
    private final ColorSetting successColor = new ColorSetting("Success Color", 0xFF4ADE80);
    private final ColorSetting warningColor = new ColorSetting("Warning Color", 0xFFFACC15);
    private final ColorSetting errorColor = new ColorSetting("Error Color", 0xFFEF4444);

    // Layout (GUI-scaled pixels, same space the ClickGUI draws in)
    private static final float MARGIN = 4f;
    private static final float GAP = 4f;
    private static final float PAD_X = 10f;
    private static final float PAD_TOP = 6.5f;
    private static final float PAD_BOTTOM = 6.5f;
    private static final float ROW = 13f;         // vertical slot per text line
    private static final float TEXT_OFFSET_Y = 2.5f;
    private static final float TITLE_SIZE = 10.5f;
    private static final float TEXT_SIZE = 9.5f;
    private static final float ICON_W = 2.5f;
    private static final int FADE_MS = 250;
    private static final int SHADOW_LAYERS = 4;

    public Notifications() {
        super("Notifications", "Dispatches hardware-accelerated vector UI toasts via NanoVG and Blaze3D rendering pipelines to display module state transitions and anti-cheat event alerts", Category.MISC);
        radius.setVisibility(() -> rounded.getValue());
        addSettings(position, duration, maxDisplay, width, rounded, radius, shadow, icon,
                background, textColor, infoColor, successColor, warningColor, errorColor);
    }

    /** Blaze3D path (Vulkan / mobile): drawn at the tail of the in-game HUD extraction. */
    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (Renderer2D.isNanoVGActive()) return; // NanoVG path owns this frame
        drawNotifications(0L, event.getGraphics().guiWidth(), event.getGraphics().guiHeight());
    }

    /** NanoVG path (OpenGL): drawn in the pre-flip overlay pass, same look as the ClickGUI. */
    @EventHandler
    public void onOverlayRender(OverlayRenderEvent event) {
        if (!Renderer2D.isNanoVGActive()) return; // Blaze3D path owns this frame
        drawNotifications(event.getVg(), event.getScreenW(), event.getScreenH());
    }

    private void drawNotifications(long vg, float screenW, float screenH) {
        NotificationManager.prune();
        List<NotificationManager.Notification> all = NotificationManager.snapshot();
        if (all.isEmpty()) return;

        float popupW = width.getValueInt();
        int max = maxDisplay.getValueInt();
        boolean fromTop = position.getValue() == Position.TOP_RIGHT || position.getValue() == Position.TOP_LEFT;
        boolean fromRight = position.getValue() == Position.TOP_RIGHT || position.getValue() == Position.BOTTOM_RIGHT;

        // Newest popup sits closest to the edge, older ones stack inward.
        long now = System.currentTimeMillis();
        List<NotificationManager.Notification> visible = new ArrayList<>();
        for (NotificationManager.Notification n : all) {
            if (!n.isExpired(now)) {
                visible.add(n);
            }
        }
        if (visible.size() > max) {
            visible.subList(max, visible.size()).clear();
        }

        float stackY = fromTop ? MARGIN : screenH - MARGIN;
        for (NotificationManager.Notification n : visible) {
            float h = measureHeight(vg, n.message(), popupW);
            float alpha = alphaFor(n, now);
            if (alpha > 0.01f) {
                float slide = slideFor(n, now, fromRight);
                float x = fromRight ? screenW - MARGIN - popupW + slide : MARGIN - slide;
                float y = fromTop ? stackY : stackY - h;
                drawPopup(vg, n, x, y, popupW, h, alpha);
            }
            if (fromTop) {
                stackY += h + GAP;
            } else {
                stackY -= h + GAP;
            }
        }
    }

    // ===================================================================
    //  Layout
    // ===================================================================

    private float measureHeight(long vg, String message, float popupW) {
        float textW = popupW - PAD_X * 2 - (icon.getValue() ? 5f : 0f);
        int lines = Math.max(1, wrap(vg, message, textW).size());
        return PAD_TOP + (lines + 1) * ROW + PAD_BOTTOM;
    }

    /** Word-wraps the text to the popup width (font metrics from the active renderer). */
    private List<String> wrap(long vg, String text, float maxW) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (NvgUtil.textWidth(vg, candidate, TEXT_SIZE) > maxW && !line.isEmpty()) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) {
                line.append(' ');
            }
            line.append(word);
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    // ===================================================================
    //  Animation
    // ===================================================================

    /** 0..1: fades in at birth, fades out before death. */
    private float alphaFor(NotificationManager.Notification n, long now) {
        long age = n.getAge(now);
        long total = n.durationMs();
        if (age < FADE_MS) {
            return age / (float) FADE_MS;
        }
        long remaining = total - age;
        if (remaining < FADE_MS) {
            return Math.max(0.0f, remaining / (float) FADE_MS);
        }
        return 1.0f;
    }

    /** GUI-pixels of slide-in travel from the screen edge (eased out). */
    private float slideFor(NotificationManager.Notification n, long now, boolean fromRight) {
        long age = n.getAge(now);
        float t = Math.min(1.0f, age / (float) FADE_MS);
        float eased = 1.0f - (float) Math.pow(1.0 - t, 3);
        float travel = 28.0f * (1.0f - eased);
        return fromRight ? travel : -travel;
    }

    // ===================================================================
    //  Drawing
    // ===================================================================

    /** Scales the alpha channel by fade, keeps RGB untouched. */
    private static int faded(int argb, float fade) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, fade)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private void drawPopup(long vg, NotificationManager.Notification n,
                           float x, float y, float w, float h, float alpha) {
        int accent = accentFor(n.type());
        int corner = Math.min(radius.getValueInt(), (int) Math.min(w / 2f, h / 2f));

        if (shadow.getValue()) {
            drawSoftShadow(vg, x, y, w, h, corner, alpha);
        }

        NvgUtil.fillRounded(vg, x, y, w, h, corner, faded(background.getValue(), alpha));
        NvgUtil.strokeRounded(vg, x + 0.5f, y + 0.5f, w - 1f, h - 1f, corner, 1f,
                faded(0x2EFFFFFF, alpha));

        if (icon.getValue()) {
            float barX = x + (corner > 0 ? corner : 2.5f);
            NvgUtil.fillRounded(vg, barX, y + 6f, ICON_W, h - 12f, ICON_W / 2f,
                    faded(accent, alpha));
        }

        float textX = x + PAD_X + (icon.getValue() ? 5f : 0f);
        float textW = w - PAD_X * 2 - (icon.getValue() ? 5f : 0f);
        float rowY = y + PAD_TOP;

        // Title
        NvgUtil.drawText(vg, n.title(), textX, rowY + TEXT_OFFSET_Y, TITLE_SIZE,
                faded(textColor.getValue(), alpha), NvgUtil.ALIGN_LEFT_TOP);
        rowY += ROW;

        // Message (dimmed so the title leads the eye)
        int dim = NvgUtil.withAlpha(NvgUtil.darken(textColor.getValue(), 0.25f),
                Math.round(215 * alpha));
        for (String line : wrap(vg, n.message(), textW)) {
            NvgUtil.drawText(vg, line, textX, rowY + TEXT_OFFSET_Y, TEXT_SIZE,
                    dim, NvgUtil.ALIGN_LEFT_TOP);
            rowY += ROW;
        }
    }

    /** Layered expanding rounded rects — cheap soft shadow, fades with the popup. */
    private void drawSoftShadow(long vg, float x, float y, float w, float h, float corner, float alpha) {
        float[] offset = { 5f, 3.5f, 2f, 1f };
        int[] alphas = { 6, 13, 22, 34 };
        for (int i = 0; i < SHADOW_LAYERS; i++) {
            float o = offset[i];
            int a = Math.round(alphas[i] * alpha);
            NvgUtil.fillRounded(vg, x - o, y - o, w + o * 2, h + o * 2,
                    Math.max(0f, corner + o * 0.8f), (a << 24));
        }
    }

    private int accentFor(NotificationManager.Type type) {
        return switch (type) {
            case INFO -> infoColor.getValue();
            case SUCCESS -> successColor.getValue();
            case WARNING -> warningColor.getValue();
            case ERROR -> errorColor.getValue();
        };
    }
}
