package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

public final class Blink extends Module {

    private final BooleanSetting cancelOnFlag = new BooleanSetting("Cancel On Flag",
            "Disable Blink when the server teleports you", true);
    private final BooleanSetting allowRotations = new BooleanSetting("Allow Rotations",
            "Let rotation-only packets through while blinking", false);
    private final NumberSetting maxDuration = new NumberSetting("Max Duration",
            "Automatically flush after this many seconds (0 = unlimited)", 10.0, 0.0, 60.0, 1.0);

    private boolean flushing;
    private int ticks;

    public Blink() {
        super("Blink", "Holds your movement packets, then teleports you when you stop", Category.MOVEMENT);
        addSettings(cancelOnFlag, allowRotations, maxDuration);
    }

    @Override
    protected void onEnable() {
        flushing = false;
        ticks = 0;
    }

    @Override
    protected void onDisable() {
        flush();
    }

    private void flush() {
        if (mc.player == null || mc.level == null) return;
        flushing = true;
        try {
            PacketUtils.sendPositionAndRotation(
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    mc.player.getYRot(), mc.player.getXRot(),
                    mc.player.onGround());
        } finally {
            flushing = false;
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (maxDuration.getValue() <= 0.0) return;
        ticks++;
        if (ticks >= maxDuration.getValue() * 20.0) {
            setEnabled(false);
        }
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (mc.player == null) return;

        if (event.isReceive()) {
            if (event.getPacket() instanceof ClientboundPlayerPositionPacket && cancelOnFlag.getValue()) {
                setEnabled(false);
            }
            return;
        }

        if (flushing) return;
        Packet<?> packet = event.getPacket();
        if (packet instanceof ServerboundMovePlayerPacket move) {
            if (allowRotations.getValue() && !move.hasPosition() && move.hasRotation()) return;
            event.cancel();
        }
    }
}
