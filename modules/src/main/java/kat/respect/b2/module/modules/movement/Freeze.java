package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;

public final class Freeze extends Module {

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.STATIONARY);
    private final BooleanSetting disableOnFlag = new BooleanSetting("Disable On Flag", true);
    private final BooleanSetting cancelPong = new BooleanSetting("Cancel Pong", true);

    public enum Mode {
        CANCEL, QUEUE, STATIONARY
    }

    private static final Minecraft mc = Minecraft.getInstance();
    private static final Random RANDOM = new Random();

    private final Deque<Packet<?>> queuedPackets = new ArrayDeque<>();
    private float prevYawOffset = 0;
    private float prevPitchOffset = 0;
    private boolean flushing = false;
    private boolean stationarySending = false;

    public Freeze() {
        super("Freeze", "Suspends client-side position updates and controls outbound movement packet transmission to freeze in mid-air while suppressing server-side movement desync flags", Category.MOVEMENT);
        cancelPong.setVisibility(() -> mode.getValue() == Mode.STATIONARY);
        addSettings(mode, disableOnFlag, cancelPong);
    }

    @Override
    protected void onEnable() {
        queuedPackets.clear();
    }

    @Override
    protected void onDisable() {
        flushQueue();
        queuedPackets.clear();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null) return;
        mc.player.setDeltaMovement(Vec3.ZERO);
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (flushing || stationarySending) return;

        if (event.isReceive()) {
            if (event.getPacket() instanceof ClientboundPlayerPositionPacket) {

                if (disableOnFlag.getValue()) {
                    flushQueue();
                    queuedPackets.clear();
                    setEnabled(false);
                }
            }
            return;
        }

        Packet<?> packet = event.getPacket();
        if (packet == null) return;

        if (packet instanceof ServerboundMovePlayerPacket) {
            event.cancel();
            if (mode.getValue() == Mode.QUEUE) {
                queuedPackets.addLast(packet);
            }
            return;
        }

        if (mode.getValue() == Mode.STATIONARY) {
            handleStationary(event, packet);
            return;
        }

        event.cancel();
        if (mode.getValue() == Mode.QUEUE) {
            queuedPackets.addLast(packet);
        }
    }

    private void handleStationary(PacketEvent event, Packet<?> packet) {
        if (packet instanceof ServerboundPongPacket) {
            if (cancelPong.getValue()) {
                event.cancel();
            }
            return;
        }

        boolean interaction = packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundUseItemOnPacket
                || packet instanceof ServerboundInteractPacket
                || packet instanceof ServerboundAttackPacket;
        if (!interaction) {
            return;
        }

        event.cancel();

        float yaw = mc.player.getYRot();
        float pitch = mc.player.getXRot();
        float yawOffset = nextOffset(prevYawOffset);
        float pitchOffset = nextOffset(prevPitchOffset);
        prevYawOffset = yawOffset;
        prevPitchOffset = pitchOffset;

        stationarySending = true;
        try {
            PacketUtils.send(new ServerboundMovePlayerPacket.Rot(
                    yaw + yawOffset,
                    Mth.clamp(pitch + pitchOffset, -90.0f, 90.0f),
                    mc.player.onGround(),
                    mc.player.horizontalCollision
            ));

            if (packet instanceof ServerboundUseItemPacket useItemPacket) {

                PacketUtils.send(new ServerboundUseItemPacket(
                        useItemPacket.getHand(), useItemPacket.getSequence(), yaw + yawOffset, pitch + pitchOffset
                ));
            } else {
                PacketUtils.send(packet);
            }
        } finally {
            stationarySending = false;
        }
    }

    private void flushQueue() {
        if (queuedPackets.isEmpty()) return;
        flushing = true;
        try {
            while (!queuedPackets.isEmpty()) {
                PacketUtils.send(queuedPackets.pollFirst());
            }
        } finally {
            flushing = false;
        }
    }

    private float nextOffset(float previous) {
        float offset;
        do {
            offset = 0.002f + RANDOM.nextFloat() * 0.008f;
        } while (Math.abs(offset - previous) < 1.0E-6F);
        return offset;
    }
}
