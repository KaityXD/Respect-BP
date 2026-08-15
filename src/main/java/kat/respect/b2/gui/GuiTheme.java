package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;

/**
 * Full color palettes for the ClickGuiSettings. Every theme defines the complete set
 * of surfaces used by both Window and Panel mode, so switching themes changes
 * the whole interface, not just the header.
 */
public final class GuiTheme {

    // accent + surface colors (non-final: Custom theme updates them from settings)
    public int headerColor;
    public int fontColor;
    public int accentColor;

    // structural colors
    public final int panelBg;      // panel/window body
    public final int rowBg;        // idle module row
    public final int rowHover;     // hovered rows & separators
    public final int subHover;     // hovered setting sub-row
    public final int sidebarBg;    // panel-mode category sidebar
    public final int dimText;      // secondary text / idle icons
    public final int boxBg;        // unchecked toggle box
    public final int sliderTrack;  // slider/range track
    public final int textboxBg;    // config textbox idle
    public final int textboxFocusBg;
    public final int textboxBorder;
    public final int pickerBg;     // color picker surface
    public final int pickerBorder;

    private GuiTheme(int headerColor, int fontColor, int accentColor,
                     int panelBg, int rowBg, int rowHover, int subHover,
                     int sidebarBg, int dimText, int boxBg, int sliderTrack,
                     int textboxBg, int textboxFocusBg, int textboxBorder,
                     int pickerBg, int pickerBorder) {
        this.headerColor = headerColor;
        this.fontColor = fontColor;
        this.accentColor = accentColor;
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

    // --- Palettes --------------------------------------------------------------

    /** The original sharp dark-grey look. */
    public static final GuiTheme CLASSIC = new GuiTheme(
            0xFF14141E, 0xFFFFFFFF, 0xFFFF3B3B,
            0xFF141414, 0xFF141414, 0xFF1E1E1E, 0xFF1B1B1B,
            0xFF0F0F0F, 0xFF9A9A9A, 0xFF222538, 0xFF2A2A2A,
            0xFF0E0E0E, 0xFF1A1A2A, 0xFF2A2A2A,
            0xFF141726, 0xFF2A2E44);

    /** Deep navy with a light-blue accent. */
    public static final GuiTheme MIDNIGHT = new GuiTheme(
            0xFF0D1526, 0xFFE9EEF7, 0xFF5B8DEF,
            0xFF10141D, 0xFF10141D, 0xFF171E2E, 0xFF141B29,
            0xFF0C1018, 0xFF8A93A7, 0xFF1C2740, 0xFF1E2636,
            0xFF0B0F17, 0xFF16203A, 0xFF1E2636,
            0xFF101726, 0xFF1E2A44);

    /** Warm charcoal with a crimson accent. */
    public static final GuiTheme CRIMSON = new GuiTheme(
            0xFF1C0F12, 0xFFF6ECEE, 0xFFE2364C,
            0xFF181113, 0xFF181113, 0xFF241418, 0xFF201217,
            0xFF140D0F, 0xFFA98E92, 0xFF2E1A22, 0xFF2A171D,
            0xFF120A0C, 0xFF291219, 0xFF2A171D,
            0xFF1C0F15, 0xFF2E1A25);

    /** Deep violet. */
    public static final GuiTheme PURPLE = new GuiTheme(
            0xFF171026, 0xFFF0EAFB, 0xFF9D6BFF,
            0xFF150F1E, 0xFF150F1E, 0xFF201530, 0xFF1B122A,
            0xFF100B17, 0xFFA297BC, 0xFF2A1D4A, 0xFF241738,
            0xFF0F0A16, 0xFF241538, 0xFF241738,
            0xFF170F26, 0xFF2A1D45);

    /** Dark teal with a cyan accent. */
    public static final GuiTheme CYAN = new GuiTheme(
            0xFF0B161C, 0xFFE6F4F3, 0xFF2CC9B8,
            0xFF0D1316, 0xFF0D1316, 0xFF13222A, 0xFF101D24,
            0xFF090E11, 0xFF8CA4A7, 0xFF17333D, 0xFF142830,
            0xFF0A0E10, 0xFF14262E, 0xFF142830,
            0xFF0D1720, 0xFF17333D);

    /** User colors (Header/Font/Accent Colour settings) on the Classic base. */
    private static final GuiTheme CUSTOM = new GuiTheme(
            0xFF14141E, 0xFFFFFFFF, 0xFFFF3B3B,
            0xFF141414, 0xFF141414, 0xFF1E1E1E, 0xFF1B1B1B,
            0xFF0F0F0F, 0xFF9A9A9A, 0xFF222538, 0xFF2A2A2A,
            0xFF0E0E0E, 0xFF1A1A2A, 0xFF2A2A2A,
            0xFF141726, 0xFF2A2E44);

    public static GuiTheme current() {
        switch (ClickGuiSettings.theme.getValue()) {
            case "Midnight":
                return MIDNIGHT;
            case "Crimson":
                return CRIMSON;
            case "Purple":
                return PURPLE;
            case "Cyan":
                return CYAN;
            case "Custom":
                CUSTOM.headerColor = ClickGuiSettings.clientColour.getValue();
                CUSTOM.fontColor = ClickGuiSettings.fontColour.getValue();
                CUSTOM.accentColor = ClickGuiSettings.accentColour.getValue();
                return CUSTOM;
            default:
                return CLASSIC;
        }
    }
}
