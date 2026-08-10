package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtil;
import kat.respect.b2.util.TimerUtil;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.BooleanSupplier;

public final class DiveBomb extends Module {

    private final BooleanSetting autoJump = new BooleanSetting("Auto Jump", true);
    private final BooleanSetting silentAim = new BooleanSetting("Silent Aim", true);
    private final BooleanSetting switchback = new BooleanSetting("Switchback", true);
    private final NumberSetting tickDelay = new NumberSetting("Tick Delay", 2.0, 0.0, 6.0, 1.0);
    private final KeySetting activateKey = new KeySetting("Dive Bomb", GLFW.GLFW_KEY_UNKNOWN);
    private final KeySetting instantActivateKey = new KeySetting("Instant Dive Bomb", GLFW.GLFW_KEY_UNKNOWN);

    private static final Input JUMP_INPUT = new Input(false, false, false, false, true, false, false);

    private boolean activated = false;
    private boolean keyWasDown = false;
    private boolean instantKeyWasDown = false;
    private final TimerUtil timer = new TimerUtil();
    private boolean wasTracking = false;
    // True once onMotion has aimed for the current sequence; gates the throw so the
    // silent rotation reaches the server before the pearl leaves the hand (and so a
    // stale silentPitch from a previous sequence can't pass the pitch gate early).
    private boolean aimApplied = false;

    private int stage = 0; // 0 = Charge, 1 = Wait, 2 = Pearl, 3 = 1-tick gap
    private InstantRun instantRun = null;

    // Input is swapped for a MacroInput while enabled so movement can be cancelled mid-dive.
    private ClientInput originalInput = null;
    private MacroInput macroInput = null;

    // Swap tracking (SwapStateManager replacement): the slot held before the sequence.
    private int swapRootSlot = -1;

    public DiveBomb() {
        super("DiveBomb", "Tp to the sky with a wind charge and enderpearl", Category.MOVEMENT);
        addSettings(autoJump, silentAim, switchback, tickDelay, activateKey, instantActivateKey);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        ensureInput();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        AutoInventoryTotem.blocked = false;
        cleanupRotation();
        activated = false;
        keyWasDown = false;
        instantKeyWasDown = false;
        instantRun = null;
        swapRootSlot = -1;
        timer.reset();
        stage = 0;
        aimApplied = false;
        if (mc.player != null && macroInput != null && mc.player.input == macroInput) {
            mc.player.input = originalInput;
        }
        originalInput = null;
        macroInput = null;
    }

    private void ensureInput() {
        if (mc.player == null || mc.player.input == macroInput) return;
        originalInput = mc.player.input;
        macroInput = new MacroInput();
        mc.player.input = macroInput;
    }

    /** Replaces LocalPlayer.input while enabled. tick() feeds the forced dive input instead of the keyboard. */
    private final class MacroInput extends KeyboardInput {
        MacroInput() {
            super(mc.options);
        }

        @Override
        public void tick() {
            if (!activated) {
                super.tick();
                return;
            }
            // to make thrown items less affected by movement
            boolean jump = autoJump.getValue() && instantRun == null && mc.player != null && mc.player.onGround();
            keyPresses = jump ? JUMP_INPUT : Input.EMPTY;
            moveVector = Vec2.ZERO;
        }
    }

    private boolean hasItems() {
        return InventoryUtil.findItemWithPredicateInHotbar(s -> s.getItem() == Items.WIND_CHARGE) != -1 &&
               InventoryUtil.findItemWithPredicateInHotbar(s -> s.getItem() == Items.ENDER_PEARL) != -1;
    }

