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

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PanelModeGui {

    private static final float SIDEBAR_W = 156f;
    private static final float HEADER_H = 42f;
    private static final float MIN_W = 640f;
    private static final float MIN_H = 380f;
    private static final float DEFAULT_W = 740f;
    private static final float DEFAULT_H = 480f;

    private static final float ITEM_H = 30f;
    private static final float ITEM_GAP = 3f;
    private static final float ITEM_TOP = 28f;
    private static final float SECTION_GAP = 16f;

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
        this.moduleScroll.gap(0f, 5f);
        this.moduleScroll.padding(2f, 0f, 8f, 0f);

        this.settingsScroll.layout(UIEntity.LayoutMode.COLUMN);
        this.settingsScroll.gap(0f, 4f);
        this.settingsScroll.padding(2f, 0f, 8f, 0f);

        this.configScroll.layout(UIEntity.LayoutMode.COLUMN);
        this.configScroll.gap(0f, 0f);
        this.configScroll.padding(2f, 0f, 2f, 0f);

        this.newConfigInput = new UITextInput("New config name...");
        this.createConfigButton.radius(6f);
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

    private static class UIConfigRow extends UIContainer {
        private final boolean isLast;

        public UIConfigRow(boolean isLast) {
            super();
            this.layoutMode = LayoutMode.ROW;
            this.gapX = 8f;
            this.isLast = isLast;
            this.fillWidth(true);
            this.size(0f, 36f);
            this.padding(6f, 12f);
        }

        @Override
        protected void renderSelf(float mouseX, float mouseY) {
            float hoverP = anim("rowHover", hovered ? 1.0f : 0.0f, 14.0f);
            if (hoverP > 0.01f) {
                NvgUtil.fillRect(x, y, width, height, NvgUtil.withAlpha(0x12FFFFFF, hoverP));
            }

            if (!isLast) {
                NvgUtil.drawLine(x + 8f, y + height, x + width - 8f, y + height, 1f, 0x0EFFFFFF);
            }
        }
    }

    private void rebuildConfigView() {
        configScroll.clear();
        List<String> configs = ConfigManager.getInstance().listConfigs();

        for (int i = 0; i < configs.size(); i++) {
            String cfgName = configs.get(i);
            boolean isLast = (i == configs.size() - 1);
            UIConfigRow row = new UIConfigRow(isLast);

            UIText title = new UIText(cfgName).size(10.5f).color(0xFFFFFFFF);
            title.fillWidth(true);
            title.centerY();
            row.add(title);

            UIButton loadBtn = new UIButton("Load").fontSize(9f).textColor(0xFFFFFFFF);
            loadBtn.size(46f, 22f);
            loadBtn.radius(4f);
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
            row.add(loadBtn);

            UIButton saveBtn = new UIButton("Save").fontSize(9f).textColor(0xFFFFFFFF);
            saveBtn.size(46f, 22f);
            saveBtn.radius(4f);
            saveBtn.bg(0xFF222033);
            saveBtn.onClick(e -> {
                ConfigManager.getInstance().saveConfig(cfgName);
                NotificationManager.push("Config", "Saved to '" + cfgName + "'", NotificationManager.Type.INFO);
            });
            row.add(saveBtn);

            UIButton delBtn = new UIButton("Del").fontSize(9f).textColor(0xFFEF4444);
            delBtn.size(38f, 22f);
            delBtn.radius(4f);
            delBtn.bg(0xFF261820);
            delBtn.onClick(e -> {
                ConfigManager.getInstance().deleteConfig(cfgName);
                NotificationManager.push("Config", "Deleted '" + cfgName + "'", NotificationManager.Type.WARNING);
                rebuildConfigView();
            });
            row.add(delBtn);

            configScroll.add(row);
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

    public void render(float mouseX, float mouseY,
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

        NvgUtil.drawShadow(x, y, width, height, 18f, 0x95000000);

        float trans = Math.max(0.1f, Math.min(1.0f, ClickGuiSettings.transparency.getValueFloat()));
        int winBg = (Math.max(0x18, Math.round(0xF8 * trans)) << 24) | 0x0E0D16;
        if (ClickGuiSettings.background.isMode("Liquid Glass")) {
            int glassAlpha = Math.max(0x10, Math.min(0xFF, Math.round(0x75 * trans)));
            NvgUtil.liquidGlass(x, y, width, height, winR, (glassAlpha << 24) | 0x0E0D16, 16.0f);
        } else {
            NvgUtil.fillRounded(x, y, width, height, winR, winBg);
        }

        NvgUtil.strokeRounded(x - 0.5f, y - 0.5f, width + 1f, height + 1f, winR, 1.2f, 0x1EFFFFFF);

        renderHeader(mouseX, mouseY, accentColor, winR);
        renderSidebar(mouseX, mouseY, accentColor);
        renderContent(mouseX, mouseY, accentColor, screenW, screenH);
        renderResizeHandle(mouseX, mouseY);
    }

    private void renderHeader(float mouseX, float mouseY, int accentColor, float winR) {
        NvgUtil.drawLine(x, y + HEADER_H, x + width, y + HEADER_H, 1f, 0x12FFFFFF);

        float logoS = 26f;
        float logoX = x + 14f;
        float logoY = y + (HEADER_H - logoS) * 0.5f;

        NvgUtil.fillRounded(logoX, logoY, logoS, logoS, 6f, 0xFF141322);
        NvgUtil.strokeRounded(logoX, logoY, logoS, logoS, 6f, 1f, 0x30FFFFFF);
        NvgUtil.drawText("R+", logoX + logoS * 0.5f, logoY + 5.5f, 12f, 0xFFFFFFFF, NvgUtil.ALIGN_CENTER_TOP);

        float titleX = logoX + logoS + 10f;
        float titleY = y + HEADER_H * 0.5f - 6.5f;
        NvgUtil.drawText("RESPECT", titleX, titleY, 12.5f, 0xFFFFFFFF, NvgUtil.ALIGN_LEFT_TOP);

        float titleW = NvgUtil.textWidth("RESPECT", 12.5f);
        float badgeX = titleX + titleW + 8f;
        float badgeW = 22f;
        float badgeH = 14f;
        float badgeY = y + (HEADER_H - badgeH) * 0.5f;

        NvgUtil.fillRounded(badgeX, badgeY, badgeW, badgeH, 4f, NvgUtil.withAlpha(accentColor, 0x25));
        NvgUtil.strokeRounded(badgeX, badgeY, badgeW, badgeH, 4f, 1f, NvgUtil.withAlpha(accentColor, 0x60));
        NvgUtil.drawText("b+", badgeX + badgeW * 0.5f, badgeY + 1.5f, 8.5f, NvgUtil.brighten(accentColor, 0.25f), NvgUtil.ALIGN_CENTER_TOP);

        float btnS = 26f;
        float btnY = y + (HEADER_H - btnS) * 0.5f;

        float closeX = x + width - 14f - btnS;
        boolean closeHover = mouseX >= closeX && mouseX <= closeX + btnS && mouseY >= btnY && mouseY <= btnY + btnS;
        float closeHoverP = anim("closeHover", closeHover ? 1f : 0f, 20f);

        int closeBg = NvgUtil.lerpColor(0x0AFFFFFF, 0x30EF4444, closeHoverP);
        NvgUtil.fillRounded(closeX, btnY, btnS, btnS, 6f, closeBg);
        int closeStroke = NvgUtil.lerpColor(0x14FFFFFF, 0x60EF4444, closeHoverP);
        NvgUtil.strokeRounded(closeX, btnY, btnS, btnS, 6f, 1f, closeStroke);
        int closeIconCol = NvgUtil.lerpColor(0x85FFFFFF, 0xFFEF4444, closeHoverP);
        UIIcon.drawClose(closeX + 13f, btnY + 13f, 8.5f, closeIconCol);

        float modeX = closeX - 6f - btnS;
        boolean modeHover = mouseX >= modeX && mouseX <= modeX + btnS && mouseY >= btnY && mouseY <= btnY + btnS;
        float modeHoverP = anim("modeHover", modeHover ? 1f : 0f, 20f);

        int modeBg = NvgUtil.lerpColor(0x0AFFFFFF, 0x1AFFFFFF, modeHoverP);
        NvgUtil.fillRounded(modeX, btnY, btnS, btnS, 6f, modeBg);
        int modeStroke = NvgUtil.lerpColor(0x14FFFFFF, 0x2AFFFFFF, modeHoverP);
        NvgUtil.strokeRounded(modeX, btnY, btnS, btnS, 6f, 1f, modeStroke);
        int modeIconCol = NvgUtil.lerpColor(0x85FFFFFF, 0xFFFFFFFF, modeHoverP);
        UIIcon.drawInterface(modeX + 13f, btnY + 13f, 11f, modeIconCol);

        float gearX = modeX - 6f - btnS;
        boolean gearHover = mouseX >= gearX && mouseX <= gearX + btnS && mouseY >= btnY && mouseY <= btnY + btnS;
        boolean gearActive = isGuiSettingsSelected();
        float gearHoverP = anim("gearHover", (gearHover || gearActive) ? 1f : 0f, 20f);

        int gearBg = gearActive ? NvgUtil.withAlpha(accentColor, 0x28) : NvgUtil.lerpColor(0x0AFFFFFF, 0x1AFFFFFF, gearHoverP);
        int gearBorder = gearActive ? NvgUtil.withAlpha(accentColor, 0x60) : NvgUtil.lerpColor(0x14FFFFFF, 0x2AFFFFFF, gearHoverP);
        NvgUtil.fillRounded(gearX, btnY, btnS, btnS, 6f, gearBg);
        NvgUtil.strokeRounded(gearX, btnY, btnS, btnS, 6f, 1f, gearBorder);
        int gearIconCol = gearActive ? accentColor : NvgUtil.lerpColor(0x85FFFFFF, 0xFFFFFFFF, gearHoverP);
        UIIcon.drawGear(gearX + 13f, btnY + 13f, 11f, gearIconCol);
    }

    private float sidebarItemY(int index) {
        float base = y + HEADER_H + ITEM_TOP;
        float offset = index * (ITEM_H + ITEM_GAP);
        if (index >= CONFIG_INDEX) offset += SECTION_GAP + 14f;
        return base + offset;
    }

    private void renderSidebar(float mouseX, float mouseY, int accentColor) {
        float sidebarY = y + HEADER_H;
        float sidebarH = height - HEADER_H;
        float bottomR = GuiTheme.radius() > 0f ? 12f : 0f;

        NvgUtil.fillRoundedVarying(x, sidebarY, SIDEBAR_W, sidebarH, 0f, 0f, 0f, bottomR, 0xF809080F);
        NvgUtil.drawLine(x + SIDEBAR_W, sidebarY, x + SIDEBAR_W, y + height, 1f, 0x12FFFFFF);
        NvgUtil.drawText("CATEGORIES", x + 16f, sidebarY + 12f, 8f, 0x50FFFFFF, NvgUtil.ALIGN_LEFT_TOP);

        float dividerY = y + HEADER_H + ITEM_TOP + CATEGORIES.length * (ITEM_H + ITEM_GAP) + 4f;
        NvgUtil.drawLine(x + 14f, dividerY, x + SIDEBAR_W - 14f, dividerY, 1f, 0x12FFFFFF);
        NvgUtil.drawText("SYSTEM", x + 16f, dividerY + 6f, 8f, 0x50FFFFFF, NvgUtil.ALIGN_LEFT_TOP);

        for (int i = 0; i < ITEM_COUNT; i++) {
            float itemX = x + 8f;
            float itemW = SIDEBAR_W - 16f;
            float itemY = sidebarItemY(i);

            boolean selected = (i == selectedIndex);
            boolean itemHover = mouseX >= itemX && mouseX <= itemX + itemW
                    && mouseY >= itemY && mouseY <= itemY + ITEM_H;
            float hoverP = anim("itemHover_" + i, itemHover ? 1f : 0f, 22f);
            float selectP = anim("itemSelect_" + i, selected ? 1f : 0f, 22f);

            if (selectP > 0.01f) {
                NvgUtil.fillRounded(itemX, itemY, itemW, ITEM_H, 6f, NvgUtil.withAlpha(NvgUtil.withAlpha(accentColor, 0x22), selectP));
                NvgUtil.strokeRounded(itemX + 0.5f, itemY + 0.5f, itemW - 1f, ITEM_H - 1f, 6f, 1f, NvgUtil.withAlpha(NvgUtil.withAlpha(accentColor, 0x48), selectP));

                float barH = (ITEM_H - 12f) * selectP;
                NvgUtil.fillRounded(itemX + 3.5f, itemY + (ITEM_H - barH) * 0.5f, 3f, barH, 1.5f, NvgUtil.withAlpha(accentColor | 0xFF000000, selectP));
            } else if (hoverP > 0.01f) {
                NvgUtil.fillRounded(itemX, itemY, itemW, ITEM_H, 6f, NvgUtil.withAlpha(0x10FFFFFF, hoverP));
                NvgUtil.strokeRounded(itemX + 0.5f, itemY + 0.5f, itemW - 1f, ITEM_H - 1f, 6f, 1f, NvgUtil.withAlpha(0x16FFFFFF, hoverP));
            }

            int iconIdle = NvgUtil.lerpColor(0xFF727086, 0xFFDDDCE8, hoverP);
            int iconActive = accentColor | 0xFF000000;
            int iconCol = NvgUtil.lerpColor(iconIdle, iconActive, selectP);
            float iconCx = itemX + 18f;
            float iconCy = itemY + ITEM_H * 0.5f;
            float iconSize = 12.5f;

            if (i < CATEGORIES.length) {
                drawCategoryIcon(CATEGORIES[i], iconCx, iconCy, iconSize, iconCol);
            } else if (i == CONFIG_INDEX) {
                UIIcon.drawFolder(iconCx, iconCy, iconSize, iconCol);
            } else {
                UIIcon.drawGear(iconCx, iconCy, iconSize, iconCol);
            }

            int labelIdle = NvgUtil.lerpColor(0xFF8E8CA2, 0xFFFFFFFF, hoverP);
            int labelActive = 0xFFFFFFFF;
            int labelCol = NvgUtil.lerpColor(labelIdle, labelActive, selectP);
            String label = i < CATEGORIES.length
                    ? CATEGORIES[i].getDisplayName()
                    : (i == CONFIG_INDEX ? "Configs" : "GUI Settings");

            NvgUtil.drawText(label, itemX + 32f, itemY + ITEM_H * 0.5f - 4.5f, 9.5f, labelCol, NvgUtil.ALIGN_LEFT_TOP);

            if (i < CATEGORIES.length && ClickGuiSettings.showCounters.getValue()) {
                List<UIModuleRow> rows = filteredRows.getOrDefault(CATEGORIES[i], Collections.emptyList());
                int active = 0;
                for (UIModuleRow row : rows) {
                    if (row.getModule().isEnabled()) active++;
                }
                String counterStr = active + "/" + rows.size();
                float counterW = NvgUtil.textWidth(counterStr, 8f) + 8f;
                float badgeH = 14f;
                float badgeX = itemX + itemW - counterW - 6f;
                float badgeY = itemY + (ITEM_H - badgeH) * 0.5f;

                int badgeBg = (active > 0)
                        ? (selected ? NvgUtil.withAlpha(accentColor, 0x30) : 0x1AFFFFFF)
                        : 0x0EFFFFFF;
                int badgeStroke = (active > 0)
                        ? (selected ? NvgUtil.withAlpha(accentColor, 0x55) : 0x20FFFFFF)
                        : 0x12FFFFFF;
                int counterCol = (active > 0)
                        ? (selected ? NvgUtil.brighten(accentColor, 0.3f) : 0xFFFFFFFF)
                        : 0x60FFFFFF;

                NvgUtil.fillRounded(badgeX, badgeY, counterW, badgeH, 4f, badgeBg);
                NvgUtil.strokeRounded(badgeX, badgeY, counterW, badgeH, 4f, 1f, badgeStroke);
                NvgUtil.drawText(counterStr, badgeX + counterW * 0.5f, badgeY + 1.5f, 8f, counterCol, NvgUtil.ALIGN_CENTER_TOP);
            }
        }
    }

    private void drawCategoryIcon(Category category, float cx, float cy, float size, int argb) {
        switch (category) {
            case COMBAT -> UIIcon.drawSword(cx, cy, size, argb);
            case MOVEMENT -> UIIcon.drawMovement(cx, cy, size, argb);
            case RENDER -> UIIcon.drawEye(cx, cy, size, argb);
            case WORLD -> UIIcon.drawCube(cx, cy, size, argb);
            case MISC -> UIIcon.drawSliders(cx, cy, size, argb);
            case INTERFACE -> UIIcon.drawInterface(cx, cy, size, argb);
            default -> UIIcon.drawInfo(cx, cy, size, argb);
        }
    }

    private String getCategorySubtitle(Category cat) {
        return switch (cat) {
            case COMBAT -> "Combat and PvP modules";
            case MOVEMENT -> "Locomotion and player velocity";
            case RENDER -> "Visual enhancements and overlays";
            case WORLD -> "World interaction and environment";
            case MISC -> "Utility and miscellaneous";
            case INTERFACE -> "HUD and screen elements";
            default -> "Feature modules";
        };
    }

    private void renderCategoryBanner(Category cat, float bx, float by, float bw, float bh,
                                      int accentColor, String badgeText, boolean hasActive) {
        float iconCx = bx + 9f;
        float iconCy = by + bh * 0.5f;
        drawCategoryIcon(cat, iconCx, iconCy, 13f, accentColor | 0xFF000000);

        float titleX = bx + 22f;
        NvgUtil.drawText(cat.getDisplayName(), titleX, by + bh * 0.5f - 6.5f, 12f, 0xFFFFFFFF, NvgUtil.ALIGN_LEFT_TOP);

        String subtitle = getCategorySubtitle(cat);
        float titleW = NvgUtil.textWidth(cat.getDisplayName(), 12f);
        NvgUtil.drawText("•  " + subtitle, titleX + titleW + 8f, by + bh * 0.5f - 5f, 9f, 0x50FFFFFF, NvgUtil.ALIGN_LEFT_TOP);

        if (badgeText != null && !badgeText.isEmpty()) {
            float badgeW = NvgUtil.textWidth(badgeText, 8.5f) + 14f;
            float badgeH = 17f;
            float badgeX = bx + bw - badgeW;
            float badgeY = by + (bh - badgeH) * 0.5f;

            int bgCol = hasActive ? NvgUtil.withAlpha(accentColor, 0x22) : 0x10FFFFFF;
            int borderCol = hasActive ? NvgUtil.withAlpha(accentColor, 0x50) : 0x18FFFFFF;
            int textCol = hasActive ? NvgUtil.brighten(accentColor, 0.2f) : 0x85FFFFFF;

            NvgUtil.fillRounded(badgeX, badgeY, badgeW, badgeH, 5f, bgCol);
            NvgUtil.strokeRounded(badgeX, badgeY, badgeW, badgeH, 5f, 1f, borderCol);

            if (hasActive) {
                NvgUtil.fillCircle(badgeX + 7.5f, badgeY + badgeH * 0.5f, 2.2f, 0xFF10B981);
                NvgUtil.drawText(badgeText, badgeX + 13f + (badgeW - 13f) * 0.5f, badgeY + 2.5f, 8.5f, textCol, NvgUtil.ALIGN_CENTER_TOP);
            } else {
                NvgUtil.drawText(badgeText, badgeX + badgeW * 0.5f, badgeY + 2.5f, 8.5f, textCol, NvgUtil.ALIGN_CENTER_TOP);
            }
        }

        NvgUtil.drawLine(bx, by + bh + 3f, bx + bw, by + bh + 3f, 1f, 0x10FFFFFF);
    }

    private void renderBanner(float bx, float by, float bw, float bh,
                             int accentColor, String title, String subtitle, String badgeText) {
        float iconCx = bx + 9f;
        float iconCy = by + bh * 0.5f;
        if (title.contains("Settings")) {
            UIIcon.drawGear(iconCx, iconCy, 13f, accentColor | 0xFF000000);
        } else {
            UIIcon.drawFolder(iconCx, iconCy, 13f, accentColor | 0xFF000000);
        }

        float titleX = bx + 22f;
        NvgUtil.drawText(title, titleX, by + bh * 0.5f - 6.5f, 12f, 0xFFFFFFFF, NvgUtil.ALIGN_LEFT_TOP);

        float titleW = NvgUtil.textWidth(title, 12f);
        if (subtitle != null) {
            NvgUtil.drawText("•  " + subtitle, titleX + titleW + 8f, by + bh * 0.5f - 5f, 9f, 0x50FFFFFF, NvgUtil.ALIGN_LEFT_TOP);
        }

        if (badgeText != null) {
            float badgeW = NvgUtil.textWidth(badgeText, 8.5f) + 14f;
            float badgeH = 17f;
            float badgeX = bx + bw - badgeW;
            float badgeY = by + (bh - badgeH) * 0.5f;

            NvgUtil.fillRounded(badgeX, badgeY, badgeW, badgeH, 5f, 0x10FFFFFF);
            NvgUtil.strokeRounded(badgeX, badgeY, badgeW, badgeH, 5f, 1f, 0x18FFFFFF);
            NvgUtil.drawText(badgeText, badgeX + badgeW * 0.5f, badgeY + 2.5f, 8.5f, 0x85FFFFFF, NvgUtil.ALIGN_CENTER_TOP);
        }

        NvgUtil.drawLine(bx, by + bh + 3f, bx + bw, by + bh + 3f, 1f, 0x10FFFFFF);
    }

    private void renderContent(float mouseX, float mouseY,
                               int accentColor, float screenW, float screenH) {
        float contentX = x + SIDEBAR_W + 16f;
        float contentY = y + HEADER_H + 12f;
        float contentW = width - SIDEBAR_W - 32f;

        searchInput.bounds(contentX, contentY, contentW, 32f);
        searchInput.render(mouseX, mouseY);

        float bannerY = contentY + 40f;
        float bannerH = 26f;

        if (isGuiSettingsSelected()) {
            renderBanner(contentX, bannerY, contentW, bannerH,
                    accentColor, "ClickGUI Settings", "Appearance, layout and customization", null);

            float settingsY = bannerY + bannerH + 8f;
            float settingsH = height - (settingsY - y) - 14f;
            settingsScroll.bounds(contentX, settingsY, contentW, settingsH);
            settingsScroll.layout();
            settingsScroll.render(mouseX, mouseY);
            return;
        }

        if (isConfigSelected()) {
            List<String> configs = ConfigManager.getInstance().listConfigs();
            renderBanner(contentX, bannerY, contentW, bannerH,
                    accentColor, "Config Profiles", "Save, load and manage client configurations",
                    configs.size() + (configs.size() == 1 ? " profile" : " profiles"));

            float inputY = bannerY + bannerH + 8f;
            float btnW = 68f;
            newConfigInput.bounds(contentX, inputY, contentW - btnW - 8f, 30f);
            newConfigInput.render(mouseX, mouseY);

            UIButton createBtn = createConfigButton;
            createBtn.bounds(contentX + contentW - btnW, inputY, btnW, 30f);
            createBtn.bg(accentColor | 0xFF000000);
            createBtn.radius(6f);
            createBtn.render(mouseX, mouseY);

            float listY = inputY + 38f;
            float listH = height - (listY - y) - 14f;

            float containerR = GuiTheme.radius() > 0f ? 8f : 0f;
            NvgUtil.fillRounded(contentX, listY, contentW, listH, containerR, 0xFF141320);
            NvgUtil.strokeRounded(contentX - 0.5f, listY - 0.5f, contentW + 1f, listH + 1f, containerR, 1f, 0x14FFFFFF);

            configScroll.bounds(contentX, listY, contentW, listH);
            configScroll.layout();
            configScroll.render(mouseX, mouseY);

            if (configs.isEmpty()) {
                NvgUtil.drawText("No configs saved yet. Type a name above to create one.",
                        contentX + contentW * 0.5f, listY + listH * 0.5f - 6f, 10f, 0x50FFFFFF, NvgUtil.ALIGN_CENTER_TOP);
            }
            return;
        }

        Category cat = CATEGORIES[selectedIndex];
        List<UIModuleRow> rows = filteredRows.getOrDefault(cat, Collections.emptyList());
        int active = 0;
        for (UIModuleRow row : rows) {
            if (row.getModule().isEnabled()) active++;
        }

        String badgeText = ClickGuiSettings.showCounters.getValue()
                ? (active + " / " + rows.size() + " enabled")
                : (rows.size() + " modules");

        renderCategoryBanner(cat, contentX, bannerY, contentW, bannerH, accentColor, badgeText, active > 0);

        float gridY = bannerY + bannerH + 8f;
        float gridH = height - (gridY - y) - 14f;
        moduleScroll.bounds(contentX, gridY, contentW, gridH);
        moduleScroll.layout();
        moduleScroll.render(mouseX, mouseY);

        if (rows.isEmpty()) {
            float emptyY = gridY + 36f;
            UIIcon.drawSearch(contentX + contentW * 0.5f, emptyY, 18f, 0x35FFFFFF);
            String emptyMsg = searchInput.getText().trim().isEmpty()
                    ? "No modules in this category"
                    : "No modules matching \"" + searchInput.getText().trim() + "\"";
            NvgUtil.drawText(emptyMsg, contentX + contentW * 0.5f, emptyY + 16f, 10f, 0x60FFFFFF, NvgUtil.ALIGN_CENTER_TOP);
        }
    }

    private static final float RESIZE_HIT = 18f;

    private boolean isInResizeGrip(float mx, float my) {
        return mx >= x + width - RESIZE_HIT && mx <= x + width
                && my >= y + height - RESIZE_HIT && my <= y + height;
    }

    private void renderResizeHandle(float mouseX, float mouseY) {
        boolean gripHover = isInResizeGrip(mouseX, mouseY) || resizing;
        float gripP = anim("resizeGrip", gripHover ? 1f : 0f, 14f);

        if (gripP > 0.01f) {
            NvgUtil.fillRounded(x + width - RESIZE_HIT, y + height - RESIZE_HIT, RESIZE_HIT, RESIZE_HIT, 6f, NvgUtil.withAlpha(0x14FFFFFF, gripP));
        }

        int dotCol = NvgUtil.lerpColor(0x35FFFFFF, 0xAAFFFFFF, gripP);
        float dotR = 1.3f;
        float ox = x + width - 12f;
        float oy = y + height - 12f;
        NvgUtil.fillCircle(ox + 6f, oy + 6f, dotR, dotCol);
        NvgUtil.fillCircle(ox + 2f, oy + 6f, dotR, dotCol);
        NvgUtil.fillCircle(ox + 6f, oy + 2f, dotR, dotCol);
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
            float btnS = 26f;
            float btnY = y + (HEADER_H - btnS) * 0.5f;

            float closeX = x + width - 14f - btnS;
            if (btn == 0 && mx >= closeX && mx <= closeX + btnS && my >= btnY && my <= btnY + btnS) {
                ClickGuiScreen.getInstance().onClose();
                return true;
            }

            float modeX = closeX - 6f - btnS;
            if (btn == 0 && mx >= modeX && mx <= modeX + btnS && my >= btnY && my <= btnY + btnS) {
                ClickGuiSettings.mode.setValue("Windows");
                return true;
            }

            float gearX = modeX - 6f - btnS;
            if (btn == 0 && mx >= gearX && mx <= gearX + btnS && my >= btnY && my <= btnY + btnS) {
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

    public boolean isTyping() {
        return (searchInput != null && searchInput.isFocused())
                || (isConfigSelected() && newConfigInput != null && newConfigInput.isFocused());
    }
}
