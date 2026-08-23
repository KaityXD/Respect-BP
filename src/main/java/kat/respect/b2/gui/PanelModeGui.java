package kat.respect.b2.gui;

import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.bridge.ClickGuiSettings;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Panel mode: the whole ClickGUI lives inside one master panel — a category
 * sidebar on the left (plus a Config entry) and the module/settings content
 * on the right. The header drags the panel around and has a button to jump
 * back to Window mode.
 */
public class PanelModeGui {
    private static final int SIDEBAR_W = 100;
    private static final int CONTENT_W = 300;
    private static final int HEADER_H = 22;
    private static final int ENTRY_H = 17;
    private static final int MAX_PANEL_H = 380;

    private static final Category[] CATEGORIES = {
            Category.COMBAT,
            Category.MOVEMENT,
            Category.RENDER,
            Category.WORLD,
            Category.MISC,
            Category.INTERFACE
    };
    private static final int CONFIG_INDEX = CATEGORIES.length;

    private final Map<Category, List<ModuleButton>> moduleButtons = new EnumMap<>(Category.class);
    private final Map<Category, List<ModuleButton>> allModuleButtons = new EnumMap<>(Category.class);
    private final Map<Category, String> counterTags = new EnumMap<>(Category.class);
    private final ConfigPanel embeddedConfig;

    private int x = 50;
    private int y = 50;
    private boolean initialized = false;
    private boolean dragging = false;
    private float dragOffsetX;
    private float dragOffsetY;

    private int selectedIndex = 0;
    private int scrollOffset = 0;

    private float lastScreenW = 1f;
    private float lastScreenH = 1f;

    public PanelModeGui(ConfigPanel embeddedConfig) {
        this.embeddedConfig = embeddedConfig;
        for (Category cat : CATEGORIES) {
            List<Module> mods = ModuleManager.INSTANCE.getByCategory(cat);
            List<ModuleButton> buttons = new ArrayList<>(mods.size());
            for (Module mod : mods) {
                buttons.add(new ModuleButton(mod));
            }
            allModuleButtons.put(cat, buttons);
            moduleButtons.put(cat, new ArrayList<>(buttons));
            counterTags.put(cat, "[0/0]");
        }
    }

    /** Filters the module lists by name/description (case-insensitive). Empty query shows everything. */
    public void applySearchFilter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        for (Category cat : CATEGORIES) {
            List<ModuleButton> filtered = new ArrayList<>();
            for (ModuleButton b : allModuleButtons.get(cat)) {
                if (q.isEmpty() || b.getModule().getName().toLowerCase().contains(q)
                        || b.getModule().getDescription().toLowerCase().contains(q)) {
                    filtered.add(b);
                }
            }
            moduleButtons.put(cat, filtered);
        }
        updateCounterTags();
        scrollOffset = 0;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public void setPosition(int x, int y) {
        this.x = x;
        this.y = y;
        this.initialized = true;
    }

    /** Re-center the panel on the next render (used by Reset Positions). */
    public void resetPosition() {
        initialized = false;
        scrollOffset = 0;
        selectedIndex = 0;
    }

    private int panelWidth() {
        return SIDEBAR_W + CONTENT_W;
    }

    private int panelHeight() {
        return (int) Math.min(MAX_PANEL_H, Math.max(HEADER_H + 60, lastScreenH - 40));
    }

    private void clampPosition(float screenW, float screenH) {
        if (x < 4) x = 4;
        if (y < ClickGuiScreen.PANELS_TOP) y = ClickGuiScreen.PANELS_TOP;
        if (x > screenW - panelWidth() - 4) x = Math.max(4, (int) (screenW - panelWidth() - 4));
        if (y > screenH - HEADER_H - 4) y = Math.max(ClickGuiScreen.PANELS_TOP, (int) (screenH - HEADER_H - 4));
    }

    private boolean isHeaderHovered(int mouseX, int mouseY) {
        return mouseX >= x && mouseX <= x + panelWidth() && mouseY >= y && mouseY <= y + HEADER_H;
    }

    private void updateCounterTags() {
        for (Category cat : CATEGORIES) {
            List<ModuleButton> buttons = moduleButtons.get(cat);
            int enabled = 0;
            for (ModuleButton b : buttons) {
                if (b.getModule().isEnabled()) enabled++;
            }
            counterTags.put(cat, "[" + enabled + "/" + buttons.size() + "]");
        }
    }

