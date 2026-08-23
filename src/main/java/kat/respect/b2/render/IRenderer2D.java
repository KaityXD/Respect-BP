package kat.respect.b2.render;

/**
 * Universal 2D rendering interface supported across OpenGL, Vulkan, and Mobile.
 */
public interface IRenderer2D {

    void begin(float screenW, float screenH, float scale, float alpha);

    void end();

    void save();

    void restore();

    void pushScissor(float x, float y, float w, float h);

    void popScissor();

    void fillRect(float x, float y, float w, float h, int argb);

    void fillRounded(float x, float y, float w, float h, float radius, int argb);

    void fillRoundedTop(float x, float y, float w, float h, float radius, int argb);

    void fillRoundedVarying(float x, float y, float w, float h, float tl, float tr, float br, float bl, int argb);

    void strokeRect(float x, float y, float w, float h, float lineW, int argb);

    void strokeRounded(float x, float y, float w, float h, float radius, float lineW, int argb);

    void fillCircle(float cx, float cy, float radius, int argb);

    void fillGradient(float x, float y, float w, float h, float radius, int topArgb, int bottomArgb, boolean vertical);

    void drawShadow(float x, float y, float w, float h, float radius, int shadowArgb);

    void drawText(String text, float x, float y, float size, int argb, int align);

    void drawTextShadow(String text, float x, float y, float size, int argb, int shadowArgb, int align);

    float textWidth(String text, float size);

    void drawChevronDown(float cx, float cy, float size, int argb);

    void drawChevronRight(float cx, float cy, float size, int argb);

    int loadTexture(String resourcePath);

    void drawImage(int imgId, float x, float y, float w, float h, float alpha);
}
