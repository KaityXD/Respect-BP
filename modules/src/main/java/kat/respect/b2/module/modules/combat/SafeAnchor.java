package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.combat.safeanchor.MacroSequenceHandler;
import kat.respect.b2.module.modules.combat.safeanchor.ManualAssistMode;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

public class SafeAnchor extends Module {

    public enum Mode { SILENT, CAMERA, MANUAL }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "SILENT/CAMERA: automated macro. MANUAL: assist mode that automatically swaps hotbar slots as you aim and right-click", Mode.SILENT);
    private final KeySetting triggerKey = new KeySetting("Trigger Key", "Keybind that activates safe anchor macro (SILENT/CAMERA)", GLFW.GLFW_KEY_G);
    private final KeySetting manualActivateKey = new KeySetting("Activate Key", "Key to activate assist in MANUAL mode (default Right Click)", GLFW.GLFW_MOUSE_BUTTON_RIGHT);
    private final BooleanSetting blatant = new BooleanSetting("Blatant", "Execute everything in 1 tick (SILENT mode only)", false);
    private final NumberSetting actionsPerTick = new NumberSetting("Actions Per Tick", "Max macro actions executed per tick", 1.0, 1.0, 5.0, 1.0);
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", "Delay before placing anchor (ticks)", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting glowstoneDelay = new NumberSetting("Glowstone Delay", "Delay before charging anchor (ticks)", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting shieldDelay = new NumberSetting("Shield Delay", "Delay before placing protective shield block (ticks)", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting totemDelay = new NumberSetting("Totem Delay", "Delay before swapping to safe slot (ticks)", 1.0, 0.0, 20.0, 1.0);
    private final NumberSetting explodeDelay = new NumberSetting("Explode Delay", "Delay before exploding anchor (ticks)", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting totemSlot = new NumberSetting("Totem Slot", "Hotbar slot for totem/holding item", 9.0, 1.0, 9.0, 1.0);
    private final NumberSetting range = new NumberSetting("Range", "Targeting range in blocks", 4.5, 3.0, 6.0, 0.1);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", "Rotation speed in deg/s (CAMERA mode)", 180.0, 0.0, 360.0, 1.0);
    private final BooleanSetting protectSelf = new BooleanSetting("Self Protection", "Place protective glowstone block between anchor and self", true);
    private final BooleanSetting checkLoot = new BooleanSetting("Check Loot", "Abort explosion if armor/sword/totem loot is on anchor", true);
    private final BooleanSetting manualClick = new BooleanSetting("Auto Click", "MANUAL mode: click automatically once your crosshair is on target. Off = you right click yourself, the module only swaps slots", true);

    private int finishCooldown = 0;

    private final MacroSequenceHandler macroHandler = new MacroSequenceHandler(this);
    private final ManualAssistMode manualAssistMode = new ManualAssistMode(this);

    public SafeAnchor() {
        super("SafeAnchor", "Blows up respawn anchors without hurting yourself", Category.COMBAT);
        triggerKey.setVisibility(() -> mode.getValue() != Mode.MANUAL);
        manualActivateKey.setVisibility(() -> mode.getValue() == Mode.MANUAL);
        blatant.setVisibility(() -> mode.getValue() == Mode.SILENT);
        actionsPerTick.setVisibility(() -> !blatant.getValue() || mode.getValue() != Mode.SILENT);
        placeDelay.setVisibility(() -> !blatant.getValue() || mode.getValue() != Mode.SILENT);
        glowstoneDelay.setVisibility(() -> !blatant.getValue() || mode.getValue() != Mode.SILENT);
        shieldDelay.setVisibility(() -> (!blatant.getValue() || mode.getValue() != Mode.SILENT) && protectSelf.getValue());
        totemDelay.setVisibility(() -> !blatant.getValue() || mode.getValue() != Mode.SILENT);
        explodeDelay.setVisibility(() -> !blatant.getValue() || mode.getValue() != Mode.SILENT);
        rotationSpeed.setVisibility(() -> mode.getValue() == Mode.CAMERA);
        manualClick.setVisibility(() -> mode.getValue() == Mode.MANUAL);
        addSettings(mode, triggerKey, manualActivateKey, blatant, actionsPerTick, placeDelay, glowstoneDelay, shieldDelay, totemDelay, explodeDelay, totemSlot, range, rotationSpeed, protectSelf, checkLoot, manualClick);
    }

    public boolean isMacroActive() {
        return macroHandler.isMacroActive();
    }

    public void setActive(boolean active) {
        macroHandler.setActive(active);
    }

    public void setTargetAnchorPos(BlockPos pos) {
        macroHandler.setTargetAnchorPos(pos);
    }

    public int getFinishCooldown() {
        return finishCooldown;
    }

    public void setFinishCooldown(int cooldown) {
        this.finishCooldown = cooldown;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        macroHandler.fullReset();
        manualAssistMode.reset();
        finishCooldown = 0;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        macroHandler.fullReset();
        manualAssistMode.reset();
        finishCooldown = 0;
        RotationHandler.clearSilent();
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || !macroHandler.isMacroActive() || mode.getValue() != Mode.CAMERA) return;

        mc.player.setYRot(macroHandler.getRotationEngine().getCurrentYaw());
        mc.player.yRotO = macroHandler.getRotationEngine().getPreviousYaw();
        mc.player.setXRot(macroHandler.getRotationEngine().getCurrentPitch());
        mc.player.xRotO = macroHandler.getRotationEngine().getPreviousPitch();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.screen != null || mc.player == null || mc.level == null) return;

        if (mode.getValue() == Mode.MANUAL) {
            manualAssistMode.handleManualMode();
        } else {
            macroHandler.onMotion(event);
        }
    }

    public EnumSetting<Mode> getMode() { return mode; }
    public KeySetting getTriggerKey() { return triggerKey; }
    public KeySetting getManualActivateKey() { return manualActivateKey; }
    public BooleanSetting getBlatant() { return blatant; }
    public NumberSetting getActionsPerTick() { return actionsPerTick; }
    public NumberSetting getPlaceDelay() { return placeDelay; }
    public NumberSetting getGlowstoneDelay() { return glowstoneDelay; }
    public NumberSetting getShieldDelay() { return shieldDelay; }
    public NumberSetting getTotemDelay() { return totemDelay; }
    public NumberSetting getExplodeDelay() { return explodeDelay; }
    public NumberSetting getSwitchDelay() { return placeDelay; }
    public NumberSetting getTotemSlot() { return totemSlot; }
    public NumberSetting getRange() { return range; }
    public NumberSetting getRotationSpeed() { return rotationSpeed; }
    public BooleanSetting getProtectSelf() { return protectSelf; }
    public BooleanSetting getCheckLoot() { return checkLoot; }
    public BooleanSetting getManualClick() { return manualClick; }
}
