package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.MovementUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Speed — port of LiquidBounce's ModuleSpeed (LegitHop / YPort / Custom essence).
 *
 * LEGIT: auto-jumps while moving on the ground. YPORT: auto-jump plus a downward pull
 * in the air and a strafe boost right after the jump (classic NCP-style). CUSTOM adds
 * horizontal acceleration and a configurable strafe strength on top. The boost is
 * aimed at the corrected movement yaw, so it stays consistent with silent rotations.
 */
public final class Speed extends Module {

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.YPORT);
    private final NumberSetting speed = new NumberSetting("Speed", 0.4, 0.1, 1.0, 0.05);
    private final NumberSetting acceleration = new NumberSetting("Acceleration", 0.0, -0.1, 0.2, 0.01);
    private final NumberSetting strafeStrength = new NumberSetting("Strafe Strength", 1.0, 0.1, 1.0, 0.05);
    private final BooleanSetting onlyGround = new BooleanSetting("Only Ground", false);

    public enum Mode {
        LEGIT, YPORT, CUSTOM
    }

    private static final Minecraft mc = Minecraft.getInstance();

    public Speed() {
        super("Speed", "Amplifies horizontal movement velocity and optimizes ground-friction transitions using strafe algorithms and Y-Port packet timing tailored to evade movement prediction checks", Category.MOVEMENT);
        acceleration.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        strafeStrength.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        addSettings(mode, speed, acceleration, strafeStrength, onlyGround);
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mc.player.isPassenger() || mc.player.isFallFlying()) return;

        boolean onGround = mc.player.onGround();
        boolean moving = MovementUtil.isMoving(mc.player);
        if (!moving) return;
        if (onlyGround.getValue() && !onGround) return;

        Mode activeMode = mode.getValue();
        if (activeMode == Mode.LEGIT) {
            tryJump(onGround);
            return;
        }

        if (onGround) {
            if (tryJump(onGround) && (activeMode == Mode.YPORT || activeMode == Mode.CUSTOM)) {
                boost();
            }
        } else {
            // Downward pull keeps the fall short (classic NCP hop).
            mc.player.setDeltaMovement(mc.player.getDeltaMovement().x, -1.0, mc.player.getDeltaMovement().z);
            if (activeMode == Mode.CUSTOM) {
                accelerate();
            }
        }
    }

    private boolean tryJump(boolean onGround) {
        if (!onGround) return false;
        if (mc.player.isInLiquid() || mc.player.onClimbable() || mc.player.isHandsBusy()) return false;
        mc.player.jumpFromGround();
        return true;
    }

    /** Snaps the horizontal motion to the (corrected) movement direction at the boost speed. */
    private void boost() {
        float yaw = MovementUtil.getMovementYaw(mc.player);
        mc.player.setDeltaMovement(MovementUtil.withStrafe(
                mc.player.getDeltaMovement(), speed.getValue(), strafeStrength.getValue(), yaw
        ));
    }

    private void accelerate() {
        Vec3 motion = mc.player.getDeltaMovement();
        float factor = 1.0f + acceleration.getValueFloat();
        mc.player.setDeltaMovement(motion.x * factor, motion.y, motion.z * factor);
    }
}
