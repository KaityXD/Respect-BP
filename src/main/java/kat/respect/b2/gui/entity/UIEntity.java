package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.gui.NvgUtil;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.*;
import java.util.function.Consumer;

/**
 * Fundamental UI Entity (DOM-like element) for declarative, customizable Minecraft mod GUIs.
 * Supports nesting, CSS/HTML-like box layout (Row, Column, 2-Column Grid), styling,
 * smooth built-in animations, and unified event dispatching.
 */
public class UIEntity {

    public enum LayoutMode {
        NONE, ROW, COLUMN, GRID
    }

    protected String id = "";
    protected UIEntity parent;
    protected final List<UIEntity> children = new ArrayList<>();

    // Geometry
    protected float x = 0;
    protected float y = 0;
    protected float width = 0;
    protected float height = 0;

    // Box model
    protected float padTop = 0, padRight = 0, padBottom = 0, padLeft = 0;
    protected float marginTop = 0, marginRight = 0, marginBottom = 0, marginLeft = 0;
    protected boolean fillParentWidth = false;
    protected boolean fillParentHeight = false;

    // Layout
    protected LayoutMode layoutMode = LayoutMode.NONE;
    protected float gapX = 0;
    protected float gapY = 0;
    protected int gridColumns = 2;

    // Styling
    protected int bg = 0;
    protected int border = 0;
    protected float borderWidth = 0;
    protected float radius = 0;
    protected int shadowColor = 0;
    protected float shadowRadius = 0;
    protected float opacity = 1.0f;
    protected boolean clipToBounds = false;
    protected boolean visible = true;
    protected boolean enabled = true;

    // State & animations
    protected boolean hovered = false;
    protected boolean focused = false;
    protected boolean active = false;
    protected final Map<String, Float> animMap = new HashMap<>();

    // Event listeners
    protected Consumer<MouseButtonEvent> clickListener;
    protected Consumer<MouseButtonEvent> rightClickListener;
    protected Consumer<Boolean> hoverListener;

    public UIEntity() {}

    // --- Fluent Builder API (HTML-like construction) --------------------------

    public UIEntity id(String id) {
        this.id = id;
        return this;
    }

    public String getId() {
        return id;
    }

    public UIEntity pos(float x, float y) {
        this.x = x;
        this.y = y;
        return this;
    }

    public UIEntity size(float width, float height) {
        this.width = width;
        this.height = height;
        return this;
    }

    public UIEntity bounds(float x, float y, float width, float height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        return this;
    }

    public UIEntity bg(int argb) {
        this.bg = argb;
        return this;
    }

    public UIEntity border(int argb, float width) {
        this.border = argb;
        this.borderWidth = width;
        return this;
    }

    public UIEntity radius(float r) {
        this.radius = r;
        return this;
    }

    public UIEntity shadow(int argb, float r) {
        this.shadowColor = argb;
        this.shadowRadius = r;
        return this;
    }

    public UIEntity padding(float all) {
        this.padTop = this.padRight = this.padBottom = this.padLeft = all;
        return this;
    }

    public UIEntity padding(float vertical, float horizontal) {
        this.padTop = this.padBottom = vertical;
        this.padRight = this.padLeft = horizontal;
        return this;
    }

    public UIEntity padding(float top, float right, float bottom, float left) {
        this.padTop = top;
        this.padRight = right;
        this.padBottom = bottom;
        this.padLeft = left;
        return this;
    }

    public UIEntity margin(float all) {
        this.marginTop = this.marginRight = this.marginBottom = this.marginLeft = all;
        return this;
    }

    public UIEntity gap(float gap) {
        this.gapX = this.gapY = gap;
        return this;
    }

    public UIEntity gap(float gapX, float gapY) {
        this.gapX = gapX;
        this.gapY = gapY;
        return this;
    }

    public UIEntity layout(LayoutMode mode) {
        this.layoutMode = mode;
        return this;
    }

    public UIEntity gridCols(int cols) {
        this.gridColumns = cols;
        return this;
    }

    public UIEntity fillWidth(boolean fill) {
        this.fillParentWidth = fill;
        return this;
    }

    public UIEntity fillHeight(boolean fill) {
        this.fillParentHeight = fill;
        return this;
    }

    public UIEntity clip(boolean clip) {
        this.clipToBounds = clip;
        return this;
    }

    public UIEntity visible(boolean visible) {
        this.visible = visible;
        return this;
    }

    public UIEntity enabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    public UIEntity onClick(Consumer<MouseButtonEvent> listener) {
        this.clickListener = listener;
        return this;
    }

    public UIEntity onRightClick(Consumer<MouseButtonEvent> listener) {
        this.rightClickListener = listener;
        return this;
    }

    public UIEntity onHover(Consumer<Boolean> listener) {
        this.hoverListener = listener;
        return this;
    }

