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
import java.util.List;

public class CategoryPanel {
    private final Category category;
    private int x;
    private int y;
    private final int width;
    private boolean collapsed = false;
    private boolean dragging = false;
    private float dragOffsetX;
    private float dragOffsetY;

    private int scrollOffset = 0;

    /** Screen height from the last render — used to clip hit tests to the visible band. */
    private float lastScreenH = 720f;

    private final List<ModuleButton> allButtons = new ArrayList<>();
    private final List<ModuleButton> buttons = new ArrayList<>();
    private String searchFilter = "";
    private final String titleText;
    private String cachedCounterTag = "[0/0]";

    public CategoryPanel(Category category, int x, int y, int width) {
        this.category = category;
        this.x = x;
        this.y = y;
        this.width = width;
        this.titleText = category.getDisplayName().toUpperCase();

        rebuildButtons();
    }

    public void rebuildButtons() {
        allButtons.clear();
        List<Module> mods = ModuleManager.INSTANCE.getByCategory(category);
        for (Module mod : mods) {
            allButtons.add(new ModuleButton(mod));
        }
        applySearchFilter();
    }

    /** Filters the module list by name/description (case-insensitive). Empty query shows everything. */
    public void setSearchFilter(String query) {
        searchFilter = query == null ? "" : query.trim().toLowerCase();
        applySearchFilter();
    }

    private void applySearchFilter() {
        buttons.clear();
        if (searchFilter.isEmpty()) {
            buttons.addAll(allButtons);
        } else {
            for (ModuleButton button : allButtons) {
                Module mod = button.getModule();
                if (mod.getName().toLowerCase().contains(searchFilter)
                        || mod.getDescription().toLowerCase().contains(searchFilter)) {
                    buttons.add(button);
                }
            }
        }
        updateCounterTag();
        scrollOffset = 0;
    }

    /** Whether the current filter leaves any buttons visible (used to hide empty panels). */
    public boolean hasMatches() {
        return !buttons.isEmpty();
    }

    private void updateCounterTag() {
        int enabled = 0;
        int total = buttons.size();
        for (int i = 0; i < total; i++) {
            if (buttons.get(i).getModule().isEnabled()) enabled++;
        }
        cachedCounterTag = "[" + enabled + "/" + total + "]";
    }

    public Category getCategory() {
        return category;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public void setX(int x) {
        this.x = x;
    }

    public void setY(int y) {
        this.y = y;
    }

    public void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
    }

    public int getWidth() {
        return width;
    }

    public boolean isCollapsed() {
        return collapsed;
    }

    public int getHeaderHeight() {
        String hMode = ClickGuiSettings.headerHeight.getValue();
        if ("Standard (18px)".equals(hMode)) return 18;
        if ("Tall (22px)".equals(hMode)) return 22;
        return 15;
    }

