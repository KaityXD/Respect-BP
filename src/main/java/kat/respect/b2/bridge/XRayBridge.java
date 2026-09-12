package kat.respect.b2.bridge;

import net.minecraft.world.level.block.state.BlockState;

public final class XRayBridge {

    public interface Hook {

        boolean isEnabled();

        boolean isVisible(BlockState state);
    }

    private static volatile Hook hook;

    public static void register(Hook h) {
        if (h != null) {
            hook = h;
        }
    }

    public static void unregister(Hook h) {
        if (hook == h) {
            hook = null;
        }
    }

    public static int decide(BlockState state) {
        Hook h = hook;
        if (h == null || !h.isEnabled()) return 0;
        return h.isVisible(state) ? 1 : -1;
    }

    private XRayBridge() {
    }
}
