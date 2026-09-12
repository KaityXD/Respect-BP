package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.gui.entity.*;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.util.NotificationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.*;

public class PanelModeGui {

    private static final float SIDEBAR_W = 54f;
    private static final float HEADER_H = 38f;
    private static final float MIN_PANEL_W = 520f;
    private static final float MIN_PANEL_H = 340f;

    private static final Category[] CATEGORIES = {
            Category.COMBAT,
            Category.MOVEMENT,
            Category.RENDER,
            Category.WORLD,
            Category.MISC,
            Category.INTERFACE
    };
    private static final int CONFIG_INDEX = CATEGORIES.length;
    private static final int GUI_SETTINGS_INDEX = CATEGORIES.length + 1;

    private float x = 100f;
    private float y = 60f;
    private float width = 670f;
    private float height = 430f;
    private boolean initialized = false;

    private boolean dragging = false;
    private float dragOffsetX = 0f;
    private float dragOffsetY = 0f;
    private boolean resizing = false;
    private float resizeStartW = 0f;
    private float resizeStartH = 0f;
    private float resizeStartMouseX = 0f;
    private float resizeStartMouseY = 0f;

    private int selectedCategoryIndex = 0;
    private Module inspectingModule = null;

    private final UITextInput searchInput;

    private final UIScrollContainer moduleScrollContainer;
    private final UIScrollContainer settingsScrollContainer;
    private final UIScrollContainer configScrollContainer;

    private final UITextInput newConfigInput;

    private final Map<Category, List<UIModuleCard>> categoryCards = new EnumMap<>(Category.class);
    private final Map<Category, List<UIModuleCard>> filteredCards = new EnumMap<>(Category.class);
    private boolean needsRebuild = true;

    private final Map<String, Float> animMap = new HashMap<>();

    private String sidebarTipText = null;
    private float sidebarTipY = 0f;

    public PanelModeGui(ConfigPanel legacyEmbeddedConfig) {
        this.searchInput = new UITextInput("Search modules...").searchIcon(true);
        this.searchInput.onChange(this::onSearchQueryChanged);

        this.moduleScrollContainer = new UIScrollContainer();
        this.moduleScrollContainer.layout(UIEntity.LayoutMode.GRID);
        this.moduleScrollContainer.gridCols(2);
        this.moduleScrollContainer.gap(10f, 8f);
        this.moduleScrollContainer.padding(4f, 2f, 6f, 2f);

        this.settingsScrollContainer = new UIScrollContainer();
        this.settingsScrollContainer.layout(UIEntity.LayoutMode.COLUMN);
        this.settingsScrollContainer.gap(0f, 6f);
        this.settingsScrollContainer.padding(4f, 2f, 6f, 2f);

        this.configScrollContainer = new UIScrollContainer();
        this.configScrollContainer.layout(UIEntity.LayoutMode.COLUMN);
        this.configScrollContainer.gap(0f, 8f);
        this.configScrollContainer.padding(4f, 2f, 6f, 2f);

        this.newConfigInput = new UITextInput("New config name...");
    }

    private float anim(String key, float target, float speed) {
        float current = animMap.getOrDefault(key, target);
        float dt = ClickGuiScreen.lastDt;
        float factor = 1.0f - (float) Math.exp(-speed * dt);
        current += (target - current) * factor;
        if (Math.abs(target - current) < 0.001f) current = target;
        animMap.put(key, current);
        return current;
    }

    public void resetPosition() {
        this.initialized = false;
        this.inspectingModule = null;
        this.selectedCategoryIndex = 0;
        this.moduleScrollContainer.resetScroll();
    }

    public void openGuiSettings() {
        this.selectedCategoryIndex = GUI_SETTINGS_INDEX;
        this.inspectingModule = null;
        rebuildActiveView();
    }

    public void applySearchFilter(String query) {
        searchInput.setText(query);
        onSearchQueryChanged(query);
    }

