package kat.respect.b2.bridge;

/**
 * Settings of the ClickGUI module, held in the framework so the GUI layer can
 * read them without linking against the remote module class. The remote
 * ClickGUI module registers these settings on itself via
 * {@link #all()} / {@link #addTo(kat.respect.b2.module.Module)}.
 */
public final class ClickGuiSettings {

    public static final kat.respect.b2.module.setting.ModeSetting mode =
            new kat.respect.b2.module.setting.ModeSetting("Mode", "Controls the GUI layout style", "Windows", "Windows", "Panel");
    public static final kat.respect.b2.module.setting.ModeSetting renderEngine =
            new kat.respect.b2.module.setting.ModeSetting("Render Engine", "Controls whether the ClickGUI renders with NanoVG (OpenGL) or Blaze3D (Vulkan/Mobile)", "Auto", "Auto", "NanoVG (GL)", "Blaze3D (Vulkan)");
    public static final kat.respect.b2.module.setting.ModeSetting theme =
            new kat.respect.b2.module.setting.ModeSetting("Theme", "Purple", "Purple", "Classic", "Midnight", "Crimson", "Cyan", "Custom");
    public static final kat.respect.b2.module.setting.ModeSetting background =
            new kat.respect.b2.module.setting.ModeSetting("Background", "Dim", "Dim", "Blur", "None");
    public static final kat.respect.b2.module.setting.ModeSetting corners =
            new kat.respect.b2.module.setting.ModeSetting("Corners", "Sharp", "Sharp", "Rounded");
    public static final kat.respect.b2.module.setting.NumberSetting transparency =
            new kat.respect.b2.module.setting.NumberSetting("Transparency", "How see-through the panels are", 0.4, 1.0, 1.0, 0.05);
    public static final kat.respect.b2.module.setting.ModeSetting headerHeight =
            new kat.respect.b2.module.setting.ModeSetting("Header Height", "Slim (15px)", "Slim (15px)", "Standard (18px)", "Tall (22px)");
    public static final kat.respect.b2.module.setting.ModeSetting moduleHeight =
            new kat.respect.b2.module.setting.ModeSetting("Module Height", "Slim (14px)", "Slim (14px)", "Standard (16px)", "Tall (18px)");
    public static final kat.respect.b2.module.setting.BooleanSetting showCounters =
            new kat.respect.b2.module.setting.BooleanSetting("Show Counters", true);
    public static final kat.respect.b2.module.setting.NumberSetting scrollSpeed =
            new kat.respect.b2.module.setting.NumberSetting("Scroll Speed", 1.0, 30.0, 10.0, 1.0);
    public static final kat.respect.b2.module.setting.ModeSetting descriptions =
            new kat.respect.b2.module.setting.ModeSetting("Descriptions", "Shrink", "Shrink", "Full", "Off");
    public static final kat.respect.b2.module.setting.ModeSetting pauseGame =
            new kat.respect.b2.module.setting.ModeSetting("Pause Game", "Continue", "Continue", "Pause");
    public static final kat.respect.b2.module.setting.BooleanSetting renderImages =
            new kat.respect.b2.module.setting.BooleanSetting("Side Images", true);
    public static final kat.respect.b2.module.setting.BooleanSetting imageBackground =
            new kat.respect.b2.module.setting.BooleanSetting("Image Background",
                    "Show the side images with their baked-in background (JPG) or transparent (PNG)", false);
    public static final kat.respect.b2.module.setting.NumberSetting imageOpacity =
            new kat.respect.b2.module.setting.NumberSetting("Image Opacity", 0.0, 1.0, 0.85, 0.05);
    public static final kat.respect.b2.module.setting.ColorSetting clientColour =
            new kat.respect.b2.module.setting.ColorSetting("Header Colour", 0xFF14141E);
    public static final kat.respect.b2.module.setting.ColorSetting fontColour =
            new kat.respect.b2.module.setting.ColorSetting("Font Colour", 0xFFFFFFFF);
    public static final kat.respect.b2.module.setting.ColorSetting accentColour =
            new kat.respect.b2.module.setting.ColorSetting("Accent Colour", 0xFFFF3B3B);
    public static final kat.respect.b2.module.setting.BooleanSetting drawn =
            new kat.respect.b2.module.setting.BooleanSetting("Drawn", true);
    public static final kat.respect.b2.module.setting.NumberSetting scale =
            new kat.respect.b2.module.setting.NumberSetting("Scale", "GUI scale multiplier", 0.7, 1.3, 1.0, 0.05);
    public static final kat.respect.b2.module.setting.BooleanSetting resetPositions =
            new kat.respect.b2.module.setting.BooleanSetting("Reset Positions",
                    "Puts all panels back to their default spots (auto-disables)", false);

    static {
        clientColour.setVisibility(() -> theme.isMode("Custom"));
        fontColour.setVisibility(() -> theme.isMode("Custom"));
        accentColour.setVisibility(() -> theme.isMode("Custom"));
        resetPositions.onChange(v -> {
            if (Boolean.TRUE.equals(v)) {
                kat.respect.b2.gui.ClickGuiScreen.getInstance().resetPanelPositions();
                resetPositions.setValue(false);
            }
        });
    }

    private ClickGuiSettings() {
    }

    public static void addTo(kat.respect.b2.module.Module module) {
        module.addPublicSettings(mode, renderEngine, theme, background, corners, transparency, headerHeight, moduleHeight, showCounters,
                scrollSpeed, descriptions, pauseGame, renderImages, imageBackground, imageOpacity,
                clientColour, fontColour, accentColour, drawn, scale, resetPositions);
    }
}
