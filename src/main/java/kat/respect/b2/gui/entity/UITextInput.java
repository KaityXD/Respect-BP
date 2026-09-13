package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.function.Consumer;

public class UITextInput extends UIEntity {

    private String text = "";
    private String placeholder = "";
    private boolean hasSearchIcon = false;
    private Consumer<String> changeListener;
    private long lastBlinkTime = 0L;

    public UITextInput(String placeholder) {
        this.placeholder = placeholder != null ? placeholder : "";
        this.height = 32f;
        this.radius = 8f;
        this.bg = 0xFF161524;
        this.border = 0x18FFFFFF;
        this.borderWidth = 1f;
    }

    public UITextInput text(String text) {
        this.text = text != null ? text : "";
        return this;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text != null ? text : "";
    }

    public UITextInput searchIcon(boolean searchIcon) {
        this.hasSearchIcon = searchIcon;
        return this;
    }

    public UITextInput onChange(Consumer<String> listener) {
        this.changeListener = listener;
        return this;
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        float focusP = anim("focus", focused ? 1.0f : 0.0f, 16.0f);
        GuiTheme theme = GuiTheme.current();
        int accentColor = theme.accentColor | 0xFF000000;

        int curBg = NvgUtil.lerpColor(bg, 0xFF1E1C2E, focusP);
        NvgUtil.setColor(col, curBg);
        NvgUtil.fillRounded(vg, col, x, y, width, height, radius);

        int curBorder = NvgUtil.lerpColor(border, accentColor, focusP);
        NvgUtil.setColor(col, curBorder);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, height + 1f, radius, 1f);

        float textX = x + 12f;
        if (hasSearchIcon) {
            float iconCx = x + 16f;
            float iconCy = y + height * 0.5f;
            int iconColor = NvgUtil.lerpColor(0x60FFFFFF, 0xFFFFFFFF, focusP);
            UIIcon.drawSearch(vg, col, iconCx, iconCy, 12f, iconColor);
            textX = x + 32f;
        }

        float textY = y + (height - 10f) * 0.5f - 0.5f;

        if (text.isEmpty() && !focused) {
            NvgUtil.setColor(col, 0x50FFFFFF);
            NvgUtil.drawText(vg, col, placeholder, textX, textY, 10f, NvgUtil.ALIGN_LEFT_TOP);
        } else {
            NvgUtil.setColor(col, 0xFFFFFFFF);
            NvgUtil.drawText(vg, col, text, textX, textY, 10f, NvgUtil.ALIGN_LEFT_TOP);

            if (focused) {
                long now = System.currentTimeMillis();
                boolean showCaret = (now % 1000) < 500;
                if (showCaret) {
                    float textW = NvgUtil.textWidth(vg, text, 10f);
                    float caretX = textX + textW + 1.5f;
                    NvgUtil.setColor(col, accentColor);
                    NvgUtil.fillRect(vg, col, caretX, textY, 1.2f, 11f);
                }
            }
        }

        if (!text.isEmpty()) {
            float clearCx = x + width - 16f;
            float clearCy = y + height * 0.5f;
            boolean clearHover = mouseX >= clearCx - 8f && mouseX <= clearCx + 8f && mouseY >= clearCy - 8f && mouseY <= clearCy + 8f;
            int clearColor = clearHover ? 0xFFFFFFFF : 0x60FFFFFF;
            UIIcon.drawClose(vg, col, clearCx, clearCy, 9f, clearColor);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        int btn = event.buttonInfo().button();
        float mx = (float) event.x();
        float my = (float) event.y();

        if (contains(mx, my) && btn == 0) {

            if (!text.isEmpty()) {
                float clearCx = x + width - 16f;
                float clearCy = y + height * 0.5f;
                if (mx >= clearCx - 8f && mx <= clearCx + 8f && my >= clearCy - 8f && my <= clearCy + 8f) {
                    text = "";
                    if (changeListener != null) changeListener.accept(text);
                    return true;
                }
            }
            focused = true;
            return true;
        } else {
            focused = false;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (focused && visible && enabled) {
            int key = event.key();
            if (event.isPaste()) {
                String pasted = kat.respect.b2.gui.GuiClipboard.getSanitized(256);
                if (!pasted.isEmpty()) {
                    text += pasted;
                    if (changeListener != null) changeListener.accept(text);
                }
                return true;
            }
            if (event.isCopy() || event.isCut()) {
                if (!text.isEmpty()) {
                    kat.respect.b2.gui.GuiClipboard.set(text);
                }
                if (event.isCut() && !text.isEmpty()) {
                    text = "";
                    if (changeListener != null) changeListener.accept(text);
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!text.isEmpty()) {
                    text = text.substring(0, text.length() - 1);
                    if (changeListener != null) changeListener.accept(text);
                }
                return true;
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                focused = false;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (focused && visible && enabled) {
            int codepoint = event.codepoint();
            if (codepoint >= 32 && codepoint != 127) {
                text += Character.toString(codepoint);
                if (changeListener != null) changeListener.accept(text);
                return true;
            }
        }
        return false;
    }
}
