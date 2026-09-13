package kat.respect.b2.gui;

import kat.respect.b2.module.Category;
import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.nanovg.NanoVGFrame;
import kat.respect.b2.nanovg.NanoVGService;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.util.VulkanUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;

import java.util.ArrayList;
import java.util.List;

public class ClickGuiScreen extends Screen {
    private static ClickGuiScreen instance;

    public boolean isNanoVGActive() {
        return Renderer2D.isNanoVGActive();
    }

    private static final NVGColor sharedCol = NVGColor.create();
    private static final NVGPaint sharedPaint = NVGPaint.create();

    private final List<CategoryPanel> panels = new ArrayList<>();
    private ConfigPanel configPanel;
    private PanelModeGui panelMode;
    private String hoveredDescription = "";

    private static final int WINDOW_PANEL_WIDTH = 148;

    public static final int PANELS_TOP = 26;
    private static final float SEARCH_BAR_W = 200f;
    private static final float SEARCH_BAR_H = 15f;

    private String searchQuery = "";
    private boolean searchFocused = false;
    private float lastScaleW = 1280f;

    private static final Category[] DISPLAY_CATEGORIES = {
            Category.COMBAT,
            Category.MOVEMENT,
            Category.RENDER,
            Category.WORLD,
            Category.MISC,
            Category.INTERFACE
    };

    private int leftTexId = -1;
    private int rightTexId = -1;
    private boolean leftTexWithBg = false;
    private boolean rightTexWithBg = false;

    private int lastMouseX;
    private int lastMouseY;
    private float openProgress = 0f;
    private long lastFrameTime = 0L;

    public static float lastDt = 0.016f;

    private String cachedTooltip = null;
    private float cachedTooltipWidth = -1f;
    private final int[] imgWBuf = new int[1];
    private final int[] imgHBuf = new int[1];

    private boolean isDraggingAny = false;
    private float lockedScale = 1.0f;

    private ClickGuiScreen() {
        super(Component.literal("ClickGUI"));
        initPanels();
    }

    public static ClickGuiScreen getInstance() {
        if (instance == null) {
            instance = new ClickGuiScreen();
        }
        return instance;
    }

    public List<CategoryPanel> getPanels() {
        return panels;
    }

    public void initPanels() {
        panels.clear();

        int startX = 15;
        int startY = PANELS_TOP;
        int panelWidth = WINDOW_PANEL_WIDTH;
        int spacing = 156;

        Category[] displayCategories = DISPLAY_CATEGORIES;

        for (int i = 0; i < displayCategories.length; i++) {
            panels.add(new CategoryPanel(displayCategories[i], startX + (i * spacing), startY, panelWidth));
        }

        configPanel = new ConfigPanel(startX + (displayCategories.length * spacing), startY, panelWidth);
        configPanel.refresh();

        panelMode = new PanelModeGui();
    }

    public void resetPanelPositions() {
        int startX = 15;
        int startY = PANELS_TOP;
        int spacing = 156;

        for (CategoryPanel panel : panels) {
            int idx = -1;
            for (int i = 0; i < DISPLAY_CATEGORIES.length; i++) {
                if (DISPLAY_CATEGORIES[i] == panel.getCategory()) {
                    idx = i;
                    break;
                }
            }
            if (idx >= 0) {
                panel.setX(startX + idx * spacing);
                panel.setY(startY);
            }
        }

        if (configPanel != null) {
            configPanel.setEmbedded(false, 200);
            configPanel.setX(startX + DISPLAY_CATEGORIES.length * spacing);
            configPanel.setY(startY);
            configPanel.setWidth(WINDOW_PANEL_WIDTH);
        }

        if (panelMode != null) {
            panelMode.resetPosition();
        }
    }

    public ConfigPanel getConfigPanel() {
        return configPanel;
    }

    public PanelModeGui getPanelMode() {
        return panelMode;
    }

    public boolean isPanelMode() {
        return ClickGuiSettings.mode.isMode("Panel");
    }

    public int getHeaderColor() {
        return GuiTheme.current().headerColor;
    }

    public int getFontColor() {
        return GuiTheme.current().fontColor;
    }

    public int getAccentColor() {
        return GuiTheme.current().accentColor;
    }

    public float getScale() {
        if (isDraggingAny) {
            return lockedScale;
        }
        float rawScale = ClickGuiSettings.scale.getValue().floatValue();
        return Math.max(0.7f, Math.min(1.3f, rawScale));
    }

