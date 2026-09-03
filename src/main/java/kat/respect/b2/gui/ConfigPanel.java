package kat.respect.b2.gui;

import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.util.NotificationManager;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;

import java.util.ArrayList;
import java.util.List;

/**
 * Config management panel. The one panel without a module counter — it
 * manages saved configs instead: a textbox + save for new configs, and a
 * per-config row of save / load / delete icons.
 */
public class ConfigPanel {
    private static final int ROW_HEIGHT = 18;
    private static final int ICON_BTN = 18;
    private static final int MAX_NAME_LEN = 24;

    private int x;
    private int y;
    private int width;
    private boolean collapsed = false;
    private boolean dragging = false;
    private float dragOffsetX;
    private float dragOffsetY;

    private int scrollOffset = 0;

    /** Screen height from the last render — used to clip hit tests to the visible band. */
    private float lastScreenH = 720f;

    private String newConfigName = "";
    private boolean textboxFocused = false;

    private final List<String> configs = new ArrayList<>();
    private boolean listDirty = true;

    private boolean embedded = false;
    private int embeddedVisibleH = 200;
    private int standaloneX = 0;
    private int standaloneY = 0;
    private int standaloneWidth = 135;

    private final String titleText = "CONFIG";

    public ConfigPanel(int x, int y, int width) {
        this.x = x;
        this.y = y;
        this.width = width;
    }

    /** Marks the config list for refresh on the next render. */
    public void refresh() {
        listDirty = true;
    }

    /**
     * Embedded mode: rendered inside the single Panel-mode panel. Skips its own
     * header, drag and clamping — the host panel positions and clips it. The
     * standalone geometry is saved on entry and restored on exit so switching
     * back to Window mode leaves the panel exactly where it was.
     */
    public void setEmbedded(boolean embedded, int visibleH) {
        if (embedded && !this.embedded) {
            standaloneX = x;
            standaloneY = y;
            standaloneWidth = width;
        }
        boolean wasEmbedded = this.embedded;
        this.embedded = embedded;
        this.embeddedVisibleH = visibleH;
        // Restore the standalone geometry only on the transition back to
        // window mode — once. Otherwise a per-frame call would stomp drags.
        if (!embedded && wasEmbedded) {
            x = standaloneX;
            y = standaloneY;
            width = standaloneWidth;
        }
    }

    private void rebuildList() {
        configs.clear();
        configs.addAll(ConfigManager.getInstance().listConfigs());
        listDirty = false;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    /** Position to persist — the standalone spot, even while embedded in Panel mode. */
    public int getSavedX() {
        return embedded ? standaloneX : x;
    }

    public int getSavedY() {
        return embedded ? standaloneY : y;
    }

    public void setX(int x) {
        this.x = x;
    }

    public void setY(int y) {
        this.y = y;
    }

    public boolean isCollapsed() {
        return collapsed;
    }

    public void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
    }

    public int getWidth() {
        return width;
    }

    public void setWidth(int width) {
        this.width = width;
    }

    public int getHeaderHeight() {
        String hMode = ClickGuiSettings.headerHeight.getValue();
        if ("Standard (18px)".equals(hMode)) return 18;
        if ("Tall (22px)".equals(hMode)) return 22;
        return 15;
    }

