package kat.respect.b2.module.modules.movement;

import kat.respect.b2.bridge.FreeLookBridge;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;

public class MovementFix extends Module implements kat.respect.b2.bridge.MovementBridge.Hook {

    public enum Mode {

        NONE,

        SILENT,

        STRICT,

        CHANGE_LOOK
    }

    private static final float DEG_TO_RAD = 0.017453292f;

    private static MovementFix instance;

    private static Input rawInput = Input.EMPTY;
    private static boolean inputRewritten = false;

    private static Mode forcedMode = null;

    private final EnumSetting<Mode> moveCorrection = new EnumSetting<>("Move Correction",
            "NONE: no correction. SILENT: keep walking where you look. STRICT: movement follows the spoofed rotation. CHANGE_LOOK: the real view follows the aim, no correction needed.",
            Mode.SILENT);
    private final BooleanSetting sprintFix = new BooleanSetting("Sprint Fix",
            "Keeps sprint alive when SILENT rewrites forward into a strafe.", true);

    public MovementFix() {
        super("MovementFix", "Recomputes movement input vectors relative to silent server-side rotations to prevent GrimAC and Matrix strafe-direction simulation desync flags", Category.MOVEMENT);
        sprintFix.setVisibility(() -> moveCorrection.getValue() == Mode.SILENT);
        addSettings(moveCorrection, sprintFix);
        instance = this;
        kat.respect.b2.bridge.MovementBridge.register(this);

        setEnabled(true);
    }

    private static MovementFix get() {
        if (instance == null && ModuleManager.INSTANCE != null) {
            instance = ModuleManager.INSTANCE.getModule(MovementFix.class);
        }
        return instance;
    }

    public static Mode getMode() {
        if (forcedMode != null) return forcedMode;
        MovementFix fix = get();
        return (fix == null || !fix.isEnabled()) ? Mode.NONE : fix.moveCorrection.getValue();
    }

    public static void forceMode(Mode mode) {
        forcedMode = mode;
    }

    public static void clearForcedMode() {
        forcedMode = null;
    }

    private static boolean hasActiveSilent() {
        return ServerRotationHandler.isHasSilentRotation() || RotationHandler.isSilentActive();
    }

    private static float getActiveSilentYaw() {
        if (ServerRotationHandler.isHasSilentRotation()) {
            return ServerRotationHandler.getServerYaw();
        }
        return RotationHandler.getSilentYaw();
    }

    private static float getActiveSilentPitch() {
        if (ServerRotationHandler.isHasSilentRotation()) {
            return ServerRotationHandler.getServerPitch();
        }
        return RotationHandler.getSilentPitch();
    }

    public static boolean isCorrecting() {
        Mode mode = getMode();
        return (mode == Mode.SILENT || mode == Mode.STRICT) && hasActiveSilent();
    }

    public static boolean isChangeLookActive() {
        return getMode() == Mode.CHANGE_LOOK && hasActiveSilent();
    }

    public static float getYawDelta() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !hasActiveSilent()) return 0.0f;
        return RotationHandler.getAngleDifference(getActiveSilentYaw(), mc.player.getYRot());
    }

    @Override
    public float getMovementYaw(float vanillaYaw) {
        return (isCorrecting() || isChangeLook()) ? getActiveSilentYaw() : vanillaYaw;
    }

    @Override
    public Input correctInput(Input original) {
        rawInput = original;
        inputRewritten = false;

        if (getMode() != Mode.SILENT || !hasActiveSilent()) return original;
        if (Minecraft.getInstance().player == null) return original;

        float rad = -getYawDelta() * DEG_TO_RAD;
        float cos = Mth.cos(rad);
        float sin = Mth.sin(rad);

        float x = (original.left() ? 1.0f : 0.0f) - (original.right() ? 1.0f : 0.0f);
        float z = (original.forward() ? 1.0f : 0.0f) - (original.backward() ? 1.0f : 0.0f);

        int sideways = Math.round(x * cos - z * sin);
        int forward = Math.round(z * cos + x * sin);

        Input corrected = new Input(
                forward > 0,
                forward < 0,
                sideways > 0,
                sideways < 0,
                original.jump(),
                original.shift(),
                original.sprint()
        );

        inputRewritten = !corrected.equals(original);
        return corrected;
    }

    @Override
    public boolean shouldKeepSprint() {
        return isEnabled() && sprintFix.getValue() && inputRewritten;
    }

    @Override
    public boolean rawHasForwardImpulse() {
        return rawInput.forward() && !rawInput.backward();
    }

    @Override
    public boolean isSprintFixActive() {
        return isEnabled() && sprintFix.getValue();
    }

    @Override
    public boolean isChangeLook() {
        return isChangeLookActive();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (!isChangeLook()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        float yaw = getActiveSilentYaw();
        float pitch = Mth.clamp(getActiveSilentPitch(), -90.0f, 90.0f);
        mc.player.setYRot(yaw);
        mc.player.yHeadRot = yaw;
        mc.player.setXRot(pitch);

        if (FreeLookBridge.isActive()) {
            FreeLookBridge.steerCamera(yaw, pitch);
        }
    }

    @Override
    protected void onDisable() {
        rawInput = Input.EMPTY;
        inputRewritten = false;
    }
}
