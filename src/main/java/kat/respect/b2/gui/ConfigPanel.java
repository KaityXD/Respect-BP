package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.util.NotificationManager;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class ConfigPanel {
    private static final int MAX_NAME_LEN = 24;

    private int x;
    private int y;
    private int width;
    private boolean collapsed = false;
    private boolean dragging = false;
    private float dragOffsetX;
    private float dragOffsetY;

    private int scrollOffset = 0;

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

    public void refresh() {
        listDirty = true;
    }

    public boolean isTextboxFocused() {
        return textboxFocused;
    }

    public void setEmbedded(boolean embedded, int visibleH) {
        if (embedded && !this.embedded) {
            standaloneX = x;
            standaloneY = y;
            standaloneWidth = width;
        }
        boolean wasEmbedded = this.embedded;
        this.embedded = embedded;
        this.embeddedVisibleH = visibleH;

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

    public int getRowHeight() {
        if (ClickGuiSettings.moduleHeight != null) {
            String mMode = ClickGuiSettings.moduleHeight.getValue();
            if ("Slim (14px)".equals(mMode)) return 14;
            if ("Tall (18px)".equals(mMode)) return 18;
            return 16;
        }
        return 16;
    }

    private int getIconBtnSize() {
        return getRowHeight();
    }

    private boolean isHeaderHovered(int mouseX, int mouseY) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + getHeaderHeight();
    }

    public int getTotalContentHeight() {
        if (collapsed && !embedded) return 0;
        int rowH = getRowHeight();
        return 4 + rowH + 2 + configs.size() * rowH + 4;
    }

    public void clampPosition(float screenW, float screenH) {
        lastScreenH = screenH;
        int headerH = getHeaderHeight();
        if (x < 4) x = 4;
        if (y < ClickGuiScreen.PANELS_TOP) y = ClickGuiScreen.PANELS_TOP;
        if (x > screenW - width - 4) x = Math.max(4, (int) (screenW - width - 4));
        if (y > screenH - headerH - 4) y = Math.max(ClickGuiScreen.PANELS_TOP, (int) (screenH - headerH - 4));
    }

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
        return width - 8 - getIconBtnSize() - 4;
    }

    private float newSaveBtnX() {
        return x + 4 + textboxW() + 4;
    }

    private float rowY(int index) {
        int rowH = getRowHeight();
        return contentTop() + scrollOffset + 4 + rowH + 2 + index * rowH;
    }

    private float iconsStartX() {
        return x + width - 4 - getIconBtnSize() * 3;
    }

    private float iconCenterX(int iconIndex) {
        int iconBtn = getIconBtnSize();
        return iconsStartX() + iconIndex * iconBtn + iconBtn / 2f;
    }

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

    public void render(float mouseX, float mouseY,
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
            if (!collapsed || embedded) {
                NvgUtil.save();
                if (embeddedVisibleH > 0) {
                    NvgUtil.intersectScissor(x, contentTop(), width, embeddedVisibleH);
                }
                renderRows(mouseX, mouseY, fontColor, accentColor, hoveredDescriptionOut);
                NvgUtil.restore();
            }
            return;
        }

        float contentH = getTotalContentHeight();
        float visibleContentH = collapsed ? 0f : Math.max(0f, screenH - y - headerH - 4f);
        float panelH = headerH + Math.min(contentH, visibleContentH);

        NvgUtil.save();

        GuiTheme theme = GuiTheme.current();
        float radius = GuiTheme.radius();

        float trans = Math.max(0.1f, Math.min(1.0f, ClickGuiSettings.transparency.getValueFloat()));
        if (ClickGuiSettings.mode.isMode("Glass") || ClickGuiSettings.background.isMode("Liquid Glass")) {
            int baseTint = (theme.panelBg & 0x00FFFFFF);
            int glassAlpha = Math.max(0x10, Math.min(0xFF, Math.round(0x75 * trans)));
            NvgUtil.liquidGlass(x, y, width, panelH, radius, (glassAlpha << 24) | baseTint, 14.0f);
        } else {
            int panelBg = NvgUtil.withAlpha(theme.panelBg, Math.max(0x18, Math.round(0xF8 * trans)));
            NvgUtil.fillRounded(x, y, width, panelH, radius, panelBg);
        }
        NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, width + 1f, panelH + 1f, radius, 1f, GuiTheme.BORDER);

        int headerTint = NvgUtil.withAlpha(headerColor, headerHovered ? 0x74 : 0x50);
        NvgUtil.fillRoundedTop(x, y, width, headerH, radius, headerTint);
        NvgUtil.fillRect(x + 1f, y + headerH - 1.5f, width - 2f, 1.5f, accentColor | 0xFF000000);

        float fontSize = headerH >= 22 ? 11.0f : (headerH >= 18 ? 10.2f : 9.5f);
        float textOffsetY = (headerH - fontSize) / 2f - 0.5f;

        NvgUtil.drawText(titleText, x + 7f, y + textOffsetY, fontSize, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);

        if (collapsed) {
            NvgUtil.drawChevronRight(x + width - 7f, y + headerH / 2f, 3f, theme.dimText);
        } else {
            NvgUtil.drawChevronDown(x + width - 7f, y + headerH / 2f, 3f, theme.dimText);
        }

        if (!collapsed && panelH > headerH) {
            float maxVisibleH = Math.min(contentH, visibleContentH);
            if (maxVisibleH > 0) {
                NvgUtil.intersectScissor(x, contentTop(), width, maxVisibleH);
            }
            renderRows(mouseX, mouseY, fontColor, accentColor, hoveredDescriptionOut);
        }

        NvgUtil.restore();
    }

    private void renderRows(float mouseX, float mouseY,
                            int fontColor, int accentColor, String[] hoveredDescriptionOut) {
        renderNewConfigRow(mouseX, mouseY, fontColor, accentColor, hoveredDescriptionOut);

        int rowCount = configs.size();
        if (rowCount == 0) {
            int noConfCol = NvgUtil.darken(GuiTheme.current().dimText, 0.3f);
            NvgUtil.drawText("No configs yet", x + 5f, rowY(0) + 4f, 9.5f, noConfCol, NvgUtil.ALIGN_LEFT_TOP);
        }
        for (int i = 0; i < rowCount; i++) {
            renderConfigRow(mouseX, mouseY, configs.get(i), i, fontColor, accentColor, hoveredDescriptionOut);
        }
    }

    private void renderNewConfigRow(float mouseX, float mouseY,
                                    int fontColor, int accentColor, String[] hoveredDescriptionOut) {
        float ry = newRowY();
        float radius = GuiTheme.radius();
        int rowH = getRowHeight();
        int iconBtn = getIconBtnSize();
        boolean hovered = mouseX >= textboxX() && mouseX <= newSaveBtnX() + iconBtn && mouseY >= ry && mouseY <= ry + rowH;

        GuiTheme theme = GuiTheme.current();
        int boxBg = textboxFocused ? theme.textboxFocusBg : theme.textboxBg;
        NvgUtil.fillRounded(textboxX(), ry, textboxW(), rowH, radius, boxBg);
        int borderCol = textboxFocused ? (accentColor | 0xFF000000) : theme.textboxBorder;
        NvgUtil.strokeRounded(textboxX() - 0.5f, ry - 0.5f, textboxW() + 1f, rowH + 1f, radius, 1f, borderCol);

        float textY = ry + (rowH - 10f) / 2f - 0.5f;
        String shown = textboxFocused ? newConfigName + "_" : newConfigName;
        if (shown.isEmpty()) shown = "name...";
        int textColor = textboxFocused ? 0xFFFFDD55 : (newConfigName.isEmpty() ? NvgUtil.darken(theme.dimText, 0.45f) : (fontColor | 0xFF000000));
        NvgUtil.drawText(shown, textboxX() + 4f, textY, 9.5f, textColor, NvgUtil.ALIGN_LEFT_TOP);

        boolean saveHovered = isIconHovered(mouseX, mouseY, newSaveBtnX(), ry);
        if (saveHovered) {
            NvgUtil.fillRounded(newSaveBtnX(), ry, iconBtn, rowH, radius, theme.rowHover);
        }
        drawIconSave(newSaveBtnX() + iconBtn / 2f, ry + rowH / 2f,
                saveHovered ? (accentColor | 0xFF000000) : theme.dimText);

        if (hovered) {
            hoveredDescriptionOut[0] = "Type a name and click the floppy to save a new config";
        }
    }

    private void renderConfigRow(float mouseX, float mouseY,
                                 String name, int index, int fontColor, int accentColor, String[] hoveredDescriptionOut) {
        float ry = rowY(index);
        float radius = GuiTheme.radius();
        int rowH = getRowHeight();
        int iconBtn = getIconBtnSize();
        boolean rowHovered = mouseX >= x && mouseX <= x + width && mouseY >= ry && mouseY <= ry + rowH;

        GuiTheme theme = GuiTheme.current();
        if (rowHovered) {
            NvgUtil.fillRounded(x + 3f, ry + 0.5f, width - 6f, rowH - 1f, radius, theme.rowHover);
        } else if ((theme.rowBg & 0xFF000000) != 0) {
            NvgUtil.fillRounded(x + 3f, ry + 0.5f, width - 6f, rowH - 1f, radius, theme.rowBg);
        }

        float textY = ry + (rowH - 10f) / 2f - 0.5f;

        boolean nameHovered = mouseX >= x + 4 && mouseX <= iconsStartX() && rowHovered;
        int nameColor = nameHovered ? (accentColor | 0xFF000000) : (fontColor | 0xFF000000);
        NvgUtil.drawText(clipText(name, iconsStartX() - x - 9f), x + 5f, textY, 10f, nameColor, NvgUtil.ALIGN_LEFT_TOP);

        if (nameHovered) {
            hoveredDescriptionOut[0] = "Load '" + name + "'";
        }

        float iconY = ry;
        boolean saveHovered = isIconHovered(mouseX, mouseY, iconsStartX() + 0 * iconBtn, iconY);
        boolean loadHovered = isIconHovered(mouseX, mouseY, iconsStartX() + 1 * iconBtn, iconY);
        boolean deleteHovered = isIconHovered(mouseX, mouseY, iconsStartX() + 2 * iconBtn, iconY);

        if (saveHovered) {
            NvgUtil.fillRounded(iconsStartX() + 0 * iconBtn, ry, iconBtn, rowH, radius, theme.rowHover);
        } else if (loadHovered) {
            NvgUtil.fillRounded(iconsStartX() + 1 * iconBtn, ry, iconBtn, rowH, radius, theme.rowHover);
        } else if (deleteHovered) {
            NvgUtil.fillRounded(iconsStartX() + 2 * iconBtn, ry, iconBtn, rowH, radius, theme.rowHover);
        }

        int dim = theme.dimText;
        drawIconSave(iconCenterX(0), ry + rowH / 2f, saveHovered ? (accentColor | 0xFF000000) : dim);
        drawIconLoad(iconCenterX(1), ry + rowH / 2f, loadHovered ? (accentColor | 0xFF000000) : dim);
        drawIconDelete(iconCenterX(2), ry + rowH / 2f, deleteHovered ? (accentColor | 0xFF000000) : dim);

        if (saveHovered) {
            hoveredDescriptionOut[0] = "Save current settings as '" + name + "'";
        } else if (loadHovered) {
            hoveredDescriptionOut[0] = "Load '" + name + "'";
        } else if (deleteHovered) {
            hoveredDescriptionOut[0] = "Delete '" + name + "'";
        }
    }

    private boolean isIconHovered(float mouseX, float mouseY, float ix, float iy) {
        int iconBtn = getIconBtnSize();
        int rowH = getRowHeight();
        return mouseX >= ix && mouseX <= ix + iconBtn && mouseY >= iy && mouseY <= iy + rowH;
    }

    private String clipText(String text, float maxWidth) {
        if (NvgUtil.textWidth(text, 10f) <= maxWidth) return text;
        String clipped = text;
        while (!clipped.isEmpty() && NvgUtil.textWidth(clipped + "...", 10f) > maxWidth) {
            clipped = clipped.substring(0, clipped.length() - 1);
        }
        return clipped + "...";
    }

    private void drawIconSave(float cx, float cy, int color) {
        NvgUtil.fillRounded(cx - 4.5f, cy - 4f, 9f, 8f, 1.2f, color);
        NvgUtil.fillRect(cx - 2.2f, cy - 2.6f, 4.4f, 4.4f, GuiTheme.current().textboxBg);
    }

    private void drawIconLoad(float cx, float cy, int color) {
        NvgUtil.drawLine(cx, cy - 3.6f, cx, cy + 1.2f, 1.3f, color);
        NvgUtil.drawLine(cx - 3f, cy - 0.8f, cx, cy + 2.2f, 1.3f, color);
        NvgUtil.drawLine(cx, cy + 2.2f, cx + 3f, cy - 0.8f, 1.3f, color);
        NvgUtil.drawLine(cx - 4.2f, cy + 3.6f, cx + 4.2f, cy + 3.6f, 1.3f, color);
    }

    private void drawIconDelete(float cx, float cy, int color) {
        NvgUtil.drawLine(cx - 4.5f, cy - 3.4f, cx + 4.5f, cy - 3.4f, 1.3f, color);
        NvgUtil.drawLine(cx - 1.6f, cy - 4.4f, cx + 1.6f, cy - 4.4f, 1.3f, color);
        NvgUtil.drawLine(cx - 3.1f, cy - 1.9f, cx - 2.5f, cy + 4.2f, 1.3f, color);
        NvgUtil.drawLine(cx - 2.5f, cy + 4.2f, cx + 2.5f, cy + 4.2f, 1.3f, color);
        NvgUtil.drawLine(cx + 2.5f, cy + 4.2f, cx + 3.1f, cy - 1.9f, 1.3f, color);
    }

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
        float visibleContentH = embedded ? embeddedVisibleH : (collapsed ? 0f : Math.max(0f, lastScreenH - y - headerH - 4f));
        float panelH = headerH + Math.min(contentH, visibleContentH);
        float bottom = y + panelH;
        float top = contentTop();

        if (mouseX < x || mouseX > x + width || mouseY < top || mouseY > bottom) {
            return false;
        }

        float ry = newRowY();
        int rowH = getRowHeight();
        int iconBtn = getIconBtnSize();
        if (btn == 0) {
            if (isIconHovered(mouseX, mouseY, newSaveBtnX(), ry)) {
                saveNewConfig();
                return true;
            }

            if (mouseX >= textboxX() && mouseX <= textboxX() + textboxW() && mouseY >= ry && mouseY <= ry + rowH) {
                textboxFocused = true;
                return true;
            }
            textboxFocused = false;

            int rowCount = configs.size();
            for (int i = 0; i < rowCount; i++) {
                float rowY = rowY(i);
                if (rowY + rowH < top) continue;
                if (rowY > bottom) break;
                if (mouseY < rowY || mouseY > rowY + rowH) continue;
                String name = configs.get(i);

                if (mouseX >= iconsStartX() && mouseX <= iconsStartX() + iconBtn) {
                    saveConfig(name);
                } else if (mouseX >= iconsStartX() + iconBtn && mouseX <= iconsStartX() + iconBtn * 2) {
                    loadConfig(name);
                } else if (mouseX >= iconsStartX() + iconBtn * 2 && mouseX <= x + width - 4) {
                    deleteConfig(name);
                } else if (mouseX >= x && mouseX <= iconsStartX()) {
                    loadConfig(name);
                }
                return true;
            }
        }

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
        float visibleContentH = embedded ? embeddedVisibleH : (collapsed ? 0f : Math.max(0f, lastScreenH - y - headerH - 4f));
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

        if (event.isPaste()) {
            String pasted = kat.respect.b2.gui.GuiClipboard.getSanitized(MAX_NAME_LEN);
            if (!pasted.isEmpty()) {
                newConfigName = newConfigName + pasted;
                if (newConfigName.length() > MAX_NAME_LEN) {
                    newConfigName = newConfigName.substring(0, MAX_NAME_LEN);
                }
            }
            return true;
        }
        if (event.isCopy() || event.isCut()) {
            if (!newConfigName.isEmpty()) {
                kat.respect.b2.gui.GuiClipboard.set(newConfigName);
            }
            if (event.isCut()) {
                newConfigName = "";
            }
            return true;
        }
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
