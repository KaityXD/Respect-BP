package kat.respect.b2.module.modules.render;

import kat.respect.b2.bridge.ZoomBridge;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

import java.util.List;

public class Zoom extends Module implements ZoomBridge.Hook {

    private static final Minecraft mc = Minecraft.getInstance();

    // Mode & Factor
    private final ModeSetting mode = new ModeSetting("Mode", "Zoom key behavior", "Hold", List.of("Hold", "Toggle"));
    private final NumberSetting zoomFactor = new NumberSetting("Zoom Factor", "Magnification level when zoomed", 4.0, 1.2, 50.0, 0.1);
    private final NumberSetting minFov = new NumberSetting("Min FOV", "Minimum field of view floor in degrees", 3.0, 1.0, 30.0, 1.0);

    // Smooth Transitions & Easing (Zume math)
    private final BooleanSetting smoothZoom = new BooleanSetting("Smooth Zoom", "Smoothly eases FOV into zoom", true);
    private final NumberSetting transitionMs = new NumberSetting("Transition Time", "Duration of zoom animation in milliseconds", 150.0, 0.0, 600.0, 10.0);
    private final ModeSetting easingType = new ModeSetting("Easing", "Transition curve equation", "Out", List.of("Out", "In", "InOut", "Linear"));
    private final NumberSetting easingExponent = new NumberSetting("Easing Exponent", "Exponent curve strength", 4.0, 1.0, 8.0, 0.5);

    // Dynamic Scroll Zooming
    private final BooleanSetting scrollZoom = new BooleanSetting("Scroll Zoom", "Use mouse scroll wheel to zoom further in or out", true);
    private final NumberSetting scrollSensitivity = new NumberSetting("Scroll Step", "Zoom factor change per mouse wheel notch", 0.5, 0.1, 2.0, 0.1);

    // Mouse Aim Scaling
    private final BooleanSetting scaleSensitivity = new BooleanSetting("Scale Sensitivity", "Reduces mouse sensitivity proportionally to zoom FOV", true);
    private final NumberSetting sensitivityFloor = new NumberSetting("Sensitivity Floor", "Lowest allowed mouse sensitivity multiplier", 0.25, 0.05, 1.0, 0.05);

    // Cinematic & Third Person
    private final BooleanSetting cinematicCamera = new BooleanSetting("Cinematic Camera", "Engages smooth camera movement while zooming", true);
    private final BooleanSetting thirdPersonZoom = new BooleanSetting("Third Person Zoom", "Adjusts camera distance when in third-person view", true);
    private final NumberSetting thirdPersonDistance = new NumberSetting("Third Person Dist", "Target camera distance in blocks for third person", 15.0, 1.0, 30.0, 0.5);

    // Runtime state
    private boolean wasSmoothCameraEnabled = false;
    private double currentProgress = 0.0; // 0.0 (normal) to 1.0 (fully zoomed)
    private double dynamicZoomOffset = 0.0;
    private long startTimestamp = 0L;
    private double fromProgress = 0.0;
    private double targetProgress = 0.0;

    public Zoom() {
        super("Zoom", "Over-engineered smooth cinematic zoom with scroll adjustments", Category.RENDER);
        addSettings(mode, zoomFactor, minFov, smoothZoom, transitionMs, easingType, easingExponent,
                scrollZoom, scrollSensitivity, scaleSensitivity, sensitivityFloor,
                cinematicCamera, thirdPersonZoom, thirdPersonDistance);
    }

    @Override
    public void onEnable() {
        ZoomBridge.register(this);
        dynamicZoomOffset = 0.0;
        if (mc.options != null) {
            wasSmoothCameraEnabled = mc.options.smoothCamera;
            if (cinematicCamera.getValue()) {
                mc.options.smoothCamera = true;
            }
        }
        startTransition(1.0);
    }

    @Override
    public void onDisable() {
        ZoomBridge.unregister(this);
        dynamicZoomOffset = 0.0;
        if (mc.options != null && cinematicCamera.getValue()) {
            mc.options.smoothCamera = wasSmoothCameraEnabled;
        }
        currentProgress = 0.0;
        targetProgress = 0.0;
    }

