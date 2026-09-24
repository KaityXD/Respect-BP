package kat.respect.b2.module.modules.world;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;

/**
 * Template module. To adopt it:
 *   1. Copy into modules/src/main/java/kat/respect/b2/module/modules/<category>/
 *   2. Rename the class + the Module(...) display name.
 *   3. Register it in modules/build.gradle's moduleMains map, e.g.
 *        'world.templatemodule' : 'kat.respect.b2.module.modules.world.TemplateModule',
 *   4. ./gradlew :modules:packageModules && ./gradlew runClient
 *
 * Put reusable helpers in a sibling subpackage named after the module
 * (world/templatemodule/) or as inner classes so the packaging task includes them.
 */
public class TemplateModule extends Module {

    public enum Mode {
        NORMAL, STRICT
    }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Behaviour mode.", Mode.NORMAL);
    private final NumberSetting delay = new NumberSetting("Delay", "Ticks between actions.", 2, 0, 20, 1);
    private final BooleanSetting silent = new BooleanSetting("Silent", "Do not show the action in chat.", false);

    private static final Minecraft mc = Minecraft.getInstance();

    private long lastAction = 0L;

    public TemplateModule() {
        super("Template", "One-line description shown in the ClickGUI", Category.WORLD);
        // Conditional visibility keeps advanced settings out of the way.
        delay.setVisibility(() -> mode.getValue() == Mode.STRICT);
        addSettings(mode, delay, silent);
    }

    @Override
    protected void onEnable() {
        lastAction = 0L;
    }

    @Override
    protected void onDisable() {
        // Restore anything you changed (player state, rotations, camera, options...).
        kat.respect.b2.util.RotationHandler.clearSilent();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (!isEnabled() || mc.player == null || mc.level == null || mc.screen != null) return;

        long now = System.currentTimeMillis();
        if (now - lastAction < delay.getValueLong()) return;
        lastAction = now;

        // Module logic here.
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (!isEnabled() || mc.player == null) return;

        // Movement/rotation logic here. Example: silent aim.
        // kat.respect.b2.util.RotationHandler.setSilent(0f, 0f, 10f,
        //         kat.respect.b2.util.RotationHandler.PRIORITY_NORMAL);
    }
}