    private int totalContentHeight(Category cat) {
        int h = 0;
        for (ModuleButton b : moduleButtons.get(cat)) {
            h += b.getHeight();
        }
        return h;
    }

    private boolean configSelected() {
        return selectedIndex >= CATEGORIES.length;
    }

    // ---- rendering ------------------------------------------------------------

    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                             int headerColor, int fontColor, int accentColor,
                             String[] hoveredDescriptionOut, float screenW, float screenH) {
        lastScreenW = screenW;
        lastScreenH = screenH;

        if (!initialized) {
            setPosition((int) (screenW - panelWidth()) / 2, (int) (screenH - panelHeight()) / 2 - 20);
        }

        if (dragging) {
            x = (int) (mouseX - dragOffsetX);
            y = (int) (mouseY - dragOffsetY);
        }
        clampPosition(screenW, screenH);
        updateCounterTags();

        int panelW = panelWidth();
        int panelH = panelHeight();
        float contentH = panelH - HEADER_H;
        boolean headerHovered = isHeaderHovered((int) mouseX, (int) mouseY);

        NvgUtil.drawShadow(vg, col, x, y, panelW, panelH, GuiTheme.radius(), 0xFF000000);

        // Body + hairline border
        GuiTheme theme = GuiTheme.current();
        float radius = GuiTheme.radius();
        NvgUtil.setColor(col, theme.panelBg);
        NvgUtil.fillRounded(vg, col, x, y, panelW, panelH, radius);
        NvgUtil.setColor(col, GuiTheme.BORDER);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, panelW + 1f, panelH + 1f, radius, 1f);

        // Header: translucent accent tint + accent underline
        NvgUtil.setColor(col, NvgUtil.withAlpha(headerColor, headerHovered ? 0x74 : 0x50));
        NvgUtil.fillRoundedTop(vg, col, x, y, panelW, HEADER_H, radius);
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, x + 1f, y + HEADER_H - 1.5f, panelW - 2f, 1.5f);

        // Title + enabled counter
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, "RESPECT", x + 8f, y + 5.5f, 11f, NvgUtil.ALIGN_LEFT_TOP);

        int totalEnabled = 0;
        for (Category cat : CATEGORIES) {
            for (ModuleButton b : moduleButtons.get(cat)) {
                if (b.getModule().isEnabled()) totalEnabled++;
            }
        }
        float titleW = NvgUtil.textWidth(vg, "RESPECT", 11f);
        NvgUtil.setColor(col, theme.dimText);
        NvgUtil.drawText(vg, col, totalEnabled + " enabled", x + 13f + titleW, y + 6.5f, 9f, NvgUtil.ALIGN_LEFT_TOP);

        // Mode toggle button (back to Window mode)
        renderModeButton(vg, col, mouseX, mouseY, headerHovered ? fontColor | 0xFF000000 : theme.dimText, hoveredDescriptionOut);

        // Sidebar
        float sidebarY = y + HEADER_H;
        NvgUtil.setColor(col, theme.sidebarBg);
        NvgUtil.fillRect(vg, col, x, sidebarY, SIDEBAR_W, contentH);

        int entryCount = CATEGORIES.length + 1;
        for (int i = 0; i < entryCount; i++) {
            float ey = sidebarY + i * ENTRY_H;
            boolean selected = i == selectedIndex;
            boolean hovered = mouseX >= x && mouseX <= x + SIDEBAR_W && mouseY >= ey && mouseY <= ey + ENTRY_H;

            if (selected) {
                NvgUtil.setColor(col, NvgUtil.withAlpha(accentColor, 0x22));
                NvgUtil.fillRounded(vg, col, x, ey, SIDEBAR_W, ENTRY_H, radius);
                NvgUtil.setColor(col, accentColor | 0xFF000000);
                NvgUtil.fillRect(vg, col, x, ey, 2f, ENTRY_H);
            } else if (hovered) {
                NvgUtil.setColor(col, theme.rowHover);
                NvgUtil.fillRounded(vg, col, x, ey, SIDEBAR_W, ENTRY_H, radius);
            }

            String label = i < CATEGORIES.length ? CATEGORIES[i].getDisplayName() : "Config";
            int textColor = selected ? (fontColor | 0xFF000000) : (hovered ? NvgUtil.brighten(theme.dimText, 0.35f) : theme.dimText);
            NvgUtil.setColor(col, textColor);
            NvgUtil.drawText(vg, col, label, x + 8f, ey + 3.5f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);

            if (i < CATEGORIES.length && ClickGuiSettings.showCounters.getValue()) {
                NvgUtil.setColor(col, selected ? (fontColor | 0xFF000000) : NvgUtil.darken(theme.dimText, 0.25f));
                NvgUtil.drawText(vg, col, counterTags.get(CATEGORIES[i]), x + SIDEBAR_W - 6f, ey + 3.5f, 8.5f, NvgUtil.ALIGN_RIGHT_TOP);
            }

            if (hovered) {
                hoveredDescriptionOut[0] = i < CATEGORIES.length
                        ? "Browse " + CATEGORIES[i].getDisplayName() + " modules"
                        : "Manage configs";
            }
        }

        // Separator between sidebar and content
        NvgUtil.setColor(col, theme.rowHover);
        NvgUtil.fillRect(vg, col, x + SIDEBAR_W, sidebarY, 1f, contentH);

        // Content
        float contentX = x + SIDEBAR_W;
        float contentY = sidebarY;

        if (!configSelected()) {
            NvgUtil.save(vg);
            NvgUtil.intersectScissor(vg, contentX, contentY, CONTENT_W, contentH);

            Category cat = CATEGORIES[selectedIndex];
            float curY = contentY + scrollOffset;
            List<ModuleButton> buttons = moduleButtons.get(cat);
            for (ModuleButton b : buttons) {
                int bh = b.getHeight();
                b.renderNanoVG(vg, col, paint, mouseX, mouseY, (int) contentX, (int) curY, CONTENT_W, fontColor, accentColor);
                if (b.isHeaderHovered((int) mouseX, (int) mouseY, (int) contentX, (int) curY, CONTENT_W)) {
                    hoveredDescriptionOut[0] = b.getModule().getDescription();
                }
                curY += bh;
            }

            NvgUtil.restore(vg);
        } else {
            embeddedConfig.setEmbedded(true, (int) contentH);
            embeddedConfig.setX((int) contentX);
            embeddedConfig.setY((int) contentY);
            embeddedConfig.setWidth(CONTENT_W);
            embeddedConfig.renderNanoVG(vg, col, paint, mouseX, mouseY, headerColor, fontColor, accentColor, hoveredDescriptionOut, screenW, screenH);
        }
    }

    private void renderModeButton(long vg, NVGColor col, float mouseX, float mouseY, int iconColor, String[] hoveredDescriptionOut) {
        float iconX = x + panelWidth() - 26f;
        float iconY = y + 4f;
        boolean hovered = mouseX >= iconX && mouseX <= iconX + 18f && mouseY >= iconY && mouseY <= iconY + 14f;

        if (hovered) {
            NvgUtil.setColor(col, GuiTheme.current().rowHover);
            NvgUtil.fillRounded(vg, col, iconX, iconY, 18f, 14f, GuiTheme.radius());
            hoveredDescriptionOut[0] = "Switch to Window mode";
        }

        // Little window glyph: outlined square with a title bar line
        NvgUtil.setColor(col, iconColor);
        if (vg <= 0) {
            NvgUtil.strokeRect(vg, col, iconX + 4f, iconY + 3.5f, 10f, 7f, 1f);
            NvgUtil.fillRect(vg, col, iconX + 4f, iconY + 5.5f, 10f, 1f);
            return;
        }
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, iconX + 4f, iconY + 3.5f, 10f, 7f);
        NanoVG.nvgMoveTo(vg, iconX + 4f, iconY + 5.5f);
        NanoVG.nvgLineTo(vg, iconX + 14f, iconY + 5.5f);
        NanoVG.nvgStrokeColor(vg, col);
        NanoVG.nvgStrokeWidth(vg, 1f);
        NanoVG.nvgStroke(vg);
    }

    // ---- input ------------------------------------------------------------------

    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int mouseX = (int) event.x();
        int mouseY = (int) event.y();
        int btn = event.buttonInfo().button();
        int panelH = panelHeight();

        // Mode toggle button
        float iconX = x + panelWidth() - 26f;
        float iconY = y + 4f;
        if (btn == 0 && mouseX >= iconX && mouseX <= iconX + 18f && mouseY >= iconY && mouseY <= iconY + 14f) {
            ClickGuiSettings.mode.setValue("Windows");
            return true;
        }

        // Header -> drag
        if (isHeaderHovered(mouseX, mouseY)) {
            if (btn == 0) {
                dragging = true;
                dragOffsetX = mouseX - x;
                dragOffsetY = mouseY - y;
                return true;
            }
        }

        // Sidebar -> select entry
        float sidebarY = y + HEADER_H;
        if (mouseX >= x && mouseX <= x + SIDEBAR_W && mouseY >= sidebarY && mouseY <= sidebarY + (CATEGORIES.length + 1) * ENTRY_H) {
            int idx = (int) ((mouseY - sidebarY) / ENTRY_H);
            if (btn == 0 && idx >= 0 && idx <= CONFIG_INDEX) {
                if (idx != selectedIndex) {
                    selectedIndex = idx;
                    scrollOffset = 0;
                }
                return true;
            }
        }

        // Content
        float contentX = x + SIDEBAR_W;
        float contentY = sidebarY;
        if (!configSelected()) {
            float curY = contentY + scrollOffset;
            float visibleBottom = lastScreenH - 4f;
            List<ModuleButton> buttons = moduleButtons.get(CATEGORIES[selectedIndex]);
            for (ModuleButton b : buttons) {
                int bh = b.getHeight();
                if (curY >= visibleBottom) break;
                if (b.mouseClicked(event, (int) contentX, (int) curY, CONTENT_W, visibleBottom)) return true;
                curY += bh;
            }
            return false;
        } else {
            return embeddedConfig.mouseClicked(event, false);
        }
    }

    public void mouseReleased(MouseButtonEvent event) {
        dragging = false;
        if (!configSelected()) {
            float contentY = y + HEADER_H;
            float curY = contentY + scrollOffset;
            List<ModuleButton> buttons = moduleButtons.get(CATEGORIES[selectedIndex]);
            for (ModuleButton b : buttons) {
                int bh = b.getHeight();
                b.mouseReleased(event, (int) (x + SIDEBAR_W), (int) curY, CONTENT_W);
                curY += bh;
            }
        } else {
            embeddedConfig.mouseReleased(event);
        }
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            x += dragX;
            y += dragY;
            return true;
        }
        if (!configSelected()) {
            float contentY = y + HEADER_H;
            float curY = contentY + scrollOffset;
            List<ModuleButton> buttons = moduleButtons.get(CATEGORIES[selectedIndex]);
            for (ModuleButton b : buttons) {
                int bh = b.getHeight();
                if (b.mouseDragged(event, (int) (x + SIDEBAR_W), (int) curY, CONTENT_W, dragX, dragY)) return true;
                curY += bh;
            }
            return false;
        } else {
            return embeddedConfig.mouseDragged(event, dragX, dragY);
        }
    }

    public boolean mouseScrolled(int mouseX, int mouseY, double scrollAmount, double speedMultiplier) {
        float contentX = x + SIDEBAR_W;
        float contentY = y + HEADER_H;
        int contentH = panelHeight() - HEADER_H;
        if (mouseX < contentX || mouseX > contentX + CONTENT_W || mouseY < contentY || mouseY > contentY + contentH) {
            return false;
        }

        if (!configSelected()) {
            int total = totalContentHeight(CATEGORIES[selectedIndex]);
            int maxScroll = Math.max(0, total - contentH);
            scrollOffset += (int) (scrollAmount * 15 * speedMultiplier);
            if (scrollOffset > 0) scrollOffset = 0;
            if (scrollOffset < -maxScroll) scrollOffset = -maxScroll;
            return true;
        }
        return embeddedConfig.mouseScrolled(mouseX, mouseY, scrollAmount, speedMultiplier);
    }

    public boolean keyPressed(KeyEvent event) {
        if (!configSelected()) {
            for (ModuleButton b : moduleButtons.get(CATEGORIES[selectedIndex])) {
                if (b.keyPressed(event)) return true;
            }
            return false;
        }
        return embeddedConfig.keyPressed(event);
    }

    public boolean charTyped(CharacterEvent event) {
        if (!configSelected()) {
            for (ModuleButton b : moduleButtons.get(CATEGORIES[selectedIndex])) {
                if (b.charTyped(event)) return true;
            }
            return false;
        }
        return embeddedConfig.charTyped(event);
    }
}
