package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;

public final class GuiTheme {

    public static final float RADIUS = 7f;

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
    public final int activePillBg;
    public final int activePillText;

    private final int basePanelBg;

    private GuiTheme(int headerColor, int fontColor, int accentColor,
                     int panelBg, int rowBg, int rowHover, int subHover,
                     int sidebarBg, int dimText, int boxBg, int sliderTrack,
                     int textboxBg, int textboxFocusBg, int textboxBorder,
                     int pickerBg, int pickerBorder,
                     int activePillBg, int activePillText) {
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
        this.activePillBg = activePillBg;
        this.activePillText = activePillText;
    }

    public static float radius() {
        return ClickGuiSettings.corners.isMode("Rounded") ? RADIUS : 0f;
    }

    public static final int BORDER = 0x22FFFFFF;
    public static final int SURFACE_BORDER = 0x30FFFFFF;

    // LarpV4 / Sleek Dark (exact match for screenshot: solid white active pill with dark text!)
    public static final GuiTheme LARP = new GuiTheme(
            0xFF18181D, 0xFFF8FAFC, 0xFF6366F1,
            0xF6111115, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80D0D10, 0xFF94A3B8, 0xFF1C1C22, 0xFF18181E,
            0xFF141418, 0xFF1A1A20, 0x22FFFFFF,
            0xFF16161C, 0x2EFFFFFF,
            0xFFFFFFFF, 0xFF111115);

    public static final GuiTheme PURPLE = new GuiTheme(
            0xFF8B5CF6, 0xFFFFFFFF, 0xFF7C3AED,
            0xF6110F1E, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0A14, 0xFF8E8D9F, 0xFF282638, 0xFF222033,
            0xFF161524, 0xFF1E1C2E, 0x20FFFFFF,
            0xFF181628, 0x2EFFFFFF,
            0xFF8B5CF6, 0xFFFFFFFF);

    public static final GuiTheme CLASSIC = new GuiTheme(
            0xFFE8444F, 0xFFFFFFFF, 0xFFFF6B74,
            0xF6121216, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0B0E, 0xFF8E8E9B, 0xFF282630, 0xFF22202A,
            0xFF161520, 0xFF1E1C2A, 0x20FFFFFF,
            0xFF181624, 0x2EFFFFFF,
            0xFFE8444F, 0xFFFFFFFF);

    public static final GuiTheme MIDNIGHT = new GuiTheme(
            0xFF5B8DEF, 0xFFFFFFFF, 0xFF38BDF8,
            0xF60D1222, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8090D18, 0xFF8791A6, 0xFF202638, 0xFF1B2233,
            0xFF121828, 0xFF182236, 0x20FFFFFF,
            0xFF141C30, 0x2EFFFFFF,
            0xFF38BDF8, 0xFF0B0F19);

    public static final GuiTheme CRIMSON = new GuiTheme(
            0xFFE2364C, 0xFFFFFFFF, 0xFFF43F5E,
            0xF6180E12, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8120B0E, 0xFFA48B90, 0xFF342228, 0xFF2C1D22,
            0xFF201418, 0xFF2A1A20, 0x20FFFFFF,
            0xFF22161A, 0x2EFFFFFF,
            0xFFF43F5E, 0xFFFFFFFF);

    public static final GuiTheme CYAN = new GuiTheme(
            0xFF2CC9B8, 0xFFFFFFFF, 0xFF06B6D4,
            0xF60A141A, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8070F14, 0xFF829CA2, 0xFF1E2E34, 0xFF1A282E,
            0xFF122026, 0xFF182A32, 0x20FFFFFF,
            0xFF142228, 0x2EFFFFFF,
            0xFF06B6D4, 0xFF081417);

    public static final GuiTheme EMERALD = new GuiTheme(
            0xFF059669, 0xFFFFFFFF, 0xFF10B981,
            0xF60B1812, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF807120C, 0xFF86A896, 0xFF1B2F23, 0xFF16271D,
            0xFF102016, 0xFF182B1F, 0x20FFFFFF,
            0xFF122319, 0x2EFFFFFF,
            0xFFFFFFFF, 0xFF0B1812);

    public static final GuiTheme SAKURA = new GuiTheme(
            0xFFDB2777, 0xFFFFFFFF, 0xFFF472B6,
            0xF6181118, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8140C14, 0xFFA68FA6, 0xFF332033, 0xFF2A1A2A,
            0xFF201320, 0xFF2B192B, 0x20FFFFFF,
            0xFF221522, 0x2EFFFFFF,
            0xFFFFFFFF, 0xFF181118);

    public static final GuiTheme CYBERPUNK = new GuiTheme(
            0xFFD97706, 0xFFFFFFFF, 0xFFFBBF24,
            0xF618150D, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF813100A, 0xFFA89F88, 0xFF352F1C, 0xFF2C2716,
            0xFF201C0F, 0xFF2C2614, 0x20FFFFFF,
            0xFF221E11, 0x2EFFFFFF,
            0xFFFFFFFF, 0xFF18150D);

    private static final GuiTheme RAINBOW = new GuiTheme(
            0xFF18181D, 0xFFF8FAFC, 0xFFFF3366,
            0xF6111115, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80D0D10, 0xFF94A3B8, 0xFF1C1C22, 0xFF18181E,
            0xFF141418, 0xFF1A1A20, 0x22FFFFFF,
            0xFF16161C, 0x2EFFFFFF,
            0xFFFFFFFF, 0xFF111115);

    private static final GuiTheme CUSTOM = new GuiTheme(
            0xFF8B5CF6, 0xFFFFFFFF, 0xFF7C3AED,
            0xF6110F1E, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0A14, 0xFF8E8D9F, 0xFF282638, 0xFF222033,
            0xFF161524, 0xFF1E1C2E, 0x20FFFFFF,
            0xFF181628, 0x2EFFFFFF,
            0xFFFFFFFF, 0xFF111115);

    public static int getRainbowColor() {
        float hue = (float) ((System.currentTimeMillis() % 4000L) / 4000.0);
        return java.awt.Color.HSBtoRGB(hue, 0.75f, 1.0f);
    }

    public static GuiTheme current() {
        GuiTheme theme;
        switch (ClickGuiSettings.theme.getValue()) {
            case "Larp":
                theme = LARP;
                break;
            case "Classic":
                theme = CLASSIC;
                break;
            case "Midnight":
                theme = MIDNIGHT;
                break;
            case "Emerald":
                theme = EMERALD;
                break;
            case "Crimson":
                theme = CRIMSON;
                break;
            case "Cyan":
                theme = CYAN;
                break;
            case "Sakura":
                theme = SAKURA;
                break;
            case "Cyberpunk":
                theme = CYBERPUNK;
                break;
            case "Rainbow":
                theme = RAINBOW;
                theme.accentColor = getRainbowColor();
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

        float trans = Math.max(0.1f, Math.min(1f, ClickGuiSettings.transparency.getValueFloat()));
        int baseA = (theme.basePanelBg >> 24) & 0xFF;
        int newA = Math.max(0x18, Math.round(baseA * trans));
        theme.panelBg = (newA << 24) | (theme.basePanelBg & 0x00FFFFFF);
        return theme;
    }
}