    private boolean isHeaderHovered(int mouseX, int mouseY) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + getHeaderHeight();
    }

    public int getTotalContentHeight() {
        if (collapsed && !embedded) return 0;
        return 4 + ROW_HEIGHT + 2 + configs.size() * ROW_HEIGHT + 4;
    }

    public void clampPosition(float screenW, float screenH) {
        lastScreenH = screenH;
        int headerH = getHeaderHeight();
        if (x < 4) x = 4;
        if (y < ClickGuiScreen.PANELS_TOP) y = ClickGuiScreen.PANELS_TOP;
        if (x > screenW - width - 4) x = Math.max(4, (int) (screenW - width - 4));
        if (y > screenH - headerH - 4) y = Math.max(ClickGuiScreen.PANELS_TOP, (int) (screenH - headerH - 4));
    }

    // ---- layout helpers -----------------------------------------------------

    private float contentTop() {
        return embedded ? y : y + getHeaderHeight();
    }

    private float newRowY() {
        return contentTop() + scrollOffset + 4;
    }

    private float textboxX() {
        return x + 4;
    }

    private float textboxW() {
        return width - 8 - ICON_BTN - 4;
    }

    private float newSaveBtnX() {
        return x + 4 + textboxW() + 4;
    }

    private float rowY(int index) {
        return contentTop() + scrollOffset + 4 + ROW_HEIGHT + 2 + index * ROW_HEIGHT;
    }

    private float iconsStartX() {
        return x + width - 4 - ICON_BTN * 3;
    }

    private float iconCenterX(int iconIndex) {
        return iconsStartX() + iconIndex * ICON_BTN + ICON_BTN / 2f;
    }

    // ---- actions ------------------------------------------------------------

    private void saveNewConfig() {
        String name = newConfigName.trim();
        if (name.isEmpty()) return;
        ConfigManager.getInstance().saveConfig(name);
        newConfigName = "";
        textboxFocused = false;
        refresh();
        NotificationManager.push("Config", "Saved config: " + name, NotificationManager.Type.SUCCESS);
    }

    private void saveConfig(String name) {
        ConfigManager.getInstance().saveConfig(name);
        refresh();
        NotificationManager.push("Config", "Saved config: " + name, NotificationManager.Type.SUCCESS);
    }

    private void loadConfig(String name) {
        if (ConfigManager.getInstance().loadConfig(name)) {
            NotificationManager.push("Config", "Loaded config: " + name, NotificationManager.Type.SUCCESS);
        } else {
            NotificationManager.push("Config", "Config not found: " + name, NotificationManager.Type.WARNING);
        }
        refresh();
    }

    private void deleteConfig(String name) {
        ConfigManager.getInstance().deleteConfig(name);
        refresh();
        NotificationManager.push("Config", "Deleted config: " + name, NotificationManager.Type.INFO);
    }

    // ---- rendering ------------------------------------------------------------

    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                             int headerColor, int fontColor, int accentColor, String[] hoveredDescriptionOut,
                             float screenW, float screenH) {
        if (!embedded) {
            if (dragging) {
                x = (int) (mouseX - dragOffsetX);
                y = (int) (mouseY - dragOffsetY);
            }
            clampPosition(screenW, screenH);
        }
        if (listDirty) rebuildList();

        int headerH = embedded ? 0 : getHeaderHeight();
        boolean headerHovered = !embedded && isHeaderHovered((int) mouseX, (int) mouseY);

        if (embedded) {
            // Embedded inside the Panel-mode host — the host positions and
            // clips us, so only the rows are drawn here.
            if (!collapsed || embedded) {
                NvgUtil.save(vg);
                if (embeddedVisibleH > 0) {
                    NvgUtil.intersectScissor(vg, x, contentTop(), width, embeddedVisibleH);
                }
                renderRows(vg, col, paint, mouseX, mouseY, fontColor, accentColor, hoveredDescriptionOut);
                NvgUtil.restore(vg);
            }
            return;
        }

        // Standalone window — the panel only owns (draws and accepts clicks for)
        // the region between its header and the bottom of the screen, so it can
        // never overlap a category panel that sits below it.
        float contentH = getTotalContentHeight();
        float visibleContentH = Math.max(0f, screenH - y - headerH - 4f);
        float panelH = headerH + Math.min(contentH, visibleContentH);

        NvgUtil.save(vg);
        if (panelH > 0) {
            NvgUtil.intersectScissor(vg, x - 8, y - 8, width + 16, panelH + 8);
        }

        GuiTheme theme = GuiTheme.current();
        float radius = GuiTheme.radius();

        // Panel body + hairline border (same look as CategoryPanel)
        NvgUtil.drawShadow(vg, col, x, y, width, panelH, radius, 0xFF000000);
        NvgUtil.setColor(col, theme.panelBg);
        NvgUtil.fillRounded(vg, col, x, y, width, panelH, radius);
        NvgUtil.setColor(col, GuiTheme.BORDER);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, panelH + 1f, radius, 1f);

        // Header tint + accent underline
        NvgUtil.setColor(col, NvgUtil.withAlpha(headerColor, headerHovered ? 0x74 : 0x50));
        NvgUtil.fillRoundedTop(vg, col, x, y, width, headerH, radius);
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, x + 1f, y + headerH - 1.5f, width - 2f, 1.5f);

        float fontSize = headerH >= 22 ? 11.0f : (headerH >= 18 ? 10.2f : 9.5f);
        float textOffsetY = (headerH - fontSize) / 2f - 0.5f;

        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, titleText, x + 7f, y + textOffsetY, fontSize, NvgUtil.ALIGN_LEFT_TOP);

        if (!collapsed && panelH > headerH) {
            float maxVisibleH = Math.min(contentH, visibleContentH);
            if (maxVisibleH > 0) {
                NvgUtil.intersectScissor(vg, x, contentTop(), width, maxVisibleH);
            }
            renderRows(vg, col, paint, mouseX, mouseY, fontColor, accentColor, hoveredDescriptionOut);
        }

        NvgUtil.restore(vg);
    }

    private void renderRows(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                            int fontColor, int accentColor, String[] hoveredDescriptionOut) {
        renderNewConfigRow(vg, col, paint, mouseX, mouseY, fontColor, accentColor, hoveredDescriptionOut);

        int rowCount = configs.size();
        if (rowCount == 0) {
            NvgUtil.setColor(col, NvgUtil.darken(GuiTheme.current().dimText, 0.3f));
            NvgUtil.drawText(vg, col, "No configs yet", x + 5f, rowY(0) + 4f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);
        }
        for (int i = 0; i < rowCount; i++) {
            renderConfigRow(vg, col, paint, mouseX, mouseY, configs.get(i), i, fontColor, accentColor, hoveredDescriptionOut);
        }
    }

    private void renderNewConfigRow(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                                    int fontColor, int accentColor, String[] hoveredDescriptionOut) {
        float ry = newRowY();
        float radius = GuiTheme.radius();
        boolean hovered = mouseX >= textboxX() && mouseX <= newSaveBtnX() + ICON_BTN && mouseY >= ry && mouseY <= ry + ROW_HEIGHT;

        // Textbox background
        GuiTheme theme = GuiTheme.current();
        NvgUtil.setColor(col, textboxFocused ? theme.textboxFocusBg : theme.textboxBg);
        NvgUtil.fillRounded(vg, col, textboxX(), ry, textboxW(), ROW_HEIGHT, radius);
        NvgUtil.setColor(col, textboxFocused ? (accentColor | 0xFF000000) : theme.textboxBorder);
        NvgUtil.strokeRounded(vg, col, textboxX() - 0.5f, ry - 0.5f, textboxW() + 1f, ROW_HEIGHT + 1f, radius, 1f);

        // Textbox text (with cursor when focused)
        float textY = ry + (ROW_HEIGHT - 10f) / 2f - 0.5f;
        String shown = textboxFocused ? newConfigName + "_" : newConfigName;
        if (shown.isEmpty()) shown = "name...";
        int textColor = textboxFocused ? 0xFFFFDD55 : (newConfigName.isEmpty() ? NvgUtil.darken(theme.dimText, 0.45f) : (fontColor | 0xFF000000));
        NvgUtil.setColor(col, textColor);
        NvgUtil.drawText(vg, col, shown, textboxX() + 4f, textY, 9.5f, NvgUtil.ALIGN_LEFT_TOP);

        // Save-new button
        boolean saveHovered = isIconHovered(mouseX, mouseY, newSaveBtnX(), ry);
        if (saveHovered) {
            NvgUtil.setColor(col, theme.rowHover);
            NvgUtil.fillRounded(vg, col, newSaveBtnX(), ry, ICON_BTN, ROW_HEIGHT, radius);
        }
        drawIconSave(vg, col, newSaveBtnX() + ICON_BTN / 2f, ry + ROW_HEIGHT / 2f,
                saveHovered ? (accentColor | 0xFF000000) : theme.dimText);

        if (hovered) {
            hoveredDescriptionOut[0] = "Type a name and click the floppy to save a new config";
        }
    }

    private void renderConfigRow(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                                 String name, int index, int fontColor, int accentColor, String[] hoveredDescriptionOut) {
        float ry = rowY(index);
        float radius = GuiTheme.radius();
        boolean rowHovered = mouseX >= x && mouseX <= x + width && mouseY >= ry && mouseY <= ry + ROW_HEIGHT;

        GuiTheme theme = GuiTheme.current();
        NvgUtil.setColor(col, rowHovered ? theme.rowHover : theme.rowBg);
        NvgUtil.fillRounded(vg, col, x, ry, width, ROW_HEIGHT, radius);

        float textY = ry + (ROW_HEIGHT - 10f) / 2f - 0.5f;

        // Config name (clickable -> load)
        boolean nameHovered = mouseX >= x + 4 && mouseX <= iconsStartX() && rowHovered;
        NvgUtil.setColor(col, nameHovered ? (accentColor | 0xFF000000) : (fontColor | 0xFF000000));
        NvgUtil.drawText(vg, col, clipText(vg, name, iconsStartX() - x - 9f), x + 5f, textY, 10f, NvgUtil.ALIGN_LEFT_TOP);

        if (nameHovered) {
            hoveredDescriptionOut[0] = "Load '" + name + "'";
        }

        // Icons: save (overwrite), load (apply), delete
        float iconY = ry;
        boolean saveHovered = isIconHovered(mouseX, mouseY, iconsStartX() + 0 * ICON_BTN, iconY);
        boolean loadHovered = isIconHovered(mouseX, mouseY, iconsStartX() + 1 * ICON_BTN, iconY);
        boolean deleteHovered = isIconHovered(mouseX, mouseY, iconsStartX() + 2 * ICON_BTN, iconY);

        if (saveHovered || loadHovered || deleteHovered) {
            NvgUtil.setColor(col, theme.rowHover);
            NvgUtil.fillRounded(vg, col, iconsStartX(), ry, ICON_BTN * 3, ROW_HEIGHT, radius);
        }

        int dim = theme.dimText;
        drawIconSave(vg, col, iconCenterX(0), ry + ROW_HEIGHT / 2f, saveHovered ? (accentColor | 0xFF000000) : dim);
        drawIconLoad(vg, col, iconCenterX(1), ry + ROW_HEIGHT / 2f, loadHovered ? (accentColor | 0xFF000000) : dim);
        drawIconDelete(vg, col, iconCenterX(2), ry + ROW_HEIGHT / 2f, deleteHovered ? (accentColor | 0xFF000000) : dim);

        if (saveHovered) {
            hoveredDescriptionOut[0] = "Save current settings as '" + name + "'";
        } else if (loadHovered) {
            hoveredDescriptionOut[0] = "Load '" + name + "'";
        } else if (deleteHovered) {
            hoveredDescriptionOut[0] = "Delete '" + name + "'";
        }
    }

    private boolean isIconHovered(float mouseX, float mouseY, float ix, float iy) {
        return mouseX >= ix && mouseX <= ix + ICON_BTN && mouseY >= iy && mouseY <= iy + ROW_HEIGHT;
    }

    private String clipText(long vg, String text, float maxWidth) {
        if (NvgUtil.textWidth(vg, text, 10f) <= maxWidth) return text;
        String clipped = text;
        while (!clipped.isEmpty() && NvgUtil.textWidth(vg, clipped + "...", 10f) > maxWidth) {
            clipped = clipped.substring(0, clipped.length() - 1);
        }
        return clipped + "...";
    }

    // ---- icons (drawn with NanoVG paths) --------------------------------------

    private void drawIconSave(long vg, NVGColor col, float cx, float cy, int color) {
        if (vg <= 0) {
            NvgUtil.setColor(col, color);
            NvgUtil.fillRounded(vg, col, cx - 4.5f, cy - 4f, 9f, 8f, 1.2f);
            NvgUtil.setColor(col, GuiTheme.current().panelBg);
            NvgUtil.fillRect(vg, col, cx - 2.2f, cy - 2.6f, 4.4f, 4.4f);
            return;
        }
        NvgUtil.setColor(col, color);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRoundedRect(vg, cx - 4.5f, cy - 4f, 9f, 8f, 1.2f);
        NanoVG.nvgFill(vg);
        // inner label (floppy sticker)
        NvgUtil.setColor(col, GuiTheme.current().panelBg);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, cx - 2.2f, cy - 2.6f, 4.4f, 4.4f);
        NanoVG.nvgFill(vg);
    }

    private void drawIconLoad(long vg, NVGColor col, float cx, float cy, int color) {
        if (vg <= 0) {
            NvgUtil.setColor(col, color);
            NvgUtil.drawChevronDown(vg, col, cx, cy, 3.5f);
            return;
        }
        NvgUtil.setColor(col, color);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgMoveTo(vg, cx, cy - 3.6f);
        NanoVG.nvgLineTo(vg, cx, cy + 1.2f);
        NanoVG.nvgMoveTo(vg, cx - 3f, cy - 0.8f);
        NanoVG.nvgLineTo(vg, cx, cy + 2.2f);
        NanoVG.nvgLineTo(vg, cx + 3f, cy - 0.8f);
        NanoVG.nvgMoveTo(vg, cx - 4.2f, cy + 3.6f);
        NanoVG.nvgLineTo(vg, cx + 4.2f, cy + 3.6f);
        NanoVG.nvgStrokeColor(vg, col);
        NanoVG.nvgStrokeWidth(vg, 1.3f);
        NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
        NanoVG.nvgStroke(vg);
    }

    private void drawIconDelete(long vg, NVGColor col, float cx, float cy, int color) {
        if (vg <= 0) {
            NvgUtil.setColor(col, color);
            NvgUtil.fillRect(vg, col, cx - 3f, cy - 3f, 6f, 6f);
            return;
        }
        NvgUtil.setColor(col, color);
        NanoVG.nvgBeginPath(vg);
        // lid
        NanoVG.nvgMoveTo(vg, cx - 4.5f, cy - 3.4f);
        NanoVG.nvgLineTo(vg, cx + 4.5f, cy - 3.4f);
        // handle
        NanoVG.nvgMoveTo(vg, cx - 1.6f, cy - 4.4f);
        NanoVG.nvgLineTo(vg, cx + 1.6f, cy - 4.4f);
        // body
        NanoVG.nvgMoveTo(vg, cx - 3.1f, cy - 1.9f);
        NanoVG.nvgLineTo(vg, cx - 2.5f, cy + 4.2f);
        NanoVG.nvgLineTo(vg, cx + 2.5f, cy + 4.2f);
        NanoVG.nvgLineTo(vg, cx + 3.1f, cy - 1.9f);
        NanoVG.nvgStrokeColor(vg, col);
        NanoVG.nvgStrokeWidth(vg, 1.3f);
        NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
        NanoVG.nvgStroke(vg);
    }

    // ---- input ------------------------------------------------------------------

    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int mouseX = (int) event.x();
        int mouseY = (int) event.y();
        int btn = event.buttonInfo().button();

        if (!embedded && isHeaderHovered(mouseX, mouseY)) {
            if (btn == 0) {
                dragging = true;
                dragOffsetX = mouseX - x;
                dragOffsetY = mouseY - y;
                return true;
            } else if (btn == 1) {
                collapsed = !collapsed;
                return true;
            }
        }

        if (collapsed && !embedded) return false;

        int headerH = embedded ? 0 : getHeaderHeight();
        int contentH = getTotalContentHeight();
        float visibleContentH = embedded ? embeddedVisibleH : Math.max(0f, lastScreenH - y - headerH - 4f);
        float panelH = headerH + Math.min(contentH, visibleContentH);
        float bottom = y + panelH;
        float top = contentTop();

        // Clicks outside this panel's horizontal or vertical bounds are not consumed
        if (mouseX < x || mouseX > x + width || mouseY < top || mouseY > bottom) {
            return false;
        }

        float ry = newRowY();
        if (btn == 0) {
            // Save-new button
            if (isIconHovered(mouseX, mouseY, newSaveBtnX(), ry)) {
                saveNewConfig();
                return true;
            }
            // Textbox
            if (mouseX >= textboxX() && mouseX <= textboxX() + textboxW() && mouseY >= ry && mouseY <= ry + ROW_HEIGHT) {
                textboxFocused = true;
                return true;
            }
            textboxFocused = false;

            // Config rows
            int rowCount = configs.size();
            for (int i = 0; i < rowCount; i++) {
                float rowY = rowY(i);
                if (rowY + ROW_HEIGHT < top) continue; // scrolled above the visible band
                if (rowY > bottom) break;              // scrolled below the visible band
                if (mouseY < rowY || mouseY > rowY + ROW_HEIGHT) continue;
                String name = configs.get(i);

                if (mouseX >= iconsStartX() && mouseX <= iconsStartX() + ICON_BTN) {
                    saveConfig(name);
                } else if (mouseX >= iconsStartX() + ICON_BTN && mouseX <= iconsStartX() + ICON_BTN * 2) {
                    loadConfig(name);
                } else if (mouseX >= iconsStartX() + ICON_BTN * 2 && mouseX <= x + width - 4) {
                    deleteConfig(name);
                } else if (mouseX >= x && mouseX <= iconsStartX()) {
                    loadConfig(name);
                }
                return true;
            }
        }

        // The config window owns every click inside its visible body
        if (!embedded && mouseY >= top && mouseY <= bottom
                && mouseX >= x && mouseX <= x + width) {
            return true;
        }
        return false;
    }

    public void mouseReleased(MouseButtonEvent event) {
        dragging = false;
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            x += dragX;
            y += dragY;
            return true;
        }
        return false;
    }

    public boolean mouseScrolled(int mouseX, int mouseY, double scrollAmount, double speedMultiplier) {
        int headerH = embedded ? 0 : getHeaderHeight();
        int contentH = getTotalContentHeight();
        float visibleContentH = embedded ? embeddedVisibleH : Math.max(0f, lastScreenH - y - headerH - 4f);
        float panelH = headerH + Math.min(contentH, visibleContentH);

        if (mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + panelH) {
            int maxScroll = Math.max(0, contentH - (embedded ? embeddedVisibleH : 200));

            scrollOffset += (int) (scrollAmount * 15 * speedMultiplier);
            if (scrollOffset > 0) scrollOffset = 0;
            if (scrollOffset < -maxScroll) scrollOffset = -maxScroll;
            return true;
        }
        return false;
    }

    public boolean keyPressed(KeyEvent event) {
        if (!textboxFocused) return false;

        if (event.key() == GLFW.GLFW_KEY_BACKSPACE) {
            if (!newConfigName.isEmpty()) {
                newConfigName = newConfigName.substring(0, newConfigName.length() - 1);
            }
            return true;
        } else if (event.key() == GLFW.GLFW_KEY_ENTER) {
            saveNewConfig();
            return true;
        } else if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            textboxFocused = false;
            return true;
        }
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        if (textboxFocused && event.isAllowedChatCharacter()) {
            if (newConfigName.length() < MAX_NAME_LEN) {
                newConfigName += event.codepointAsString();
            }
            return true;
        }
        return false;
    }
}
