package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.modules.movement.pearlcatch.InstantPearlCatchMode;
import kat.respect.b2.module.modules.movement.pearlcatch.NormalPearlCatchMode;
import kat.respect.b2.module.modules.movement.pearlcatch.PearlAimCalculator;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.KeyUtils;
import org.lwjgl.glfw.GLFW;

public final class PearlCatch extends Module {

    private final BooleanSetting autoAim = new BooleanSetting("Auto Aim", true);
    private final EnumSetting<AimMath> aimMath = new EnumSetting<>("Aim Math", AimMath.BLATANT);
    private final EnumSetting<PearlAim> pearlAim = new EnumSetting<>("Pearl Aim",
            "FOLLOW CAM throws the pearl exactly where the camera looks. LAND AIM silently aims higher so the pearl lands at your crosshair point.", PearlAim.FOLLOW_CAM);
    private final BooleanSetting silentAim = new BooleanSetting("Silent Aim", true);
    private final RangeSetting highDelay = new RangeSetting("High Delay", 0.0, 10.0, 2.0, 2.0, 1.0);
    private final NumberSetting predictionTicks = new NumberSetting("Prediction Range", 60.0, 20.0, 100.0, 1.0);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final KeySetting highActivateKey = new KeySetting("High Pearl Catch", GLFW.GLFW_KEY_UNKNOWN);
    private final KeySetting lowActivateKey = new KeySetting("Low Pearl Catch", GLFW.GLFW_KEY_UNKNOWN);
    private final KeySetting instantActivateKey = new KeySetting("Instant Pearl Catch", GLFW.GLFW_KEY_UNKNOWN);
    private final KeySetting asyncActivateKey = new KeySetting("Async Pearl Catch", GLFW.GLFW_KEY_UNKNOWN);

    public enum AimMath {
        REGULAR, BLATANT, WINDMOUSE, ASYNC_LOCATOR
    }

    public enum PearlAim {
        FOLLOW_CAM, LAND_AIM
    }

    private boolean highKeyWasDown = false;
    private boolean lowKeyWasDown = false;
    private boolean instantKeyWasDown = false;
    private boolean asyncKeyWasDown = false;

    private final PearlAimCalculator aimCalc = new PearlAimCalculator(this);
    private final NormalPearlCatchMode normalMode = new NormalPearlCatchMode(this, aimCalc);
    private final InstantPearlCatchMode instantMode = new InstantPearlCatchMode(this);
    private final kat.respect.b2.module.modules.movement.pearlcatch.AsyncLocatorPearlCatchMode asyncMode =
            new kat.respect.b2.module.modules.movement.pearlcatch.AsyncLocatorPearlCatchMode(this);

    public PearlCatch() {
        super("PearlCatch", "Catches your own thrown ender pearl in mid-air", Category.MOVEMENT);
        silentAim.setVisibility(autoAim::getValue);
        addSettings(autoAim, aimMath, pearlAim, silentAim, highDelay, predictionTicks, switchBack,
                highActivateKey, lowActivateKey, instantActivateKey, asyncActivateKey);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        AutoInventoryTotem.blocked = false;
        aimCalc.cleanupRotation();
        normalMode.resetState(false);
        instantMode.resetInstantState();
        asyncMode.resetState(false);
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        handleActivationKeys();
        instantMode.handleTick();
        asyncMode.handleTick();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) return;

        if (!asyncMode.isIdle()) {
            asyncMode.onMotionPre();
            return;
        }

        if (instantMode.onMotionPre()) {
            return;
        }

        normalMode.onMotionPre();
    }

    private void handleActivationKeys() {
        boolean highKeyDown = KeyUtils.isKeyPressed(highActivateKey.getValue());
        boolean lowKeyDown = KeyUtils.isKeyPressed(lowActivateKey.getValue());
        boolean instantKeyDown = KeyUtils.isKeyPressed(instantActivateKey.getValue());
        boolean asyncKeyDown = KeyUtils.isKeyPressed(asyncActivateKey.getValue());

        if (highKeyDown && !highKeyWasDown) {
            if (aimMath.getValue() == AimMath.ASYNC_LOCATOR) {
                asyncMode.startAsyncSequence();
            } else {
                normalMode.startNormalSequence(NormalPearlCatchMode.NormalMode.HIGH);
            }
        }
        if (lowKeyDown && !lowKeyWasDown) {
            if (aimMath.getValue() == AimMath.ASYNC_LOCATOR) {
                asyncMode.startAsyncSequence();
            } else {
                normalMode.startNormalSequence(NormalPearlCatchMode.NormalMode.LOW);
            }
        }
        if (instantKeyDown && !instantKeyWasDown) {
            instantMode.startInstantSequence();
        }
        if (asyncKeyDown && !asyncKeyWasDown) {
            asyncMode.startAsyncSequence();
        }

        highKeyWasDown = highKeyDown;
        lowKeyWasDown = lowKeyDown;
        instantKeyWasDown = instantKeyDown;
        asyncKeyWasDown = asyncKeyDown;
    }

    public BooleanSetting getAutoAim() { return autoAim; }
    public EnumSetting<AimMath> getAimMath() { return aimMath; }
    public EnumSetting<PearlAim> getPearlAim() { return pearlAim; }
    public BooleanSetting getSilentAim() { return silentAim; }
    public RangeSetting getHighDelay() { return highDelay; }
    public NumberSetting getPredictionTicks() { return predictionTicks; }
    public BooleanSetting getSwitchBack() { return switchBack; }
    public KeySetting getHighActivateKey() { return highActivateKey; }
    public KeySetting getLowActivateKey() { return lowActivateKey; }
    public KeySetting getInstantActivateKey() { return instantActivateKey; }
    public KeySetting getAsyncActivateKey() { return asyncActivateKey; }

    public NormalPearlCatchMode getNormalMode() { return normalMode; }
    public InstantPearlCatchMode getInstantMode() { return instantMode; }
    public kat.respect.b2.module.modules.movement.pearlcatch.AsyncLocatorPearlCatchMode getAsyncMode() { return asyncMode; }
    public PearlAimCalculator getAimCalc() { return aimCalc; }
}
