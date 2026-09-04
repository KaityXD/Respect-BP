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

/**
 * Global move correction. Rotations are spoofed at packet level ({@code ConnectionMixin}), so the
 * server sees a yaw the client never actually turned to. Left alone, the motion the client sends
 * cannot be reproduced from the rotation the server got. This module owns the single global mode
 * every rotation consumer (KillAura, AutoMace, ...) is corrected with.
 */
public class MovementFix extends Module implements kat.respect.b2.bridge.MovementBridge.Hook {

    /** Movement basis and key handling while a rotation is spoofed. */
    public enum Mode {
        /** No correction: keys and movement basis stay on the real yaw, server sees a mismatch. */
        NONE,
        /** Keys rotated by the yaw delta on top of the spoofed basis: you walk where you aimed. */
        SILENT,
        /** Raw keys on the spoofed basis: movement follows the rotation the server sees. */
        STRICT,
        /** The real view follows the aim (LB ChangeLook): no correction needed, walk where you aim. */
        CHANGE_LOOK
    }

    private static final float DEG_TO_RAD = 0.017453292f;

    private static MovementFix instance;

    private static Input rawInput = Input.EMPTY;
    private static boolean inputRewritten = false;

    /** Per-tick override (HitFlick's knockback-displace flick). Beats the module state. */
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
        // On by default, otherwise every silent rotation desyncs movement out of the box.
        setEnabled(true);
    }

    private static MovementFix get() {
        if (instance == null && ModuleManager.INSTANCE != null) {
            instance = ModuleManager.INSTANCE.getModule(MovementFix.class);
        }
        return instance;
    }

    /** The global move correction mode. NONE while the module is toggled off. */
    public static Mode getMode() {
        if (forcedMode != null) return forcedMode;
        MovementFix fix = get();
        return (fix == null || !fix.isEnabled()) ? Mode.NONE : fix.moveCorrection.getValue();
    }

    /**
     * Locks the correction mode for the flick tick (HitFlick). Beats the module toggle — a
     * 180-degree flick with uncorrected motion is an instant simulation flag, so the force
     * is unconditional. Always paired with {@link #clearForcedMode()}.
     */
    public static void forceMode(Mode mode) {
        forcedMode = mode;
    }

    public static void clearForcedMode() {
        forcedMode = null;
    }

    /** True while any silent-rotation system owns the packet yaw. */
    private static boolean hasActiveSilent() {
        return ServerRotationHandler.isHasSilentRotation() || RotationHandler.isSilentActive();
    }

    /** The yaw currently spoofed at packet level — the skidded echo system wins over b2's. */
    private static float getActiveSilentYaw() {
        if (ServerRotationHandler.isHasSilentRotation()) {
            return ServerRotationHandler.getServerYaw();
        }
        return RotationHandler.getSilentYaw();
    }

    /** The pitch currently spoofed at packet level. */
    private static float getActiveSilentPitch() {
        if (ServerRotationHandler.isHasSilentRotation()) {
            return ServerRotationHandler.getServerPitch();
        }
        return RotationHandler.getSilentPitch();
    }

    /** True while a rotation is spoofed and the active mode asks for key/yaw correction. */
    public static boolean isCorrecting() {
        Mode mode = getMode();
        return (mode == Mode.SILENT || mode == Mode.STRICT) && hasActiveSilent();
    }

    /** True while ChangeLook is active: the real view follows the aim. */
    public static boolean isChangeLookActive() {
        return getMode() == Mode.CHANGE_LOOK && hasActiveSilent();
    }

    /** Spoofed yaw minus the yaw the player is really facing. */
    public static float getYawDelta() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !hasActiveSilent()) return 0.0f;
        return RotationHandler.getAngleDifference(getActiveSilentYaw(), mc.player.getYRot());
    }

    /**
     * Yaw every movement calculation should run on. While correcting this is the spoofed yaw, so
     * the motion the client produces is the motion the server can rebuild from the packets it got.
     * ChangeLook uses it too as a belt-and-suspenders (the real yaw is already the aim by then).
     */
    @Override
    public float getMovementYaw(float vanillaYaw) {
        return (isCorrecting() || isChangeLook()) ? getActiveSilentYaw() : vanillaYaw;
    }

    /**
     * SILENT rotates the keys by the yaw delta. Together with the spoofed movement basis from
     * {@link #getMovementYaw(float)} that cancels out to the direction the player intended,
     * snapped to the eight directions vanilla can express. STRICT and NONE pass the keys through.
     */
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

    /** True when the sprint checks should read the raw keys instead of the rewritten ones. */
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

    /**
     * ChangeLook application, run at LOWEST priority so it fires after every module
     * armed its aim this tick. The real view is set to the aim and the restore paths
     * (RotationManager / RotationHandler) are told to leave it alone, so the camera
     * physically looks at the aim and movement follows the view like vanilla — no
     * key correction needed. When the FreeLook module owns the camera, it is steered
     * to the aim as well, so the detached camera (third person etc.) follows the aim
     * too; toggling FreeLook off makes the plain body camera follow instead.
     */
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
