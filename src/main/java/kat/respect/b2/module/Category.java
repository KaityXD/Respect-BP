package kat.respect.b2.module;

public enum Category {
    COMBAT("Combat"),
    MOVEMENT("Movement"),
    MISC("Misc"),
    EXPLOIT("Exploit"),
    RENDER("Render"),
    CLIENT("Respect"),
    INTERFACE("HUD"),
    PLAYER("Player"),
    WORLD("World"),
    MACRO("Macro"),
    HUD("HUD");

    private final String displayName;

    Category(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
