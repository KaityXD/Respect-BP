package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

/**
 * Modern smooth-scrolling container entity with inertial damping and sleek slim scrollbar.
 */
public class UIScrollContainer extends UIEntity {

    private float scrollY = 0f;
    private float targetScrollY = 0f;
    private float scrollSpeed = 26f;
    private float lastScrollActivity = 0L;

    public UIScrollContainer() {
        this.clipToBounds = true;
    }

    public void resetScroll() {
        this.scrollY = 0f;
        this.targetScrollY = 0f;
    }

    public float getScrollY() {
        return scrollY;
    }

    @Override
    public void layout() {
        if (!visible) return;

        float contentH = computeInnerHeight();
        float maxScroll = Math.min(0f, height - contentH);
        if (targetScrollY < maxScroll) targetScrollY = maxScroll;
        if (targetScrollY > 0f) targetScrollY = 0f;

        // Animate scroll towards target
        float dt = ClickGuiScreen.lastDt;
        float factor = 1.0f - (float) Math.exp(-18.0 * dt);
        scrollY += (targetScrollY - scrollY) * factor;
        if (Math.abs(targetScrollY - scrollY) < 0.2f) scrollY = targetScrollY;

        float availW = Math.max(0f, width - padLeft - padRight - 6f); // reserve 6px for scrollbar
        float curX = x + padLeft;
        float curY = y + padTop + scrollY;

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
            case GRID -> {
                int cols = Math.max(1, gridColumns);
                float colW = Math.max(0f, (availW - (cols - 1) * gapX) / cols);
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
            case NONE, ROW -> {
                for (UIEntity child : children) {
                    if (child.visible) {
                        child.y += scrollY;
                        child.layout();
                    }
                }
            }
        }
    }

    private float computeInnerHeight() {
        if (children.isEmpty()) return 0f;
        switch (layoutMode) {
            case COLUMN -> {
                float totalH = padTop;
                for (UIEntity child : children) {
                    if (!child.visible) continue;
                    totalH += child.marginTop + child.height + child.marginBottom + gapY;
                }
                if (!children.isEmpty()) totalH -= gapY;
                return totalH + padBottom;
            }
            case GRID -> {
                int cols = Math.max(1, gridColumns);
                float totalH = padTop;
                float rowMaxH = 0;
                int colIdx = 0;
                for (UIEntity child : children) {
                    if (!child.visible) continue;
                    rowMaxH = Math.max(rowMaxH, child.height);
                    colIdx++;
                    if (colIdx >= cols) {
                        totalH += rowMaxH + gapY;
                        rowMaxH = 0;
                        colIdx = 0;
                    }
                }
                if (colIdx > 0) {
                    totalH += rowMaxH + gapY;
                }
                if (totalH > padTop) totalH -= gapY;
                return totalH + padBottom;
            }
            default -> {
                float maxBottom = 0f;
                for (UIEntity child : children) {
                    if (!child.visible) continue;
                    float b = (child.y - (y + scrollY)) + child.height + child.marginBottom;
                    if (b > maxBottom) maxBottom = b;
                }
                return maxBottom + padBottom;
            }
        }
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        float contentH = computeInnerHeight();
        if (contentH <= height) return;

        // Scrollbar
        long now = System.currentTimeMillis();
        boolean active = (now - (long) lastScrollActivity) < 1500L || hovered;
        float scrollAlpha = anim("scrollbarAlpha", active ? 1.0f : 0.0f, 8.0f);
        if (scrollAlpha < 0.01f) return;

        float trackX = x + width - 5f;
        float trackY = y + 4f;
        float trackH = height - 8f;
        float trackW = 3f;

        float ratio = Math.min(1.0f, height / contentH);
        float thumbH = Math.max(20f, trackH * ratio);
        float maxScroll = height - contentH;
        float scrollPct = maxScroll != 0 ? (scrollY / maxScroll) : 0f;
        float thumbY = trackY + (trackH - thumbH) * scrollPct;

        // Track
        NvgUtil.setColor(col, 0x10FFFFFF, scrollAlpha);
        NvgUtil.fillRounded(vg, col, trackX, trackY, trackW, trackH, 1.5f);

        // Thumb
        GuiTheme theme = GuiTheme.current();
        int thumbColor = theme.accentColor | 0xFF000000;
        NvgUtil.setColor(col, thumbColor, scrollAlpha * 0.75f);
        NvgUtil.fillRounded(vg, col, trackX, thumbY, trackW, thumbH, 1.5f);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (!visible || !enabled) return false;
        if (contains((float) mouseX, (float) mouseY)) {
            float contentH = computeInnerHeight();
            if (contentH > height) {
                targetScrollY += (float) amount * scrollSpeed;
                float maxScroll = Math.min(0f, height - contentH);
                if (targetScrollY < maxScroll) targetScrollY = maxScroll;
                if (targetScrollY > 0f) targetScrollY = 0f;
                lastScrollActivity = System.currentTimeMillis();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        if (!contains((float) event.x(), (float) event.y())) return false;
        return super.mouseClicked(event);
    }
}
