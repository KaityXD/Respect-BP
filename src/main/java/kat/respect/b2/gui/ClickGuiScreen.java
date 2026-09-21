package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.module.Category;
import kat.respect.b2.render.IRenderer2D;
import kat.respect.b2.render.Renderer2D;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class ClickGuiScreen extends Screen {
    private static ClickGuiScreen instance;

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

    private int lastMouseX;
    private int lastMouseY;
    private float openProgress = 0f;
    private long lastFrameTime = 0L;

    public static float lastDt = 0.016f;

    private String cachedTooltip = null;
    private float cachedTooltipWidth = -1f;

    private boolean isDraggingAny = false;
    private float lockedScale = 1.0f;

    private ClickGuiScreen() {
        super(Component.literal("ClickGUI"));
        initPanels();
    }

    @Override
    protected void init() {
        super.init();
        resetOpenProgress();
    }

    private Screen parentScreen;

    public void resetOpenProgress() {
        this.openProgress = 0f;
        this.lastFrameTime = 0L;
    }

    public void setParentScreen(Screen parentScreen) {
        this.parentScreen = parentScreen;
    }

    public Screen getParentScreen() {
        return parentScreen;
    }

    public static void open(Screen parent) {
        ClickGuiScreen gui = getInstance();
        if (parent != null && !(parent instanceof ClickGuiScreen)) {
            gui.setParentScreen(parent);
        }
        gui.resetOpenProgress();
        Minecraft.getInstance().setScreen(gui);
    }

    public boolean isTyping() {
        if (searchFocused) return true;
        if (configPanel != null && configPanel.isTextboxFocused()) return true;
        if (isPanelMode() && panelMode != null && panelMode.isTyping()) return true;
        return false;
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

    private static float easeOutCubic(float x) {
        return 1f - (float) Math.pow(1f - x, 3);
    }

    public float getTotalScale() {
        float eased = easeOutCubic(openProgress);
        return getScale() * (0.88f + 0.12f * eased);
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

        if (Renderer2D.isForceVulkan()) {
            updateFrameTime();
            Renderer2D.setGraphics(graphics);
            renderGuiInternal(this.width, this.height);
        }
    }

    private void updateFrameTime() {
        long now = System.nanoTime();
        if (lastFrameTime == 0L) {
            lastDt = 0.016f;
        } else {
            float dt = (now - lastFrameTime) / 1_000_000_000f;
            lastDt = Math.max(0.001f, Math.min(0.05f, dt));
        }
        lastFrameTime = now;

        if (openProgress < 1f) {
            openProgress += (1f - openProgress) * (1f - (float) Math.exp(-20.0 * lastDt));
            if (openProgress > 0.995f) openProgress = 1f;
        }
    }

    public void renderMobile() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow() == null) return;
        float screenW = mc.getWindow().getGuiScaledWidth();
        float screenH = mc.getWindow().getGuiScaledHeight();

        updateFrameTime();

        if (mc.mouseHandler != null && mc.getWindow().getScreenWidth() > 0 && mc.getWindow().getScreenHeight() > 0) {
            lastMouseX = (int) (mc.mouseHandler.xpos() * (double) screenW / (double) mc.getWindow().getScreenWidth());
            lastMouseY = (int) (mc.mouseHandler.ypos() * (double) screenH / (double) mc.getWindow().getScreenHeight());
        }

        kat.respect.b2.render.mobile.MobileDraw2D draw2D =
                kat.respect.b2.render.mobile.MobileDraw2D.getInstance();
        if (ClickGuiSettings.background.isMode("Blur") || ClickGuiSettings.background.isMode("Liquid Glass")
                || ClickGuiSettings.mode.isMode("Glass") || draw2D.needsBlur()) {
            try {
                draw2D.computeBlur();
            } catch (Throwable ignored) {}
        }

        renderGuiInternal(screenW, screenH);
    }

    private void renderGuiInternal(float screenW, float screenH) {
        float totalScale = getTotalScale();
        IRenderer2D r2d = Renderer2D.get();
        r2d.begin(screenW, screenH, totalScale, openProgress);

        float w = screenW / totalScale;
        float h = screenH / totalScale;
        float mX = lastMouseX / totalScale;
        float mY = lastMouseY / totalScale;
        lastScaleW = w;

        renderBackground(w, h);
        renderCornerImages(w, h);

        String[] descOut = new String[] { "" };
        int headerColor = getHeaderColor();
        int fontColor = getFontColor();
        int accentColor = getAccentColor();

        if (!isPanelMode()) {
            renderSearchBar(w);
        }

        if (isPanelMode()) {
            panelMode.render(mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
        } else {
            int panelCount = panels.size();
            for (int i = 0; i < panelCount; i++) {
                CategoryPanel panel = panels.get(i);
                if (!searchQuery.isEmpty() && !panel.hasMatches()) continue;
                panel.render(mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
            }
            if (configPanel != null) {
                configPanel.setEmbedded(false, 200);
                configPanel.render(mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
            }
        }
        hoveredDescription = descOut[0];

        renderTooltip(mX, mY, headerColor, fontColor, w, h);

        r2d.end();
    }

    private int leftTexId = -1;
    private int rightTexId = -1;
    private boolean lastUsedBg = false;

    private void renderCornerImages(float w, float h) {
        if (!kat.respect.b2.bridge.ClickGuiSettings.renderImages.getValue()) return;

        float alpha = kat.respect.b2.bridge.ClickGuiSettings.imageOpacity.getValue().floatValue() * openProgress;
        if (alpha <= 0.001f) return;

        boolean useBg = kat.respect.b2.bridge.ClickGuiSettings.imageBackground.getValue();
        if (useBg != lastUsedBg) {
            leftTexId = -1;
            rightTexId = -1;
            lastUsedBg = useBg;
        }

        if (leftTexId <= 0) {
            String leftPath = useBg ? "/assets/respect/textures/left.jpg" : "/assets/respect/textures/left.png";
            leftTexId = NvgUtil.loadTexture(leftPath);
            if (leftTexId <= 0) leftTexId = NvgUtil.loadTexture("/assets/respect/textures/corner_left.jpeg");
        }
        if (rightTexId <= 0) {
            String rightPath = useBg ? "/assets/respect/textures/right.jpg" : "/assets/respect/textures/right.png";
            rightTexId = NvgUtil.loadTexture(rightPath);
            if (rightTexId <= 0) rightTexId = NvgUtil.loadTexture("/assets/respect/textures/corner_right.jpeg");
        }

        float drawH = Math.min(240f, h * 0.48f);
        float drawW = drawH * 0.72f;

        if (leftTexId > 0) {
            NvgUtil.drawImage(leftTexId, 0f, h - drawH, drawW, drawH, alpha);
        }
        if (rightTexId > 0) {
            NvgUtil.drawImage(rightTexId, w - drawW, h - drawH, drawW, drawH, alpha);
        }
    }

    private void renderBackground(float w, float h) {
        String bgMode = ClickGuiSettings.background.getValue();
        if ("Dim".equalsIgnoreCase(bgMode)) {
            NvgUtil.fillRect(0, 0, w, h, 0x66000000);
        }
    }

    private void renderSearchBar(float w) {
        float barX = w / 2f - SEARCH_BAR_W / 2f;
        float barY = 5f;
        float r = GuiTheme.radius();

        GuiTheme theme = GuiTheme.current();
        int bg = searchFocused ? theme.textboxFocusBg : theme.textboxBg;
        NvgUtil.fillRounded(barX, barY, SEARCH_BAR_W, SEARCH_BAR_H, r, bg);

        int border = searchFocused ? (getAccentColor() | 0xFF000000) : theme.textboxBorder;
        NvgUtil.strokeRounded(barX - 0.5f, barY - 0.5f, SEARCH_BAR_W + 1f, SEARCH_BAR_H + 1f, r, 1f, border);

        String shown = searchFocused ? searchQuery + "_" : searchQuery;
        float textY = barY + (SEARCH_BAR_H - 10f) / 2f - 0.5f;
        int textCol;
        if (shown.isEmpty()) {
            shown = "search modules...";
            textCol = NvgUtil.darken(theme.dimText, 0.45f);
        } else {
            textCol = searchQuery.isEmpty() ? NvgUtil.darken(theme.dimText, 0.2f) : (getFontColor() | 0xFF000000);
        }
        NvgUtil.drawText(shown, barX + 7f, textY, 9.5f, textCol, NvgUtil.ALIGN_LEFT_TOP);

        // Settings button in Windows mode
        float btnX = barX + SEARCH_BAR_W + 6f;
        float btnW = 68f;
        NvgUtil.fillRounded(btnX, barY, btnW, SEARCH_BAR_H, r, theme.textboxBg);
        NvgUtil.strokeRounded(btnX - 0.5f, barY - 0.5f, btnW + 1f, SEARCH_BAR_H + 1f, r, 1f, theme.textboxBorder);
        kat.respect.b2.gui.entity.UIIcon.drawGear(btnX + 10f, barY + SEARCH_BAR_H * 0.5f, 9f, getFontColor() | 0xFF000000);
        NvgUtil.drawText("Settings", btnX + 19f, textY, 9.0f, getFontColor() | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);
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

    private void renderTooltip(float mX, float mY, int headerColor, int fontColor, float w, float h) {
        if (hoveredDescription == null || hoveredDescription.isEmpty()) return;
        String mode = ClickGuiSettings.descriptions.getValue();
        if ("Off".equalsIgnoreCase(mode)) return;

        float size = 9.0f;
        if (!hoveredDescription.equals(cachedTooltip)) {
            cachedTooltip = hoveredDescription;
            cachedTooltipWidth = NvgUtil.textWidth(hoveredDescription, size);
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
        NvgUtil.fillRounded(x, y, boxW, boxH, r, NvgUtil.withAlpha(theme.panelBg, 0xF0));
        NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, boxW + 1f, boxH + 1f, r, 1.0f, GuiTheme.SURFACE_BORDER);
        NvgUtil.drawText(hoveredDescription, x + pad, y + 3.5f, size, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);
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
    public void removed() {
        super.removed();
        resetOpenProgress();
    }

    @Override
    public void onClose() {
        isDraggingAny = false;
        resetOpenProgress();
        searchFocused = false;
        if (!searchQuery.isEmpty()) {
            searchQuery = "";
            applySearch();
        }
        kat.respect.b2.gui.components.KeyComponent.cancelCurrentListening();
        kat.respect.b2.config.ConfigManager.getInstance().saveDefault();
        super.onClose();
        Screen parent = this.parentScreen;
        this.parentScreen = null;
        if (parent != null) {
            Minecraft.getInstance().setScreen(parent);
        } else if (Minecraft.getInstance().level == null) {
            Minecraft.getInstance().setScreen(new net.minecraft.client.gui.screens.TitleScreen());
        } else {
            Minecraft.getInstance().setScreen(null);
        }
    }

    private MouseButtonEvent scaledEvent(MouseButtonEvent event) {
        return new MouseButtonEvent(event.x() / getTotalScale(), event.y() / getTotalScale(), event.buttonInfo());
    }
}
