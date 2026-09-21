package kat.respect.b2.render.mobile;

import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Vector4i;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.Stack;

import static org.lwjgl.opengl.GL33.*;

public class MobileDraw2D {

    private static MobileDraw2D INSTANCE;

    public static final int CAMERA_UBO_BINDING = 7;
    private static float z = 0.001f;
    private static final float D_Z = 0.001f;

    public static float nextZ() {
        return z += D_Z;
    }

    private final int ubo;
    private final MobileRoundedRect roundedRect;
    private final MobileRoundedOutline roundedOutline;
    private final MobileShadow roundedShadow;
    private final MobileFont mobileFont;
    private final MobileLiquidGlass liquidGlass;
    private final MobileSBPicker sbPicker;
    private final MobileHueSlider hueSlider;
    private final MobileAlphaSlider alphaSlider;
    private final MobileBlur mobileBlur;
    private final MobileRoundedImage roundedImage;
    private final MobileCrossTexture blurResult = new MobileCrossTexture();
    private final Stack<Vector4i> scissorStack = new Stack<>();

    private MobileGlState state;
    private boolean inFrame = false;
    private boolean blurRequested = false;

    private MobileDraw2D() {
        roundedRect = new MobileRoundedRect();
        roundedOutline = new MobileRoundedOutline();
        roundedShadow = new MobileShadow();
        mobileFont = new MobileFont();
        liquidGlass = new MobileLiquidGlass();
        sbPicker = new MobileSBPicker();
        hueSlider = new MobileHueSlider();
        alphaSlider = new MobileAlphaSlider();
        mobileBlur = new MobileBlur();
        roundedImage = new MobileRoundedImage();

        ubo = glGenBuffers();
        glBindBuffer(GL_UNIFORM_BUFFER, ubo);
        glBufferData(GL_UNIFORM_BUFFER, 64L, GL_DYNAMIC_DRAW);
        glBindBufferBase(GL_UNIFORM_BUFFER, CAMERA_UBO_BINDING, ubo);
        glBindBuffer(GL_UNIFORM_BUFFER, 0);
    }