    private void onSearchQueryChanged(String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        for (Category cat : CATEGORIES) {
            List<UIModuleCard> all = categoryCards.getOrDefault(cat, Collections.emptyList());
            List<UIModuleCard> matching = new ArrayList<>();
            for (UIModuleCard card : all) {
                Module m = card.getModule();
                if (q.isEmpty() || m.getName().toLowerCase().contains(q) || m.getDescription().toLowerCase().contains(q)) {
                    matching.add(card);
                }
            }
            filteredCards.put(cat, matching);
        }
        rebuildActiveView();
    }

    private void rebuildCards() {
        categoryCards.clear();
        filteredCards.clear();

        for (Category cat : CATEGORIES) {
            List<Module> mods = ModuleManager.INSTANCE.getByCategory(cat);
            List<UIModuleCard> cards = new ArrayList<>();
            for (Module mod : mods) {
                UIModuleCard card = new UIModuleCard(mod);
                card.onOpenSettings(m -> {
                    this.inspectingModule = m;
                    rebuildSettingsView();
                });
                cards.add(card);
            }
            categoryCards.put(cat, cards);
            filteredCards.put(cat, new ArrayList<>(cards));
        }

        needsRebuild = false;
        rebuildActiveView();
    }

    private void rebuildActiveView() {
        moduleScrollContainer.clear();
        if (isConfigSelected()) {
            rebuildConfigView();
            return;
        }

        if (isGuiSettingsSelected()) {
            rebuildGuiSettingsView();
            return;
        }

        if (inspectingModule != null) {
            rebuildSettingsView();
            return;
        }

        Category cat = CATEGORIES[selectedCategoryIndex];
        List<UIModuleCard> cards = filteredCards.getOrDefault(cat, Collections.emptyList());
        for (UIModuleCard card : cards) {
            moduleScrollContainer.add(card);
        }
        moduleScrollContainer.resetScroll();
    }

    private void rebuildGuiSettingsView() {
        settingsScrollContainer.clear();
        for (kat.respect.b2.module.setting.Setting<?> s : ClickGuiSettings.getAllSettings()) {
            UIEntity ent = UISettingFactory.createForSetting(s);
            if (ent != null) {
                ent.fillWidth(true);
                ent.margin(3f);
                settingsScrollContainer.add(ent);
            }
        }
        settingsScrollContainer.resetScroll();
    }

    private void rebuildSettingsView() {
        settingsScrollContainer.clear();
        if (inspectingModule == null) return;

        List<UIEntity> settingEntities = UISettingFactory.createEntitiesForModule(inspectingModule);
        for (UIEntity ent : settingEntities) {
            settingsScrollContainer.add(ent);
        }
        settingsScrollContainer.resetScroll();
    }

    private void rebuildConfigView() {
        configScrollContainer.clear();
        List<String> configs = ConfigManager.getInstance().listConfigs();

        for (String cfgName : configs) {
            UIContainer card = UIContainer.row(8f);
            card.fillWidth(true);
            card.size(0, 38f);
            card.radius(6f);
            card.bg(0xFF181628);
            card.border(0x18FFFFFF, 1f);
            card.padding(6f, 12f);

            UIText title = new UIText(cfgName).size(10.5f).color(0xFFFFFFFF);
            title.fillWidth(true);
            card.add(title);

            UIButton loadBtn = new UIButton("Load").fontSize(9f).textColor(0xFFFFFFFF);
            loadBtn.size(46f, 22f);
            loadBtn.bg(0xFF2B2648);
            loadBtn.onClick(e -> {
                boolean ok = ConfigManager.getInstance().loadConfig(cfgName);
                if (ok) {
                    NotificationManager.push("Config", "Loaded '" + cfgName + "'", NotificationManager.Type.SUCCESS);
                    needsRebuild = true;
                } else {
                    NotificationManager.push("Config", "Failed to load '" + cfgName + "'", NotificationManager.Type.ERROR);
                }
            });
            card.add(loadBtn);

            UIButton saveBtn = new UIButton("Save").fontSize(9f).textColor(0xFFFFFFFF);
            saveBtn.size(46f, 22f);
            saveBtn.bg(0xFF222033);
            saveBtn.onClick(e -> {
                ConfigManager.getInstance().saveConfig(cfgName);
                NotificationManager.push("Config", "Saved to '" + cfgName + "'", NotificationManager.Type.INFO);
            });
            card.add(saveBtn);

            UIButton delBtn = new UIButton("Del").fontSize(9f).textColor(0xFFEF4444);
            delBtn.size(38f, 22f);
            delBtn.bg(0xFF261820);
            delBtn.onClick(e -> {
                ConfigManager.getInstance().deleteConfig(cfgName);
                NotificationManager.push("Config", "Deleted '" + cfgName + "'", NotificationManager.Type.WARNING);
                rebuildConfigView();
            });
            card.add(delBtn);

            configScrollContainer.add(card);
        }
    }