    // --- Hierarchy -------------------------------------------------------------

    public UIEntity add(UIEntity child) {
        if (child != null) {
            child.parent = this;
            children.add(child);
        }
        return this;
    }

    public UIEntity addAll(UIEntity... children) {
        for (UIEntity c : children) {
            add(c);
        }
        return this;
    }

    public UIEntity addAll(Collection<? extends UIEntity> children) {
        for (UIEntity c : children) {
            add(c);
        }
        return this;
    }

    public boolean remove(UIEntity child) {
        if (child != null && children.remove(child)) {
            child.parent = null;
            return true;
        }
        return false;
    }

    public void clear() {
        for (UIEntity c : children) {
            c.parent = null;
        }
        children.clear();
    }

    public List<UIEntity> getChildren() {
        return Collections.unmodifiableList(children);
    }

    public UIEntity getParent() {
        return parent;
    }

    public UIEntity find(String targetId) {
        if (this.id.equals(targetId)) return this;
        for (UIEntity child : children) {
            UIEntity found = child.find(targetId);
            if (found != null) return found;
        }
        return null;
    }

    // --- Geometry & Layout Engine ----------------------------------------------

    public float getX() { return x; }
    public float getY() { return y; }
    public float getWidth() { return width; }
    public float getHeight() { return height; }

    public void setX(float x) { this.x = x; }
    public void setY(float y) { this.y = y; }
    public void setWidth(float width) { this.width = width; }
    public void setHeight(float height) { this.height = height; }

    public boolean isVisible() { return visible; }
    public boolean isEnabled() { return enabled; }

    public boolean isHovered() { return hovered; }
    public boolean isFocused() { return focused; }
    public boolean isActive() { return active; }

    public void setFocused(boolean focused) { this.focused = focused; }
    public void setActive(boolean active) { this.active = active; }

    public boolean contains(float px, float py) {
        return px >= x && px <= x + width && py >= y && py <= y + height;
    }

    /**
     * Smooth animation interpolator helper (exponential approach with delta time).
     */
    public float anim(String key, float target, float speed) {
        float current = animMap.getOrDefault(key, target);
        float dt = ClickGuiScreen.lastDt;
        float factor = 1.0f - (float) Math.exp(-speed * dt);
        current += (target - current) * factor;
        if (Math.abs(target - current) < 0.001f) current = target;
        animMap.put(key, current);
        return current;
    }

    public float getAnim(String key) {
        return animMap.getOrDefault(key, 0.0f);
    }

    /**
     * Flexbox/Grid-like layout engine. Recurses through children and computes their bounding boxes.
     */
    public void layout() {
        if (!visible) return;

        float availW = width - padLeft - padRight;
        float curX = x + padLeft;
        float curY = y + padTop;

        switch (layoutMode) {
            case COLUMN -> {
                for (UIEntity child : children) {
                    if (!child.visible) continue;
                    curY += child.marginTop;
                    child.x = curX + child.marginLeft;
                    child.y = curY;
                    if (child.fillParentWidth) {
                        child.width = Math.max(0, availW - child.marginLeft - child.marginRight);
                    }
                    child.layout();
                    curY += child.height + child.marginBottom + gapY;
                }
            }
            case ROW -> {
                // Flex-row semantics: fixed-size children stack from the left,
                // fill-parent-width children absorb all leftover space (keeps
                // switches/buttons anchored to the right edge), and fixed-height
                // children are vertically centered inside the row.
                float innerW = width - padLeft - padRight;
                float innerH = height - padTop - padBottom;
                int visCount = 0;
                int fillerCount = 0;
                float fixedSpan = 0f;
                float fillerMargins = 0f;
                for (UIEntity child : children) {
                    if (!child.visible) continue;
                    visCount++;
                    if (child.fillParentWidth) {
                        fillerCount++;
                        fillerMargins += child.marginLeft + child.marginRight;
                    } else {
                        fixedSpan += child.width + child.marginLeft + child.marginRight;
                    }
                }
                float gapTotal = gapX * Math.max(0, visCount - 1);
                float fillW = fillerCount > 0
                        ? Math.max(0f, (innerW - fixedSpan - fillerMargins - gapTotal) / fillerCount)
                        : 0f;

                float rowX = x + padLeft;
                for (UIEntity child : children) {
                    if (!child.visible) continue;
                    rowX += child.marginLeft;
                    if (child.fillParentWidth) {
                        child.width = fillW;
                    }
                    child.x = rowX;
                    float childY = y + padTop + child.marginTop;
                    if (child.fillParentHeight) {
                        child.height = Math.max(0f, innerH - child.marginTop - child.marginBottom);
                    } else if (child.height > 0) {
                        childY = y + padTop + child.marginTop
                                + Math.max(0f, (innerH - child.height - child.marginTop - child.marginBottom) * 0.5f);
                    }
                    child.y = childY;
                    child.layout();
                    rowX += child.width + child.marginRight + gapX;
                }
            }
            case GRID -> {
                int cols = Math.max(1, gridColumns);
                float colW = (availW - (cols - 1) * gapX) / cols;
                int colIdx = 0;
                float rowMaxH = 0;
                float rowStartX = x + padLeft;

                for (UIEntity child : children) {
                    if (!child.visible) continue;
                    child.width = colW;
                    child.x = rowStartX + colIdx * (colW + gapX);
                    child.y = curY;
                    child.layout();

                    rowMaxH = Math.max(rowMaxH, child.height);
                    colIdx++;
                    if (colIdx >= cols) {
                        colIdx = 0;
                        curY += rowMaxH + gapY;
                        rowMaxH = 0;
                    }
                }
            }
            case NONE -> {
                for (UIEntity child : children) {
                    if (child.visible) child.layout();
                }
            }
        }
    }

