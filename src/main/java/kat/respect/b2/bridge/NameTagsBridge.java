package kat.respect.b2.bridge;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import java.util.List;

public final class NameTagsBridge {

    public static final class Line {
        public final Component text;
        public final int y;

        public Line(Component text, int y) {
            this.text = text;
            this.y = y;
        }
    }

    public interface Hook {
        boolean isEnabled();

        boolean shouldRender(Player player, boolean self);

        List<Line> buildLines(Player player, Component nameTag, Component scoreText);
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
