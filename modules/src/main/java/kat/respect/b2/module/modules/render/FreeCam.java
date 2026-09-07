package kat.respect.b2.module.modules.render;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.bridge.FreeLookBridge;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * FreeCam — detaches the render camera from the body and flies it around.
 *
 * The camera hook lives in CameraMixin (position override at the end of
 * {@code Camera#alignWithEntity}); mouse turns are rerouted by FreeLookMixin
 * through the same bridge as FreeLook. Movement keys are read straight from
 * GLFW (raw bound-key state) and the vanilla keybinds are cleared every tick,
 * so the body never moves, jumps or sneaks while the camera is out.
 *
 * The player's real rotation stays frozen while the module is on — nothing is
 * sent to the server.
 */
public class FreeCam extends Module implements FreeLookBridge.Hook {

    private final NumberSetting speed = new NumberSetting("Speed", "Camera speed in blocks/second (sprint doubles it)", 8.0, 0.5, 60.0, 0.5);
    private final NumberSetting sensitivity = new NumberSetting("Sensitivity", "Mouse sensitivity multiplier", 1.0, 0.1, 2.0, 0.05);
    private final BooleanSetting staySneaking = new BooleanSetting("Stay Sneaking",
            "Keep the sneak key held if you were sneaking when enabling", true);

    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;

    private CameraType savedCameraType;
    private boolean cameraTypeForced;
    private boolean sneakOnEnable;
    private long lastFrameMs;

    private static final Minecraft mc = Minecraft.getInstance();

    public FreeCam() {
        super("FreeCam", "Flies a detached camera around the world while the body stays planted — movement and look are client-side only", Category.RENDER);
        addSettings(speed, sensitivity, staySneaking);
        FreeLookBridge.register(this);
    }

    // ------------------------------------------------------------------
    // FreeLookBridge.Hook
    // ------------------------------------------------------------------

    @Override
    public boolean isCameraActive() {
        return isEnabled();
    }

    @Override
    public boolean overridesPosition() {
        return true;
    }

    @Override
    public double getCameraX() {
        return x;
    }

    @Override
    public double getCameraY() {
        return y;
    }

    @Override
    public double getCameraZ() {
        return z;
    }

    @Override
    public float getCameraYaw() {
        return yaw;
    }

    @Override
    public float getCameraPitch() {
        return pitch;
    }

    /** Sensitivity-scaled mouse turn (routed here by FreeLookMixin). */
    @Override
    public void applyTurn(double xDelta, double yDelta) {
        yaw += (float) xDelta * 0.15f * sensitivity.getValueFloat();
        pitch += (float) yDelta * 0.15f * sensitivity.getValueFloat();
        pitch = Mth.clamp(pitch, -90.0f, 90.0f);
    }

    /** Runs once per rendered frame while the module is on (CameraMixin). */
    @Override
    public void onFrame() {
        pollMovementKeys();
        integrate();
    }

    // ------------------------------------------------------------------
    // Movement
    // ------------------------------------------------------------------

    private boolean keyDown(KeyMapping bind) {
        if (bind == null || mc.getWindow() == null) return false;
        try {
            InputConstants.Key key = InputConstants.getKey(bind.saveString());
            if (key == null || key.equals(InputConstants.UNKNOWN)) return false;
            long handle = mc.getWindow().handle();
            if (key.getType() == InputConstants.Type.MOUSE) {
                return GLFW.glfwGetMouseButton(handle, key.getValue()) == GLFW.GLFW_PRESS;
            }
            return GLFW.glfwGetKey(handle, key.getValue()) == GLFW.GLFW_PRESS;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean f3Down() {
        return mc.getWindow() != null && GLFW.glfwGetKey(mc.getWindow().handle(), GLFW.GLFW_KEY_F3) == GLFW.GLFW_PRESS;
    }

    private void pollMovementKeys() {
        boolean active = mc.screen == null && !f3Down();
        double moveX = 0;
        double moveY = 0;
        double moveZ = 0;
        double moveSpeed = speed.getValue().doubleValue() * (keyDown(mc.options.keySprint) ? 2.0 : 1.0);

        Vec3 forward = Vec3.directionFromRotation(0.0f, yaw);
        Vec3 right = Vec3.directionFromRotation(0.0f, yaw + 90.0f);

        if (active && keyDown(mc.options.keyUp)) {
            moveX += forward.x;
            moveZ += forward.z;
        }
        if (active && keyDown(mc.options.keyDown)) {
            moveX -= forward.x;
            moveZ -= forward.z;
        }
        if (active && keyDown(mc.options.keyRight)) {
            moveX += right.x;
            moveZ += right.z;
        }
        if (active && keyDown(mc.options.keyLeft)) {
            moveX -= right.x;
            moveZ -= right.z;
        }
        if (active && keyDown(mc.options.keyJump)) moveY += 1;
        if (active && keyDown(mc.options.keyShift)) moveY -= 1;

        long now = System.currentTimeMillis();
        float dt = (now - lastFrameMs) / 1000.0f;
        lastFrameMs = now;
        if (dt > 0.1f) dt = 0.1f;
        if (dt <= 0.0f) dt = 0.016f;

        x += moveX * moveSpeed * dt;
        y += moveY * moveSpeed * dt;
        z += moveZ * moveSpeed * dt;
    }

    private void integrate() {
        // movement is integrated per-frame in pollMovementKeys; nothing extra needed
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    @Override
    protected void onEnable() {
        if (mc.player == null || mc.level == null) {
            setEnabled(false);
            return;
        }
        // don't fight FreeLook for the same camera
        FreeLook freeLook = FreeLook.get();
        if (freeLook != null && freeLook.isEnabled()) {
            freeLook.setEnabled(false);
        }

        yaw = mc.player.getYRot();
        pitch = mc.player.getXRot();
        Vec3 eye = mc.player.getEyePosition();
        x = eye.x;
        y = eye.y;
        z = eye.z;
        lastFrameMs = System.currentTimeMillis();
        sneakOnEnable = mc.player.isShiftKeyDown();

        CameraType current = mc.options.getCameraType();
        if (current != CameraType.FIRST_PERSON) {
            savedCameraType = current;
            cameraTypeForced = true;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
    }

    @Override
    protected void onDisable() {
        releaseKeys();
        if (cameraTypeForced) {
            mc.options.setCameraType(savedCameraType);
            cameraTypeForced = false;
        }
    }

    /** Clears vanilla movement keybinds every tick so the body never acts on them. */
    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (!isEnabled()) return;

        if (mc.level == null || mc.player == null) {
            setEnabled(false);
            return;
        }
        releaseKeys();
        if (staySneaking.getValue() && sneakOnEnable) {
            mc.options.keyShift.setDown(true);
        }
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
    }

    private void releaseKeys() {
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyJump.setDown(false);
        if (!(staySneaking.getValue() && sneakOnEnable)) {
            mc.options.keyShift.setDown(false);
        }
    }
}
