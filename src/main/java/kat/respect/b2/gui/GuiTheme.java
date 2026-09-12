package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;

public final class GuiTheme {

    private static final int PANEL_ALPHA = 0xE8;

    public static final float RADIUS = 6f;

    public int headerColor;
    public int fontColor;
    public int accentColor;

    public int panelBg;
    public final int rowBg;
    public final int rowHover;
    public final int subHover;
    public final int sidebarBg;
    public final int dimText;
    public final int boxBg;
    public final int sliderTrack;
    public final int textboxBg;
    public final int textboxFocusBg;
    public final int textboxBorder;
    public final int pickerBg;
    public final int pickerBorder;

    private final int basePanelBg;

    private GuiTheme(int headerColor, int fontColor, int accentColor,
                     int panelBg, int rowBg, int rowHover, int subHover,
                     int sidebarBg, int dimText, int boxBg, int sliderTrack,
                     int textboxBg, int textboxFocusBg, int textboxBorder,
                     int pickerBg, int pickerBorder) {
        this.headerColor = headerColor;
        this.fontColor = fontColor;
        this.accentColor = accentColor;
        this.basePanelBg = panelBg;
        this.panelBg = panelBg;
        this.rowBg = rowBg;
        this.rowHover = rowHover;
        this.subHover = subHover;
        this.sidebarBg = sidebarBg;
        this.dimText = dimText;
        this.boxBg = boxBg;
        this.sliderTrack = sliderTrack;
        this.textboxBg = textboxBg;
        this.textboxFocusBg = textboxFocusBg;
        this.textboxBorder = textboxBorder;
        this.pickerBg = pickerBg;
        this.pickerBorder = pickerBorder;
    }

    public static float radius() {
        return ClickGuiSettings.corners.isMode("Rounded") ? RADIUS : 0f;
    }

    public static final int BORDER = 0x18FFFFFF;

    public static final int SURFACE_BORDER = 0x30FFFFFF;

    public static final GuiTheme PURPLE = new GuiTheme(
            0xFF8B5CF6, 0xFFFFFFFF, 0xFF7C3AED,
            0xF6110F1E, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0A14, 0xFF8E8D9F, 0xFF282638, 0xFF222033,
            0xFF161524, 0xFF1E1C2E, 0x20FFFFFF,
            0xFF181628, 0x2EFFFFFF);

    public static final GuiTheme CLASSIC = new GuiTheme(
            0xFFE8444F, 0xFFFFFFFF, 0xFFFF6B74,
            0xF6121216, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0B0E, 0xFF8E8E9B, 0xFF282630, 0xFF22202A,
            0xFF161520, 0xFF1E1C2A, 0x20FFFFFF,
            0xFF181624, 0x2EFFFFFF);

    public static final GuiTheme MIDNIGHT = new GuiTheme(
            0xFF5B8DEF, 0xFFFFFFFF, 0xFF8FB4FF,
            0xF60D1222, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8090D18, 0xFF8791A6, 0xFF202638, 0xFF1B2233,
            0xFF121828, 0xFF182236, 0x20FFFFFF,
            0xFF141C30, 0x2EFFFFFF);

    public static final GuiTheme CRIMSON = new GuiTheme(
            0xFFE2364C, 0xFFFFFFFF, 0xFFFF6B7E,
            0xF6180E12, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8120B0E, 0xFFA48B90, 0xFF342228, 0xFF2C1D22,
            0xFF201418, 0xFF2A1A20, 0x20FFFFFF,
            0xFF22161A, 0x2EFFFFFF);

    public static final GuiTheme CYAN = new GuiTheme(
            0xFF2CC9B8, 0xFFFFFFFF, 0xFF5FE0D2,
            0xF60A141A, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8070F14, 0xFF829CA2, 0xFF1E2E34, 0xFF1A282E,
            0xFF122026, 0xFF182A32, 0x20FFFFFF,
            0xFF142228, 0x2EFFFFFF);

    private static final GuiTheme CUSTOM = new GuiTheme(
            0xFF8B5CF6, 0xFFFFFFFF, 0xFF7C3AED,
            0xF6110F1E, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0A14, 0xFF8E8D9F, 0xFF282638, 0xFF222033,
            0xFF161524, 0xFF1E1C2E, 0x20FFFFFF,
            0xFF181628, 0x2EFFFFFF);

    public static GuiTheme current() {
        GuiTheme theme;
        switch (ClickGuiSettings.theme.getValue()) {
            case "Classic":
                theme = CLASSIC;
                break;
            case "Midnight":
                theme = MIDNIGHT;
                break;
            case "Crimson":
                theme = CRIMSON;
                break;
            case "Cyan":
                theme = CYAN;
                break;
            case "Custom":
                theme = CUSTOM;
                theme.headerColor = ClickGuiSettings.clientColour.getValue();
                theme.fontColor = ClickGuiSettings.fontColour.getValue();
                theme.accentColor = ClickGuiSettings.accentColour.getValue();
                break;
            default:
                theme = PURPLE;
                break;
        }

        float trans = Math.max(0.35f, Math.min(1f, ClickGuiSettings.transparency.getValue().floatValue()));
        int baseA = (theme.basePanelBg >> 24) & 0xFF;
        int newA = Math.max(0xAA, Math.round(baseA * trans));
        theme.panelBg = (newA << 24) | (theme.basePanelBg & 0x00FFFFFF);
        return theme;
    }
}