    private boolean isCoolingDown() {
        return mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL)) ||
               mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE));
    }

    private int findEnderPearlSlot() {
        return InventoryUtil.findItemWithPredicateInHotbar(s -> s.getItem() == Items.ENDER_PEARL);
    }

    private int findWindChargeSlot() {
        return InventoryUtil.findItemWithPredicateInHotbar(s -> s.getItem() == Items.WIND_CHARGE);
    }

    private void cleanupRotation() {
        if (!wasTracking) return;
        RotationHandler.clearSilent();
        wasTracking = false;
    }

    private boolean swapToIfNeeded(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        if (PacketUtils.getSelectedSlot() == slot) return true;
        if (swapRootSlot == -1) swapRootSlot = PacketUtils.getSelectedSlot();
        PacketUtils.setSelectedSlot(slot);
        return true;
    }

    /** Switchback: swap back to the slot held before the sequence. */
    private void swapRestore() {
        if (swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
        }
        swapRootSlot = -1;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        // Restore the pre-sequence slot a tick after the sequence ended (switchback mode).
        if (switchback.getValue() && !activated && swapRootSlot != -1 && timer.delay(50f)) {
            swapRestore();
        }

        tickInstantKey();
        if (instantRun != null) {
            if (instantRun.tick()) stopInstant();
            return;
        }

        if (!activated && (!hasItems() || isCoolingDown())) return;

        boolean keyDown = KeyUtils.isKeyPressed(activateKey.getValue());
        if (keyDown && !keyWasDown) {
            activated = true;
            stage = 0;
            ensureInput();
            aimApplied = false;
        }
        keyWasDown = keyDown;

        if (!activated) return;

        // Gate runs a tick after the aim (set in onMotion, at aiStep HEAD) so the silent
        // rotation has reached the server before the first throw.
        if (!aimApplied) return;
        float currentPitch = silentAim.getValue() ? RotationHandler.getSilentPitch() : mc.player.getXRot();
        if (currentPitch >= -89.5f) return;

        if (stage == 0) {
            // START: Ender Pearl
            if (isCoolingDown()) return;

            int pearlSlot = findEnderPearlSlot();
            if (pearlSlot != -1) {
                if (!swapToIfNeeded(pearlSlot)) {
                    finish();
                    return;
                }
                ((IMinecraftAccessor) mc).invokeStartUseItem();
                timer.reset();
                stage = 1;
            }
        } else if (stage == 1) {
            // WAIT
            if (timer.delay(tickDelay.getValue().floatValue() * 50f)) {
                stage = 2;
            }
        } else if (stage == 2) {
            // Wind Charge
            int chargeSlot = findWindChargeSlot();
            if (chargeSlot != -1) {
                if (!swapToIfNeeded(chargeSlot)) {
                    finish();
                    return;
                }
                ((IMinecraftAccessor) mc).invokeStartUseItem();
                timer.reset();
                stage = 3;
            } else {
                finish();
            }
        } else if (stage == 3) {
            // 1 tick to ensure the pearl and charge collide
            if (timer.delay(50f)) {
                finish();
            }
        }
    }

    /**
     * Aim from MotionEvent PRE (aiStep HEAD). RotationHandler.startTick() runs right
     * before this event and clears rotationSetThisTick, so a setSilent issued from
     * TickEvent PRE would make endTick() take the reset branch: it drags the real yaw
     * to the silent yaw every tick (visible camera turn) and kills silentActive before
     * render. Here the flag survives to endTick, so the camera never moves.
     */
    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) return;

        if (instantRun != null) {
            handleAim();
            aimApplied = true;
            return;
        }

        if (activated) {
            handleAim();
            aimApplied = true;
        }
    }

    /** Aim straight up while preserving yaw, so the pearl/charge launch straight. */
    private void handleAim() {
        float yaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : mc.player.getYRot();
        Vec3 target = mc.player.getEyePosition().add(Vec3.directionFromRotation(-89.9f, yaw).scale(10));
        float[] rots = RotationUtil.getRotationsTo(mc.player.getEyePosition(), target);
        if (silentAim.getValue()) {
            RotationHandler.setSilent(rots[0], rots[1], 450.0F, RotationHandler.PRIORITY_HIGH);
        } else {
            mc.player.setYRot(rots[0]);
            mc.player.setXRot(rots[1]);
        }
        wasTracking = true;
    }

    private void tickInstantKey() {
        boolean down = KeyUtils.isKeyPressed(instantActivateKey.getValue());
        if (down && !instantKeyWasDown) startInstant();
        instantKeyWasDown = down;
    }

    private void startInstant() {
        if (activated || instantRun != null || isCoolingDown()) return;

        int originalSlot = PacketUtils.getSelectedSlot();
        boolean restoreOffhand = !mc.player.getOffhandItem().is(Items.WIND_CHARGE);
        int windChargeSlot = findWindChargeSlot();
        int pearlSlot = findEnderPearlSlot();

        if (restoreOffhand && windChargeSlot == -1) return;
        if (!mc.player.getMainHandItem().is(Items.ENDER_PEARL) && pearlSlot == -1) return;

        activated = true;
        stage = 0;
        ensureInput();
        aimApplied = false;
        AutoInventoryTotem.blocked = true;
        instantRun = new InstantRun(originalSlot, windChargeSlot, pearlSlot, restoreOffhand);
    }

    private void stopInstant() {
        AutoInventoryTotem.blocked = false;
        instantRun = null;
        activated = false;
        stage = 0;
        aimApplied = false;
        cleanupRotation();
    }

    private boolean isInstantReady() {
        return mc.player.getMainHandItem().is(Items.ENDER_PEARL)
            && mc.player.getOffhandItem().is(Items.WIND_CHARGE);
    }

    private void finish() {
        activated = false;
        stage = 0;
        aimApplied = false;
        if (!switchback.getValue()) {
            swapRootSlot = -1; // stay on the last item
        }
        cleanupRotation();
    }

    private static final int STEP_TIMEOUT_TICKS = 10;

    private record Step(Runnable enter, BooleanSupplier done) {}

    private enum Phase { PREP, AIM, THROW, RESTORE }

    private final class InstantRun {
        final int originalSelectedSlot;
        final int windChargeSlot;
        final boolean restoreOffhand;
        final Deque<Step> prep = new ArrayDeque<>();
        final Deque<Step> restore = new ArrayDeque<>();
        Phase phase = Phase.PREP;
        Step current = null;
        int stepTicks = 0;

        InstantRun(int originalSelectedSlot, int windChargeSlot, int pearlSlot, boolean restoreOffhand) {
            this.originalSelectedSlot = originalSelectedSlot;
            this.windChargeSlot = windChargeSlot;
            this.restoreOffhand = restoreOffhand;

            if (restoreOffhand) {
                prep.add(selectSlot(windChargeSlot));
                prep.add(swapOffhand(true));
            }
            if (!mc.player.getMainHandItem().is(Items.ENDER_PEARL)) {
                prep.add(new Step(
                    () -> PacketUtils.setSelectedSlot(pearlSlot),
                    () -> mc.player.getMainHandItem().is(Items.ENDER_PEARL)));
            }

            if (restoreOffhand) {
                restore.add(selectSlot(windChargeSlot));
                restore.add(swapOffhand(false));
                restore.add(new Step(
                    () -> PacketUtils.setSelectedSlot(originalSelectedSlot),
                    () -> true));
            }
        }

        private Step selectSlot(int slot) {
            return new Step(
                () -> PacketUtils.setSelectedSlot(slot),
                () -> PacketUtils.getSelectedSlot() == slot);
        }

        private Step swapOffhand(boolean expectWindChargeInOffhand) {
            return new Step(
                () -> KeyUtils.simulateClick(mc.options.keySwapOffhand),
                () -> mc.player.getOffhandItem().is(Items.WIND_CHARGE) == expectWindChargeInOffhand);
        }

        boolean tick() {
            return switch (phase) {
                case PREP -> tickQueue(prep, Phase.AIM);
                case AIM -> tickAim();
                case THROW -> {
                    // two clicks: main hand pearl, then offhand wind charge
                    KeyUtils.simulateClick(mc.options.keyUse);
                    KeyUtils.simulateClick(mc.options.keyUse);
                    if (restoreOffhand) {
                        phase = Phase.RESTORE;
                        yield false;
                    }
                    yield true;
                }
                case RESTORE -> tickQueue(restore, null);
            };
        }

        private boolean tickQueue(Deque<Step> q, Phase next) {
            if (current == null) {
                if (q.isEmpty()) {
                    if (next == null) return true;
                    phase = next;
                    return false;
                }
                current = q.poll();
                current.enter.run();
                stepTicks = 0;
            }
            if (current.done.getAsBoolean()) {
                current = null;
                return false;
            }
            if (++stepTicks > STEP_TIMEOUT_TICKS) return abort();
            return false;
        }

        private boolean tickAim() {
            if (!isInstantReady() || isCoolingDown()) return abort();
            if (!aimApplied) return false;
            float pitch = silentAim.getValue() ? RotationHandler.getSilentPitch() : mc.player.getXRot();
            if (pitch < -89.5f) phase = Phase.THROW;
            return false;
        }

        private boolean abort() {
            if (restoreOffhand && phase != Phase.RESTORE
                && mc.player.getOffhandItem().is(Items.WIND_CHARGE)) {
                phase = Phase.RESTORE;
                current = null;
                return false;
            }
            return true;
        }
    }
}
