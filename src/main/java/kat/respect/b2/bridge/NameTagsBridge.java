package kat.respect.b2.bridge;

import net.minecraft.world.entity.player.Player;

public final class NameTagsBridge {

    public interface Hook {
        boolean isEnabled();

        boolean shouldHide(Player player, boolean self);
    }

    private static volatile Hook hook;

    public static void register(Hook h) {
        hook = h;
    }

    public static void unregister(Hook h) {
        if (hook == h) hook = null;
    }

    public static Hook get() {
        return hook;
    }

    private NameTagsBridge() {
    }
}
