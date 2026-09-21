package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.KeySetting;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;

public class KeyComponent extends SettingComponent {
    private static KeyComponent activeListener = null;

    private boolean listening = false;

    public KeyComponent(KeySetting setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 15);
    }

    @Override
    public KeySetting getSetting() {
        return (KeySetting) super.getSetting();
    }

    @Override
    public int getHeight() {
        return 15;
    }

    @Override
    public void render(float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        KeySetting ks = getSetting();

        if (hovered || listening) {
            NvgUtil.fillRounded(x, y, width, height, GuiTheme.radius(), GuiTheme.current().subHover);
        }

        NvgUtil.drawText(ks.getName(), x + 10f, y + 2.5f, 9.0f, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);

        String keyStr = listening ? "Listening..." : ks.getKeyName();
        float textW = NvgUtil.textWidth(keyStr, 8.5f);
        float pillW = Math.max(34f, textW + 10f);
        float pillH = 12f;
        float pillX = x + width - pillW - 8f;
        float pillY = y + (height - pillH) * 0.5f;

        int pillBg = listening ? 0xFF352B4D : 0xFF222033;
        NvgUtil.fillRounded(pillX, pillY, pillW, pillH, 3f, pillBg);

        int borderCol = listening ? (accentColor | 0xFF000000) : 0x18FFFFFF;
        NvgUtil.strokeRounded(pillX - 0.5f, pillY - 0.5f, pillW + 1f, pillH + 1f, 3f, 1f, borderCol);

        int valColor = listening ? 0xFFFCD34D : (accentColor | 0xFF000000);
        NvgUtil.drawText(keyStr, pillX + pillW * 0.5f, pillY + 1.5f, 8.5f, valColor, NvgUtil.ALIGN_CENTER_TOP);
    }

    public static void cancelCurrentListening() {
        if (activeListener != null) {
            activeListener.endListening();
        }
    }

    private long listenStartTime = 0L;

    private void beginListening() {
        if (activeListener != null && activeListener != this) {
            activeListener.listening = false;
            activeListener.getSetting().setListening(false);
        }
        activeListener = this;
        listening = true;
        listenStartTime = System.currentTimeMillis();
        getSetting().setListening(true);
    }

    private void endListening() {
        if (activeListener == this) activeListener = null;
        listening = false;
        getSetting().setListening(false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (listening) {
            if (System.currentTimeMillis() - listenStartTime < 60L) {
                return true;
            }
            int button = event.buttonInfo().button();
            getSetting().setValue(button);
            endListening();
            return true;
        } else if (isHovered((float) event.x(), (float) event.y())) {
            beginListening();
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (listening) {
            int key = event.key();
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                endListening();
            } else if (key == GLFW.GLFW_KEY_BACKSPACE) {
                getSetting().setValue(GLFW.GLFW_KEY_UNKNOWN);
                endListening();
            } else {
                getSetting().setValue(key);
                endListening();
            }
            return true;
        }
        return false;
    }
}
