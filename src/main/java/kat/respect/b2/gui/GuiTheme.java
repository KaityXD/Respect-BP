package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;

/**
 * Full color palettes for the ClickGUI. Every theme defines the complete set
 * of surfaces used by both Window and Panel mode, so switching themes changes
 * the whole interface, not just the header.
 *
 * <p>Design language: sharp, translucent glassy surfaces over the game, soft
 * drop shadows, subtle white hairlines, and a single accent colour used
 * sparingly (header underline, enabled modules, sliders, toggles). Purple is
 * the flagship theme; every other palette follows the same structure.
 */
public final class GuiTheme {

    /** Base alpha baked into every panel surface (before the Transparency setting). */
    private static final int PANEL_ALPHA = 0xE8;

    /** Corner radius used by every rounded surface. */
    public static final float RADIUS = 6f;

    // accent + surface colors (non-final: Custom theme updates them from settings)
    public int headerColor;
    public int fontColor;
    public int accentColor;

    // structural colors
    public int panelBg;      // panel/window body (transparency-adjusted in current())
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

    /** Current corner radius — 0 when the Corners setting is Sharp. */
    public static float radius() {
        return ClickGuiSettings.corners.isMode("Rounded") ? RADIUS : 0f;
    }

    /** The subtle 1px border drawn around panels (white, low alpha). */
    public static final int BORDER = 0x18FFFFFF;

    /** Subtle white outline for interactive surfaces (textboxes, toggles). */
    public static final int SURFACE_BORDER = 0x30FFFFFF;

    // --- Palettes --------------------------------------------------------------

    /**
     * The flagship theme: deep translucent violet glass with white text and a
     * bright purple accent. This is the look the whole GUI is designed around.
     */
    public static final GuiTheme PURPLE = new GuiTheme(
            0xFF8B5CF6, 0xFFFFFFFF, 0xFF7C3AED,
            0xF6110F1E, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0A14, 0xFF8E8D9F, 0xFF282638, 0xFF222033,
            0xFF161524, 0xFF1E1C2E, 0x20FFFFFF,
            0xFF181628, 0x2EFFFFFF);

    /** Neutral dark glass with a red accent. */
    public static final GuiTheme CLASSIC = new GuiTheme(
            0xFFE8444F, 0xFFFFFFFF, 0xFFFF6B74,
            0xF6121216, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF80B0B0E, 0xFF8E8E9B, 0xFF282630, 0xFF22202A,
            0xFF161520, 0xFF1E1C2A, 0x20FFFFFF,
            0xFF181624, 0x2EFFFFFF);

    /** Deep navy glass with a light-blue accent. */
    public static final GuiTheme MIDNIGHT = new GuiTheme(
            0xFF5B8DEF, 0xFFFFFFFF, 0xFF8FB4FF,
            0xF60D1222, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8090D18, 0xFF8791A6, 0xFF202638, 0xFF1B2233,
            0xFF121828, 0xFF182236, 0x20FFFFFF,
            0xFF141C30, 0x2EFFFFFF);

    /** Warm charcoal glass with a crimson accent. */
    public static final GuiTheme CRIMSON = new GuiTheme(
            0xFFE2364C, 0xFFFFFFFF, 0xFFFF6B7E,
            0xF6180E12, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8120B0E, 0xFFA48B90, 0xFF342228, 0xFF2C1D22,
            0xFF201418, 0xFF2A1A20, 0x20FFFFFF,
            0xFF22161A, 0x2EFFFFFF);

    /** Dark teal glass with a cyan accent. */
    public static final GuiTheme CYAN = new GuiTheme(
            0xFF2CC9B8, 0xFFFFFFFF, 0xFF5FE0D2,
            0xF60A141A, 0x00000000, 0x16FFFFFF, 0x12FFFFFF,
            0xF8070F14, 0xFF829CA2, 0xFF1E2E34, 0xFF1A282E,
            0xFF122026, 0xFF182A32, 0x20FFFFFF,
            0xFF142228, 0x2EFFFFFF);

    /** User colors (Header/Font/Accent Colour settings) on the Purple base. */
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

        float trans = Math.max(0.2f, Math.min(1f, ClickGuiSettings.transparency.getValue().floatValue()));
        int baseA = (theme.basePanelBg >> 24) & 0xFF;
        int newA = Math.round(baseA * trans);
        theme.panelBg = (newA << 24) | (theme.basePanelBg & 0x00FFFFFF);
        return theme;
    }
}