    public boolean isHeaderHovered(int mouseX, int mouseY) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + getHeaderHeight();
    }

    public int getTotalContentHeight() {
        if (collapsed) return 0;
        int h = 0;
        int btnCount = buttons.size();
        for (int i = 0; i < btnCount; i++) {
            h += buttons.get(i).getHeight();
        }
        return h;
    }

    public void clampPosition(float screenW, float screenH) {
        lastScreenH = screenH;
        int headerH = getHeaderHeight();
        if (x < 4) x = 4;
        if (y < ClickGuiScreen.PANELS_TOP) y = ClickGuiScreen.PANELS_TOP;
        if (x > screenW - width - 4) x = Math.max(4, (int) (screenW - width - 4));
        if (y > screenH - headerH - 4) y = Math.max(ClickGuiScreen.PANELS_TOP, (int) (screenH - headerH - 4));
    }

    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int headerColor, int fontColor, int accentColor, String hoveredDescriptionOut[], float screenW, float screenH) {
        if (dragging) {
            x = (int) (mouseX - dragOffsetX);
            y = (int) (mouseY - dragOffsetY);
        }

        clampPosition(screenW, screenH);
        updateCounterTag();

        int headerH = getHeaderHeight();
        int contentH = getTotalContentHeight();
        // The panel only owns (draws and accepts clicks for) the region between
        // its header and the bottom of the screen. Anything past that is not
        // rendered, so a tall panel can never overlap panels below it.
        float visibleContentH = collapsed ? 0f : Math.max(0f, screenH - y - headerH - 4f);
        float panelH = headerH + Math.min(contentH, visibleContentH);
        boolean headerHovered = isHeaderHovered((int) mouseX, (int) mouseY);

        NvgUtil.save(vg);
        if (panelH > 0) {
            NvgUtil.intersectScissor(vg, x - 8, y - 8, width + 16, panelH + 8);
        }

        GuiTheme theme = GuiTheme.current();
        float radius = GuiTheme.radius();

        // Soft drop shadow, then the translucent body with a hairline border.
        NvgUtil.drawShadow(vg, col, x, y, width, panelH, radius, 0xFF000000);
        NvgUtil.setColor(col, theme.panelBg);
        NvgUtil.fillRounded(vg, col, x, y, width, panelH, radius);
        NvgUtil.setColor(col, GuiTheme.BORDER);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, panelH + 1f, radius, 1f);

        // Header: translucent accent tint + accent underline.
        int headerTint = NvgUtil.withAlpha(headerColor, headerHovered ? 0x74 : 0x50);
        NvgUtil.setColor(col, headerTint);
        NvgUtil.fillRoundedTop(vg, col, x, y, width, headerH, radius);
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, x + 1f, y + headerH - 1.5f, width - 2f, 1.5f);

        // Dynamic font size & Y offset based on header height
        float fontSize = headerH >= 22 ? 11.0f : (headerH >= 18 ? 10.2f : 9.5f);
        float textOffsetY = (headerH - fontSize) / 2f - 0.5f;

        // Category Icon
        float iconCx = x + 12f;
        float iconCy = y + headerH * 0.5f;
        int iconCol = fontColor | 0xFF000000;
        switch (category) {
            case COMBAT -> kat.respect.b2.gui.entity.UIIcon.drawSword(vg, col, iconCx, iconCy, 11f, iconCol);
            case MOVEMENT -> kat.respect.b2.gui.entity.UIIcon.drawMovement(vg, col, iconCx, iconCy, 11f, iconCol);
            case RENDER -> kat.respect.b2.gui.entity.UIIcon.drawEye(vg, col, iconCx, iconCy, 11f, iconCol);
            case WORLD -> kat.respect.b2.gui.entity.UIIcon.drawCube(vg, col, iconCx, iconCy, 11f, iconCol);
            case MISC -> kat.respect.b2.gui.entity.UIIcon.drawSliders(vg, col, iconCx, iconCy, 11f, iconCol);
            case INTERFACE -> kat.respect.b2.gui.entity.UIIcon.drawInterface(vg, col, iconCx, iconCy, 11f, iconCol);
        }

        // Header Title (Left-aligned, Font Color)
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, titleText, x + 24f, y + textOffsetY, fontSize, NvgUtil.ALIGN_LEFT_TOP);

        // Toggleable Module Counter Tag + Chevron
        if (ClickGuiSettings.showCounters.getValue()) {
            float tagW = NvgUtil.textWidth(vg, cachedCounterTag, fontSize - 1f) + 8f;
            float tagH = 12f;
            float tagX = x + width - tagW - 16f;
            float tagY = y + (headerH - tagH) * 0.5f;

            NvgUtil.setColor(col, 0x18FFFFFF);
            NvgUtil.fillRounded(vg, col, tagX, tagY, tagW, tagH, 3f);
            NvgUtil.setColor(col, theme.dimText);
            NvgUtil.drawText(vg, col, cachedCounterTag, tagX + tagW * 0.5f, tagY + 1.5f, fontSize - 1f, NvgUtil.ALIGN_CENTER_TOP);
        }

        NvgUtil.setColor(col, theme.dimText);
        if (collapsed) {
            NvgUtil.drawChevronRight(vg, col, x + width - 7f, y + headerH / 2f, 3f);
        } else {
            NvgUtil.drawChevronDown(vg, col, x + width - 7f, y + headerH / 2f, 3f);
        }

        // Module buttons rendering
        if (!collapsed && panelH > headerH) {
            float maxVisibleH = Math.min(contentH, visibleContentH);
            if (maxVisibleH > 0) {
                NvgUtil.intersectScissor(vg, x, y + headerH, width, maxVisibleH);
            }

            int currentY = y + headerH + scrollOffset;
            int btnCount = buttons.size();
            for (int i = 0; i < btnCount; i++) {
                ModuleButton button = buttons.get(i);
                int buttonH = button.getHeight();
                button.renderNanoVG(vg, col, paint, mouseX, mouseY, x, currentY, width, fontColor, accentColor);

                if (button.isHeaderHovered((int) mouseX, (int) mouseY, x, currentY, width)) {
                    hoveredDescriptionOut[0] = button.getModule().getDescription();
                }

                currentY += buttonH;
            }
        }

        NvgUtil.restore(vg);
    }

    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int mouseX = (int) event.x();
        int mouseY = (int) event.y();
        int btn = event.buttonInfo().button();

        if (isHeaderHovered(mouseX, mouseY)) {
            if (btn == 0) { // Left Click -> Start Drag
                dragging = true;
                dragOffsetX = mouseX - x;
                dragOffsetY = mouseY - y;
                return true;
            } else if (btn == 1) { // Right Click -> Collapse/Expand
                collapsed = !collapsed;
                return true;
            }
        }

        if (!collapsed) {
            int headerH = getHeaderHeight();
            int contentH = getTotalContentHeight();
            float visibleContentH = Math.max(0f, lastScreenH - y - headerH - 4f);
            float panelH = headerH + Math.min(contentH, visibleContentH);
            float visibleBottom = y + panelH;

            // Clicks outside this panel's horizontal or vertical bounds are not consumed
            if (mouseX < x || mouseX > x + width || mouseY < y + headerH || mouseY > visibleBottom) {
                return false;
            }

            int currentY = y + headerH + scrollOffset;
            int btnCount = buttons.size();
            for (int i = 0; i < btnCount; i++) {
                ModuleButton button = buttons.get(i);
                int buttonH = button.getHeight();
                // buttons below the render scissor are invisible — don't let
                // them eat clicks meant for panels behind this one
                if (currentY >= visibleBottom) break;
                if (button.mouseClicked(event, x, currentY, width, visibleBottom)) {
                    return true;
                }
                currentY += buttonH;
            }
            return true;
        }
        return false;
    }

    public void mouseReleased(MouseButtonEvent event) {
        dragging = false;
        if (!collapsed) {
            int currentY = y + getHeaderHeight() + scrollOffset;
            int btnCount = buttons.size();
            for (int i = 0; i < btnCount; i++) {
                ModuleButton button = buttons.get(i);
                int buttonH = button.getHeight();
                button.mouseReleased(event, x, currentY, width);
                currentY += buttonH;
            }
        }
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            x += dragX;
            y += dragY;
            return true;
        }
        if (!collapsed) {
            int currentY = y + getHeaderHeight() + scrollOffset;
            int btnCount = buttons.size();
            for (int i = 0; i < btnCount; i++) {
                ModuleButton button = buttons.get(i);
                int buttonH = button.getHeight();
                if (button.mouseDragged(event, x, currentY, width, dragX, dragY)) return true;
                currentY += buttonH;
            }
        }
        return false;
    }

    public boolean mouseScrolled(int mouseX, int mouseY, double scrollAmount, double speedMultiplier) {
        int headerH = getHeaderHeight();
        int contentH = getTotalContentHeight();
        float visibleContentH = collapsed ? 0f : Math.max(0f, lastScreenH - y - headerH - 4f);
        float panelH = headerH + Math.min(contentH, visibleContentH);

        if (mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + panelH) {
            int maxScroll = Math.max(0, contentH - 200);

            scrollOffset += (int) (scrollAmount * 15 * speedMultiplier);
            if (scrollOffset > 0) scrollOffset = 0;
            if (scrollOffset < -maxScroll) scrollOffset = -maxScroll;
            return true;
        }
        return false;
    }

    public boolean keyPressed(KeyEvent event) {
        if (!collapsed) {
            for (ModuleButton button : buttons) {
                if (button.keyPressed(event)) return true;
            }
        }
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        if (!collapsed) {
            for (ModuleButton button : buttons) {
                if (button.charTyped(event)) return true;
            }
        }
        return false;
    }
}
