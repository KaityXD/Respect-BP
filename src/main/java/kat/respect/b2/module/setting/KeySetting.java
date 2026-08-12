package kat.respect.b2.module.setting;

import org.lwjgl.glfw.GLFW;

public class KeySetting extends Setting<Integer> {
    private int keyCode;
    private boolean listening;

    public KeySetting(String name, int keyCode) {
        super(name);
        this.keyCode = keyCode;
    }

    public KeySetting(String name, String description, int keyCode) {
        super(name, description);
        this.keyCode = keyCode;
    }

    @Override
    public Integer getValue() {
        return keyCode;
    }

    @Override
    public void setValue(Integer value) {
        this.keyCode = value;
    }

    public boolean isPressed() {
        return kat.respect.b2.util.PacketUtils.isKeyPressed(getValue());
    }

    public boolean onKey(int key) {
        if (!listening) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            // ESC cancels binding - keep existing value
            listening = false;
            return true;
        } else if (key == GLFW.GLFW_KEY_BACKSPACE) {
            // BACKSPACE unbinds / removes keybind
            setValue(GLFW.GLFW_KEY_UNKNOWN);
            listening = false;
            return true;
        } else {
            setValue(key);
            listening = false;
            return true;
        }
    }

    public boolean isListening() {
        return listening;
    }

    public void setListening(boolean listening) {
        this.listening = listening;
    }

    public void toggleListening() {
        this.listening = !this.listening;
    }

    public String getKeyName() {
        return keyName(getValue());
    }

    public static String keyName(int key) {
        if (key == GLFW.GLFW_KEY_UNKNOWN || key == -1) return "None";
        if (key >= 0 && key < 8) {
            return switch (key) {
                case GLFW.GLFW_MOUSE_BUTTON_LEFT -> "LClick";
                case GLFW.GLFW_MOUSE_BUTTON_RIGHT -> "RClick";
                case GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> "MClick";
                case GLFW.GLFW_MOUSE_BUTTON_4 -> "M4";
                case GLFW.GLFW_MOUSE_BUTTON_5 -> "M5";
                case GLFW.GLFW_MOUSE_BUTTON_6 -> "M6";
                case GLFW.GLFW_MOUSE_BUTTON_7 -> "M7";
                case GLFW.GLFW_MOUSE_BUTTON_8 -> "M8";
                default -> "Mouse" + (key + 1);
            };
        }
        if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z) {
            return String.valueOf((char) ('A' + (key - GLFW.GLFW_KEY_A)));
        }
        if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9) {
            return String.valueOf((char) ('0' + (key - GLFW.GLFW_KEY_0)));
        }
        if (key >= GLFW.GLFW_KEY_F1 && key <= GLFW.GLFW_KEY_F25) {
            return "F" + (key - GLFW.GLFW_KEY_F1 + 1);
        }
        return switch (key) {
            case GLFW.GLFW_KEY_LEFT_SHIFT -> "L-SHIFT";
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> "R-SHIFT";
            case GLFW.GLFW_KEY_LEFT_CONTROL -> "L-CTRL";
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> "R-CTRL";
            case GLFW.GLFW_KEY_LEFT_ALT -> "L-ALT";
            case GLFW.GLFW_KEY_RIGHT_ALT -> "R-ALT";
            case GLFW.GLFW_KEY_ESCAPE -> "ESC";
            case GLFW.GLFW_KEY_TAB -> "TAB";
            case GLFW.GLFW_KEY_CAPS_LOCK -> "CAPS";
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_ENTER -> "ENTER";
            case GLFW.GLFW_KEY_BACKSPACE -> "BACKSPACE";
            case GLFW.GLFW_KEY_DELETE -> "DELETE";
            case GLFW.GLFW_KEY_INSERT -> "INS";
            case GLFW.GLFW_KEY_HOME -> "HOME";
            case GLFW.GLFW_KEY_END -> "END";
            case GLFW.GLFW_KEY_PAGE_UP -> "PGUP";
            case GLFW.GLFW_KEY_PAGE_DOWN -> "PGDN";
            case GLFW.GLFW_KEY_UP -> "UP";
            case GLFW.GLFW_KEY_DOWN -> "DOWN";
            case GLFW.GLFW_KEY_LEFT -> "LEFT";
            case GLFW.GLFW_KEY_RIGHT -> "RIGHT";
            case GLFW.GLFW_KEY_LEFT_BRACKET -> "[";
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> "]";
            case GLFW.GLFW_KEY_BACKSLASH -> "\\";
            case GLFW.GLFW_KEY_SEMICOLON -> ";";
            case GLFW.GLFW_KEY_APOSTROPHE -> "'";
            case GLFW.GLFW_KEY_COMMA -> ",";
            case GLFW.GLFW_KEY_PERIOD -> ".";
            case GLFW.GLFW_KEY_SLASH -> "/";
            case GLFW.GLFW_KEY_MINUS -> "-";
            case GLFW.GLFW_KEY_EQUAL -> "=";
            case GLFW.GLFW_KEY_GRAVE_ACCENT -> "`";
            default -> "KEY-" + key;
        };
    }
}