    public static MobileDraw2D getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new MobileDraw2D();
        }
        return INSTANCE;
    }

    public MobileCrossTexture getBlurResult() {
        return blurResult;
    }

    public void cleanup() {
        roundedRect.cleanup();
        roundedOutline.cleanup();
        roundedShadow.cleanup();
        mobileFont.cleanup();
        liquidGlass.cleanup();
        sbPicker.cleanup();
        hueSlider.cleanup();
        alphaSlider.cleanup();
        mobileBlur.cleanup();
        roundedImage.cleanup();
        if (ubo != 0) glDeleteBuffers(ubo);
    }

    public void computeBlur() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getMainRenderTarget() == null) return;
        var target = mc.getMainRenderTarget();
        if (target.width <= 0 || target.height <= 0) return;
        var src = MobileCrossTexture.from(target);
        this.blurResult.glId = mobileBlur.blur(src, target.width, target.height, 3, 1f);
        this.blurRequested = false;
    }

    public void requestBlur() {
        this.blurRequested = true;
    }

    public boolean needsBlur() {
        return blurRequested;
    }

    public void beginFrame(Matrix4f proj) {
        if (inFrame) {
            flush();
        } else {
            state = new MobileGlState();
            inFrame = true;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getWindow() != null) {
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glViewport(0, 0, mc.getWindow().getWidth(), mc.getWindow().getHeight());
        }

        glBindSampler(0, 0);
        glBindSampler(8, 0);
        glBindSampler(9, 0);

        updateProjection(proj);
        z = 0f;

        glDisable(GL_CULL_FACE);
        glEnable(GL_BLEND);
        glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        glDisable(GL_DEPTH_TEST);
        glDepthMask(false);
        // The game can leave scissor/color-mask state behind that would clip or hide the GUI.
        glDisable(GL_SCISSOR_TEST);
        glColorMask(true, true, true, true);
    }

    public void updateProjection(Matrix4f proj) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buf = stack.malloc(64);
            proj.get(buf);
            glBindBuffer(GL_UNIFORM_BUFFER, ubo);
            glBufferSubData(GL_UNIFORM_BUFFER, 0, buf);
            glBindBufferBase(GL_UNIFORM_BUFFER, CAMERA_UBO_BINDING, ubo);
            glBindBuffer(GL_UNIFORM_BUFFER, 0);
        }
    }

    public void endFrame() {
        if (!inFrame) return;
        flush();

        if (!scissorStack.isEmpty()) {
            scissorStack.clear();
            glDisable(GL_SCISSOR_TEST);
        }

        glBindVertexArray(0);
        glUseProgram(0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glBindBuffer(GL_UNIFORM_BUFFER, 0);
        glBindTexture(GL_TEXTURE_2D, 0);

        if (state != null) {
            state.restore();
            state = null;
        }
        inFrame = false;
    }

    public void flush() {
        roundedShadow.flush();
        roundedRect.flush();
        if (blurResult.glId > 0) {
            liquidGlass.flush(blurResult.glId);
        } else {
            liquidGlass.flush();
        }
        sbPicker.flush();
        hueSlider.flush();
        alphaSlider.flush();
        roundedOutline.flush();
        mobileFont.flush();
    }

    public void rect(Matrix4f model, float x, float y, float w, float h, float radius, int color) {
        roundedRect.addRect(model, x, y, w, h, radius, color, nextZ());
    }

    public void rect(Matrix4f model, float x, float y, float w, float h, float r1, float r2, float r3, float r4, int color) {
        roundedRect.addRect(model, x, y, w, h, r1, r2, r3, r4, color, nextZ());
    }

    public void rect(Matrix4f model, float x, float y, float w, float h, float r1, float r2, float r3, float r4,
                     int c1, int c2, int c3, int c4) {
        roundedRect.addRect(model, x, y, w, h, r1, r2, r3, r4, c1, c2, c3, c4, nextZ());
    }

    public void liquidGlass(Matrix4f model, float x, float y, float w, float h, float radius, int tint, float refractionStrength) {
        liquidGlass.add(model, x, y, w, h, radius, radius, radius, radius, tint, refractionStrength, nextZ());
    }

    public void sbPicker(Matrix4f model, float x, float y, float w, float h, float hue) {
        sbPicker.picker(model, x, y, w, h, hue, nextZ());
    }

    public void hueSlider(Matrix4f model, float x, float y, float w, float h) {
        hueSlider.slider(model, x, y, w, h, nextZ());
    }

    public void alphaSlider(Matrix4f model, float x, float y, float w, float h, float r, float g, float b) {
        alphaSlider.slider(model, x, y, w, h, r, g, b, nextZ());
    }

    public void outline(Matrix4f model, float x, float y, float w, float h, float radius, float thickness, int color) {
        roundedOutline.addOutline(model, x, y, w, h, radius, thickness, color, nextZ());
    }

    public void shadow(Matrix4f model, float x, float y, float w, float h, float radius, float shadowRadius, int color) {
        roundedShadow.addShadow(model, x, y, w, h, radius, shadowRadius, color, nextZ());
    }

    public void image(Matrix4f model, int textureId, float x, float y, float w, float h, float radius, float alpha) {
        flush();
        roundedImage.draw(model, textureId, x, y, w, h, radius, alpha, nextZ());
    }

    public void text(Matrix4f model, String text, float x, float y, float size, int color, int align) {
        mobileFont.drawString(model, text, x, y, size, color, align, nextZ());
    }

    public MobileFont getFont() {
        return mobileFont;
    }

    public void pushScissor(float x, float y, float width, float height) {
        flush();
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) return;
        double scale = mc.getWindow().getGuiScale();
        int sx = (int) Math.floor(x * scale);
        int sy = (int) Math.floor((mc.getWindow().getGuiScaledHeight() - (y + height)) * scale);
        int sw = (int) Math.ceil(width * scale);
        int sh = (int) Math.ceil(height * scale);

        Vector4i current = new Vector4i(sx, sy, sw, sh);
        if (!scissorStack.isEmpty()) {
            current = intersect(scissorStack.peek(), current);
        }
        scissorStack.push(current);
        glEnable(GL_SCISSOR_TEST);
        glScissor(current.x, current.y, current.z, current.w);
    }

    public void popScissor() {
        flush();
        if (!scissorStack.isEmpty()) {
            scissorStack.pop();
            if (!scissorStack.isEmpty()) {
                Vector4i top = scissorStack.peek();
                glScissor(top.x, top.y, top.z, top.w);
            } else {
                glDisable(GL_SCISSOR_TEST);
            }
        }
    }

    private static Vector4i intersect(Vector4i a, Vector4i b) {
        int ax1 = a.x, ay1 = a.y, ax2 = a.x + a.z, ay2 = a.y + a.w;
        int bx1 = b.x, by1 = b.y, bx2 = b.x + b.z, by2 = b.y + b.w;
        int ix1 = Math.max(ax1, bx1);
        int iy1 = Math.max(ay1, by1);
        int ix2 = Math.min(ax2, bx2);
        int iy2 = Math.min(ay2, by2);
        int iw = Math.max(0, ix2 - ix1);
        int ih = Math.max(0, iy2 - iy1);
        return new Vector4i(ix1, iy1, iw, ih);
    }
}