    public float getTotalScale() {
        return getScale() * (0.95f + 0.05f * openProgress);
    }

    private int sx(double screenX) {
        return (int) (screenX / getTotalScale());
    }

    private int sy(double screenY) {
        return (int) (screenY / getTotalScale());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);

        lastMouseX = mouseX;
        lastMouseY = mouseY;

        long now = System.currentTimeMillis();
        float dt = (lastFrameTime == 0L) ? 0.016f : (now - lastFrameTime) / 1000f;
        lastFrameTime = now;
        lastDt = Math.min(0.05f, dt);
        if (openProgress < 1f) {
            openProgress += (1f - openProgress) * (1f - (float) Math.exp(-8.0 * dt));
            if (openProgress > 0.995f) openProgress = 1f;
        }

        if (!isNanoVGActive()) {
            if (!"None".equalsIgnoreCase(ClickGuiSettings.background.getValue())) {
                RenderUtil.fillRect(graphics, 0, 0, this.width, this.height, 0x66000000);
            }
            Renderer2D.setGraphics(graphics);
            renderGuiInternal(0L, this.width, this.height);
        }
    }

    public void renderNanoVG() {
        if (ClickGuiSettings.background.isMode("Blur") || ClickGuiSettings.background.isMode("Liquid Glass") || Renderer2D.isMobileActive()) {
            try {
                kat.respect.b2.render.mobile.MobileDraw2D.getInstance().computeBlur();
            } catch (Throwable ignored) {}
        }

        NanoVGFrame.render((vg, screenW, screenH) -> {
            renderGuiInternal(vg, screenW, screenH);
        });
    }

    private void renderGuiInternal(long vg, float screenW, float screenH) {
        NVGColor col = sharedCol;
        NVGPaint paint = sharedPaint;

        float totalScale = getTotalScale();

        if (vg > 0) {
            NanoVG.nvgSave(vg);
            NanoVG.nvgGlobalAlpha(vg, openProgress);
            NanoVG.nvgScale(vg, totalScale, totalScale);
            if (Renderer2D.isMobileActive()) {
                Renderer2D.getMobile().begin(screenW, screenH, totalScale, openProgress);
            }
        } else if (Renderer2D.isMobileActive()) {
            Renderer2D.getMobile().begin(screenW, screenH, totalScale, openProgress);
        } else {
            Renderer2D.getBlaze3D().begin(screenW, screenH, totalScale, openProgress);
        }

        float w = screenW / totalScale;
        float h = screenH / totalScale;
        float mX = lastMouseX / totalScale;
        float mY = lastMouseY / totalScale;
        lastScaleW = w;

        renderBackgroundNvg(vg, col, paint, w, h);
        renderCornerImages(vg, paint, w, h);

        String[] descOut = new String[] { "" };
        int headerColor = getHeaderColor();
        int fontColor = getFontColor();
        int accentColor = getAccentColor();

        if (!isPanelMode()) {
            renderSearchBar(vg, col, w);
        }

        if (isPanelMode()) {
            panelMode.renderNanoVG(vg, col, paint, mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
        } else {
            int panelCount = panels.size();
            for (int i = 0; i < panelCount; i++) {
                CategoryPanel panel = panels.get(i);
                if (!searchQuery.isEmpty() && !panel.hasMatches()) continue;
                panel.renderNanoVG(vg, col, paint, mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
            }
            if (configPanel != null) {
                configPanel.setEmbedded(false, 200);
                configPanel.renderNanoVG(vg, col, paint, mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
            }
        }
        hoveredDescription = descOut[0];

        renderTooltipNvg(vg, col, paint, mX, mY, headerColor, fontColor, w, h);

        if (vg > 0) {
            if (Renderer2D.isMobileActive()) {
                Renderer2D.getMobile().end();
            }
            NanoVG.nvgRestore(vg);
        } else if (Renderer2D.isMobileActive()) {
            Renderer2D.getMobile().end();
        } else {
            Renderer2D.getBlaze3D().end();
        }
    }

    private void renderCornerImages(long vg, NVGPaint paint, float w, float h) {
        if (!ClickGuiSettings.renderImages.getValue()) return;
        if (vg <= 0) return;

        float alpha = ClickGuiSettings.imageOpacity.getValue().floatValue() * openProgress;
        if (alpha <= 0.001f) return;

        boolean withBg = ClickGuiSettings.imageBackground.getValue();
        leftTexId = loadSideTexture(vg, leftTexId, leftTexWithBg, withBg, true);
        leftTexWithBg = withBg;
        rightTexId = loadSideTexture(vg, rightTexId, rightTexWithBg, withBg, false);
        rightTexWithBg = withBg;

        if (leftTexId > 0) {
            NanoVG.nvgImageSize(vg, leftTexId, imgWBuf, imgHBuf);
            float nativeW = imgWBuf[0] > 0 ? imgWBuf[0] : 160f;
            float nativeH = imgHBuf[0] > 0 ? imgHBuf[0] : 240f;
            float aspect = nativeW / nativeH;

            float drawH = Math.min(220f, h * 0.45f);
            float drawW = drawH * aspect;
            NvgUtil.drawImage(vg, paint, leftTexId, 0f, h - drawH, drawW, drawH, alpha);
        }

        if (rightTexId > 0) {
            NanoVG.nvgImageSize(vg, rightTexId, imgWBuf, imgHBuf);
            float nativeW = imgWBuf[0] > 0 ? imgWBuf[0] : 160f;
            float nativeH = imgHBuf[0] > 0 ? imgHBuf[0] : 240f;
            float aspect = nativeW / nativeH;

            float drawH = Math.min(220f, h * 0.45f);
            float drawW = drawH * aspect;
            NvgUtil.drawImage(vg, paint, rightTexId, w - drawW, h - drawH, drawW, drawH, alpha);
        }
    }

    private int loadSideTexture(long vg, int currentId, boolean currentWithBg, boolean withBg, boolean left) {
        if (vg <= 0) return -1;
        if (currentId != -1 && currentWithBg == withBg) {
            return currentId;
        }
        if (currentId > 0) {
            NanoVG.nvgDeleteImage(vg, currentId);
        }
        String path = left
                ? (withBg ? "/assets/respect/textures/left.jpg" : "/assets/respect/textures/left.png")
                : (withBg ? "/assets/respect/textures/right.jpg" : "/assets/respect/textures/right.png");
        int id = NvgUtil.loadTexture(vg, path);
        if (id <= 0) {
            id = NvgUtil.loadTexture(vg, left ? "/assets/respect/textures/corner_left.jpeg" : "/assets/respect/textures/corner_right.jpeg");
        }
        return id;
    }

    private void renderBackgroundNvg(long vg, NVGColor col, NVGPaint paint, float w, float h) {
        String bgMode = ClickGuiSettings.background.getValue();
        if ("Dim".equalsIgnoreCase(bgMode)) {
            NvgUtil.setColor(col, 0x66000000);
            NvgUtil.fillRect(vg, col, 0, 0, w, h);
        }
    }

    private void renderSearchBar(long vg, NVGColor col, float w) {
        float barX = w / 2f - SEARCH_BAR_W / 2f;
        float barY = 5f;
        float r = GuiTheme.radius();

        GuiTheme theme = GuiTheme.current();
        NvgUtil.setColor(col, searchFocused ? theme.textboxFocusBg : theme.textboxBg);
        NvgUtil.fillRounded(vg, col, barX, barY, SEARCH_BAR_W, SEARCH_BAR_H, r);
        NvgUtil.setColor(col, searchFocused ? (getAccentColor() | 0xFF000000) : theme.textboxBorder);
        NvgUtil.strokeRounded(vg, col, barX - 0.5f, barY - 0.5f, SEARCH_BAR_W + 1f, SEARCH_BAR_H + 1f, r, 1f);

        String shown = searchFocused ? searchQuery + "_" : searchQuery;
        float textY = barY + (SEARCH_BAR_H - 10f) / 2f - 0.5f;
        if (shown.isEmpty()) {
            shown = "search modules...";
            NvgUtil.setColor(col, NvgUtil.darken(theme.dimText, 0.45f));
        } else {
            NvgUtil.setColor(col, searchQuery.isEmpty() ? NvgUtil.darken(theme.dimText, 0.2f) : (getFontColor() | 0xFF000000));
        }
        NvgUtil.drawText(vg, col, shown, barX + 7f, textY, 9.5f, NvgUtil.ALIGN_LEFT_TOP);

        // Settings button in Windows mode
        float btnX = barX + SEARCH_BAR_W + 6f;
        float btnW = 68f;
        NvgUtil.setColor(col, theme.textboxBg);
        NvgUtil.fillRounded(vg, col, btnX, barY, btnW, SEARCH_BAR_H, r);
        NvgUtil.setColor(col, theme.textboxBorder);
        NvgUtil.strokeRounded(vg, col, btnX - 0.5f, barY - 0.5f, btnW + 1f, SEARCH_BAR_H + 1f, r, 1f);
        kat.respect.b2.gui.entity.UIIcon.drawGear(vg, col, btnX + 10f, barY + SEARCH_BAR_H * 0.5f, 9f, getFontColor() | 0xFF000000);
        NvgUtil.setColor(col, getFontColor() | 0xFF000000);
        NvgUtil.drawText(vg, col, "Settings", btnX + 19f, textY, 9.0f, NvgUtil.ALIGN_LEFT_TOP);
    }

    private boolean isInsideSettingsBtn(float mouseX, float mouseY) {
        float barX = lastScaleW / 2f - SEARCH_BAR_W / 2f;
        float btnX = barX + SEARCH_BAR_W + 6f;
        return mouseX >= btnX && mouseX <= btnX + 68f && mouseY >= 5f && mouseY <= 5f + SEARCH_BAR_H;
    }

    private boolean isInsideSearchBar(float mouseX, float mouseY) {
        float barX = lastScaleW / 2f - SEARCH_BAR_W / 2f;
        return mouseX >= barX && mouseX <= barX + SEARCH_BAR_W
                && mouseY >= 5f && mouseY <= 5f + SEARCH_BAR_H;
    }

    private void applySearch() {
        for (CategoryPanel panel : panels) {
            panel.setSearchFilter(searchQuery);
        }
        panelMode.applySearchFilter(searchQuery);
    }

    private void renderTooltipNvg(long vg, NVGColor col, NVGPaint paint, float mX, float mY, int headerColor, int fontColor, float w, float h) {
        if (hoveredDescription == null || hoveredDescription.isEmpty()) return;
        String mode = ClickGuiSettings.descriptions.getValue();
        if ("Off".equalsIgnoreCase(mode)) return;

        float size = 9.0f;
        if (!hoveredDescription.equals(cachedTooltip)) {
            cachedTooltip = hoveredDescription;
            cachedTooltipWidth = NvgUtil.textWidth(vg, hoveredDescription, size);
        }
        float textW = cachedTooltipWidth;
        float pad = 4.0f;
        float boxW = textW + pad * 2f;
        float boxH = size + pad * 1.5f;

        float x = mX + 10;
        float y = mY + 10;

        if (x + boxW > w - 4) x = mX - boxW - 4;
        if (y + boxH > h - 4) y = mY - boxH - 4;

        GuiTheme theme = GuiTheme.current();
        float r = GuiTheme.radius();
        NvgUtil.setColor(col, NvgUtil.withAlpha(theme.panelBg, 0xF0));
        NvgUtil.fillRounded(vg, col, x, y, boxW, boxH, r);

        NvgUtil.setColor(col, GuiTheme.SURFACE_BORDER);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, boxW + 1f, boxH + 1f, r, 1.0f);

        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, hoveredDescription, x + pad, y + 3.5f, size, NvgUtil.ALIGN_LEFT_TOP);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        MouseButtonEvent scaled = scaledEvent(event);

        if (!isPanelMode() && isInsideSearchBar((float) scaled.x(), (float) scaled.y())) {
            searchFocused = true;
            return true;
        }
        searchFocused = false;

        if (!isPanelMode() && isInsideSettingsBtn((float) scaled.x(), (float) scaled.y())) {
            ClickGuiSettings.mode.setValue("Panel");
            panelMode.openGuiSettings();
            return true;
        }

        float newLockedScale = Math.max(0.7f, Math.min(1.3f, ClickGuiSettings.scale.getValue().floatValue()));
        isDraggingAny = true;
        lockedScale = newLockedScale;

        if (isPanelMode()) {
            return panelMode.mouseClicked(scaled, doubleClick) || super.mouseClicked(event, doubleClick);
        }

        if (configPanel != null && configPanel.mouseClicked(scaled, doubleClick)) {
            return true;
        }

        for (int i = panels.size() - 1; i >= 0; i--) {
            CategoryPanel panel = panels.get(i);
            if (!searchQuery.isEmpty() && !panel.hasMatches()) continue;
            if (panel.mouseClicked(scaled, doubleClick)) {
                panels.remove(i);
                panels.add(panel);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        isDraggingAny = false;
        if (isPanelMode()) {
            panelMode.mouseReleased(scaledEvent(event));
            return super.mouseReleased(event);
        }
        if (configPanel != null) {
            configPanel.mouseReleased(scaledEvent(event));
        }
        for (CategoryPanel panel : panels) {
            if (!searchQuery.isEmpty() && !panel.hasMatches()) continue;
            panel.mouseReleased(scaledEvent(event));
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        MouseButtonEvent scaled = scaledEvent(event);
        if (isPanelMode()) {
            if (panelMode.mouseDragged(scaled, dragX / getTotalScale(), dragY / getTotalScale())) return true;
            return super.mouseDragged(event, dragX, dragY);
        }
        if (configPanel != null && configPanel.mouseDragged(scaled, dragX / getTotalScale(), dragY / getTotalScale())) return true;
        for (CategoryPanel panel : panels) {
            if (!searchQuery.isEmpty() && !panel.hasMatches()) continue;
            if (panel.mouseDragged(scaled, dragX / getTotalScale(), dragY / getTotalScale())) return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isPanelMode()) {
            return panelMode.mouseScrolled(sx(mouseX), sy(mouseY), scrollY, ClickGuiSettings.scrollSpeed.getValue())
                    || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        if (configPanel != null && configPanel.mouseScrolled(sx(mouseX), sy(mouseY), scrollY, ClickGuiSettings.scrollSpeed.getValue())) return true;
        for (CategoryPanel panel : panels) {
            if (!searchQuery.isEmpty() && !panel.hasMatches()) continue;
            if (panel.mouseScrolled(sx(mouseX), sy(mouseY), scrollY, ClickGuiSettings.scrollSpeed.getValue())) return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (searchFocused) {
            if (event.isPaste()) {
                String pasted = kat.respect.b2.gui.GuiClipboard.getSanitized(40);
                if (!pasted.isEmpty()) {
                    searchQuery = (searchQuery + pasted);
                    if (searchQuery.length() > 40) {
                        searchQuery = searchQuery.substring(0, 40);
                    }
                    applySearch();
                }
                return true;
            }
            if (event.isCopy() || event.isCut()) {
                if (!searchQuery.isEmpty()) {
                    kat.respect.b2.gui.GuiClipboard.set(searchQuery);
                }
                if (event.isCut()) {
                    searchQuery = "";
                    applySearch();
                }
                return true;
            }
            if (event.key() == GLFW.GLFW_KEY_BACKSPACE) {
                if (!searchQuery.isEmpty()) {
                    searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                    applySearch();
                }
                return true;
            }
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                searchFocused = false;
                if (!searchQuery.isEmpty()) {
                    searchQuery = "";
                    applySearch();
                }
                return true;
            }
            if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_TAB) {
                searchFocused = false;
                return true;
            }
            return true;
        }

        if (isPanelMode()) {
            if (panelMode.keyPressed(event)) return true;
        } else {
            if (configPanel != null && configPanel.keyPressed(event)) return true;
            for (CategoryPanel panel : panels) {
                if (panel.keyPressed(event)) return true;
            }
        }
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (searchFocused) {
            if (event.isAllowedChatCharacter()) {
                if (searchQuery.length() < 40) {
                    searchQuery += event.codepointAsString();
                    applySearch();
                }
                return true;
            }
            return true;
        }
        if (isPanelMode()) {
            return panelMode.charTyped(event) || super.charTyped(event);
        }
        if (configPanel != null && configPanel.charTyped(event)) return true;
        for (CategoryPanel panel : panels) {
            if (panel.charTyped(event)) return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean isPauseScreen() {
        return "Pause".equalsIgnoreCase(ClickGuiSettings.pauseGame.getValue());
    }

    @Override
    public void onClose() {
        isDraggingAny = false;
        openProgress = 0f;
        searchFocused = false;
        if (!searchQuery.isEmpty()) {
            searchQuery = "";
            applySearch();
        }
        kat.respect.b2.gui.components.KeyComponent.cancelCurrentListening();
        kat.respect.b2.config.ConfigManager.getInstance().saveDefault();
        super.onClose();
        Minecraft.getInstance().setScreen(null);
    }

    private MouseButtonEvent scaledEvent(MouseButtonEvent event) {
        return new MouseButtonEvent(event.x() / getTotalScale(), event.y() / getTotalScale(), event.buttonInfo());
    }
}
