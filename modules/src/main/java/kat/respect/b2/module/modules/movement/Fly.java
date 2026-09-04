package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.MovementUtil;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.phys.Vec3;

/**
 * Fly — two flavours:
 *
 * VANILLA: creative-style flight. The flying ability flag is set client-side and
 * re-announced to the server with an abilities packet, and the flying speed is
 * scaled by the Speed setting (1.0 = vanilla creative speed). Up/down comes from
 * the vanilla jump/shift handling.
 *
 * VELOCITY: pure motion spoofing. Every tick the delta movement is set from the
 * pressed keys (jump = up, shift = down) at the configured speeds, and the move
 * packets claim onGround so the server keeps applying gravity-free positions.
 * Works without any fly permission.
 */
public final class Fly extends Module {

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.VELOCITY);
    private final NumberSetting speed = new NumberSetting("Speed", 1.0, 0.1, 5.0, 0.05);
    private final NumberSetting verticalSpeed = new NumberSetting("Vertical Speed", 1.0, 0.1, 5.0, 0.05);
    private final BooleanSetting antiKick = new BooleanSetting("AntiKick", "Nudge down periodically so the server's fly timer resets", true);

    public enum Mode {
        VANILLA, VELOCITY
    }

    private static final Minecraft mc = Minecraft.getInstance();

    private boolean prevFlying = false;
    private float prevFlySpeed = 0.05F;
    private int kickTicks = 0;

    public Fly() {
        super("Fly", "Enables sustained aerial flight through direct motion vector manipulation and periodic micro-fall packet pulses to bypass vanilla and anti-cheat floating checks", Category.MOVEMENT);
        addSettings(mode, speed, verticalSpeed, antiKick);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        kickTicks = 0;
        if (mc.player != null) {
            Abilities abilities = mc.player.getAbilities();
            prevFlying = abilities.flying;
            prevFlySpeed = abilities.getFlyingSpeed();
        }
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        restoreFlying();
    }

    private void restoreFlying() {
        if (mc.player == null) return;
        Abilities abilities = mc.player.getAbilities();
        abilities.flying = prevFlying;
        abilities.setFlyingSpeed(prevFlySpeed);
        PacketUtils.sendAbilities();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mc.player.isPassenger() || mc.player.isFallFlying()) return;

        if (mode.getValue() == Mode.VANILLA) {
            handleVanilla();
        } else {
            handleVelocity(event);
        }
    }

    private void handleVanilla() {
        Abilities abilities = mc.player.getAbilities();
        if (!abilities.flying) {
            abilities.flying = true;
            PacketUtils.sendAbilities();
        }
        abilities.setFlyingSpeed((float) (speed.getValue() * 0.05));
    }

    private void handleVelocity(MotionEvent event) {
        Abilities abilities = mc.player.getAbilities();
        if (abilities.flying && !prevFlying) {
            abilities.flying = false;
            PacketUtils.sendAbilities();
        }

        double y;
        if (mc.options.keyJump.isDown()) {
            y = verticalSpeed.getValue();
            kickTicks = 0;
        } else if (mc.options.keyShift.isDown()) {
            y = -verticalSpeed.getValue();
            kickTicks = 0;
        } else if (antiKick.getValue() && ++kickTicks > 20) {
            y = -0.04;
            kickTicks = 0;
        } else {
            y = mc.player.getDeltaMovement().y;
        }

        double x = 0.0;
        double z = 0.0;
        if (MovementUtil.isMoving(mc.player)) {
            double rad = Math.toRadians(MovementUtil.getMovementYaw(mc.player));
            x = -Math.sin(rad) * speed.getValue();
            z = Math.cos(rad) * speed.getValue();
        }

        mc.player.setDeltaMovement(x, y, z);
        event.setOnGround(true);
    }
}
