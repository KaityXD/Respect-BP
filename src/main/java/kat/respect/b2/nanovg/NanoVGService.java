package kat.respect.b2.nanovg;

import kat.respect.b2.util.VulkanUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.lwjgl.nanovg.NanoVG;
import org.lwjgl.nanovg.NanoVGGL3;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Optional;

public class NanoVGService {

    public static final String FONT_NAME = "sans";

    private static long vg = -1L;
    private static boolean attemptedInit = false;
    private static boolean available = false;
    private static boolean fontsLoaded = false;
    private static ByteBuffer fontBuffer;

    public static boolean isAvailable() {
        if (vg != -1L) return true;
        return get() != -1L;
    }

    public static long get() {
        if (vg != -1L) {
            return vg;
        }

        if (VulkanUtil.isVulkan()) {
            available = false;
            return -1L;
        }

        try {
            vg = NanoVGGL3.nvgCreate(NanoVGGL3.NVG_ANTIALIAS | NanoVGGL3.NVG_STENCIL_STROKES);
            if (vg == -1L || vg == 0L) {
                vg = -1L;
                available = false;
                return -1L;
            }
            available = true;
        } catch (Throwable t) {
            vg = -1L;
            available = false;
            return -1L;
        }

        if (!fontsLoaded) {
            loadFonts();
            fontsLoaded = true;
        }
        return vg;
    }

    private static void loadFonts() {
        try {
            Identifier fontId = Identifier.fromNamespaceAndPath("respect-b2", "font/sans.ttf");
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(fontId);
            if (resource.isEmpty()) {
                return;
            }
            InputStream is = resource.get().open();
            byte[] bytes = is.readAllBytes();
            is.close();
            fontBuffer = MemoryUtil.memAlloc(bytes.length);
            fontBuffer.put(bytes).flip();
            NanoVG.nvgCreateFontMem(vg, FONT_NAME, fontBuffer, false);
        } catch (Exception ignored) {
        }
    }
}
