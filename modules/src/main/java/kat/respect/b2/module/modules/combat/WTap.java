package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * 1:1 port of Vape's WTap: on hitting a target, release W for Release Delay ms,
 * then re-press it for Re-press Delay ms (only if the physical key is still down).
 * Select Hits only triggers when the target is vulnerable.
 */
public class WTap extends Module {

    private final NumberSetting chance = new NumberSetting("Chance", "Chance of WTapping when hitting a target", 90.0, 0.0, 100.0, 1.0);
    private final NumberSetting releaseDelay = new NumberSetting("Release Delay", "Delay before releasing W key after hitting a target", 0.0, 0.0, 500.0, 50.0);
    private final NumberSetting rePressDelay = new NumberSetting("Re-press Delay", "Delay before re-pressing W key after releasing it", 0.0, 0.0, 500.0, 50.0);
    private final BooleanSetting selectHits = new BooleanSetting("Select Hits", "Only WTap when the target is vulnerable", true);

    private static final Minecraft mc = Minecraft.getInstance();

    private final TimerUtil releaseTimer = new TimerUtil();
    private final TimerUtil rePressTimer = new TimerUtil();
    private boolean releasePending = false;
    private boolean rePressPending = false;

    public WTap() {
        super("WTap", "Releases and re-presses W when hitting to stop sprint (Vape)", Category.COMBAT);
        addSettings(chance, releaseDelay, rePressDelay, selectHits);
    }

    @Override
    protected void onDisable() {
        // If a WTap sequence was cut short, restore the key state to the physical state
        LocalPlayer player = mc.player;
        if (player != null && (releasePending || rePressPending)) {
            if (KeyUtils.isKeyPressed(KeyUtils.keyOf(mc.options.keyUp).getValue())) {
                mc.options.keyUp.setDown(true);
            } else {
                mc.options.keyUp.setDown(false);
            }
        }
        releasePending = false;
        rePressPending = false;
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (mc.player == null) return;
        if (!(event.getTarget() instanceof Player)) {
            return;
        }
        if (releasePending || rePressPending) {
            return;
        }
        if (selectHits.getValue() && event.getTarget().hurtTime > 14) {
            return;
        }
        if (shouldTrigger()) {
            releasePending = true;
            releaseTimer.reset();
            handleRelease();
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null) return;
        if (mc.screen != null) {
            return;
        }
        if (releasePending) {
            handleRelease();
            return;
        }
        if (rePressPending) {
            handleRePress();
        }
    }

    private void handleRelease() {
        if (releaseTimer.delay(releaseDelay.getValue().floatValue())) {
            mc.options.keyUp.setDown(false);
            releasePending = false;
            rePressTimer.reset();
            rePressPending = true;
        }
    }

    private void handleRePress() {
        if (rePressTimer.delay(rePressDelay.getValue().floatValue())) {
            // Only re-press if the player still physically holds W — never ghost-press it
            if (KeyUtils.isKeyPressed(KeyUtils.keyOf(mc.options.keyUp).getValue())) {
                mc.options.keyUp.setDown(true);
            }
            rePressPending = false;
        }
    }

    private boolean shouldTrigger() {
        return chance.getValue() >= Math.random() * 100.0;
    }
}
