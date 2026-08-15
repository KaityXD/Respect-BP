package kat.respect.b2.module.modules.combat;

import com.mojang.blaze3d.platform.InputConstants;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.KeyEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWMouseButtonCallback;

/**
 * Reworked 1:1 from Vape's Triggerbot. Ports: Select first hit, Require mouse down,
 * Ignore activation click, Air crits, Shield check, Target miss chance, Early hit
 * chance, Extra delay, Mouse over delay, 50ms attack timer, Limit to items.
 * The old b2 CPS/legit-click/weapon-only/mobs settings are kept on top of that model.
 */
public class TriggerBot extends Module {

    private final BooleanSetting selectFirstHit = new BooleanSetting("Select First Hit", "Waits for the opponent to hit you first before attacking", false);
    private final BooleanSetting requireMouseDown = new BooleanSetting("Require Mouse Down", "Only attack while the attack key is held", false);
    private final BooleanSetting ignoreActivationClick = new BooleanSetting("Ignore Activation Click", "Ignores the click that started holding the mouse button", true);
    private final BooleanSetting airCrits = new BooleanSetting("Air Crits", "Won't attack in air unless you will crit (falling)", false);
    private final BooleanSetting shieldCheck = new BooleanSetting("Shield Check", "Won't attack players blocking with a shield", false);
    private final NumberSetting targetMissChance = new NumberSetting("Target Miss Chance", "Chance to attack without hovering a valid target when attack is ready", 0.0, 0.0, 100.0, 1.0);
    private final NumberSetting earlyHitChance = new NumberSetting("Early Hit Chance", "Chance to attack earlier than the attack is ready", 0.0, 0.0, 100.0, 1.0);
    private final RangeSetting extraDelay = new RangeSetting("Extra Delay", -20.0, 20.0, 0.0, 0.0, 1.0);
    private final RangeSetting mouseOverDelay = new RangeSetting("Mouse Over Delay", 0.0, 200.0, 0.0, 0.0, 10.0);
    private final BooleanSetting limitToItems = new BooleanSetting("Limit to Items", "Trigger only while holding a weapon", false);

    // b2 extras kept from the original module
    private final BooleanSetting legitClick = new BooleanSetting("Legit Click", "Simulate real mouse clicks through GLFW instead of direct attacks", true);
    private final RangeSetting holdTime = new RangeSetting("Hold Time", 5.0, 150.0, 25.0, 55.0, 5.0);
    private final BooleanSetting targetsMobs = new BooleanSetting("Mobs", "", false);
    private final BooleanSetting blockCheck = new BooleanSetting("Block Check", "", false);

    private static final Minecraft mc = Minecraft.getInstance();

    private final TimerUtil attackTimer = new TimerUtil();
    private final TimerUtil mouseOverTimer = new TimerUtil();
    private final TimerUtil selectTimer = new TimerUtil();

    private boolean waitingForFirstHit = false;
    private boolean missAttackPending = false;
    private int lastHurtTime = 0;
    private boolean graceActive = false;
    private long mouseOverDelayMs = 0L;
    private boolean mouseDown = false;
    private int selectTargetId = -1;
    private boolean releasePending = false;
    private int mouseOverTargetId = -1;
    private int earlyHitTicks = 0;
    private boolean cancelNextClick = false;
    private long lastAttackTime = 0L;

    // Legit click release state
    private long releaseAt = 0L;

    public TriggerBot() {
        super("TriggerBot", "Automatically attacks entities under your crosshair", Category.COMBAT);
        ignoreActivationClick.setVisibility(() -> requireMouseDown.getValue());
        holdTime.setVisibility(() -> legitClick.getValue());
        addSettings(selectFirstHit, requireMouseDown, ignoreActivationClick, airCrits, shieldCheck, targetMissChance, earlyHitChance, extraDelay, mouseOverDelay, limitToItems, legitClick, holdTime, targetsMobs, blockCheck);
    }

