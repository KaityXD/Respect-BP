package kat.respect.b2.gui;

import kat.respect.b2.module.Category;
import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.nanovg.NanoVGFrame;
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

    // High performance zero-allocation reusable LWJGL native buffers
    private static final NVGColor sharedCol = NVGColor.create();
    private static final NVGPaint sharedPaint = NVGPaint.create();

    private final List<CategoryPanel> panels = new ArrayList<>();
    private ConfigPanel configPanel;
    private PanelModeGui panelMode;
    private String hoveredDescription = "";

    /** Window-mode panel width — restored when leaving Panel mode. */
    private static final int WINDOW_PANEL_WIDTH = 135;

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

    // Reusable buffers/caches for the per-frame NanoVG pass (no per-frame allocation).
    private String cachedTooltip = null;
    private float cachedTooltipWidth = -1f;
    private final int[] imgWBuf = new int[1];
    private final int[] imgHBuf = new int[1];

    // Scale drag safety lock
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
        int startY = 15;
        int panelWidth = WINDOW_PANEL_WIDTH;
        int spacing = 142;

        Category[] displayCategories = DISPLAY_CATEGORIES;

        for (int i = 0; i < displayCategories.length; i++) {
            panels.add(new CategoryPanel(displayCategories[i], startX + (i * spacing), startY, panelWidth));
        }

        configPanel = new ConfigPanel(startX + (displayCategories.length * spacing), startY, panelWidth);
        configPanel.refresh();

        panelMode = new PanelModeGui(configPanel);
    }

    /** Puts every panel back to its default position (used by Reset Positions). */
    public void resetPanelPositions() {
        int startX = 15;
        int startY = 15;
        int spacing = 142;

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

    /**
     * The scale input events are divided by. Must equal the scale used to render
     * ({@link #renderNanoVG()}), or clicks land on different rows than the ones
     * drawn while the open animation plays.
     */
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
        if (openProgress < 1f) {
            openProgress += (1f - openProgress) * (1f - (float) Math.exp(-8.0 * dt));
            if (openProgress > 0.995f) openProgress = 1f;
        }

        if (!"None".equalsIgnoreCase(ClickGuiSettings.background.getValue())) {
            RenderUtil.fillRect(graphics, 0, 0, this.width, this.height, 0x66000000);
        }
    }

    public void renderNanoVG() {
        NanoVGFrame.render((vg, screenW, screenH) -> {
            NVGColor col = sharedCol;
            NVGPaint paint = sharedPaint;

            float totalScale = getTotalScale();

            NanoVG.nvgSave(vg);
            NanoVG.nvgGlobalAlpha(vg, openProgress);
            NanoVG.nvgScale(vg, totalScale, totalScale);

            float w = screenW / totalScale;
            float h = screenH / totalScale;
            float mX = lastMouseX / totalScale;
            float mY = lastMouseY / totalScale;

            renderBackgroundNvg(vg, col, paint, w, h);
            renderCornerImages(vg, paint, w, h);

            String[] descOut = new String[] { "" };
            int headerColor = getHeaderColor();
            int fontColor = getFontColor();
            int accentColor = getAccentColor();

            if (isPanelMode()) {
                panelMode.renderNanoVG(vg, col, paint, mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
            } else {
                int panelCount = panels.size();
                for (int i = 0; i < panelCount; i++) {
                    panels.get(i).renderNanoVG(vg, col, paint, mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
                }
                if (configPanel != null) {
                    configPanel.setEmbedded(false, 200);
                    configPanel.renderNanoVG(vg, col, paint, mX, mY, headerColor, fontColor, accentColor, descOut, w, h);
                }
            }
            hoveredDescription = descOut[0];

            renderTooltipNvg(vg, col, paint, mX, mY, headerColor, fontColor, w, h);

            NanoVG.nvgRestore(vg);
        });
    }

    private void renderCornerImages(long vg, NVGPaint paint, float w, float h) {
        if (!ClickGuiSettings.renderImages.getValue()) return;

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

    /**
     * Loads the side image for the current Image Background toggle state.
     * Bg on -> the JPGs (baked-in background); bg off -> the PNGs (transparent).
     * Reloads when the toggle flips, deleting the previous texture.
     */
    private int loadSideTexture(long vg, int currentId, boolean currentWithBg, boolean withBg, boolean left) {
        if (currentId != -1 && currentWithBg == withBg) {
            return currentId;
        }
        if (currentId != -1) {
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
        NvgUtil.setColor(col, NvgUtil.withAlpha(theme.panelBg, 0xF0));
        NvgUtil.fillRect(vg, col, x, y, boxW, boxH);

        NvgUtil.setColor(col, headerColor | 0xFF000000);
        NvgUtil.strokeRect(vg, col, x - 0.5f, y - 0.5f, boxW + 1f, boxH + 1f, 1.0f);

        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, hoveredDescription, x + pad, y + 3.5f, size, NvgUtil.ALIGN_LEFT_TOP);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        MouseButtonEvent scaled = scaledEvent(event);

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
            if (panel.mouseScrolled(sx(mouseX), sy(mouseY), scrollY, ClickGuiSettings.scrollSpeed.getValue())) return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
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
        kat.respect.b2.gui.components.KeyComponent.cancelCurrentListening();
        kat.respect.b2.config.ConfigManager.getInstance().saveDefault();
        super.onClose();
        Minecraft.getInstance().setScreen(null);
    }

    private MouseButtonEvent scaledEvent(MouseButtonEvent event) {
        return new MouseButtonEvent(event.x() / getTotalScale(), event.y() / getTotalScale(), event.buttonInfo());
    }
}