    private boolean isConfigSelected() {
        return selectedCategoryIndex == CONFIG_INDEX;
    }

    private boolean isGuiSettingsSelected() {
        return selectedCategoryIndex == GUI_SETTINGS_INDEX;
    }

    private void clampWindow(float screenW, float screenH) {
        width = Math.max(MIN_PANEL_W, Math.min(screenW - 16f, width));
        height = Math.max(MIN_PANEL_H, Math.min(screenH - 16f, height));

        if (x < 8f) x = 8f;
        if (y < ClickGuiScreen.PANELS_TOP) y = ClickGuiScreen.PANELS_TOP;
        if (x + width > screenW - 8f) x = Math.max(8f, screenW - width - 8f);
        if (y + height > screenH - 8f) y = Math.max(ClickGuiScreen.PANELS_TOP, screenH - height - 8f);
    }

    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                             int headerColor, int fontColor, int accentColor,
                             String[] hoveredDescriptionOut, float screenW, float screenH) {

        if (!initialized) {
            this.width = Math.min(670f, screenW - 30f);
            this.height = Math.min(430f, screenH - 50f);
            this.x = (screenW - width) * 0.5f;
            this.y = (screenH - height) * 0.5f;
            this.initialized = true;
            rebuildCards();
        }

        if (needsRebuild) {
            rebuildCards();
        }

        if (dragging) {
            x = mouseX - dragOffsetX;
            y = mouseY - dragOffsetY;
        }

        if (resizing) {
            float dw = mouseX - resizeStartMouseX;
            float dh = mouseY - resizeStartMouseY;
            width = Math.max(MIN_PANEL_W, resizeStartW + dw);
            height = Math.max(MIN_PANEL_H, resizeStartH + dh);
        }

        clampWindow(screenW, screenH);

        NvgUtil.drawShadow(vg, col, x, y, width, height, 12f, 0x80000000);

        GuiTheme theme = GuiTheme.current();
        float trans = Math.max(0.1f, Math.min(1.0f, ClickGuiSettings.transparency.getValueFloat()));
        int winBg = (Math.max(0x18, Math.round(0xF8 * trans)) << 24) | 0x110F1D;
        if (Renderer2D.isMobileActive() || ClickGuiSettings.mode.isMode("Glass") || ClickGuiSettings.background.isMode("Liquid Glass")) {
            int glassAlpha = Math.max(0x10, Math.min(0xFF, Math.round(0x75 * trans)));
            NvgUtil.liquidGlass(vg, x, y, width, height, 12f, (glassAlpha << 24) | 0x110F1D, 16.0f);
        } else {
            NvgUtil.setColor(col, winBg);
            NvgUtil.fillRounded(vg, col, x, y, width, height, 12f);
        }

        NvgUtil.setColor(col, 0x18FFFFFF);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, height + 1f, 12f, 1.0f);

        renderHeader(vg, col, paint, mouseX, mouseY, accentColor);

        renderSidebar(vg, col, paint, mouseX, mouseY, accentColor, hoveredDescriptionOut);

        renderContent(vg, col, paint, mouseX, mouseY, accentColor, hoveredDescriptionOut);

        renderSidebarTooltip(vg, col);

        renderResizeHandle(vg, col, mouseX, mouseY);
    }

    private void renderHeader(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int accentColor) {

        NvgUtil.setColor(col, 0x12FFFFFF);
        NvgUtil.drawLine(vg, col, x, y + HEADER_H, x + width, y + HEADER_H, 1.0f);

        float logoX = x + 14f;
        float logoY = y + 8f;
        float logoS = 22f;
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.fillRounded(vg, col, logoX, logoY, logoS, logoS, 5.5f);

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.drawText(vg, col, "R", logoX + logoS * 0.5f, logoY + 4.5f, 12f, NvgUtil.ALIGN_CENTER_TOP);

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.drawText(vg, col, "RESPECT", x + 44f, y + 13f, 11.5f, NvgUtil.ALIGN_LEFT_TOP);

        float closeX = x + width - 26f;
        float closeY = y + HEADER_H * 0.5f;
        boolean closeHover = mouseX >= closeX - 10f && mouseX <= closeX + 10f && mouseY >= closeY - 10f && mouseY <= closeY + 10f;
        float closeHoverP = anim("closeHover", closeHover ? 1.0f : 0.0f, 14.0f);

        if (closeHoverP > 0.01f) {
            NvgUtil.setColor(col, 0xFFEF4444, closeHoverP * 0.25f);
            NvgUtil.fillCircle(vg, col, closeX, closeY, 9f);
        }
        int closeCol = NvgUtil.lerpColor(0x80FFFFFF, 0xFFEF4444, closeHoverP);
        UIIcon.drawClose(vg, col, closeX, closeY, 9f, closeCol);

        float modeX = closeX - 26f;
        float modeY = closeY;
        boolean modeHover = mouseX >= modeX - 10f && mouseX <= modeX + 10f && mouseY >= modeY - 10f && mouseY <= modeY + 10f;
        float modeHoverP = anim("modeHover", modeHover ? 1.0f : 0.0f, 14.0f);

        if (modeHoverP > 0.01f) {
            NvgUtil.setColor(col, 0x20FFFFFF, modeHoverP);
            NvgUtil.fillCircle(vg, col, modeX, modeY, 9f);
        }
        int modeCol = NvgUtil.lerpColor(0x80FFFFFF, 0xFFFFFFFF, modeHoverP);
        UIIcon.drawInterface(vg, col, modeX, modeY, 11f, modeCol);

        float gearX = modeX - 26f;
        float gearY = closeY;
        boolean gearHover = mouseX >= gearX - 10f && mouseX <= gearX + 10f && mouseY >= gearY - 10f && mouseY <= gearY + 10f;
        float gearHoverP = anim("gearHover", (gearHover || isGuiSettingsSelected()) ? 1.0f : 0.0f, 14.0f);

        if (gearHoverP > 0.01f) {
            NvgUtil.setColor(col, 0x20FFFFFF, gearHoverP);
            NvgUtil.fillCircle(vg, col, gearX, gearY, 9f);
        }
        int gearCol = NvgUtil.lerpColor(0x80FFFFFF, 0xFFFFFFFF, gearHoverP);
        UIIcon.drawGear(vg, col, gearX, gearY, 11f, gearCol);
    }

    private void renderSidebar(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int accentColor, String[] hoveredDescOut) {
        float sidebarY = y + HEADER_H;
        float sidebarH = height - HEADER_H;

        NvgUtil.setColor(col, 0xF80B0A14);
        NvgUtil.fillRoundedVarying(vg, col, x, sidebarY, SIDEBAR_W, sidebarH, 0f, 0f, 0f, 12f);

        NvgUtil.setColor(col, 0x12FFFFFF);
        NvgUtil.drawLine(vg, col, x + SIDEBAR_W, sidebarY, x + SIDEBAR_W, y + height, 1.0f);

        int totalItems = CATEGORIES.length + 2;
        float iconSize = 34f;
        float gap = 6f;
        float startY = sidebarY + 12f;

        String hoveredTooltip = null;
        float tooltipY = 0f;

        for (int i = 0; i < totalItems; i++) {
            float itemX = x + (SIDEBAR_W - iconSize) * 0.5f;
            float itemY = startY + i * (iconSize + gap);
            boolean selected = (i == selectedCategoryIndex);
            boolean itemHover = mouseX >= itemX && mouseX <= itemX + iconSize && mouseY >= itemY && mouseY <= itemY + iconSize;

            String animKey = "catHover_" + i;
            float hoverP = anim(animKey, (itemHover || selected) ? 1.0f : 0.0f, 16.0f);

            if (selected) {
                NvgUtil.setColor(col, accentColor | 0xFF000000);
                NvgUtil.fillRounded(vg, col, itemX, itemY, iconSize, iconSize, 8.5f);

                NvgUtil.setColor(col, 0x40FFFFFF);
                NvgUtil.strokeRounded(vg, col, itemX - 0.5f, itemY - 0.5f, iconSize + 1f, itemY - 0.5f + iconSize + 1f, 8.5f, 1.0f);
            } else if (hoverP > 0.01f) {
                NvgUtil.setColor(col, 0x15FFFFFF, hoverP);
                NvgUtil.fillRounded(vg, col, itemX, itemY, iconSize, iconSize, 8.5f);
            }

            int iconCol = selected ? 0xFFFFFFFF : NvgUtil.lerpColor(0xFF7A798C, 0xFFFFFFFF, hoverP);
            float iconCx = itemX + iconSize * 0.5f;
            float iconCy = itemY + iconSize * 0.5f;
            float s = 14f;

            if (i < CATEGORIES.length) {
                Category cat = CATEGORIES[i];
                switch (cat) {
                    case COMBAT -> UIIcon.drawSword(vg, col, iconCx, iconCy, s, iconCol);
                    case MOVEMENT -> UIIcon.drawMovement(vg, col, iconCx, iconCy, s, iconCol);
                    case RENDER -> UIIcon.drawEye(vg, col, iconCx, iconCy, s, iconCol);
                    case WORLD -> UIIcon.drawCube(vg, col, iconCx, iconCy, s, iconCol);
                    case MISC -> UIIcon.drawSliders(vg, col, iconCx, iconCy, s, iconCol);
                    case INTERFACE -> UIIcon.drawInterface(vg, col, iconCx, iconCy, s, iconCol);
                }
            } else if (i == CONFIG_INDEX) {
                UIIcon.drawFolder(vg, col, iconCx, iconCy, s, iconCol);
            } else {
                UIIcon.drawGear(vg, col, iconCx, iconCy, s, iconCol);
            }

            if (itemHover) {
                hoveredTooltip = (i < CATEGORIES.length)
                        ? CATEGORIES[i].getDisplayName()
                        : ((i == CONFIG_INDEX) ? "Config" : "GUI Settings");
                tooltipY = itemY + iconSize * 0.5f;
            }
        }

        if (hoveredTooltip != null) {
            this.sidebarTipText = hoveredTooltip;
            this.sidebarTipY = tooltipY;
        } else if (this.sidebarTipText != null) {
            this.sidebarTipText = null;
        }
    }

    private void renderSidebarTooltip(long vg, NVGColor col) {
        String tipText = this.sidebarTipText;
        if (tipText == null) return;

        float tipTextW = NvgUtil.textWidth(vg, tipText, 9.5f);
        float tipW = tipTextW + 14f;
        float tipH = 20f;
        float tipX = x + SIDEBAR_W + 8f;
        float tipY = sidebarTipY - tipH * 0.5f;

        float sidebarBottom = y + height;
        if (tipY < y + HEADER_H) tipY = y + HEADER_H;
        if (tipY + tipH > sidebarBottom) tipY = sidebarBottom - tipH;

        if (tipX + tipW > x + width - 4f) tipX = x + width - tipW - 4f;

        NvgUtil.drawShadow(vg, col, tipX, tipY, tipW, tipH, 4f, 0x60000000);
        NvgUtil.setColor(col, 0xFA1E1C2C);
        NvgUtil.fillRounded(vg, col, tipX, tipY, tipW, tipH, 4f);
        NvgUtil.setColor(col, 0x20FFFFFF);
        NvgUtil.strokeRounded(vg, col, tipX - 0.5f, tipY - 0.5f, tipW + 1f, tipH + 1f, 4f, 1f);

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.drawText(vg, col, tipText, tipX + 7f, tipY + 4.5f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);
    }

    private void renderContent(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int accentColor, String[] hoveredDescOut) {
        float contentX = x + SIDEBAR_W + 16f;
        float contentY = y + HEADER_H + 14f;
        float contentW = width - SIDEBAR_W - 32f;
        float contentH = height - HEADER_H - 24f;

        searchInput.pos(contentX, contentY);
        searchInput.size(contentW, 32f);
        searchInput.render(vg, col, paint, mouseX, mouseY);

        float listTop = contentY + 32f + 14f;

        if (inspectingModule != null) {

            float backBtnW = 60f;
            float backBtnH = 20f;
            boolean backHover = mouseX >= contentX && mouseX <= contentX + backBtnW && mouseY >= listTop && mouseY <= listTop + backBtnH;
            int backCol = backHover ? 0xFFFFFFFF : 0x88FFFFFF;

            NvgUtil.setColor(col, backCol);
            NvgUtil.drawChevronRight(vg, col, contentX + 4f, listTop + 10f, -3f);
            NvgUtil.drawText(vg, col, "Back", contentX + 14f, listTop + 4f, 10f, NvgUtil.ALIGN_LEFT_TOP);

            NvgUtil.setColor(col, accentColor | 0xFF000000);
            NvgUtil.drawText(vg, col, inspectingModule.getName(), contentX + 68f, listTop + 3.5f, 12f, NvgUtil.ALIGN_LEFT_TOP);

            float settingsY = listTop + 26f;
            float settingsH = height - (settingsY - y) - 14f;
            settingsScrollContainer.bounds(contentX, settingsY, contentW, settingsH);
            settingsScrollContainer.layout();
            settingsScrollContainer.render(vg, col, paint, mouseX, mouseY);

        } else if (isGuiSettingsSelected()) {

            NvgUtil.setColor(col, 0xFFFFFFFF);
            NvgUtil.drawText(vg, col, "ClickGUI Settings", contentX, listTop + 2f, 12.5f, NvgUtil.ALIGN_LEFT_TOP);

            NvgUtil.setColor(col, 0x70FFFFFF);
            NvgUtil.drawText(vg, col, "Render Engine • Theme • Background • Layout", contentX + contentW - 6f, listTop + 4f, 9.0f, NvgUtil.ALIGN_RIGHT_TOP);

            float settingsY = listTop + 22f;
            float settingsH = height - (settingsY - y) - 14f;
            settingsScrollContainer.bounds(contentX, settingsY, contentW, settingsH);
            settingsScrollContainer.layout();
            settingsScrollContainer.render(vg, col, paint, mouseX, mouseY);

        } else if (isConfigSelected()) {

            NvgUtil.setColor(col, 0xFFFFFFFF);
            NvgUtil.drawText(vg, col, "Config Profiles", contentX, listTop + 2f, 12.5f, NvgUtil.ALIGN_LEFT_TOP);

            float cfgInputY = listTop + 20f;
            float btnW = 58f;
            newConfigInput.bounds(contentX, cfgInputY, contentW - btnW - 8f, 28f);
            newConfigInput.render(vg, col, paint, mouseX, mouseY);

            UIButton saveNewBtn = new UIButton("Create").fontSize(9.5f);
            saveNewBtn.bounds(contentX + contentW - btnW, cfgInputY, btnW, 28f);
            saveNewBtn.bg(accentColor | 0xFF000000);
            saveNewBtn.onClick(e -> {
                String name = newConfigInput.getText().trim();
                if (!name.isEmpty()) {
                    ConfigManager.getInstance().saveConfig(name);
                    NotificationManager.push("Config", "Created profile '" + name + "'", NotificationManager.Type.SUCCESS);
                    newConfigInput.setText("");
                    rebuildConfigView();
                }
            });
            saveNewBtn.render(vg, col, paint, mouseX, mouseY);

            float cfgListY = cfgInputY + 36f;
            float cfgListH = height - (cfgListY - y) - 14f;
            configScrollContainer.bounds(contentX, cfgListY, contentW, cfgListH);
            configScrollContainer.layout();
            configScrollContainer.render(vg, col, paint, mouseX, mouseY);

        } else {

            Category cat = CATEGORIES[selectedCategoryIndex];
            List<UIModuleCard> cards = filteredCards.getOrDefault(cat, Collections.emptyList());

            int enabledCount = 0;
            for (UIModuleCard c : cards) {
                if (c.getModule().isEnabled()) enabledCount++;
            }

            NvgUtil.setColor(col, 0xFFFFFFFF);
            NvgUtil.drawText(vg, col, cat.getDisplayName(), contentX, listTop + 2f, 12.5f, NvgUtil.ALIGN_LEFT_TOP);

            String counterText = cards.size() + " modules • " + enabledCount + " active";
            NvgUtil.setColor(col, 0x70FFFFFF);
            NvgUtil.drawText(vg, col, counterText, contentX + contentW - 6f, listTop + 4f, 9.0f, NvgUtil.ALIGN_RIGHT_TOP);

            float gridY = listTop + 22f;
            float gridH = height - (gridY - y) - 14f;
            moduleScrollContainer.bounds(contentX, gridY, contentW, gridH);
            moduleScrollContainer.layout();
            moduleScrollContainer.render(vg, col, paint, mouseX, mouseY);
        }
    }

    private static final float RESIZE_HIT = 16f;

    private boolean isInResizeGrip(float mx, float my) {
        return mx >= x + width - RESIZE_HIT && mx <= x + width && my >= y + height - RESIZE_HIT && my <= y + height;
    }

    private void renderResizeHandle(long vg, NVGColor col, float mouseX, float mouseY) {
        boolean gripHover = isInResizeGrip(mouseX, mouseY) || resizing;

        float hl = RESIZE_HIT;
        if (gripHover) {
            NvgUtil.setColor(col, 0x14FFFFFF);
            NvgUtil.fillRounded(vg, col, x + width - hl, y + height - hl, hl, hl, 4f);
            NvgUtil.setColor(col, 0x24FFFFFF);
            NvgUtil.strokeRounded(vg, col, x + width - hl - 0.5f, y + height - hl - 0.5f, hl + 1f, hl + 1f, 4f, 1f);
        }

        int dotCol = gripHover ? 0xE8FFFFFF : 0x50FFFFFF;
        NvgUtil.setColor(col, dotCol);

        float dotR = gripHover ? 1.6f : 1.2f;
        float ox = x + width - 12f;
        float oy = y + height - 12f;
        NvgUtil.fillCircle(vg, col, ox + 6f, oy + 6f, dotR);
        NvgUtil.fillCircle(vg, col, ox + 2f, oy + 6f, dotR);
        NvgUtil.fillCircle(vg, col, ox + 6f, oy + 2f, dotR);
    }

    public int getX() {
        return (int) x;
    }

    public int getY() {
        return (int) y;
    }

    public void setPosition(int x, int y) {
        this.x = x;
        this.y = y;
        this.initialized = true;
    }

    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return mouseClicked(event);
    }

    public boolean mouseClicked(MouseButtonEvent event) {
        float mx = (float) event.x();
        float my = (float) event.y();
        int btn = event.buttonInfo().button();

        if (isInResizeGrip(mx, my) && btn == 0) {
            resizing = true;
            resizeStartW = width;
            resizeStartH = height;
            resizeStartMouseX = mx;
            resizeStartMouseY = my;
            return true;
        }

        if (my >= y && my <= y + HEADER_H && mx >= x && mx <= x + width) {
            float closeX = x + width - 26f;
            float closeY = y + HEADER_H * 0.5f;
            if (mx >= closeX - 10f && mx <= closeX + 10f && my >= closeY - 10f && my <= closeY + 10f && btn == 0) {
                Minecraft.getInstance().setScreen(null);
                return true;
            }

            float modeX = closeX - 26f;
            float modeY = closeY;
            if (mx >= modeX - 10f && mx <= modeX + 10f && my >= modeY - 10f && my <= modeY + 10f && btn == 0) {
                ClickGuiSettings.mode.setValue("Windows");
                return true;
            }

            float gearX = modeX - 26f;
            float gearY = closeY;
            if (mx >= gearX - 10f && mx <= gearX + 10f && my >= gearY - 10f && my <= gearY + 10f && btn == 0) {
                selectedCategoryIndex = GUI_SETTINGS_INDEX;
                inspectingModule = null;
                rebuildActiveView();
                return true;
            }

            if (btn == 0) {
                dragging = true;
                dragOffsetX = mx - x;
                dragOffsetY = my - y;
                return true;
            }
        }

        float sidebarY = y + HEADER_H;
        if (mx >= x && mx <= x + SIDEBAR_W && my >= sidebarY && my <= y + height && btn == 0) {
            int totalItems = CATEGORIES.length + 2;
            float iconSize = 34f;
            float gap = 6f;
            float startY = sidebarY + 12f;

            for (int i = 0; i < totalItems; i++) {
                float itemX = x + (SIDEBAR_W - iconSize) * 0.5f;
                float itemY = startY + i * (iconSize + gap);
                if (mx >= itemX && mx <= itemX + iconSize && my >= itemY && my <= itemY + iconSize) {
                    selectedCategoryIndex = i;
                    inspectingModule = null;
                    rebuildActiveView();
                    return true;
                }
            }
            return true;
        }

        if (searchInput.mouseClicked(event)) {
            return true;
        }

        if (inspectingModule != null) {
            float contentX = x + SIDEBAR_W + 16f;
            float listTop = y + HEADER_H + 14f + 32f + 14f;
            if (mx >= contentX && mx <= contentX + 60f && my >= listTop && my <= listTop + 20f && btn == 0) {
                inspectingModule = null;
                rebuildActiveView();
                return true;
            }

            if (settingsScrollContainer.mouseClicked(event)) {
                return true;
            }
        } else if (isGuiSettingsSelected()) {
            if (settingsScrollContainer.mouseClicked(event)) return true;
        } else if (isConfigSelected()) {
            if (newConfigInput.mouseClicked(event)) return true;
            if (configScrollContainer.mouseClicked(event)) return true;
        } else {

            if (moduleScrollContainer.mouseClicked(event)) {
                return true;
            }
        }

        return mx >= x && mx <= x + width && my >= y && my <= y + height;
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        resizing = false;

        searchInput.mouseReleased(event);
        if (inspectingModule != null || isGuiSettingsSelected()) {
            settingsScrollContainer.mouseReleased(event);
        } else if (isConfigSelected()) {
            newConfigInput.mouseReleased(event);
            configScrollContainer.mouseReleased(event);
        } else {
            moduleScrollContainer.mouseReleased(event);
        }
        return false;
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (inspectingModule != null || isGuiSettingsSelected()) {
            return settingsScrollContainer.mouseDragged(event, dragX, dragY);
        } else if (isConfigSelected()) {
            return configScrollContainer.mouseDragged(event, dragX, dragY);
        } else {
            return moduleScrollContainer.mouseDragged(event, dragX, dragY);
        }
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double amount, double speed) {
        return mouseScrolled(mouseX, mouseY, amount);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (inspectingModule != null || isGuiSettingsSelected()) {
            return settingsScrollContainer.mouseScrolled(mouseX, mouseY, amount);
        } else if (isConfigSelected()) {
            return configScrollContainer.mouseScrolled(mouseX, mouseY, amount);
        } else {
            return moduleScrollContainer.mouseScrolled(mouseX, mouseY, amount);
        }
    }

    public boolean keyPressed(KeyEvent event) {
        if (searchInput.keyPressed(event)) return true;
        if (isConfigSelected() && newConfigInput.keyPressed(event)) return true;
        if ((inspectingModule != null || isGuiSettingsSelected()) && settingsScrollContainer.keyPressed(event)) return true;
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        if (searchInput.charTyped(event)) return true;
        if (isConfigSelected() && newConfigInput.charTyped(event)) return true;
        if ((inspectingModule != null || isGuiSettingsSelected()) && settingsScrollContainer.charTyped(event)) return true;
        return false;
    }
}