    @Override
    protected void onDisable() {
        mouseDown = false;
        missAttackPending = false;
        earlyHitTicks = 0;
        cancelNextClick = false;
        resetMouseOverState();
        resetSelectState();
        if (releasePending) {
            releaseLeftClick();
            releasePending = false;
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null) return;

        LocalPlayer player = mc.player;

        // Finish a legit click that's currently held down
        if (releasePending && System.currentTimeMillis() >= releaseAt) {
            releaseLeftClick();
            releasePending = false;
            return;
        }

        int hurtTime = player.hurtTime;
        boolean wasJustHurt = lastHurtTime <= 0 && hurtTime > 0;
        lastHurtTime = hurtTime;

        if (requireMouseDown.getValue() && mouseDown && !mc.options.keyAttack.isDown()) {
            mouseDown = false;
            resetSelectState();
        }

        if (selectFirstHit.getValue() && waitingForFirstHit && selectTargetId != -1 && wasJustHurt) {
            waitingForFirstHit = false;
        }

        if (!attackTimer.delay(50.0F)) {
            return;
        }

        if (blockCheck.getValue() && mc.gameMode != null && mc.gameMode.isDestroying()) {
            return;
        }

        if (!canAttack(true)) {
            return;
        }

        float cooldownOffset = (float) extraDelay.getRandomValue() - earlyHitTicks;

        HitResult crosshairHit = mc.hitResult;
        if (crosshairHit instanceof EntityHitResult ehr && ehr.getEntity() instanceof LivingEntity target) {
            if (isValidTarget(target)) {
                if (updateSelectFirstHit(target, wasJustHurt)
                        && hasMouseOverDelayElapsed(target) && isAttackReady(cooldownOffset)) {
                    attack(target);
                }
            } else {
                resetMouseOverState();
                updateSelectGrace();
            }
        } else {
            resetMouseOverState();
            updateSelectGrace();
            if (missAttackPending && isSelectFirstHitSatisfied() && isAttackReady(cooldownOffset)) {
                attack(null);
                missAttackPending = false;
            }
        }
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (event.getTarget() != null) {
            lastAttackTime = System.currentTimeMillis();
        }
    }

    /** The click that reaches vanilla's startAttack — used to swallow the activation click. */
    @EventHandler
    public void onClickAttack(ClickAttackEvent event) {
        if (cancelNextClick) {
            cancelNextClick = false;
            event.cancel();
        }
    }

    /** Covers both mouse buttons (MouseMixin posts button ids) and keyboard rebinds (KeyboardMixin posts keycodes). */
    @EventHandler
    public void onKey(KeyEvent event) {
        if (mc.player == null || mc.options == null) return;
        InputConstants.Key attackKey = KeyUtils.keyOf(mc.options.keyAttack);
        if (attackKey == null || attackKey.getValue() != event.getKey()) return;
        handleInput(event.isPress());
    }

    /**
     * Vape's handleInput: with Require Mouse Down, the press that starts holding
     * (mouseDown false -> true) is special-cased — if Ignore Activation Click is on
     * and the cooldown isn't ready even at the earliest configured offset, or the
     * crosshair is on nothing, that click is cancelled so it can't attack.
     * Every other press fires the attack synchronously (direct mode) and rolls the
     * early-hit and miss-attack chances.
     */
    private void handleInput(boolean pressed) {
        if (requireMouseDown.getValue() && pressed && !mouseDown) {
            mouseDown = true;
            if (ignoreActivationClick.getValue() && canAttack(false)) {
                boolean cancelActivationClick = false;
                if (!isAttackReady((float) extraDelay.getMinValue())) {
                    cancelActivationClick = true;
                }
                HitResult crosshairHit = mc.hitResult;
                if (crosshairHit == null || crosshairHit.getType() == HitResult.Type.MISS) {
                    cancelActivationClick = true;
                }
                if (cancelActivationClick) {
                    cancelNextClick = true;
                    return;
                }
            }
            // Not swallowed: fall through so the activation click still attacks.
        }
        if (pressed) {
            int earlyHitPercent = earlyHitChance.getValue().intValue();
            earlyHitTicks = earlyHitPercent > 0 && Math.random() * 100 < earlyHitPercent
                    ? 2 + (int) (Math.random() * 2) : 0;

            // Vape-style synchronous attack: fire on the press event itself instead of
            // waiting for the next tick plus the 50ms attack timer — that wait was what
            // made direct-attack mode feel dead. With Legit Click the synthesized press
            // already attacks through vanilla startAttack, so only direct attacks fire here.
            if (!legitClick.getValue()) {
                attackOnPress();
            }

            boolean hoveringValidTarget = false;
            if (mc.hitResult instanceof EntityHitResult ehr && ehr.getEntity() instanceof LivingEntity entity) {
                hoveringValidTarget = isValidTarget(entity);
            }

            int missPercent = targetMissChance.getValue().intValue();
            missAttackPending = hoveringValidTarget && missPercent > 0 && Math.random() * 100 < missPercent;
        }
    }

