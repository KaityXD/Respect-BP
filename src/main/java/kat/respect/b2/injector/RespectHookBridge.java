package kat.respect.b2.injector;

import kat.respect.b2.RespectB2;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.MotionEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;

/**
 * Bridge providing runtime hook dispatchers for injected client execution.
 */
public final class RespectHookBridge {

    private RespectHookBridge() {}

    public static void onClientTick() {
        try {
            RespectB2.getInstance().onUpdate();
        } catch (Throwable t) {
            // Keep game running even if an unhandled module exception occurs
        }
    }

    public static void onSendMovementPacketsHead(Object playerObj) {
        try {
            if (playerObj instanceof LocalPlayer player) {
                EventBus.INSTANCE.post(new MotionEvent(MotionEvent.State.PRE,
                        player.getX(), player.getY(), player.getZ(),
                        player.getYRot(), player.getXRot(), player.onGround()));
            }
        } catch (Throwable ignored) {}
    }

    public static void onSendMovementPacketsTail(Object playerObj) {
        try {
            if (playerObj instanceof LocalPlayer player) {
                EventBus.INSTANCE.post(new MotionEvent(MotionEvent.State.POST,
                        player.getX(), player.getY(), player.getZ(),
                        player.getYRot(), player.getXRot(), player.onGround()));
            }
        } catch (Throwable ignored) {}
    }

    public static void onSetScreen(Object screenObj) {
        try {
            if (screenObj instanceof Screen screen) {
                // Hook screen changes if needed
            }
        } catch (Throwable ignored) {}
    }
}
