package kat.respect.b2.bridge;

public final class ClickGuiSettings {

    public static final kat.respect.b2.module.setting.ModeSetting mode =
            new kat.respect.b2.module.setting.ModeSetting("Mode", "Controls the GUI layout style", "Panel", java.util.List.of("Panel", "Windows", "Glass"));
    public static final kat.respect.b2.module.setting.ModeSetting renderEngine =
            new kat.respect.b2.module.setting.ModeSetting("Render Engine", "Controls whether ClickGUI renders with Mobile shaders or Blaze3D", "Auto", java.util.List.of("Auto", "Mobile (Shaders)", "Blaze3D (Vulkan)"));
    public static final kat.respect.b2.module.setting.ModeSetting theme =
            new kat.respect.b2.module.setting.ModeSetting("Theme", "GUI color theme", "Larp", java.util.List.of("Larp", "Purple", "Classic", "Midnight", "Emerald", "Crimson", "Cyan", "Sakura", "Cyberpunk", "Rainbow", "Custom"));
    public static final kat.respect.b2.module.setting.ModeSetting background =
            new kat.respect.b2.module.setting.ModeSetting("Background", "Background effect behind ClickGUI", "Dim", java.util.List.of("Dim", "Blur", "Liquid Glass", "None"));
    public static final kat.respect.b2.module.setting.ModeSetting corners =
            new kat.respect.b2.module.setting.ModeSetting("Corners", "Panel corner rounding", "Rounded", java.util.List.of("Rounded", "Sharp"));
    public static final kat.respect.b2.module.setting.NumberSetting transparency =
            new kat.respect.b2.module.setting.NumberSetting("Transparency", "How see-through the panels are", 0.1, 1.0, 0.85, 0.05);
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
    public static final kat.respect.b2.module.setting.BooleanSetting rangeSplitClick =
            new kat.respect.b2.module.setting.BooleanSetting("Range Split Click",
                    "Left click = Min, Right click = Max on range sliders (off = drags nearest knob)", false);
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

    public static java.util.List<kat.respect.b2.module.setting.Setting<?>> getAllSettings() {
        return java.util.List.of(mode, renderEngine, theme, background, corners, transparency, headerHeight, moduleHeight, showCounters,
                scrollSpeed, descriptions, pauseGame, renderImages, imageBackground, imageOpacity,
                clientColour, fontColour, accentColour, drawn, scale, rangeSplitClick, resetPositions);
    }

    public static void addTo(kat.respect.b2.module.Module module) {
        module.addPublicSettings(mode, renderEngine, theme, background, corners, transparency, headerHeight, moduleHeight, showCounters,
                scrollSpeed, descriptions, pauseGame, renderImages, imageBackground, imageOpacity,
                clientColour, fontColour, accentColour, drawn, scale, rangeSplitClick, resetPositions);
    }
}