    /**
     * Calculates the minimum content height occupied by children.
     */
    public float computeContentHeight() {
        if (children.isEmpty()) return height;
        float maxBottom = 0;
        for (UIEntity child : children) {
            if (!child.visible) continue;
            float b = (child.y - this.y) + child.height + child.marginBottom;
            if (b > maxBottom) maxBottom = b;
        }
        return maxBottom + padBottom;
    }

    // --- Rendering Lifecycle ---------------------------------------------------

    public void render(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        if (!visible) return;

        boolean prevHover = hovered;
        hovered = contains(mouseX, mouseY);
        if (hovered != prevHover && hoverListener != null) {
            hoverListener.accept(hovered);
        }

        // Draw shadow
        if (shadowColor != 0 && shadowRadius > 0) {
            NvgUtil.drawShadow(vg, col, x, y, width, height, radius, shadowColor);
        }

        // Draw background
        if (bg != 0) {
            NvgUtil.setColor(col, bg);
            if (radius > 0) {
                NvgUtil.fillRounded(vg, col, x, y, width, height, radius);
            } else {
                NvgUtil.fillRect(vg, col, x, y, width, height);
            }
        }

        // Draw border
        if (border != 0 && borderWidth > 0) {
            NvgUtil.setColor(col, border);
            if (radius > 0) {
                NvgUtil.strokeRounded(vg, col, x - borderWidth * 0.5f, y - borderWidth * 0.5f,
                        width + borderWidth, height + borderWidth, radius, borderWidth);
            } else {
                NvgUtil.strokeRect(vg, col, x, y, width, height, borderWidth);
            }
        }

        // Custom self-rendering
        renderSelf(vg, col, paint, mouseX, mouseY);

        // Render children
        if (!children.isEmpty()) {
            if (clipToBounds) {
                NvgUtil.save(vg);
                NvgUtil.intersectScissor(vg, x, y, width, height);
            }

            for (UIEntity child : children) {
                if (child.visible) {
                    child.render(vg, col, paint, mouseX, mouseY);
                }
            }

            if (clipToBounds) {
                NvgUtil.restore(vg);
            }
        }
    }

    /**
     * Override in subclasses to draw entity-specific contents.
     */
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {}

    // --- Input Event Dispatching -----------------------------------------------

    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;

        // Dispatch to children in reverse order (topmost first)
        for (int i = children.size() - 1; i >= 0; i--) {
            UIEntity child = children.get(i);
            if (child.visible && child.enabled && child.mouseClicked(event)) {
                return true;
            }
        }

        if (contains((float) event.x(), (float) event.y())) {
            int btn = event.buttonInfo().button();
            if (btn == 0 && clickListener != null) {
                clickListener.accept(event);
                return true;
            } else if (btn == 1 && rightClickListener != null) {
                rightClickListener.accept(event);
                return true;
            }
            return true;
        }

        return false;
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        boolean handled = false;
        for (int i = children.size() - 1; i >= 0; i--) {
            if (children.get(i).mouseReleased(event)) handled = true;
        }
        return handled;
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!visible || !enabled) return false;
        for (int i = children.size() - 1; i >= 0; i--) {
            if (children.get(i).mouseDragged(event, dragX, dragY)) return true;
        }
        return false;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (!visible || !enabled) return false;
        for (int i = children.size() - 1; i >= 0; i--) {
            if (children.get(i).mouseScrolled(mouseX, mouseY, amount)) return true;
        }
        return false;
    }

    public boolean keyPressed(KeyEvent event) {
        if (!visible || !enabled) return false;
        for (int i = children.size() - 1; i >= 0; i--) {
            if (children.get(i).keyPressed(event)) return true;
        }
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        if (!visible || !enabled) return false;
        for (int i = children.size() - 1; i >= 0; i--) {
            if (children.get(i).charTyped(event)) return true;
        }
        return false;
    }
}
