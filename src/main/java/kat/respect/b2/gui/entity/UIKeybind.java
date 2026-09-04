package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.setting.KeySetting;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.function.Consumer;

/**
 * Modern keybind selector pill entity.
 */
public class UIKeybind extends UIEntity {

    private static UIKeybind activeListening = null;

    private String label = "Keybind";
    private int keyCode = GLFW.GLFW_KEY_UNKNOWN;
    private boolean listening = false;
    private Consumer<Integer> bindListener;

    public UIKeybind(String label, int initialKey) {
        this.label = label != null ? label : "Keybind";
        this.keyCode = initialKey;
        this.height = 20f;
    }

    public UIKeybind onBind(Consumer<Integer> listener) {
        this.bindListener = listener;
        return this;
    }

    public void setKey(int key) {
        this.keyCode = key;
    }

    public int getKey() {
        return keyCode;
    }

    public String getKeyName() {
        return getKeyName(this.keyCode);
    }

    public static String getKeyName(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_UNKNOWN || keyCode == 0) return "None";
        String name = GLFW.glfwGetKeyName(keyCode, 0);
        if (name != null && !name.isEmpty()) return name.toUpperCase();
        return switch (keyCode) {
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "LSHIFT";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RSHIFT";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCTRL";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCTRL";
            case GLFW.GLFW_KEY_LEFT_ALT -> "LALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "RALT";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            case GLFW.GLFW_KEY_CAPS_LOCK -> "CAPS";
            default -> "KEY_" + keyCode;
        };
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        GuiTheme theme = GuiTheme.current();
        int fontColor = theme.fontColor | 0xFF000000;
        int accentColor = theme.accentColor | 0xFF000000;

        NvgUtil.setColor(col, fontColor);
        NvgUtil.drawText(vg, col, label, x, y + 4f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);

        String text = listening ? "Listening..." : getKeyName();
        float textW = NvgUtil.textWidth(vg, text, 9.0f);
        float pillW = Math.max(45f, textW + 16f);
        float pillH = 16f;
        float pillX = x + width - pillW;
        float pillY = y + 2f;
        float pillR = 4f;

        boolean pillHover = mouseX >= pillX && mouseX <= pillX + pillW && mouseY >= pillY && mouseY <= pillY + pillH;
        float hoverP = anim("hover", pillHover ? 1.0f : 0.0f, 14.0f);

        int pillBg = listening ? 0xFF352B4D : NvgUtil.lerpColor(0xFF222033, 0xFF2A2840, hoverP);
        NvgUtil.setColor(col, pillBg);
        NvgUtil.fillRounded(vg, col, pillX, pillY, pillW, pillH, pillR);

        int borderCol = listening ? accentColor : NvgUtil.lerpColor(0x20FFFFFF, NvgUtil.withAlpha(accentColor, 0x88), hoverP);
        NvgUtil.setColor(col, borderCol);
        NvgUtil.strokeRounded(vg, col, pillX - 0.5f, pillY - 0.5f, pillW + 1f, pillH + 1f, pillR, 1.0f);

        int textColor = listening ? 0xFFFCD34D : (keyCode != GLFW.GLFW_KEY_UNKNOWN ? accentColor : 0x88FFFFFF);
        NvgUtil.setColor(col, textColor);
        NvgUtil.drawText(vg, col, text, pillX + pillW * 0.5f, pillY + 3.5f, 9.0f, NvgUtil.ALIGN_CENTER_TOP);
    }

    private void stopListening() {
        if (activeListening == this) activeListening = null;
        listening = false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        if (listening) {
            int btn = event.buttonInfo().button();
            if (btn == 0) {
                stopListening();
                return true;
            } else {
                keyCode = btn;
                stopListening();
                if (bindListener != null) bindListener.accept(keyCode);
                return true;
            }
        } else if (contains((float) event.x(), (float) event.y()) && event.buttonInfo().button() == 0) {
            if (activeListening != null) activeListening.stopListening();
            activeListening = this;
            listening = true;
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (listening) {
            int key = event.key();
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                stopListening();
            } else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
                keyCode = GLFW.GLFW_KEY_UNKNOWN;
                stopListening();
                if (bindListener != null) bindListener.accept(keyCode);
            } else {
                keyCode = key;
                stopListening();
                if (bindListener != null) bindListener.accept(keyCode);
            }
            return true;
        }
        return false;
    }
}
