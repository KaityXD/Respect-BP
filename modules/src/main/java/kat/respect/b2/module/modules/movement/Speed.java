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

public final class Speed extends Module {

    public enum Mode {
        LEGIT, YPORT, BHOP, STRAFE, VULCAN, GRIM, MATRIX, CUSTOM
    }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.BHOP);
    private final NumberSetting speed = new NumberSetting("Speed", 0.45, 0.1, 1.5, 0.05);
    private final NumberSetting acceleration = new NumberSetting("Acceleration", 0.0, -0.1, 0.2, 0.01);
    private final NumberSetting strafeStrength = new NumberSetting("Strafe Strength", 1.0, 0.1, 1.0, 0.05);
    private final BooleanSetting onlyGround = new BooleanSetting("Only Ground", false);
    private final BooleanSetting autoJump = new BooleanSetting("Auto Jump", true);

    private static final Minecraft mc = Minecraft.getInstance();
    private int airTicks = 0;

    public Speed() {
        super("Speed", "Makes you run and move much faster", Category.MOVEMENT);
        acceleration.setVisibility(() -> mode.getValue() == Mode.CUSTOM);
        strafeStrength.setVisibility(() -> mode.getValue() == Mode.CUSTOM || mode.getValue() == Mode.STRAFE);
        speed.setVisibility(() -> mode.getValue() != Mode.LEGIT);
        addSettings(mode, speed, acceleration, strafeStrength, onlyGround, autoJump);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        airTicks = 0;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        airTicks = 0;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mc.player.isPassenger() || mc.player.isFallFlying()) return;

        boolean onGround = mc.player.onGround();
        boolean moving = MovementUtil.isMoving(mc.player);

        if (onGround) {
            airTicks = 0;
        } else {
            airTicks++;
        }

        if (!moving) return;
        if (onlyGround.getValue() && !onGround) return;

        Mode activeMode = mode.getValue();
        float yaw = MovementUtil.getMovementYaw(mc.player);
        double targetSpeed = speed.getValue();

        switch (activeMode) {
            case LEGIT -> {
                if (onGround && autoJump.getValue()) {
                    tryJump(onGround);
                }
            }
            case YPORT -> {
                if (onGround) {
                    if (tryJump(onGround)) {
                        boost(targetSpeed, strafeStrength.getValue(), yaw);
                    }
                } else {
                    mc.player.setDeltaMovement(mc.player.getDeltaMovement().x, -1.0, mc.player.getDeltaMovement().z);
                }
            }
            case BHOP -> {
                if (onGround) {
                    if (tryJump(onGround)) {
                        double jumpSpeed = Math.max(targetSpeed, 0.42);
                        boost(jumpSpeed, 1.0, yaw);
                    }
                } else {
                    double currentSpeed = MovementUtil.horizontalSpeed(mc.player);
                    double maintained = Math.max(currentSpeed * 0.985, 0.28);
                    mc.player.setDeltaMovement(MovementUtil.withStrafe(
                            mc.player.getDeltaMovement(), maintained, 1.0, yaw
                    ));
                }
            }
            case STRAFE -> {
                if (onGround && autoJump.getValue()) {
                    tryJump(onGround);
                }
                double curSpeed = Math.max(MovementUtil.horizontalSpeed(mc.player), targetSpeed);
                mc.player.setDeltaMovement(MovementUtil.withStrafe(
                        mc.player.getDeltaMovement(), curSpeed, strafeStrength.getValue(), yaw
                ));
            }
            case VULCAN -> {
                if (onGround) {
                    if (tryJump(onGround)) {
                        Vec3 motion = mc.player.getDeltaMovement();
                        mc.player.setDeltaMovement(MovementUtil.withStrafe(motion, 0.48, 1.0, yaw));
                    }
                } else {
                    if (airTicks == 1) {
                        Vec3 motion = mc.player.getDeltaMovement();
                        mc.player.setDeltaMovement(motion.x * 1.05, motion.y, motion.z * 1.05);
                    }
                }
            }
            case GRIM -> {
                if (onGround) {
                    if (autoJump.getValue() && tryJump(onGround)) {
                        Vec3 motion = mc.player.getDeltaMovement();
                        double grimSpeed = Math.min(targetSpeed, 0.38);
                        mc.player.setDeltaMovement(MovementUtil.withStrafe(motion, grimSpeed, 0.95, yaw));
                    }
                } else {
                    double hSpeed = MovementUtil.horizontalSpeed(mc.player);
                    if (hSpeed > 0.05) {
                        mc.player.setDeltaMovement(MovementUtil.withStrafe(
                                mc.player.getDeltaMovement(), hSpeed, 0.7, yaw
                        ));
                    }
                }
            }
            case MATRIX -> {
                if (onGround) {
                    if (tryJump(onGround)) {
                        boost(Math.max(targetSpeed, 0.43), 1.0, yaw);
                    }
                } else if (airTicks == 1) {
                    Vec3 motion = mc.player.getDeltaMovement();
                    mc.player.setDeltaMovement(motion.x * 1.03, motion.y, motion.z * 1.03);
                }
            }
            case CUSTOM -> {
                if (onGround) {
                    if (tryJump(onGround)) {
                        boost(targetSpeed, strafeStrength.getValue(), yaw);
                    }
                } else {
                    accelerate();
                }
            }
        }
    }

    private boolean tryJump(boolean onGround) {
        if (!onGround) return false;
        if (mc.player.isInLiquid() || mc.player.onClimbable() || mc.player.isHandsBusy()) return false;
        mc.player.jumpFromGround();
        return true;
    }

    private void boost(double spd, double strength, float yaw) {
        mc.player.setDeltaMovement(MovementUtil.withStrafe(
                mc.player.getDeltaMovement(), spd, strength, yaw
        ));
    }

    private void accelerate() {
        Vec3 motion = mc.player.getDeltaMovement();
        float factor = 1.0f + acceleration.getValueFloat();
        mc.player.setDeltaMovement(motion.x * factor, motion.y, motion.z * factor);
    }
}
