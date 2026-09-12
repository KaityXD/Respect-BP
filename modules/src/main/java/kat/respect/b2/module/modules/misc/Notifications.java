package kat.respect.b2.module.modules.misc;

import kat.respect.b2.bridge.NotificationSettings;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;

public final class Notifications extends Module {

    public Notifications() {
        super("Notifications", "Shows on-screen notification popups for module toggles and client alerts", Category.MISC);
        NotificationSettings.addTo(this);
    }
}
