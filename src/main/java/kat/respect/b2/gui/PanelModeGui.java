package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.gui.entity.UIButton;
import kat.respect.b2.gui.entity.UIContainer;
import kat.respect.b2.gui.entity.UIEntity;
import kat.respect.b2.gui.entity.UIIcon;
import kat.respect.b2.gui.entity.UIModuleRow;
import kat.respect.b2.gui.entity.UIScrollContainer;
import kat.respect.b2.gui.entity.UIText;
import kat.respect.b2.gui.entity.UITextInput;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.render.Renderer2D;
import kat.respect.b2.util.NotificationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PanelModeGui {

    private static final float SIDEBAR_W = 140f;
    private static final float HEADER_H = 40f;
    private static final float MIN_W = 620f;
    private static final float MIN_H = 360f;
    private static final float DEFAULT_W = 720f;
    private static final float DEFAULT_H = 460f;

    private static final float ITEM_H = 28f;
    private static final float ITEM_GAP = 3f;
    private static final float ITEM_TOP = 30f;
    private static final float SECTION_GAP = 14f;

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
    private static final int ITEM_COUNT = CATEGORIES.length + 2;

    private float x = 100f;
    private float y = 60f;
    private float width = DEFAULT_W;
    private float height = DEFAULT_H;
    private boolean initialized = false;

    private boolean dragging = false;
    private float dragOffsetX = 0f;
    private float dragOffsetY = 0f;
    private boolean resizing = false;
    private float resizeStartW = 0f;
    private float resizeStartH = 0f;
    private float resizeStartMouseX = 0f;
    private float resizeStartMouseY = 0f;

    private int selectedIndex = 0;

    private final UITextInput searchInput;
    private final UITextInput newConfigInput;
    private final UIButton createConfigButton = new UIButton("Create").fontSize(9.5f);

    private final UIScrollContainer moduleScroll = new UIScrollContainer();
    private final UIScrollContainer settingsScroll = new UIScrollContainer();
    private final UIScrollContainer configScroll = new UIScrollContainer();

    private final Map<Category, List<UIModuleRow>> rowsByCategory = new EnumMap<>(Category.class);
    private final Map<Category, List<UIModuleRow>> filteredRows = new EnumMap<>(Category.class);
    private boolean needsRebuild = true;

    private UIModuleRow expandedRow;
    private final Map<String, Float> animMap = new HashMap<>();

    public PanelModeGui() {
        this.searchInput = new UITextInput("Search modules...").searchIcon(true);
        this.searchInput.onChange(this::onSearchQueryChanged);

        this.moduleScroll.layout(UIEntity.LayoutMode.COLUMN);
        this.moduleScroll.gap(0f, 4f);
        this.moduleScroll.padding(2f, 0f, 8f, 0f);

        this.settingsScroll.layout(UIEntity.LayoutMode.COLUMN);
        this.settingsScroll.gap(0f, 4f);
        this.settingsScroll.padding(2f, 0f, 8f, 0f);

        this.configScroll.layout(UIEntity.LayoutMode.COLUMN);
        this.configScroll.gap(0f, 6f);
        this.configScroll.padding(2f, 0f, 8f, 0f);

        this.newConfigInput = new UITextInput("New config name...");
        this.createConfigButton.onClick(e -> {
            String name = newConfigInput.getText().trim();
            if (!name.isEmpty()) {
                ConfigManager.getInstance().saveConfig(name);
                NotificationManager.push("Config", "Created profile '" + name + "'", NotificationManager.Type.SUCCESS);
                newConfigInput.setText("");
                rebuildConfigView();
            }
        });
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
        this.selectedIndex = 0;
        this.expandedRow = null;
        this.moduleScroll.resetScroll();
        this.settingsScroll.resetScroll();
        this.configScroll.resetScroll();
    }

    public void openGuiSettings() {
        this.selectedIndex = GUI_SETTINGS_INDEX;
        rebuildActiveView();
    }

    public void applySearchFilter(String query) {
        searchInput.setText(query);
        onSearchQueryChanged(query);
    }

    private void onSearchQueryChanged(String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        for (Category cat : CATEGORIES) {
            List<UIModuleRow> all = rowsByCategory.getOrDefault(cat, Collections.emptyList());
            List<UIModuleRow> matching = new ArrayList<>();
            for (UIModuleRow row : all) {
                Module module = row.getModule();
                if (q.isEmpty()
                        || module.getName().toLowerCase().contains(q)
                        || module.getDescription().toLowerCase().contains(q)) {
                    matching.add(row);
                }
            }
            filteredRows.put(cat, matching);
        }
        if (selectedIndex < CATEGORIES.length) {
            rebuildActiveView();
        }
    }

    private void rebuildRows() {
        rowsByCategory.clear();
        filteredRows.clear();
        expandedRow = null;

        for (Category cat : CATEGORIES) {
            List<UIModuleRow> rows = new ArrayList<>();
            for (Module module : ModuleManager.INSTANCE.getByCategory(cat)) {
                UIModuleRow row = new UIModuleRow(module);
                row.fillWidth(true);
                row.onExpand(expanded -> handleRowExpanded(row, expanded));
                rows.add(row);
            }
            rowsByCategory.put(cat, rows);
            filteredRows.put(cat, new ArrayList<>(rows));
        }

        needsRebuild = false;
        rebuildActiveView();
    }

    private void handleRowExpanded(UIModuleRow row, boolean expanded) {
        if (!expanded) {
            if (expandedRow == row) expandedRow = null;
            return;
        }
        if (expandedRow != null && expandedRow != row) {
            expandedRow.setExpanded(false);
        }
        expandedRow = row;
    }

    private void rebuildActiveView() {
        moduleScroll.clear();

        if (isConfigSelected()) {
            rebuildConfigView();
            return;
        }
        if (isGuiSettingsSelected()) {
            rebuildGuiSettingsView();
            return;
        }

        Category cat = CATEGORIES[selectedIndex];
        for (UIModuleRow row : filteredRows.getOrDefault(cat, Collections.emptyList())) {
            moduleScroll.add(row);
        }
        moduleScroll.resetScroll();
    }

    private void rebuildGuiSettingsView() {
        settingsScroll.clear();
        for (kat.respect.b2.module.setting.Setting<?> setting : ClickGuiSettings.getAllSettings()) {
            UIEntity entity = kat.respect.b2.gui.entity.UISettingFactory.createForSetting(setting);
            if (entity != null) {
                entity.fillWidth(true);
                entity.margin(2f);
                settingsScroll.add(entity);
            }
        }
        settingsScroll.resetScroll();
    }

    private void rebuildConfigView() {
        configScroll.clear();
        List<String> configs = ConfigManager.getInstance().listConfigs();

        for (String cfgName : configs) {
            UIContainer card = UIContainer.row(8f);
            card.fillWidth(true);
            card.size(0f, 38f);
            card.radius(7f);
            card.bg(0xFF171524);
            card.border(0x14FFFFFF, 1f);
            card.padding(6f, 12f);

            UIText title = new UIText(cfgName).size(10.5f).color(0xFFFFFFFF);
            title.fillWidth(true);
            card.add(title);

            UIButton loadBtn = new UIButton("Load").fontSize(9f).textColor(0xFFFFFFFF);
            loadBtn.size(46f, 24f);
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
            saveBtn.size(46f, 24f);
            saveBtn.bg(0xFF222033);
            saveBtn.onClick(e -> {
                ConfigManager.getInstance().saveConfig(cfgName);
                NotificationManager.push("Config", "Saved to '" + cfgName + "'", NotificationManager.Type.INFO);
            });
            card.add(saveBtn);

            UIButton delBtn = new UIButton("Del").fontSize(9f).textColor(0xFFEF4444);
            delBtn.size(38f, 24f);
            delBtn.bg(0xFF261820);
            delBtn.onClick(e -> {
                ConfigManager.getInstance().deleteConfig(cfgName);
                NotificationManager.push("Config", "Deleted '" + cfgName + "'", NotificationManager.Type.WARNING);
                rebuildConfigView();
            });
            card.add(delBtn);

            configScroll.add(card);
        }
    }

    private boolean isConfigSelected() {
        return selectedIndex == CONFIG_INDEX;
    }

    private boolean isGuiSettingsSelected() {
        return selectedIndex == GUI_SETTINGS_INDEX;
    }

    private void clampWindow(float screenW, float screenH) {
        width = Math.max(MIN_W, Math.min(screenW - 16f, width));
        height = Math.max(MIN_H, Math.min(screenH - 16f, height));

        if (x < 8f) x = 8f;
        if (y < ClickGuiScreen.PANELS_TOP) y = ClickGuiScreen.PANELS_TOP;
        if (x + width > screenW - 8f) x = Math.max(8f, screenW - width - 8f);
        if (y + height > screenH - 8f) y = Math.max(ClickGuiScreen.PANELS_TOP, screenH - height - 8f);
    }

    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                             int headerColor, int fontColor, int accentColor,
                             String[] hoveredDescriptionOut, float screenW, float screenH) {

        if (!initialized) {
            this.width = Math.min(DEFAULT_W, screenW - 30f);
            this.height = Math.min(DEFAULT_H, screenH - 60f);
            this.x = (screenW - width) * 0.5f;
            this.y = (screenH - height) * 0.5f;
            this.initialized = true;
            rebuildRows();
        }

        if (needsRebuild) {
            rebuildRows();
        }

        if (dragging) {
            x = mouseX - dragOffsetX;
            y = mouseY - dragOffsetY;
        }

        if (resizing) {
            width = Math.max(MIN_W, resizeStartW + (mouseX - resizeStartMouseX));
            height = Math.max(MIN_H, resizeStartH + (mouseY - resizeStartMouseY));
        }

        clampWindow(screenW, screenH);

        float winR = GuiTheme.radius() > 0f ? 12f : 0f;

        NvgUtil.drawShadow(vg, col, x, y, width, height, 12f, 0x80000000);

        float trans = Math.max(0.1f, Math.min(1.0f, ClickGuiSettings.transparency.getValueFloat()));
        int winBg = (Math.max(0x18, Math.round(0xF8 * trans)) << 24) | 0x110F1D;
        if (Renderer2D.isMobileActive() || ClickGuiSettings.background.isMode("Liquid Glass")) {
            int glassAlpha = Math.max(0x10, Math.min(0xFF, Math.round(0x75 * trans)));
            NvgUtil.liquidGlass(vg, x, y, width, height, winR, (glassAlpha << 24) | 0x110F1D, 16.0f);
        } else {
            NvgUtil.setColor(col, winBg);
            NvgUtil.fillRounded(vg, col, x, y, width, height, winR);
        }

        NvgUtil.setColor(col, 0x18FFFFFF);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, height + 1f, winR, 1f);

        renderHeader(vg, col, mouseX, mouseY, accentColor, winR);
        renderSidebar(vg, col, mouseX, mouseY, accentColor);
        renderContent(vg, col, paint, mouseX, mouseY, accentColor, screenW, screenH);
        renderResizeHandle(vg, col, mouseX, mouseY);
    }

    private void renderHeader(long vg, NVGColor col, float mouseX, float mouseY, int accentColor, float winR) {
        NvgUtil.setColor(col, 0x12FFFFFF);
        NvgUtil.drawLine(vg, col, x, y + HEADER_H, x + width, y + HEADER_H, 1f);

        float logoX = x + 14f;
        float logoY = y + 9f;
        float logoS = 22f;
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.fillRounded(vg, col, logoX, logoY, logoS, logoS, 5.5f);

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.drawText(vg, col, "R", logoX + logoS * 0.5f, logoY + 4.5f, 12f, NvgUtil.ALIGN_CENTER_TOP);

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.drawText(vg, col, "RESPECT", x + 44f, y + 14f, 11.5f, NvgUtil.ALIGN_LEFT_TOP);

        float closeX = x + width - 26f;
        float closeY = y + HEADER_H * 0.5f;
        boolean closeHover = mouseX >= closeX - 10f && mouseX <= closeX + 10f
                && mouseY >= closeY - 10f && mouseY <= closeY + 10f;
        float closeHoverP = anim("closeHover", closeHover ? 1f : 0f, 14f);

        if (closeHoverP > 0.01f) {
            NvgUtil.setColor(col, 0xFFEF4444, closeHoverP * 0.25f);
            NvgUtil.fillCircle(vg, col, closeX, closeY, 9f);
        }
        NvgUtil.setColor(col, NvgUtil.lerpColor(0x80FFFFFF, 0xFFEF4444, closeHoverP));
        UIIcon.drawClose(vg, col, closeX, closeY, 9f, NvgUtil.toArgb(col));

        float modeX = closeX - 26f;
        boolean modeHover = mouseX >= modeX - 10f && mouseX <= modeX + 10f
                && mouseY >= closeY - 10f && mouseY <= closeY + 10f;
        float modeHoverP = anim("modeHover", modeHover ? 1f : 0f, 14f);

        if (modeHoverP > 0.01f) {
            NvgUtil.setColor(col, 0x20FFFFFF, modeHoverP);
            NvgUtil.fillCircle(vg, col, modeX, closeY, 9f);
        }
        NvgUtil.setColor(col, NvgUtil.lerpColor(0x80FFFFFF, 0xFFFFFFFF, modeHoverP));
        UIIcon.drawInterface(vg, col, modeX, closeY, 11f, NvgUtil.toArgb(col));

        float gearX = modeX - 26f;
        boolean gearHover = mouseX >= gearX - 10f && mouseX <= gearX + 10f
                && mouseY >= closeY - 10f && mouseY <= closeY + 10f;
        float gearHoverP = anim("gearHover", (gearHover || isGuiSettingsSelected()) ? 1f : 0f, 14f);

        if (gearHoverP > 0.01f) {
            NvgUtil.setColor(col, 0x20FFFFFF, gearHoverP);
            NvgUtil.fillCircle(vg, col, gearX, closeY, 9f);
        }
        NvgUtil.setColor(col, NvgUtil.lerpColor(0x80FFFFFF, 0xFFFFFFFF, gearHoverP));
        UIIcon.drawGear(vg, col, gearX, closeY, 11f, NvgUtil.toArgb(col));
    }

    private float sidebarItemY(int index) {
        float base = y + HEADER_H + ITEM_TOP;
        float offset = index * (ITEM_H + ITEM_GAP);
        if (index >= CONFIG_INDEX) offset += SECTION_GAP;
        return base + offset;
    }

    private void renderSidebar(long vg, NVGColor col, float mouseX, float mouseY, int accentColor) {
        float sidebarY = y + HEADER_H;
        float sidebarH = height - HEADER_H;
        float bottomR = GuiTheme.radius() > 0f ? 12f : 0f;

        NvgUtil.setColor(col, 0xF20B0A13);
        NvgUtil.fillRoundedVarying(vg, col, x, sidebarY, SIDEBAR_W, sidebarH, 0f, 0f, 0f, bottomR);

        NvgUtil.setColor(col, 0x12FFFFFF);
        NvgUtil.drawLine(vg, col, x + SIDEBAR_W, sidebarY, x + SIDEBAR_W, y + height, 1f);

        NvgUtil.setColor(col, 0x45FFFFFF);
        NvgUtil.drawText(vg, col, "MENU", x + 16f, sidebarY + 12f, 8f, NvgUtil.ALIGN_LEFT_TOP);

        float dividerY = sidebarItemY(CONFIG_INDEX) - SECTION_GAP * 0.5f - ITEM_GAP;
        NvgUtil.setColor(col, 0x12FFFFFF);
        NvgUtil.drawLine(vg, col, x + 14f, dividerY, x + SIDEBAR_W - 14f, dividerY, 1f);

        for (int i = 0; i < ITEM_COUNT; i++) {
            float itemX = x + 8f;
            float itemW = SIDEBAR_W - 16f;
            float itemY = sidebarItemY(i);

            boolean selected = i == selectedIndex;
            boolean itemHover = mouseX >= itemX && mouseX <= itemX + itemW
                    && mouseY >= itemY && mouseY <= itemY + ITEM_H;
            float hoverP = anim("itemHover_" + i, (itemHover || selected) ? 1f : 0f, 16f);

            if (selected) {
                NvgUtil.setColor(col, accentColor | 0xFF000000, 0.95f);
                NvgUtil.fillRounded(vg, col, itemX, itemY, itemW, ITEM_H, 6f);
            } else if (hoverP > 0.01f) {
                NvgUtil.setColor(col, 0x16FFFFFF, hoverP);
                NvgUtil.fillRounded(vg, col, itemX, itemY, itemW, ITEM_H, 6f);
            }

            int iconCol = selected ? 0xFFFFFFFF : NvgUtil.lerpColor(0xFF7A798C, 0xFFFFFFFF, hoverP);
            float iconCx = itemX + 16f;
            float iconCy = itemY + ITEM_H * 0.5f;
            float iconSize = 13f;

            if (i < CATEGORIES.length) {
                drawCategoryIcon(vg, col, CATEGORIES[i], iconCx, iconCy, iconSize, iconCol);
            } else if (i == CONFIG_INDEX) {
                UIIcon.drawFolder(vg, col, iconCx, iconCy, iconSize, iconCol);
            } else {
                UIIcon.drawGear(vg, col, iconCx, iconCy, iconSize, iconCol);
            }

            int labelCol = selected ? 0xFFFFFFFF : NvgUtil.lerpColor(0xFF9C9AAF, 0xFFFFFFFF, hoverP);
            String label = i < CATEGORIES.length
                    ? CATEGORIES[i].getDisplayName()
                    : (i == CONFIG_INDEX ? "Configs" : "GUI Settings");

            NvgUtil.setColor(col, labelCol);
            NvgUtil.drawText(vg, col, label, itemX + 30f, itemY + ITEM_H * 0.5f - 5f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);

            if (i < CATEGORIES.length && ClickGuiSettings.showCounters.getValue()) {
                List<UIModuleRow> rows = filteredRows.getOrDefault(CATEGORIES[i], Collections.emptyList());
                int active = 0;
                for (UIModuleRow row : rows) {
                    if (row.getModule().isEnabled()) active++;
                }
                String counter = active + "/" + rows.size();
                int counterCol = selected ? 0xCCFFFFFF : 0x50FFFFFF;
                NvgUtil.setColor(col, counterCol);
                NvgUtil.drawText(vg, col, counter, itemX + itemW - 10f, itemY + ITEM_H * 0.5f - 4f, 8.5f, NvgUtil.ALIGN_RIGHT_TOP);
            }
        }
    }

    private void drawCategoryIcon(long vg, NVGColor col, Category category, float cx, float cy, float size, int argb) {
        switch (category) {
            case COMBAT -> UIIcon.drawSword(vg, col, cx, cy, size, argb);
            case MOVEMENT -> UIIcon.drawMovement(vg, col, cx, cy, size, argb);
            case RENDER -> UIIcon.drawEye(vg, col, cx, cy, size, argb);
            case WORLD -> UIIcon.drawCube(vg, col, cx, cy, size, argb);
            case MISC -> UIIcon.drawSliders(vg, col, cx, cy, size, argb);
            case INTERFACE -> UIIcon.drawInterface(vg, col, cx, cy, size, argb);
            default -> UIIcon.drawInfo(vg, col, cx, cy, size, argb);
        }
    }

    private void renderContent(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY,
                               int accentColor, float screenW, float screenH) {
        float contentX = x + SIDEBAR_W + 16f;
        float contentY = y + HEADER_H + 12f;
        float contentW = width - SIDEBAR_W - 32f;
        float listTop = contentY + 42f;

        searchInput.bounds(contentX, contentY, contentW, 30f);
        searchInput.render(vg, col, paint, mouseX, mouseY);

        if (isGuiSettingsSelected()) {
            NvgUtil.setColor(col, 0xFFFFFFFF);
            NvgUtil.drawText(vg, col, "ClickGUI Settings", contentX, listTop, 12.5f, NvgUtil.ALIGN_LEFT_TOP);
            NvgUtil.setColor(col, 0x70FFFFFF);
            NvgUtil.drawText(vg, col, "Layout • Theme • Background", contentX + contentW - 4f, listTop + 2f, 9f, NvgUtil.ALIGN_RIGHT_TOP);

            float settingsY = listTop + 20f;
            float settingsH = height - (settingsY - y) - 14f;
            settingsScroll.bounds(contentX, settingsY, contentW, settingsH);
            settingsScroll.layout();
            settingsScroll.render(vg, col, paint, mouseX, mouseY);
            return;
        }

        if (isConfigSelected()) {
            NvgUtil.setColor(col, 0xFFFFFFFF);
            NvgUtil.drawText(vg, col, "Config Profiles", contentX, listTop, 12.5f, NvgUtil.ALIGN_LEFT_TOP);

            float inputY = listTop + 20f;
            float btnW = 62f;
            newConfigInput.bounds(contentX, inputY, contentW - btnW - 8f, 30f);
            newConfigInput.render(vg, col, paint, mouseX, mouseY);

            UIButton createBtn = createConfigButton;
            createBtn.bounds(contentX + contentW - btnW, inputY, btnW, 30f);
            createBtn.bg(accentColor | 0xFF000000);
            createBtn.render(vg, col, paint, mouseX, mouseY);

            float listY = inputY + 38f;
            float listH = height - (listY - y) - 14f;
            configScroll.bounds(contentX, listY, contentW, listH);
            configScroll.layout();
            configScroll.render(vg, col, paint, mouseX, mouseY);

            if (configScroll.getChildren().isEmpty()) {
                NvgUtil.setColor(col, 0x60FFFFFF);
                NvgUtil.drawText(vg, col, "No configs saved yet", contentX + contentW * 0.5f, listY + 20f, 9.5f, NvgUtil.ALIGN_CENTER_TOP);
            }
            return;
        }

        Category cat = CATEGORIES[selectedIndex];
        List<UIModuleRow> rows = filteredRows.getOrDefault(cat, Collections.emptyList());

        int active = 0;
        for (UIModuleRow row : rows) {
            if (row.getModule().isEnabled()) active++;
        }

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.drawText(vg, col, cat.getDisplayName(), contentX, listTop, 12.5f, NvgUtil.ALIGN_LEFT_TOP);

        if (ClickGuiSettings.showCounters.getValue()) {
            NvgUtil.setColor(col, 0x70FFFFFF);
            NvgUtil.drawText(vg, col, rows.size() + " modules • " + active + " active",
                    contentX + contentW - 4f, listTop + 2f, 9f, NvgUtil.ALIGN_RIGHT_TOP);
        }

        float gridY = listTop + 20f;
        float gridH = height - (gridY - y) - 14f;
        moduleScroll.bounds(contentX, gridY, contentW, gridH);
        moduleScroll.layout();
        moduleScroll.render(vg, col, paint, mouseX, mouseY);

        if (rows.isEmpty()) {
            NvgUtil.setColor(col, 0x60FFFFFF);
            NvgUtil.drawText(vg, col, "No modules found", contentX + contentW * 0.5f, gridY + 24f, 9.5f, NvgUtil.ALIGN_CENTER_TOP);
        }
    }

    private static final float RESIZE_HIT = 16f;

    private boolean isInResizeGrip(float mx, float my) {
        return mx >= x + width - RESIZE_HIT && mx <= x + width
                && my >= y + height - RESIZE_HIT && my <= y + height;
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

        NvgUtil.setColor(col, gripHover ? 0xE8FFFFFF : 0x50FFFFFF);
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

            if (btn == 0 && mx >= closeX - 10f && mx <= closeX + 10f && my >= closeY - 10f && my <= closeY + 10f) {
                Minecraft.getInstance().setScreen(null);
                return true;
            }

            float modeX = closeX - 26f;
            if (btn == 0 && mx >= modeX - 10f && mx <= modeX + 10f && my >= closeY - 10f && my <= closeY + 10f) {
                ClickGuiSettings.mode.setValue("Windows");
                return true;
            }

            float gearX = modeX - 26f;
            if (btn == 0 && mx >= gearX - 10f && mx <= gearX + 10f && my >= closeY - 10f && my <= closeY + 10f) {
                selectedIndex = GUI_SETTINGS_INDEX;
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
        if (btn == 0 && mx >= x && mx <= x + SIDEBAR_W && my >= sidebarY && my <= y + height) {
            for (int i = 0; i < ITEM_COUNT; i++) {
                float itemX = x + 8f;
                float itemW = SIDEBAR_W - 16f;
                float itemY = sidebarItemY(i);
                if (mx >= itemX && mx <= itemX + itemW && my >= itemY && my <= itemY + ITEM_H) {
                    selectedIndex = i;
                    rebuildActiveView();
                    return true;
                }
            }
            return true;
        }

        if (searchInput.mouseClicked(event)) {
            return true;
        }

        if (isGuiSettingsSelected()) {
            if (settingsScroll.mouseClicked(event)) return true;
        } else if (isConfigSelected()) {
            if (createConfigButton.mouseClicked(event)) return true;
            if (newConfigInput.mouseClicked(event)) return true;
            if (configScroll.mouseClicked(event)) return true;
        } else {
            if (moduleScroll.mouseClicked(event)) return true;
        }

        return mx >= x && mx <= x + width && my >= y && my <= y + height;
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        resizing = false;

        searchInput.mouseReleased(event);
        if (isGuiSettingsSelected()) {
            settingsScroll.mouseReleased(event);
        } else if (isConfigSelected()) {
            createConfigButton.mouseReleased(event);
            newConfigInput.mouseReleased(event);
            configScroll.mouseReleased(event);
        } else {
            moduleScroll.mouseReleased(event);
        }
        return false;
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (resizing || dragging) return true;

        if (isGuiSettingsSelected()) {
            return settingsScroll.mouseDragged(event, dragX, dragY);
        } else if (isConfigSelected()) {
            return configScroll.mouseDragged(event, dragX, dragY);
        }
        return moduleScroll.mouseDragged(event, dragX, dragY);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double amount, double speed) {
        return mouseScrolled(mouseX, mouseY, amount);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (isGuiSettingsSelected()) {
            return settingsScroll.mouseScrolled(mouseX, mouseY, amount);
        } else if (isConfigSelected()) {
            return configScroll.mouseScrolled(mouseX, mouseY, amount);
        }
        return moduleScroll.mouseScrolled(mouseX, mouseY, amount);
    }

    public boolean keyPressed(KeyEvent event) {
        if (searchInput.keyPressed(event)) return true;
        if (isConfigSelected() && newConfigInput.keyPressed(event)) return true;
        if (isGuiSettingsSelected() && settingsScroll.keyPressed(event)) return true;
        if (!isConfigSelected() && !isGuiSettingsSelected() && moduleScroll.keyPressed(event)) return true;
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        if (searchInput.charTyped(event)) return true;
        if (isConfigSelected() && newConfigInput.charTyped(event)) return true;
        if (isGuiSettingsSelected() && settingsScroll.charTyped(event)) return true;
        if (!isConfigSelected() && !isGuiSettingsSelected() && moduleScroll.charTyped(event)) return true;
        return false;
    }
}
