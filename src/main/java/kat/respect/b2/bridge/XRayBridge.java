package kat.respect.b2.bridge;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Framework hook so mixins can drive the remote XRay module without a
 * compile-time reference to its class. The module registers itself on load.
 */
public final class XRayBridge {

    public interface Hook {
        /** True when xray is active and the render hook should apply. */
        boolean isEnabled();

        /** True when this block should stay visible while xray is on. */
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

    /**
     * Face-cull decision for {@code ModelBlockRenderer#shouldRenderFace}.
     * 1 = force-render the face, -1 = force-hide it, 0 = vanilla decides.
     */
    public static int decide(BlockState state) {
        Hook h = hook;
        if (h == null || !h.isEnabled()) return 0;
        return h.isVisible(state) ? 1 : -1;
    }

    private XRayBridge() {
    }
}