    /**
     * Direct-attack press path (Vape's model): the attack fires on the input event,
     * same instant the button goes down — no tick alignment, no 50ms gate. The tick
     * path stays as the hold/auto-fire fallback (Require Mouse Down off).
     */
    private void attackOnPress() {
        if (mc.player == null) return;
        if (!canAttack(false)) return;
        if (blockCheck.getValue() && mc.gameMode != null && mc.gameMode.isDestroying()) return;
        if (!(mc.hitResult instanceof EntityHitResult ehr && ehr.getEntity() instanceof LivingEntity target)) return;
        if (!isValidTarget(target)) return;

        if (selectFirstHit.getValue()) {
            int entityId = target.getId();
            if (selectTargetId != entityId || waitingForFirstHit) {
                // New entity: (re)arm the select-first-hit gate; the tick path
                // attacks once the target hits us first.
                selectTargetId = entityId;
                waitingForFirstHit = true;
                graceActive = false;
                selectTimer.reset();
                return;
            }
        }

        if (!hasMouseOverDelayElapsed(target)) return;

        float cooldownOffset = (float) extraDelay.getRandomValue() - earlyHitTicks;
        if (!isAttackReady(cooldownOffset)) return;

        attack(target);
        // Direct mode replaces the physical click — swallow it so the same press
        // doesn't double-attack through vanilla startAttack on a dead cooldown.
        cancelNextClick = true;
    }

