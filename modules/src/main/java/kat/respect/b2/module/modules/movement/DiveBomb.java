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
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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
    private final NumberSetting swapDelay = new NumberSetting("Swap Delay", 1.0, 0.0, 3.0, 1.0);
    private final NumberSetting chargeDelay = new NumberSetting("Charge Delay", "Delay between throwing the pearl and throwing the wind charge (ms)", 100.0, 0.0, 2000.0, 10.0);
    private final KeySetting activateKey = new KeySetting("Dive Bomb", GLFW.GLFW_KEY_UNKNOWN);
    private final KeySetting instantActivateKey = new KeySetting("Instant Dive Bomb", GLFW.GLFW_KEY_UNKNOWN);

    private static final Input JUMP_INPUT = new Input(false, false, false, false, true, false, false);

    private boolean activated = false;
    private boolean keyWasDown = false;
    private boolean instantKeyWasDown = false;
    private final TimerUtil timer = new TimerUtil();
    private boolean wasTracking = false;
    private boolean aimApplied = false;

    // Stages:
    // 0 = Idle / Not started
    // 1 = Swapped to Pearl, waiting swapDelay before throw
    // 2 = Pearl Thrown, waiting chargeDelay before Wind Charge swap
    // 3 = Swapped to Wind Charge, waiting swapDelay before throw
    // 4 = Wind Charge Thrown, waiting 1 tick before finishing & restoring slot
    private int stage = 0;
    private InstantRun instantRun = null;

    private ClientInput originalInput = null;
    private MacroInput macroInput = null;

    private int swapRootSlot = -1;

    public DiveBomb() {
        super("DiveBomb", "Tp to the sky with a wind charge and enderpearl", Category.MOVEMENT);
        addSettings(autoJump, silentAim, switchback, swapDelay, chargeDelay, activateKey, instantActivateKey);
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
        if (swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
            swapRootSlot = -1;
        }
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
        if (mc.player == null) return true;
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

    private void swapRestore() {
        if (swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
        }
        swapRootSlot = -1;
    }

    private HitResult createMissFromPlayer() {
        if (mc.player == null) return null;
        Vec3 eye = mc.player.getEyePosition();
        return BlockHitResult.miss(eye, mc.player.getDirection(), BlockPos.containing(eye));
    }

    /** Replaces hitResult with a miss so invokeStartUseItem() always sends UseItem (throw), never UseItemOn / Interact */
    private HitResult spoofHitResultToMiss() {
        if (mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.MISS) {
            return mc.hitResult;
        }
        HitResult original = mc.hitResult;
        HitResult miss = createMissFromPlayer();
        if (miss != null) {
            mc.hitResult = miss;
        }
        return original;
    }

    private void restoreHitResult(HitResult original) {
        if (original != null) {
            mc.hitResult = original;
        }
    }

    private void throwItemSafely() {
        HitResult original = spoofHitResultToMiss();
        try {
            ((IMinecraftAccessor) mc).invokeStartUseItem();
        } finally {
            restoreHitResult(original);
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        // Restore pre-sequence slot if switchback requested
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
            if (!activated && hasItems() && !isCoolingDown()) {
                activated = true;
                stage = 0;
                ensureInput();
                aimApplied = false;
                timer.reset();
            }
        }
        keyWasDown = keyDown;

        if (!activated) return;

        // Stage 0: Initial Aim & Swap to Pearl
        if (stage == 0) {
            if (isCoolingDown()) {
                finish();
                return;
            }
            int pearlSlot = findEnderPearlSlot();
            if (pearlSlot == -1) {
                finish();
                return;
            }
            if (!swapToIfNeeded(pearlSlot)) {
                finish();
                return;
            }
            timer.reset();
            stage = 1;
            return;
        }

        // Stage 1: Wait swapDelay -> Verify Aim & Throw Pearl
        if (stage == 1) {
            if (!timer.delay(swapDelay.getValue().floatValue() * 50f)) return;
            if (!aimApplied) return;
            float currentPitch = silentAim.getValue() ? RotationHandler.getSilentPitch() : mc.player.getXRot();
            if (currentPitch > -88.0f) return;

            throwItemSafely();
            timer.reset();
            stage = 2;
            return;
        }

        // Stage 2: Wait chargeDelay -> Swap to Wind Charge
        if (stage == 2) {
            if (!timer.delay(chargeDelay.getValue().floatValue())) return;
            int chargeSlot = findWindChargeSlot();
            if (chargeSlot == -1) {
                finish();
                return;
            }
            if (!swapToIfNeeded(chargeSlot)) {
                finish();
                return;
            }
            timer.reset();
            stage = 3;
            return;
        }

        // Stage 3: Wait swapDelay -> Throw Wind Charge
        if (stage == 3) {
            if (!timer.delay(swapDelay.getValue().floatValue() * 50f)) return;
            throwItemSafely();
            timer.reset();
            stage = 4;
            return;
        }

        // Stage 4: Wait 1 tick for collision & complete sequence
        if (stage == 4) {
            if (timer.delay(50f)) {
                finish();
            }
        }
    }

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
        boolean offhandHasCharge = mc.player.getOffhandItem().is(Items.WIND_CHARGE);
        int windChargeSlot = findWindChargeSlot();
        int pearlSlot = findEnderPearlSlot();

        if (!offhandHasCharge && windChargeSlot == -1) return;
        if (!mc.player.getMainHandItem().is(Items.ENDER_PEARL) && pearlSlot == -1) return;

        activated = true;
        stage = 0;
        ensureInput();
        aimApplied = false;
        AutoInventoryTotem.blocked = true;
        instantRun = new InstantRun(originalSlot, windChargeSlot, pearlSlot, offhandHasCharge);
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
            swapRootSlot = -1;
        }
        cleanupRotation();
    }

    private static final int STEP_TIMEOUT_TICKS = 15;

    private record Step(Runnable enter, BooleanSupplier done) {}

    private enum Phase { PREP, AIM, THROW, RESTORE }

    private final class InstantRun {
        final int originalSelectedSlot;
        final int windChargeSlot;
        final int pearlSlot;
        final boolean offhandHasCharge;
        final Deque<Step> prep = new ArrayDeque<>();
        final Deque<Step> restore = new ArrayDeque<>();
        Phase phase = Phase.PREP;
        Step current = null;
        int stepTicks = 0;
        int throwStep = 0;
        final TimerUtil throwTimer = new TimerUtil();

        InstantRun(int originalSelectedSlot, int windChargeSlot, int pearlSlot, boolean offhandHasCharge) {
            this.originalSelectedSlot = originalSelectedSlot;
            this.windChargeSlot = windChargeSlot;
            this.pearlSlot = pearlSlot;
            this.offhandHasCharge = offhandHasCharge;

            if (offhandHasCharge) {
                // Offhand already has wind charge: select pearl in main hand
                if (!mc.player.getMainHandItem().is(Items.ENDER_PEARL)) {
                    prep.add(new Step(
                        () -> PacketUtils.setSelectedSlot(pearlSlot),
                        () -> PacketUtils.getSelectedSlot() == pearlSlot));
                }
                if (switchback.getValue() && originalSelectedSlot != pearlSlot) {
                    restore.add(new Step(
                        () -> PacketUtils.setSelectedSlot(originalSelectedSlot),
                        () -> PacketUtils.getSelectedSlot() == originalSelectedSlot));
                }
            } else {
                // Hotbar sequence without offhand spam (GrimAC-safe 2-tick execution)
                if (PacketUtils.getSelectedSlot() != pearlSlot) {
                    prep.add(new Step(
                        () -> PacketUtils.setSelectedSlot(pearlSlot),
                        () -> PacketUtils.getSelectedSlot() == pearlSlot));
                }
            }
        }

        boolean tick() {
            return switch (phase) {
                case PREP -> tickQueue(prep, Phase.AIM);
                case AIM -> tickAim();
                case THROW -> tickThrow();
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
            if (++stepTicks > STEP_TIMEOUT_TICKS) return true;
            return false;
        }

        private boolean tickAim() {
            if (isCoolingDown()) return true;
            if (!aimApplied) return false;
            float pitch = silentAim.getValue() ? RotationHandler.getSilentPitch() : mc.player.getXRot();
            if (pitch <= -88.0f) {
                phase = Phase.THROW;
                throwStep = 0;
                throwTimer.reset();
            }
            return false;
        }

        private boolean tickThrow() {
            if (offhandHasCharge) {
                // Throw pearl (main hand), then wind charge (offhand)
                throwItemSafely();
                KeyUtils.simulateClick(mc.options.keyUse);
                phase = restore.isEmpty() ? null : Phase.RESTORE;
                return restore.isEmpty();
            } else {
                // Hotbar fast sequence
                if (throwStep == 0) {
                    throwItemSafely();
                    PacketUtils.setSelectedSlot(windChargeSlot);
                    throwStep = 1;
                    throwTimer.reset();
                    return false;
                } else if (throwStep == 1) {
                    if (throwTimer.delay(chargeDelay.getValue().floatValue())) {
                        throwItemSafely();
                        if (switchback.getValue()) {
                            PacketUtils.setSelectedSlot(originalSelectedSlot);
                        }
                        return true;
                    }
                    return false;
                }
            }
            return true;
        }
    }
}
