package kat.respect.b2.module.modules.client;

import kat.respect.b2.RespectB2;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.Setting;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class ArrayLists extends Module {

    private static final Minecraft mc = Minecraft.getInstance();

    // Design & Layout
    private final ModeSetting design = new ModeSetting("Design", "Visual style of array entries",
            "Bar", List.of("Bar", "Pill", "Connected", "Minimal"));
    private final ModeSetting position = new ModeSetting("Position", "Screen anchor", "Top Right",
            List.of("Top Right", "Top Left", "Bottom Right", "Bottom Left"));
    private final ModeSetting sorting = new ModeSetting("Sorting", "How the arraylist is ordered",
            "Longest", List.of("Longest", "Shortest", "Alphabetical"));

    // Coloring
    private final ModeSetting colors = new ModeSetting("Color Mode", "Accent colouring mode",
            "Wave", List.of("Wave", "Astolfo", "Rainbow", "Category", "Custom", "Fade"));
    private final ColorSetting color = new ColorSetting("Accent", "Primary accent colour", 0xFF818CF8);
    private final ColorSetting color2 = new ColorSetting("Secondary Color", "Second colour for Wave mode", 0xFFC084FC);
    private final NumberSetting waveSpeed = new NumberSetting("Wave Speed", "Color cycle speed", 2.0, 0.5, 5.0, 0.1);
    private final ModeSetting colorText = new ModeSetting("Text Color", "How module names are coloured",
            "White", List.of("White", "Match Accent", "Custom"));
    private final ColorSetting customTextColor = new ColorSetting("Custom Text Color", "Module name colour", 0xFFFFFFFF);

    // Module Info Tag
    private final ModeSetting info = new ModeSetting("Info", "Setting values shown next to each module",
            "Auto", List.of("Auto", "Modes", "Numbers", "All", "Off"));
    private final ModeSetting infoBracket = new ModeSetting("Info Bracket", "Formatting bracket around info",
            "None", List.of("None", "[]", "()", "<>", "-", "|"));
    private final ModeSetting infoColorMode = new ModeSetting("Info Color Mode", "Colouring of setting info",
            "Dimmed", List.of("Dimmed", "Match Accent", "Custom"));
    private final ColorSetting infoColor = new ColorSetting("Info Colour", "Setting value colour when Custom", 0xFF94A3B8);
    private final NumberSetting infoSize = new NumberSetting("Info Size", "Scale multiplier for info text", 0.85, 0.5, 1.0, 0.05);
    private final ModeSetting textCase = new ModeSetting("Text Case", "Module name casing", "Normal", List.of("Normal", "Upper", "Lower"));

    // Panels, Outline & Bars
    private final BooleanSetting background = new BooleanSetting("Background", "Translucent entry background plate", true);
    private final BooleanSetting blur = new BooleanSetting("Blur", "Liquid glass backdrop blur behind entries", true);
    private final ColorSetting bgColor = new ColorSetting("Background Colour", "Entry panel colour (alpha = opacity)", 0x48090812);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Subtle outline around entries", false);
    private final ModeSetting outlineMode = new ModeSetting("Outline Mode", "Outline style in connected mode",
            "No Overlap", List.of("No Overlap", "Connect"));
    private final ModeSetting outlineColor = new ModeSetting("Outline Color", "Color mode for outline",
            "Subtle White", List.of("Subtle White", "Accent", "Custom"));
    private final ColorSetting customOutlineColor = new ColorSetting("Custom Outline Color", "Outline colour when Custom", 0x22FFFFFF);
    private final BooleanSetting accentBar = new BooleanSetting("Accent Bar", "Coloured bar on the entry edge", true);
    private final NumberSetting accentBarWidth = new NumberSetting("Bar Width", "Thickness of accent bar", 2.5, 1.0, 6.0, 0.5);
    private final BooleanSetting accentGlow = new BooleanSetting("Accent Glow", "Subtle neon glow behind accent bar", true);
    private final BooleanSetting textShadow = new BooleanSetting("Text Shadow", "Draw a shadow behind the text", true);

    // Dimensions & Spacing
    private final NumberSetting entryHeight = new NumberSetting("Height", "Height of each module entry", 15.0, 11.0, 22.0, 0.5);
    private final NumberSetting textSize = new NumberSetting("Font Size", "Font size for module names", 10.0, 7.5, 14.0, 0.5);
    private final NumberSetting radius = new NumberSetting("Corner Radius", "Entry corner rounding", 3.0, 0.0, 10.0, 0.5);
    private final NumberSetting padding = new NumberSetting("Padding", "Horizontal padding inside entries", 5.5, 2.0, 15.0, 0.5);
    private final NumberSetting spacing = new NumberSetting("Spacing", "Vertical gap between entries", 2.0, 0.0, 10.0, 0.5);
    private final NumberSetting marginX = new NumberSetting("Margin X", "Distance from the screen edges", 4.0, 0.0, 100.0, 1.0);
    private final NumberSetting marginY = new NumberSetting("Margin Y", "Distance from the top/bottom edge", 4.0, 0.0, 100.0, 1.0);
    private final NumberSetting scale = new NumberSetting("Scale", "HUD scale multiplier", 1.0, 0.5, 2.0, 0.05);

    // Animation
    private final BooleanSetting animate = new BooleanSetting("Smooth Animation", "Silky slide and collapse animations", true);
    private final NumberSetting animSpeed = new NumberSetting("Anim Speed", "Animation responsiveness", 14.0, 5.0, 25.0, 1.0);

    // Watermark
    private final BooleanSetting watermark = new BooleanSetting("Watermark", "Draws the client watermark", true);
    private final ModeSetting watermarkStyle = new ModeSetting("Watermark Style", "Visual style of watermark",
            "Modern Pill", List.of("Modern Pill", "Classic", "Simple Text"));
    private final BooleanSetting watermarkBg = new BooleanSetting("Watermark Background", "Panel behind the watermark", true);
    private final BooleanSetting watermarkFps = new BooleanSetting("FPS in Watermark", "Shows the live FPS", true);

    private final Map<Module, Float> anims = new HashMap<>();
    private long lastFrame;

    private static final class Entry {
        final Module module;
        final String label;
        final String info;
        final float width;
        final float anim;

        Entry(Module module, String label, String info, float width, float anim) {
            this.module = module;
            this.label = label;
            this.info = info;
            this.width = width;
            this.anim = anim;
        }
    }

    private static final class LayoutEntry {
        final Entry entry;
        final float x;
        final float y;
        final float w;
        final float h;
        final float anim;
        final int index;

        LayoutEntry(Entry entry, float x, float y, float w, float h, float anim, int index) {
            this.entry = entry;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.anim = anim;
            this.index = index;
        }
    }

    public ArrayLists() {
        super("ArrayLists", "Clean HUD listing enabled modules", Category.INTERFACE);
        blur.setVisibility(background::getValue);
        outlineMode.setVisibility(outline::getValue);
        addSettings(
                design, position, sorting,
                colors, color, color2, waveSpeed, colorText, customTextColor,
                info, infoBracket, infoColorMode, infoColor, infoSize, textCase,
                background, blur, bgColor, outline, outlineMode, outlineColor, customOutlineColor,
                accentBar, accentBarWidth, accentGlow, textShadow,
                entryHeight, textSize, radius, padding, spacing, marginX, marginY, scale,
                animate, animSpeed,
                watermark, watermarkStyle, watermarkBg, watermarkFps
        );
    }

    @Override
    protected void onDisable() {
        anims.clear();
        lastFrame = 0L;
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (mc.getWindow() == null) return;
        render(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
    }

    private void render(float screenW, float screenH) {
        if (mc.player == null) return;

        float dt = frameDelta();
        float s = scale.getValue().floatValue();
        float margin = marginX.getValue().floatValue() * s;
        float topMargin = marginY.getValue().floatValue() * s;
        float gap = design.isMode("Connected") ? 0f : (spacing.getValue().floatValue() * s);
        float baseH = entryHeight.getValue().floatValue() * s;
        float infoScale = infoSize.getValue().floatValue();

        boolean right = position.getValue().endsWith("Right");
        boolean bottom = position.getValue().startsWith("Bottom");
        float anchorX = right ? screenW - margin : margin;

        if ((background.getValue() || watermarkBg.getValue()) && blur.getValue()) {
            kat.respect.b2.render.mobile.MobileDraw2D.getInstance().requestBlur();
        }

        List<Entry> entries = collectEntries(s, infoScale, dt);
        boolean showWatermark = watermark.getValue() && !watermarkStyle.isMode("Off");
        if (entries.isEmpty() && !showWatermark) return;

        float y = bottom ? screenH - topMargin : topMargin;
        long now = System.currentTimeMillis();

        if (showWatermark) {
            if (!bottom) {
                float wmH = drawWatermark(anchorX, y, right, false, s, now);
                y += wmH + (spacing.getValue().floatValue() * s * 1.5f);
            } else {
                float wmH = drawWatermark(anchorX, y, right, true, s, now);
                y -= wmH + (spacing.getValue().floatValue() * s * 1.5f);
            }
        }

        List<LayoutEntry> layout = new ArrayList<>(entries.size());
        int index = 0;
        for (Entry entry : entries) {
            float anim = entry.anim;
            float ease = easeOut(anim);
            float slotH = (baseH + gap) * (animate.getValue() ? ease : 1.0f);
            if (slotH < 0.4f) continue;

            float drawY = bottom ? (y - baseH) : y;
            float w = entry.width;
            float slide = animate.getValue() ? (1.0f - ease) * (w + 25.0f * s) : 0.0f;
            float x = right ? (anchorX - w + slide) : (anchorX - slide);

            layout.add(new LayoutEntry(entry, x, drawY, w, baseH, anim, index));
            y += bottom ? -slotH : slotH;
            index++;
        }

        for (LayoutEntry le : layout) {
            drawEntry(le, layout, right, s, infoScale, now);
        }
    }

    private List<Entry> collectEntries(float s, float infoScale, float dt) {
        Set<Module> enabled = new HashSet<>(ModuleManager.INSTANCE.getEnabledModules());
        enabled.remove(this);

        float speed = animate.getValue() ? animSpeed.getValue().floatValue() : 1000.0f;
        float factor = 1.0f - (float) Math.exp(-speed * dt);

        Set<Module> present = new HashSet<>(enabled);
        present.addAll(anims.keySet());

        List<Entry> entries = new ArrayList<>(present.size());
        for (Module module : present) {
            boolean on = enabled.contains(module);
            float current = anims.getOrDefault(module, on ? 0.0f : 1.0f);
            float target = on ? 1.0f : 0.0f;
            current += (target - current) * factor;
            if (Math.abs(target - current) < 0.002f) current = target;

            if (current <= 0.002f) {
                anims.remove(module);
                continue;
            }
            anims.put(module, current);

            String label = applyCase(module.getName());
            String info = formatInfo(infoOf(module));
            float width = entryWidth(label, info, s, infoScale);
            entries.add(new Entry(module, label, info, width, current));
        }

        if (sorting.isMode("Alphabetical")) {
            entries.sort(Comparator.comparing(e -> e.label, String.CASE_INSENSITIVE_ORDER));
        } else if (sorting.isMode("Shortest")) {
            entries.sort(Comparator.comparingDouble((Entry e) -> e.width));
        } else {
            // "Longest" (default)
            entries.sort(Comparator.comparingDouble((Entry e) -> e.width).reversed());
        }
        return entries;
    }

    private float entryWidth(String label, String info, float s, float infoScale) {
        float labelSize = textSize.getValue().floatValue() * s;
        float infoSizePx = labelSize * infoScale;
        float labelW = NvgUtil.textWidth(label, labelSize);
        float spaceW = info.isEmpty() ? 0f : (4.0f * s);
        float infoW = info.isEmpty() ? 0f : NvgUtil.textWidth(info, infoSizePx);
        float pad = padding.getValue().floatValue() * s;
        float barW = (accentBar.getValue() && !design.isMode("Minimal")) ? (accentBarWidth.getValue().floatValue() * s) : 0f;
        float pillExtra = design.isMode("Pill") ? (6.0f * s) : 0f;

        return pad + labelW + spaceW + infoW + pad + barW + pillExtra;
    }

    private void drawEntry(LayoutEntry le, List<LayoutEntry> layout,
                           boolean right, float s, float infoScale, long now) {
        Entry entry = le.entry;
        float x = le.x;
        float y = le.y;
        float w = le.w;
        float h = le.h;
        float anim = le.anim;
        int index = le.index;

        float r = radius.getValue().floatValue() * s;
        float pad = padding.getValue().floatValue() * s;
        boolean hasBar = accentBar.getValue() && !design.isMode("Minimal");
        float barW = hasBar ? (accentBarWidth.getValue().floatValue() * s) : 0f;
        float pillExtra = design.isMode("Pill") ? (3.0f * s) : 0f;

        float labelSize = textSize.getValue().floatValue() * s;
        float infoSizePx = labelSize * infoScale;
        float entryAlpha = Math.max(0f, Math.min(1f, anim));

        int accent = getEntryColor(entry.module, index, now);
        int txtColor = getTextColor(accent);
        int infColor = getInfoColor(accent);

        String style = design.getValue();

        // 1. Background (with liquid glass blur support)
        if (!style.equals("Minimal") && background.getValue()) {
            int bg = NvgUtil.withAlpha(bgColor.getValue(), entryAlpha);
            if (blur.getValue()) {
                if (style.equals("Pill")) {
                    float pillR = h * 0.5f;
                    NvgUtil.liquidGlass(x, y, w, h, pillR, bg, 12.0f);
                } else if (style.equals("Connected")) {
                    NvgUtil.liquidGlass(x, y, w, h, 0f, bg, 12.0f);
                } else {
                    // "Bar"
                    NvgUtil.liquidGlass(x, y, w, h, r, bg, 12.0f);
                }
            } else {
                if (style.equals("Pill")) {
                    float pillR = h * 0.5f;
                    NvgUtil.fillRounded(x, y, w, h, pillR, bg);
                } else if (style.equals("Connected")) {
                    NvgUtil.fillRect(x, y, w, h, bg);
                } else {
                    // "Bar"
                    NvgUtil.fillRounded(x, y, w, h, r, bg);
                }
            }
        }

        // 2. Outline (with connected No Overlap mode support)
        if (!style.equals("Minimal") && outline.getValue()) {
            int outCol = switch (outlineColor.getValue()) {
                case "Accent" -> accent;
                case "Custom" -> customOutlineColor.getValue();
                default -> 0x22FFFFFF;
            };
            int strokeCol = NvgUtil.withAlpha(outCol, entryAlpha * 0.7f);
            if (style.equals("Connected") && outlineMode.isMode("No Overlap")) {
                drawConnectedNoOverlapOutline(le, layout, strokeCol);
            } else {
                float outR = style.equals("Pill") ? (h * 0.5f) : (style.equals("Connected") ? 0f : r);
                NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, w + 1f, h + 1f, outR, 1.0f, strokeCol);
            }
        }

        // 3. Accent Bar & Glow
        if (hasBar && barW > 0f) {
            float barX = right ? (x + w - barW) : x;
            float barY = y;
            float barH = h;

            if (accentGlow.getValue()) {
                NvgUtil.drawShadow(barX - 1.5f, barY - 1.5f, barW + 3f, barH + 3f, 4.0f,
                        NvgUtil.withAlpha(accent, (int) (65 * entryAlpha)));
            }

            int barCol = NvgUtil.withAlpha(accent, entryAlpha);
            if (style.equals("Pill")) {
                float inset = 2.5f * s;
                float pBarX = right ? (x + w - barW - inset) : (x + inset);
                float pBarH = h - inset * 2f;
                NvgUtil.fillRounded(pBarX, y + inset, barW, pBarH, barW * 0.5f, barCol);
            } else if (style.equals("Connected")) {
                NvgUtil.fillRect(barX, barY, barW, barH, barCol);
            } else {
                float barR = Math.min(r, 1.5f);
                NvgUtil.fillRounded(barX, barY, barW, barH, barR, barCol);
            }
        }

        // 4. Text positioning & perfect vertical centering
        float textX = right ? (x + pad + pillExtra) : (x + (hasBar ? barW : 0f) + pad + pillExtra);
        float centerY = y + h * 0.5f;

        float labelW = NvgUtil.textWidth(entry.label, labelSize);
        float spaceW = entry.info.isEmpty() ? 0f : (4.0f * s);
        float infoX = textX + labelW + spaceW;

        if (textShadow.getValue()) {
            int shadowCol = NvgUtil.withAlpha(0x000000, entryAlpha * 0.75f);
            NvgUtil.drawText(entry.label, textX + 1.0f, centerY + 1.0f, labelSize, shadowCol, NvgUtil.ALIGN_LEFT_MIDDLE);
            if (!entry.info.isEmpty()) {
                NvgUtil.drawText(entry.info, infoX + 1.0f, centerY + 1.0f, infoSizePx, shadowCol, NvgUtil.ALIGN_LEFT_MIDDLE);
            }
        }

        NvgUtil.drawText(entry.label, textX, centerY, labelSize, NvgUtil.withAlpha(txtColor, entryAlpha), NvgUtil.ALIGN_LEFT_MIDDLE);

        if (!entry.info.isEmpty()) {
            NvgUtil.drawText(entry.info, infoX, centerY, infoSizePx, NvgUtil.withAlpha(infColor, entryAlpha), NvgUtil.ALIGN_LEFT_MIDDLE);
        }
    }

    private void drawConnectedNoOverlapOutline(LayoutEntry cur, List<LayoutEntry> layout, int strokeCol) {
        float curLeft = cur.x;
        float curRight = cur.x + cur.w;
        float curTop = cur.y;
        float curBottom = cur.y + cur.h;

        // Find touching neighbors directly above and below
        LayoutEntry above = null;
        LayoutEntry below = null;
        for (LayoutEntry other : layout) {
            if (other == cur) continue;
            if (Math.abs((other.y + other.h) - curTop) < 1.0f) {
                above = other;
            }
            if (Math.abs(curBottom - other.y) < 1.0f) {
                below = other;
            }
        }

        // 1. Vertical edges (outer perimeter)
        NvgUtil.drawLine(curLeft, curTop, curLeft, curBottom, 1.0f, strokeCol);
        NvgUtil.drawLine(curRight, curTop, curRight, curBottom, 1.0f, strokeCol);

        // 2. Top edge: omit overlapping touching segment with neighbor above
        if (above == null) {
            NvgUtil.drawLine(curLeft, curTop, curRight, curTop, 1.0f, strokeCol);
        } else {
            float overlapStart = Math.max(curLeft, above.x);
            float overlapEnd = Math.min(curRight, above.x + above.w);
            if (overlapStart < overlapEnd) {
                if (curLeft < overlapStart - 0.5f) {
                    NvgUtil.drawLine(curLeft, curTop, overlapStart, curTop, 1.0f, strokeCol);
                }
                if (curRight > overlapEnd + 0.5f) {
                    NvgUtil.drawLine(overlapEnd, curTop, curRight, curTop, 1.0f, strokeCol);
                }
            } else {
                NvgUtil.drawLine(curLeft, curTop, curRight, curTop, 1.0f, strokeCol);
            }
        }

        // 3. Bottom edge: omit overlapping touching segment with neighbor below
        if (below == null) {
            NvgUtil.drawLine(curLeft, curBottom, curRight, curBottom, 1.0f, strokeCol);
        } else {
            float overlapStart = Math.max(curLeft, below.x);
            float overlapEnd = Math.min(curRight, below.x + below.w);
            if (overlapStart < overlapEnd) {
                if (curLeft < overlapStart - 0.5f) {
                    NvgUtil.drawLine(curLeft, curBottom, overlapStart, curBottom, 1.0f, strokeCol);
                }
                if (curRight > overlapEnd + 0.5f) {
                    NvgUtil.drawLine(overlapEnd, curBottom, curRight, curBottom, 1.0f, strokeCol);
                }
            } else {
                NvgUtil.drawLine(curLeft, curBottom, curRight, curBottom, 1.0f, strokeCol);
            }
        }
    }

    private float drawWatermark(float anchorX, float y, boolean right, boolean bottom, float s, long now) {
        String style = watermarkStyle.getValue();
        if (style.equals("Off")) return 0f;

        String name = applyCase(RespectB2.NAME);
        String ver = RespectB2.VERSION;
        String fps = watermarkFps.getValue() ? (mc.getFps() + " FPS") : "";

        int wmAccent = getEntryColor(this, 0, now);
        float h = 17.0f * s;
        float drawY = bottom ? (y - h) : y;
        float centerY = drawY + h * 0.5f;

        if (style.equals("Simple Text")) {
            float titleSize = 11.0f * s;
            float subSize = 9.0f * s;
            String text = name + " " + ver + (fps.isEmpty() ? "" : ("  •  " + fps));
            float w = NvgUtil.textWidth(text, titleSize);
            float x = right ? (anchorX - w) : anchorX;

            if (textShadow.getValue()) {
                NvgUtil.drawText(text, x + 1.0f, centerY + 1.0f, titleSize, NvgUtil.withAlpha(0x000000, 0.8f), NvgUtil.ALIGN_LEFT_MIDDLE);
            }
            NvgUtil.drawText(name, x, centerY, titleSize, wmAccent, NvgUtil.ALIGN_LEFT_MIDDLE);

            float nameW = NvgUtil.textWidth(name + " ", titleSize);
            NvgUtil.drawText(ver, x + nameW, centerY, titleSize, 0xFFFFFFFF, NvgUtil.ALIGN_LEFT_MIDDLE);

            if (!fps.isEmpty()) {
                float verW = NvgUtil.textWidth(ver + "  •  ", titleSize);
                NvgUtil.drawText(fps, x + nameW + verW, centerY, subSize, 0xFF94A3B8, NvgUtil.ALIGN_LEFT_MIDDLE);
            }
            return h;
        }

        if (style.equals("Classic")) {
            float titleSize = 10.5f * s;
            float subSize = 8.5f * s;
            float titleW = NvgUtil.textWidth(name, titleSize);
            float verW = NvgUtil.textWidth(" " + ver, subSize);
            float fpsW = fps.isEmpty() ? 0f : NvgUtil.textWidth(" • " + fps, subSize);
            float barW = 2.5f * s;
            float pad = 6.0f * s;
            float w = pad + titleW + verW + fpsW + pad + barW;
            float x = right ? (anchorX - w) : anchorX;
            float r = radius.getValue().floatValue() * s;

            if (watermarkBg.getValue()) {
                if (blur.getValue()) {
                    NvgUtil.liquidGlass(x, drawY, w, h, r, bgColor.getValue(), 12.0f);
                } else {
                    NvgUtil.fillRounded(x, drawY, w, h, r, bgColor.getValue());
                }
            }

            // Accent bar
            float barX = right ? (x + w - barW) : x;
            NvgUtil.fillRounded(barX, drawY, barW, h, Math.min(r, 1.5f), wmAccent);

            float curX = right ? (x + pad) : (x + barW + pad);
            NvgUtil.drawText(name, curX, centerY, titleSize, 0xFFFFFFFF, NvgUtil.ALIGN_LEFT_MIDDLE);
            curX += titleW;

            NvgUtil.drawText(" " + ver, curX, centerY, subSize, wmAccent, NvgUtil.ALIGN_LEFT_MIDDLE);
            curX += verW;

            if (!fps.isEmpty()) {
                NvgUtil.drawText(" • " + fps, curX, centerY, subSize, 0xFF94A3B8, NvgUtil.ALIGN_LEFT_MIDDLE);
            }
            return h;
        }

        // Default: "Modern Pill"
        float titleSize = 10.5f * s;
        float tagSize = 8.0f * s;
        float fpsSize = 8.5f * s;
        float r = h * 0.5f;

        float titleW = NvgUtil.textWidth(name, titleSize);
        float tagTextW = NvgUtil.textWidth(ver, tagSize);
        float tagPadH = 4.0f * s;
        float tagW = tagTextW + tagPadH * 2f;
        float tagH = 11.5f * s;

        float fpsW = fps.isEmpty() ? 0f : NvgUtil.textWidth(fps, fpsSize);
        float dotSpace = fps.isEmpty() ? 0f : (12.0f * s);

        float padLeft = 8.0f * s;
        float padRight = 8.0f * s;
        float w = padLeft + (3.0f * s * 2f + 4.0f * s) + titleW + (5.0f * s) + tagW + (fps.isEmpty() ? 0f : (dotSpace + fpsW)) + padRight;
        float x = right ? (anchorX - w) : anchorX;

        if (watermarkBg.getValue()) {
            if (blur.getValue()) {
                NvgUtil.liquidGlass(x, drawY, w, h, r, bgColor.getValue(), 12.0f);
            } else {
                NvgUtil.fillRounded(x, drawY, w, h, r, bgColor.getValue());
            }
            NvgUtil.strokeRounded(x - 0.5f, drawY - 0.5f, w + 1f, h + 1f, r, 1.0f, 0x20FFFFFF);
        }

        float curX = x + padLeft;

        // Glowing accent indicator dot
        float dotR = 2.5f * s;
        NvgUtil.fillCircle(curX + dotR, centerY, dotR, wmAccent);
        curX += dotR * 2f + 5.0f * s;

        // Client title
        NvgUtil.drawText(name, curX, centerY, titleSize, 0xFFFFFFFF, NvgUtil.ALIGN_LEFT_MIDDLE);
        curX += titleW + 5.0f * s;

        // Version badge pill
        float tagY = centerY - tagH * 0.5f;
        NvgUtil.fillRounded(curX, tagY, tagW, tagH, tagH * 0.5f, NvgUtil.withAlpha(wmAccent, 0x30));
        NvgUtil.strokeRounded(curX - 0.5f, tagY - 0.5f, tagW + 1f, tagH + 1f, tagH * 0.5f, 1.0f, NvgUtil.withAlpha(wmAccent, 0x75));
        NvgUtil.drawText(ver, curX + tagW * 0.5f, centerY, tagSize, NvgUtil.brighten(wmAccent, 0.25f), NvgUtil.ALIGN_CENTER_MIDDLE);
        curX += tagW;

        // Live FPS
        if (!fps.isEmpty()) {
            float midDotX = curX + 6.0f * s;
            NvgUtil.fillCircle(midDotX, centerY, 1.5f * s, 0x40FFFFFF);

            curX += 12.0f * s;
            NvgUtil.drawText(fps, curX, centerY, fpsSize, 0xFF94A3B8, NvgUtil.ALIGN_LEFT_MIDDLE);
        }

        return h;
    }

    private int getEntryColor(Module module, int index, long time) {
        String mode = colors.getValue();
        float speed = waveSpeed.getValue().floatValue();
        return switch (mode) {
            case "Wave" -> wave(time, index, speed, color.getValue(), color2.getValue());
            case "Astolfo" -> astolfo(time, index, speed);
            case "Rainbow" -> rainbow(time, index, speed);
            case "Category" -> categoryColor(module != null ? module.getCategory() : Category.INTERFACE);
            case "Fade" -> fade(time, index, speed, color.getValue());
            default -> color.getValue();
        };
    }

    private int getTextColor(int accent) {
        String mode = colorText.getValue();
        return switch (mode) {
            case "Match Accent" -> accent;
            case "Custom" -> customTextColor.getValue();
            default -> 0xFFFFFFFF;
        };
    }

    private int getInfoColor(int accent) {
        String mode = infoColorMode.getValue();
        return switch (mode) {
            case "Match Accent" -> NvgUtil.brighten(accent, 0.1f);
            case "Custom" -> infoColor.getValue();
            default -> 0xFF94A3B8; // Dimmed sleek slate
        };
    }

    private static int wave(long time, int index, float speed, int c1, int c2) {
        double offset = (time * speed * 0.002) - (index * 0.22);
        float t = (float) ((Math.sin(offset) + 1.0) * 0.5);
        return NvgUtil.lerpColor(c1, c2, t);
    }

    private static int astolfo(long time, int index, float speed) {
        float delay = (time * speed * 0.15f - index * 14.0f) % 360.0f;
        if (delay < 0) delay += 360.0f;
        float progress = (delay > 180.0f ? 360.0f - delay : delay) / 180.0f;
        return NvgUtil.lerpColor(0xFF22D3EE, 0xFFEC4899, progress);
    }

    private static int rainbow(long time, int index, float speed) {
        float hue = ((time * speed * 0.00035f) - (index * 0.035f)) % 1.0f;
        if (hue < 0) hue += 1.0f;
        int rgb = java.awt.Color.HSBtoRGB(hue, 0.75f, 1.0f);
        return 0xFF000000 | (rgb & 0x00FFFFFF);
    }

    private static int fade(long time, int index, float speed, int baseColor) {
        double offset = (time * speed * 0.002) - (index * 0.2);
        float t = (float) ((Math.sin(offset) + 1.0) * 0.5);
        int dark = NvgUtil.darken(baseColor, 0.45f);
        return NvgUtil.lerpColor(dark, baseColor, t);
    }

    private static int categoryColor(Category category) {
        if (category == null) return 0xFF94A3B8;
        return switch (category) {
            case COMBAT -> 0xFFF43F5E;
            case MOVEMENT -> 0xFF10B981;
            case RENDER -> 0xFF3B82F6;
            case WORLD -> 0xFFF59E0B;
            case MISC -> 0xFFA855F7;
            case INTERFACE, HUD -> 0xFF06B6D4;
            case EXPLOIT -> 0xFFEC4899;
            case PLAYER -> 0xFF8B5CF6;
            case CLIENT -> 0xFF818CF8;
            case MACRO -> 0xFF14B8A6;
        };
    }

    private String infoOf(Module module) {
        String mode = info.getValue();
        if (mode.equals("Off")) return "";

        boolean modes = !mode.equals("Numbers");
        boolean numbers = !mode.equals("Modes");
        boolean all = mode.equals("All");

        List<String> parts = new ArrayList<>(3);

        if (modes) {
            for (Setting<?> setting : module.getSettings()) {
                if (!setting.isVisible()) continue;
                if (setting instanceof ModeSetting ms) {
                    parts.add(ms.getValue());
                } else if (setting instanceof EnumSetting<?> es) {
                    parts.add(prettyEnum(es.getValue().name()));
                } else {
                    continue;
                }
                if (!all) break;
                if (parts.size() >= 3) break;
            }
        }

        if ((all || parts.isEmpty()) && numbers) {
            for (Setting<?> setting : module.getSettings()) {
                if (!setting.isVisible()) continue;
                if (setting instanceof NumberSetting ns) {
                    parts.add(formatNum(ns.getValue()));
                } else {
                    continue;
                }
                if (!all) break;
                if (parts.size() >= 3) break;
            }
        }

        return String.join(" ", parts);
    }

    private String formatInfo(String rawInfo) {
        if (rawInfo == null || rawInfo.isEmpty()) return "";
        return switch (infoBracket.getValue()) {
            case "[]" -> "[" + rawInfo + "]";
            case "()" -> "(" + rawInfo + ")";
            case "<>" -> "<" + rawInfo + ">";
            case "-" -> "- " + rawInfo;
            case "|" -> "| " + rawInfo;
            default -> rawInfo;
        };
    }

    private String applyCase(String text) {
        if (textCase.isMode("Upper")) return text.toUpperCase(Locale.ROOT);
        if (textCase.isMode("Lower")) return text.toLowerCase(Locale.ROOT);
        return text;
    }

    private static float easeOut(float t) {
        t = Math.max(0f, Math.min(1f, t));
        float inv = 1.0f - t;
        return 1.0f - inv * inv * inv;
    }

    private static String prettyEnum(String name) {
        String[] parts = name.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder(name.length());
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    private static String formatNum(double value) {
        if (value == Math.rint(value)) return String.valueOf((long) value);
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private float frameDelta() {
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0L ? 0.016f : (now - lastFrame) / 1000f;
        lastFrame = now;
        return Math.max(0.001f, Math.min(0.05f, dt));
    }
}