    private void startTransition(double target) {
        if (!smoothZoom.getValue() || transitionMs.getValue() <= 0.0) {
            currentProgress = target;
            fromProgress = target;
            targetProgress = target;
            startTimestamp = 0L;
            return;
        }
        fromProgress = currentProgress;
        targetProgress = target;
        startTimestamp = System.currentTimeMillis();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled()) return;

        // Check if hold mode and key was released
        if (mode.isMode("Hold")) {
            int bind = getKey();
            if (bind != 0 && !isKeyDown(bind)) {
                setEnabled(false);
                return;
            }
        }

        updateAnimation();
    }

    @EventHandler
    public void onRender2D(Render2DEvent event) {
        if (!isEnabled()) return;
        updateAnimation();
    }

    private void updateAnimation() {
        if (smoothZoom.getValue() && startTimestamp > 0L) {
            double duration = Math.max(1.0, transitionMs.getValue());
            double elapsed = System.currentTimeMillis() - startTimestamp;
            double t = Mth.clamp(elapsed / duration, 0.0, 1.0);
            double eased = applyEasing(t, easingExponent.getValue());
            currentProgress = fromProgress + (targetProgress - fromProgress) * eased;
            if (t >= 1.0) {
                startTimestamp = 0L;
                currentProgress = targetProgress;
            }
        } else {
            currentProgress = targetProgress;
        }
    }

    private double applyEasing(double progress, double exponent) {
        String type = easingType.getValue();
        return switch (type) {
            case "In" -> Math.pow(progress, exponent);
            case "Out" -> 1.0 - Math.pow(1.0 - progress, exponent);
            case "InOut" -> progress < 0.5
                    ? Math.pow(2.0, exponent - 1.0) * Math.pow(progress, exponent)
                    : 1.0 - Math.pow(-2.0 * progress + 2.0, exponent) / 2.0;
            default -> progress; // Linear
        };
    }

    private double getEffectiveZoomFactor() {
        double base = zoomFactor.getValue() + dynamicZoomOffset;
        return Math.max(1.1, Math.min(50.0, base));
    }

    @Override
    public boolean isZoomActive() {
        return isEnabled() && currentProgress > 0.001;
    }

    @Override
    public double getFov(double originalFov) {
        if (!isZoomActive() || isThirdPerson()) {
            return originalFov;
        }

        double factor = getEffectiveZoomFactor();
        double targetFov = Math.max(minFov.getValue(), originalFov / factor);

        // Interpolate between original FOV and target FOV based on current animated progress
        return originalFov + (targetFov - originalFov) * currentProgress;
    }

    @Override
    public boolean shouldScaleSensitivity() {
        return isEnabled() && scaleSensitivity.getValue() && currentProgress > 0.01 && !isThirdPerson();
    }

    @Override
    public double getSensitivityScale() {
        if (!shouldScaleSensitivity()) return 1.0;
        double factor = getEffectiveZoomFactor();
        double scaledRatio = 1.0 / (1.0 + (factor - 1.0) * currentProgress);
        return Math.max(sensitivityFloor.getValue(), Math.min(1.0, scaledRatio));
    }

    @Override
    public boolean onMouseScroll(double vertical) {
        if (!isEnabled() || !scrollZoom.getValue() || vertical == 0.0) {
            return false;
        }

        double step = scrollSensitivity.getValue() * Math.signum(vertical);
        dynamicZoomOffset = Mth.clamp(dynamicZoomOffset + step, -(zoomFactor.getValue() - 1.1), 50.0 - zoomFactor.getValue());
        return true;
    }

    @Override
    public boolean isThirdPersonActive() {
        return isEnabled() && thirdPersonZoom.getValue() && isThirdPerson();
    }

    @Override
    public double getThirdPersonDistance(double original) {
        if (!isThirdPersonActive()) return original;
        double target = thirdPersonDistance.getValue();
        return original + (target - original) * currentProgress;
    }

    private boolean isThirdPerson() {
        return mc.options != null && mc.options.getCameraType() != CameraType.FIRST_PERSON;
    }

    private boolean isKeyDown(int key) {
        if (key == 0) return false;
        long window = mc.getWindow().handle();
        if (key < 0) {
            // Mouse button
            return org.lwjgl.glfw.GLFW.glfwGetMouseButton(window, -key - 1) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        }
        return org.lwjgl.glfw.GLFW.glfwGetKey(window, key) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
    }
}
