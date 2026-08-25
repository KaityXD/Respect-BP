package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;
import org.lwjgl.glfw.GLFW;

public class MouseButtonEvent extends Event {
    private final int button;
    private final int action;

    public MouseButtonEvent(int button, int action) {
        super(true);
        this.button = button;
        this.action = action;
    }

    public int getButton() {
        return button;
    }

    public int getAction() {
        return action;
    }

    public boolean isPress() {
        return action == GLFW.GLFW_PRESS;
    }

    public boolean isRelease() {
        return action == GLFW.GLFW_RELEASE;
    }
}