    private boolean canAttack(boolean requireActivation) {
        if (mc.screen != null || !mc.isWindowActive()) {
            return false;
        }
        if (requireActivation && (!mc.isWindowActive() || (requireMouseDown.getValue() && !mouseDown))) {
            return false;
        }
        if (limitToItems.getValue() && !holdingWeapon()) {
            return false;
        }
        LocalPlayer player = mc.player;
        if (airCrits.getValue() && !player.onGround()) {
            double verticalMovement = player.getY() - player.yOld;
            if (verticalMovement >= 0.0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Vape's AttackCooldownUtil ignores the passed offset entirely (full-cooldown
     * check only) and its Extra Delay sign is inverted in the caller — this port
     * wires the offset into the check so both settings work as documented:
     * positive delay attacks later, negative attacks before full cooldown.
     */
    private boolean isAttackReady(float cooldownOffset) {
        if (mc.player == null) return false;
        if (cooldownOffset >= 0.0F) {
            return mc.player.getAttackStrengthScale(0.0F) >= 1.0F;
        }
        // Negative offset: attack when the remaining charge time is within |offset| ticks.
        float delayMs = mc.player.getCurrentItemAttackStrengthDelay() * 50.0F;
        float remainingMs = (1.0F - mc.player.getAttackStrengthScale(0.0F)) * delayMs;
        return remainingMs <= -cooldownOffset * 50.0F;
    }

    private boolean hasMouseOverDelayElapsed(LivingEntity entity) {
        int entityId = entity.getId();
        if (mouseOverTargetId != entityId) {
            mouseOverTargetId = entityId;
            mouseOverDelayMs = (long) mouseOverDelay.getRandomValue();
            mouseOverTimer.reset();
        }
        return mouseOverTimer.delay(mouseOverDelayMs);
    }

    private void resetMouseOverState() {
        mouseOverTargetId = -1;
        mouseOverDelayMs = 0L;
        mouseOverTimer.reset();
    }

    private boolean updateSelectFirstHit(LivingEntity entity, boolean wasJustHurt) {
        if (!selectFirstHit.getValue()) {
            resetSelectState();
            return true;
        }
        int entityId = entity.getId();
        if (selectTargetId != entityId) {
            selectTargetId = entityId;
            waitingForFirstHit = true;
        }
        graceActive = false;
        selectTimer.reset();
        if (waitingForFirstHit && wasJustHurt) {
            waitingForFirstHit = false;
        }
        return !waitingForFirstHit;
    }

    private boolean isSelectFirstHitSatisfied() {
        return !selectFirstHit.getValue() || selectTargetId == -1 || !waitingForFirstHit;
    }

    private void updateSelectGrace() {
        if (!selectFirstHit.getValue() || selectTargetId == -1) {
            return;
        }
        if (!graceActive) {
            graceActive = true;
            selectTimer.reset();
            return;
        }
        if (selectTimer.delay(1000.0F)) {
            resetSelectState();
        }
    }

    private void resetSelectState() {
        selectTargetId = -1;
        waitingForFirstHit = false;
        graceActive = false;
        selectTimer.reset();
    }

    private void attack(LivingEntity target) {
        long now = System.currentTimeMillis();
        if (legitClick.getValue()) {
            pressLeftClick();
            releasePending = true;
            releaseAt = now + randomRange(holdTime);
        } else {
            if (mc.gameMode != null && target != null) {
                mc.gameMode.attack(mc.player, target);
            }
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
        lastAttackTime = now;
        attackTimer.reset();
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (shieldCheck.getValue() && entity instanceof Player && entity.isBlocking()) {
            return false;
        }
        if (entity.isRemoved() || entity.deathTime > 5 || entity == mc.player || entity == mc.getCameraEntity()) return false;
        if (!(entity instanceof Player) && !targetsMobs.getValue()) return false;
        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            kat.respect.b2.module.modules.misc.Teams teams = (kat.respect.b2.module.modules.misc.Teams) kat.respect.b2.module.ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.misc.Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }

    private boolean holdingWeapon() {
        LocalPlayer player = mc.player;
        if (player == null) return false;
        var item = player.getMainHandItem().getItem();
        return item == net.minecraft.world.item.Items.WOODEN_SWORD || item == net.minecraft.world.item.Items.STONE_SWORD ||
               item == net.minecraft.world.item.Items.IRON_SWORD || item == net.minecraft.world.item.Items.GOLDEN_SWORD ||
               item == net.minecraft.world.item.Items.DIAMOND_SWORD || item == net.minecraft.world.item.Items.NETHERITE_SWORD ||
               item == net.minecraft.world.item.Items.WOODEN_AXE || item == net.minecraft.world.item.Items.STONE_AXE ||
               item == net.minecraft.world.item.Items.IRON_AXE || item == net.minecraft.world.item.Items.GOLDEN_AXE ||
               item == net.minecraft.world.item.Items.DIAMOND_AXE || item == net.minecraft.world.item.Items.NETHERITE_AXE;
    }

    // ==================== Legit GLFW clicks ====================

    private void pressLeftClick() {
        invokeMouseCallback(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_PRESS);
    }

    private void releaseLeftClick() {
        invokeMouseCallback(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_RELEASE);
    }

    private void invokeMouseCallback(int button, int action) {
        long window = mc.getWindow().handle();
        if (window == 0L) return;
        // Goes through Minecraft's real MouseHandler — identical to a physical click
        GLFWMouseButtonCallback callback = GLFW.glfwSetMouseButtonCallback(window, null);
        GLFW.glfwSetMouseButtonCallback(window, callback);
        if (callback != null) {
            callback.invoke(window, button, action, 0);
        }
    }

    private long randomRange(RangeSetting setting) {
        double min = setting.getMinValue();
        double max = setting.getMaxValue();
        return (long) (min + Math.random() * (max - min));
    }
}
