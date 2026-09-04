package kat.respect.b2.gui.entity;

/**
 * Generic container entity (like HTML <div> or <section>).
 * Supports Column, Row, and 2-Column Grid layouts with padding and gaps.
 */
public class UIContainer extends UIEntity {

    public UIContainer() {
        this.layoutMode = LayoutMode.NONE;
    }

    public static UIContainer column(float gap) {
        UIContainer c = new UIContainer();
        c.layoutMode = LayoutMode.COLUMN;
        c.gapY = gap;
        return c;
    }

    public static UIContainer row(float gap) {
        UIContainer c = new UIContainer();
        c.layoutMode = LayoutMode.ROW;
        c.gapX = gap;
        return c;
    }

    public static UIContainer grid(int columns, float gapX, float gapY) {
        UIContainer c = new UIContainer();
        c.layoutMode = LayoutMode.GRID;
        c.gridColumns = columns;
        c.gapX = gapX;
        c.gapY = gapY;
        return c;
    }
}
