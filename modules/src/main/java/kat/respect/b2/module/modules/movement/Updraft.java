package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.RotationUtil;
import kat.respect.b2.util.TrajectoryLaunchUtils;
import kat.respect.b2.util.simulation.PearlSimulation;
import kat.respect.b2.util.simulation.WindChargeSimulation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * PearlCatch, but tuned for an updraft: the pearl is thrown at a forced
 * upward pitch and the wind charge aims at a point offset vertically from
 * the pearl, so the burst launches you upward instead of forward.
 */
public final class Updraft extends Module {

    private static final float PEARL_SPEED = 1.5F;
    private static final float WIND_CHARGE_SPEED = 1.5F;
    private static final int PRE_THROW_AIM_TICKS = 1;
    // Accounts for the pearl already being in flight before the wind charge can spawn and move.
    private static final int PEARL_WIND_ALIGNMENT_OFFSET = 2;
    private static final int TRACKING_TIMEOUT_TICKS = 60;
    private static final int TRACKING_SEARCH_AHEAD_TICKS = 50;
    private static final double COARSE_ACCEPT_DISTANCE = 1.5;
    private static final double REFINED_ACCEPT_DISTANCE = 1.2;
    private static final double AIM_OFFSET_RADIANS = 0.035;
    private static final float MIN_AIM_SPEED = 400.0F;
    private static final float MAX_AIM_SPEED = 1800.0F;
    private static final float AIM_SPEED_BUFFER = 1.35F;

    private final BooleanSetting autoAim = new BooleanSetting("Auto Aim", true);
    private final EnumSetting<AimMath> aimMath = new EnumSetting<>("Aim Math", AimMath.BLATANT);
    private final BooleanSetting silentAim = new BooleanSetting("Silent Aim", true);
    private final BooleanSetting forceThrowPitch = new BooleanSetting("Force Throw Pitch", "Throw the pearl upward at the set pitch instead of where you look", true);
    private final NumberSetting throwPitch = new NumberSetting("Throw Pitch", "Pitch the pearl is thrown at (negative = up)", -75.0, -90.0, 90.0, 1.0);
    private final NumberSetting catchOffsetY = new NumberSetting("Catch Offset Y", "Vertical offset of the wind charge aim point above/below the pearl", 1.0, -2.0, 2.0, 0.1);
    private final RangeSetting highDelay = new RangeSetting("High Delay", 0.0, 10.0, 2.0, 2.0, 1.0);
    private final NumberSetting predictionTicks = new NumberSetting("Prediction Range", 60.0, 20.0, 100.0, 1.0);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final KeySetting highActivateKey = new KeySetting("High Pearl Catch", GLFW.GLFW_KEY_UNKNOWN);
    private final KeySetting lowActivateKey = new KeySetting("Low Pearl Catch", GLFW.GLFW_KEY_UNKNOWN);
    private final KeySetting instantActivateKey = new KeySetting("Instant Pearl Catch", GLFW.GLFW_KEY_UNKNOWN);

    public enum AimMath {
        REGULAR, BLATANT, WINDMOUSE
    }

    private enum State { IDLE, THROW_PEARL, WAIT, TRACKING, PRE_THROW, THROW_WIND_CHARGE, SWITCH_BACK }
    private enum NormalMode { HIGH, LOW }
    private enum InstantState {
        IDLE,
        SELECT_WIND_CHARGE,
        WAIT_WIND_CHARGE_SELECTED,
        SWAP_WIND_CHARGE_TO_OFFHAND,
        WAIT_WIND_CHARGE_OFFHAND,
        SELECT_PEARL,
        WAIT_PEARL_SELECTED,
        THROW_BOTH,
        RESTORE_SELECT_WIND_CHARGE,
        RESTORE_WAIT_WIND_CHARGE_SELECTED,
        RESTORE_SWAP_OFFHAND,
        RESTORE_WAIT_OFFHAND,
        RESTORE_SELECTED_SLOT
    }

    private State state = State.IDLE;
    private InstantState instantState = InstantState.IDLE;
    private boolean highKeyWasDown = false;
    private boolean lowKeyWasDown = false;
    private boolean instantKeyWasDown = false;
    private boolean wasTracking = false;
    private int tickCounter = 0;
    private int pearlThrowTick = -1;
    private int noSolutionTicks = 0;
    private int sampledDelayTicks = 2;
    private int originalSelectedSlot = -1;
    private int instantWindChargeSlot = -1;
    private int instantPearlSlot = -1;
    private boolean instantMovedWindChargeToOffhand = false;
    private int instantTicksInState = 0;

    // Swap tracking (SwapStateManager replacement).
    private int swapRootSlot = -1;
    private int activeTargetSlot = -1;

    private Vec3 targetAimPoint;
    private InterceptPlan targetPlan;
    private final List<Vec3> predictedPearlPath = new ArrayList<>();

    public Updraft() {
        super("Updraft", "Pearl catch that looks up: throws the pearl upward and boosts it from above for an updraft launch.", Category.MOVEMENT);
        silentAim.setVisibility(() -> autoAim.getValue());
        throwPitch.setVisibility(() -> forceThrowPitch.getValue());
        addSettings(autoAim, aimMath, silentAim, forceThrowPitch, throwPitch, catchOffsetY, highDelay, predictionTicks, switchBack,
                highActivateKey, lowActivateKey, instantActivateKey);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        AutoInventoryTotem.blocked = false;
        cleanupRotation();
        resetState(false);
        resetInstantState();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        handleActivationKeys();

        if (instantState != InstantState.IDLE) {
            handleInstantState();
        }
    }

    /**
     * State machine + aim run from MotionEvent PRE (aiStep HEAD). RotationHandler.startTick()
     * runs right before this event and clears rotationSetThisTick, so a setSilent issued
     * from TickEvent PRE would make endTick() take the reset branch: it drags the real yaw
     * to the silent yaw every tick (visible camera turn) and kills silentActive before
     * render. Here the flag survives to endTick, so the aim stays silent and the camera
     * never moves while tracking.
     */
    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) return;

        if (instantState != InstantState.IDLE) return;

        switch (state) {
            case THROW_PEARL -> handlePearlThrow();
            case WAIT -> handleWait();
            case TRACKING -> handleTracking();
            case PRE_THROW -> handlePreThrow();
            case THROW_WIND_CHARGE -> handleThrowWindCharge();
            case SWITCH_BACK -> handleSwitchBack();
            default -> {}
        }

        handleAim();
    }

    private void handleActivationKeys() {
        boolean highKeyDown = KeyUtils.isKeyPressed(highActivateKey.getValue());
        boolean lowKeyDown = KeyUtils.isKeyPressed(lowActivateKey.getValue());
        boolean instantKeyDown = KeyUtils.isKeyPressed(instantActivateKey.getValue());

        if (highKeyDown && !highKeyWasDown) {
            startNormalSequence(NormalMode.HIGH);
        }
        if (lowKeyDown && !lowKeyWasDown) {
            startNormalSequence(NormalMode.LOW);
        }
        if (instantKeyDown && !instantKeyWasDown) {
            startInstantSequence();
        }

        highKeyWasDown = highKeyDown;
        lowKeyWasDown = lowKeyDown;
        instantKeyWasDown = instantKeyDown;
    }

    private void startNormalSequence(NormalMode mode) {
        if (state != State.IDLE || instantState != InstantState.IDLE) return;
        if (hasPearlCatchCooldown()) return;

        int pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);
        if (pearlSlot == -1) return;

        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) return;

        if (!swapToIfNeeded(pearlSlot)) return;
        sampledDelayTicks = mode == NormalMode.HIGH ? Math.max(0, (int) Math.round(highDelay.getRandomValue())) : 0;
        state = State.THROW_PEARL;
        tickCounter = 0;
        noSolutionTicks = 0;
    }

    private void handlePearlThrow() {
        int pearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);
        if (pearlSlot == -1) {
            resetState(false);
            return;
        }

        if (!swapToIfNeeded(pearlSlot)) {
            resetState(false);
            return;
        }
        updatePearlPrediction();
        pearlThrowTick = mc.player.tickCount;

        if (forceThrowPitch.getValue() && autoAim.getValue()) {
            // Snap the silent rotation to the forced pitch — the use-item packet is
            // rewritten with it, so the server-side pearl flies at Throw Pitch.
            RotationHandler.setSilent(mc.player.getYRot(), throwPitch.getValue().floatValue(), 10.0F, RotationHandler.PRIORITY_HIGH);
        }

        ((IMinecraftAccessor) mc).invokeStartUseItem();
        state = State.WAIT;
        tickCounter = 0;
    }

    private void handleWait() {
        tickCounter++;
        if (tickCounter < sampledDelayTicks) return;

        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) {
            resetState(false);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(false);
            return;
        }

        if (!autoAim.getValue()) {
            state = State.THROW_WIND_CHARGE;
            return;
        }

        int ticksSinceThrow = Math.max(0, mc.player.tickCount - pearlThrowTick);
        if (!updateInterceptSolution(ticksSinceThrow)) {
            state = State.THROW_WIND_CHARGE;
            return;
        }

        state = State.TRACKING;
    }

    private void handleTracking() {
        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) {
            resetState(false);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(false);
            return;
        }

        int ticksSinceThrow = mc.player.tickCount - pearlThrowTick;
        if (ticksSinceThrow > TRACKING_TIMEOUT_TICKS || ticksSinceThrow >= predictedPearlPath.size() - 5) {
            state = State.THROW_WIND_CHARGE;
            return;
        }

        boolean found = updateInterceptSolution(ticksSinceThrow);
        if (found) {
            noSolutionTicks = 0;
            return;
        }

        noSolutionTicks++;
        if (noSolutionTicks > 5) {
            state = State.THROW_WIND_CHARGE;
        }
    }

    private void handlePreThrow() {
        int windChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        if (windChargeSlot == -1) {
            resetState(false);
            return;
        }

        if (!ensureWindChargeSelected(windChargeSlot)) {
            resetState(false);
            return;
        }

        int ticksSinceThrow = mc.player.tickCount - pearlThrowTick;
        updateInterceptSolution(ticksSinceThrow);
        if (targetAimPoint == null) {
            state = State.TRACKING;
            return;
        }

        // Aim at the fresh solution this tick, then check reach against it. Comparing
        // against last tick's aim fails every tick for a falling pearl (its angular
        // motion exceeds the 2-3 degree threshold) and stalls the catch until the
        // tracking timeout.
        aimAt(targetAimPoint);
        if (!hasReachedAimPoint(targetAimPoint)) {
            state = State.TRACKING;
            return;
        }

        tickCounter++;
        if (tickCounter >= PRE_THROW_AIM_TICKS) {
            handleThrowWindCharge();
        }
    }

    private void handleThrowWindCharge() {
        ((IMinecraftAccessor) mc).invokeStartUseItem();

        if (switchBack.getValue()) {
            state = State.SWITCH_BACK;
            tickCounter = 0;
        } else {
            resetState(false);
        }
    }

    private void handleSwitchBack() {
        tickCounter++;
        if (tickCounter < 1) return;

        resetState(switchBack.getValue());
    }

    private boolean ensureWindChargeSelected(int windChargeSlot) {
        if (activeTargetSlot == windChargeSlot) {
            return true;
        }

        if (swapTo(windChargeSlot)) {
            return true;
        }

        return PacketUtils.getSelectedSlot() == windChargeSlot;
    }

    private void resetState(boolean restore) {
        if (restore && swapRootSlot != -1) {
            PacketUtils.setSelectedSlot(swapRootSlot);
        }
        swapRootSlot = -1;
        activeTargetSlot = -1;
        state = State.IDLE;
        tickCounter = 0;
        noSolutionTicks = 0;
        pearlThrowTick = -1;
        sampledDelayTicks = 2;
        targetAimPoint = null;
        targetPlan = null;
        predictedPearlPath.clear();
    }

    private void startInstantSequence() {
        if (state != State.IDLE || instantState != InstantState.IDLE) return;
        if (hasPearlCatchCooldown()) return;

        originalSelectedSlot = PacketUtils.getSelectedSlot();
        instantMovedWindChargeToOffhand = !mc.player.getOffhandItem().is(Items.WIND_CHARGE);
        instantWindChargeSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.WIND_CHARGE);
        instantPearlSlot = InventoryUtil.findItemWithPredicateInHotbar(stack -> stack.getItem() == Items.ENDER_PEARL);

        if (isInstantReady()) {
            AutoInventoryTotem.blocked = true;
            KeyUtils.simulateClick(mc.options.keyUse);
            resetInstantState();
            return;
        }

        if (instantPearlSlot == -1) {
            resetInstantState();
            return;
        }
        if (instantMovedWindChargeToOffhand && instantWindChargeSlot == -1) {
            resetInstantState();
            return;
        }

        if (instantMovedWindChargeToOffhand) {
            AutoInventoryTotem.blocked = true;
            setInstantState(InstantState.SELECT_WIND_CHARGE);
            return;
        }

        AutoInventoryTotem.blocked = true;
        setInstantState(InstantState.SELECT_PEARL);
    }

    private void handleInstantState() {
        if (instantTicksInState > 10) {
            resetInstantState();
            return;
        }

        instantTicksInState++;

        switch (instantState) {
            case SELECT_WIND_CHARGE -> {
                PacketUtils.setSelectedSlot(instantWindChargeSlot);
                setInstantState(InstantState.WAIT_WIND_CHARGE_SELECTED);
            }
            case WAIT_WIND_CHARGE_SELECTED -> {
                if (PacketUtils.getSelectedSlot() != instantWindChargeSlot) return;
                setInstantState(InstantState.SWAP_WIND_CHARGE_TO_OFFHAND);
            }
            case SWAP_WIND_CHARGE_TO_OFFHAND -> {
                KeyUtils.simulateClick(mc.options.keySwapOffhand);
                setInstantState(InstantState.WAIT_WIND_CHARGE_OFFHAND);
            }
            case WAIT_WIND_CHARGE_OFFHAND -> {
                if (!mc.player.getOffhandItem().is(Items.WIND_CHARGE)) return;
                setInstantState(InstantState.SELECT_PEARL);
            }
            case SELECT_PEARL -> {
                PacketUtils.setSelectedSlot(instantPearlSlot);
                setInstantState(InstantState.WAIT_PEARL_SELECTED);
            }
            case WAIT_PEARL_SELECTED -> {
                if (!mc.player.getMainHandItem().is(Items.ENDER_PEARL)) return;
                setInstantState(InstantState.THROW_BOTH);
            }
            case THROW_BOTH -> {
                if (hasPearlCatchCooldown()) {
                    resetInstantState();
                    return;
                }
                KeyUtils.simulateClick(mc.options.keyUse);
                // needs to be called another time for offhand to be used
                KeyUtils.simulateClick(mc.options.keyUse);
                if (!instantMovedWindChargeToOffhand) {
                    resetInstantState();
                    return;
                }
                setInstantState(InstantState.RESTORE_SELECT_WIND_CHARGE);
            }
            case RESTORE_SELECT_WIND_CHARGE -> {
                PacketUtils.setSelectedSlot(instantWindChargeSlot);
                setInstantState(InstantState.RESTORE_WAIT_WIND_CHARGE_SELECTED);
            }
            case RESTORE_WAIT_WIND_CHARGE_SELECTED -> {
                if (PacketUtils.getSelectedSlot() != instantWindChargeSlot) return;
                setInstantState(InstantState.RESTORE_SWAP_OFFHAND);
            }
            case RESTORE_SWAP_OFFHAND -> {
                KeyUtils.simulateClick(mc.options.keySwapOffhand);
                setInstantState(InstantState.RESTORE_WAIT_OFFHAND);
            }
            case RESTORE_WAIT_OFFHAND -> {
                if (mc.player.getOffhandItem().is(Items.WIND_CHARGE)) return;
                setInstantState(InstantState.RESTORE_SELECTED_SLOT);
            }
            case RESTORE_SELECTED_SLOT -> {
                if (originalSelectedSlot != -1) {
                    PacketUtils.setSelectedSlot(originalSelectedSlot);
                }
                resetInstantState();
            }
            default -> {}
        }
    }

    private void setInstantState(InstantState nextState) {
        instantState = nextState;
        instantTicksInState = 0;
    }

    private boolean isInstantReady() {
        return mc.player.getMainHandItem().is(Items.ENDER_PEARL)
            && mc.player.getOffhandItem().is(Items.WIND_CHARGE);
    }

    private boolean hasPearlCatchCooldown() {
        return mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.ENDER_PEARL))
            || mc.player.getCooldowns().isOnCooldown(new ItemStack(Items.WIND_CHARGE));
    }

    private void resetInstantState() {
        AutoInventoryTotem.blocked = false;
        instantState = InstantState.IDLE;
        instantTicksInState = 0;
        originalSelectedSlot = -1;
        instantWindChargeSlot = -1;
        instantPearlSlot = -1;
        instantMovedWindChargeToOffhand = false;
    }

    private Vec3 getInheritedVelocity(Vec3 rawVelocity) {
        return mc.player.onGround() ? new Vec3(rawVelocity.x, 0.0, rawVelocity.z) : rawVelocity;
    }

    private Vec3 getPredictedEyePos() {
        Vec3 predictedPos = mc.player.position().add(mc.player.getDeltaMovement());
        return new Vec3(predictedPos.x, predictedPos.y + mc.player.getEyeHeight(), predictedPos.z);
    }

    /** Launch direction of the pearl: forced upward pitch when enabled, else the player's look. */
    private Vec3 getThrowDirection() {
        if (forceThrowPitch.getValue() && autoAim.getValue()) {
            return Vec3.directionFromRotation(throwPitch.getValue().floatValue(), mc.player.getViewYRot(1.0F)).normalize();
        }
        return TrajectoryLaunchUtils.getLaunchDirection(mc.player, 1.0F);
    }

    private void updatePearlPrediction() {
        predictedPearlPath.clear();

        Vec3 spawnPos = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        Vec3 velocity = getThrowDirection()
            .scale(PEARL_SPEED)
            .add(TrajectoryLaunchUtils.getInheritedVelocity(mc.player));

        PearlSimulation simulation = new PearlSimulation(spawnPos, velocity, mc.player);
        predictedPearlPath.add(simulation.getPosition());
        for (int i = 0; i < predictionTicks.getValue().intValue() && !simulation.hasHit(); i++) {
            simulation.simulateTick();
            predictedPearlPath.add(simulation.getPosition());
        }
    }

    private boolean updateInterceptSolution(int currentPearlTick) {
        if (predictedPearlPath.isEmpty()) {
            targetAimPoint = null;
            targetPlan = null;
            return false;
        }

        InterceptPlan result = solveInterceptWithPrediction(currentPearlTick, getPredictedEyePos(), mc.player.getDeltaMovement());
        if (result == null) {
            targetAimPoint = null;
            targetPlan = null;
            return false;
        }

        // Updraft: aim the wind charge at the pearl plus the vertical offset, so
        // the burst lands above/below the pearl and launches you upward.
        targetAimPoint = result.aimPoint.add(0.0, catchOffsetY.getValue(), 0.0);
        targetPlan = result;
        return true;
    }

    private InterceptPlan solveInterceptWithPrediction(int currentPearlTick, Vec3 predictedEyePos, Vec3 predictedVel) {
        Vec3 inheritedVelocity = getInheritedVelocity(predictedVel);
        InterceptPlan bestResult = null;

        int maxTravelTicks = Math.min(
            TRACKING_SEARCH_AHEAD_TICKS,
            predictedPearlPath.size() - currentPearlTick - PEARL_WIND_ALIGNMENT_OFFSET - 1
        );

        for (int travelTicks = 1; travelTicks <= maxTravelTicks; travelTicks++) {
            int pearlTick = currentPearlTick + travelTicks + PEARL_WIND_ALIGNMENT_OFFSET;
            InterceptPlan directPlan = buildInterceptPlan(predictedEyePos, inheritedVelocity, pearlTick, travelTicks);
            bestResult = pickBetter(bestResult, directPlan);

            if (isBlatantAim()) {
                // Exact continuous-time solve; it succeeds even where the integer
                // speed check fails, so try it before falling back to the coarse plan.
                InterceptPlan continuousPlan = solveContinuousIntercept(predictedEyePos, inheritedVelocity, pearlTick, travelTicks);
                bestResult = pickBetter(bestResult, continuousPlan);
                if (continuousPlan != null && continuousPlan.missDistance < REFINED_ACCEPT_DISTANCE) {
                    return continuousPlan;
                }
            }

            if (directPlan != null && directPlan.missDistance < REFINED_ACCEPT_DISTANCE) {
                return refineAim(predictedEyePos, inheritedVelocity, directPlan);
            }
        }

        return bestResult;
    }

    /**
     * Blatant-only: continuous (sub-tick) intercept solve. Within a single tick the
     * pearl moves in a straight line (linear per-tick segment) and the wind charge at
     * constant velocity (no drag, no gravity), so the arrival fraction delta in [0,1)
     * that makes the charge meet the pearl is the root of a quadratic. Aiming along
     * the resulting direction removes the up-to-half-a-tick quantization error of the
     * integer search and lands on the exact meeting point, including the player's
     * inherited velocity at launch.
     */
    private InterceptPlan solveContinuousIntercept(Vec3 windStartPos, Vec3 inheritedVelocity, int pearlTick, int travelTicks) {
        if (pearlTick + 1 >= predictedPearlPath.size()) return null;

        Vec3 p0 = predictedPearlPath.get(pearlTick);
        Vec3 p1 = predictedPearlPath.get(pearlTick + 1);
        Vec3 pearlSegVel = p1.subtract(p0);
        Vec3 relativeVel = pearlSegVel.subtract(inheritedVelocity);
        // Displacement the wind charge must cover at launch speed, with the pearl's
        // sub-tick motion folded in: a0 + delta * relativeVel.
        Vec3 a0 = p0.subtract(windStartPos).subtract(inheritedVelocity.scale(travelTicks));

        double speed = WIND_CHARGE_SPEED;
        double a = relativeVel.lengthSqr() - speed * speed;
        double b = 2.0 * (a0.dot(relativeVel) - speed * speed * travelTicks);
        double c = a0.lengthSqr() - speed * speed * travelTicks * travelTicks;

        double delta = solveSubTickQuadratic(a, b, c);
        if (Double.isNaN(delta)) return null;

        Vec3 required = a0.add(relativeVel.scale(delta));
        double requiredLength = required.length();
        if (requiredLength < 1.0E-6) return null;
        Vec3 aim = required.scale(1.0 / requiredLength);

        return validateSubTickAim(windStartPos, inheritedVelocity, aim, pearlTick, travelTicks, delta);
    }

    /** Root of a*d^2 + b*d + c = 0 inside [0, 1), or NaN when none exists. */
    private double solveSubTickQuadratic(double a, double b, double c) {
        if (Math.abs(a) < 1.0E-8) {
            if (Math.abs(b) < 1.0E-8) return Double.NaN;
            double d = -c / b;
            return d >= 0.0 && d < 1.0 ? d : Double.NaN;
        }

        double discriminant = b * b - 4.0 * a * c;
        if (discriminant < 0.0) return Double.NaN;
        double sqrt = Math.sqrt(discriminant);
        double root = (-b - sqrt) / (2.0 * a);
        if (root >= 0.0 && root < 1.0) return root;
        root = (-b + sqrt) / (2.0 * a);
        return root >= 0.0 && root < 1.0 ? root : Double.NaN;
    }

    private InterceptPlan validateSubTickAim(Vec3 windStartPos, Vec3 inheritedVelocity, Vec3 aim, int pearlTick, int travelTicks, double delta) {
        Vec3 windVelocity = aim.scale(WIND_CHARGE_SPEED).add(inheritedVelocity);
        WindChargeSimulation simulation = new WindChargeSimulation(windStartPos, windVelocity, mc.player);

        Vec3 windPos = windStartPos;
        for (int i = 0; i < travelTicks && !simulation.hasHit(); i++) {
            simulation.simulateTick();
            windPos = simulation.getPosition();
        }

        Vec3 p0 = predictedPearlPath.get(pearlTick);
        Vec3 p1 = predictedPearlPath.get(pearlTick + 1);
        Vec3 pearlPos;
        if (simulation.hasHit()) {
            // The charge collided mid-flight (with the pearl itself on a catch) — its
            // stop point is the meeting point; check it lies on the pearl's segment.
            pearlPos = closestPointOnSegment(windPos, p0, p1);
        } else {
            windPos = windPos.add(windVelocity.scale(delta));
            pearlPos = p0.add(p1.subtract(p0).scale(delta));
        }

        double missDistance = windPos.distanceTo(pearlPos);
        if (missDistance > COARSE_ACCEPT_DISTANCE) return null;

        return new InterceptPlan(windStartPos.add(aim.scale(100.0)), aim, missDistance, pearlTick, travelTicks);
    }

    private Vec3 closestPointOnSegment(Vec3 point, Vec3 start, Vec3 end) {
        Vec3 segment = end.subtract(start);
        double t = point.subtract(start).dot(segment) / segment.lengthSqr();
        return start.add(segment.scale(Mth.clamp(t, 0.0, 1.0)));
    }

    private InterceptPlan refineAim(Vec3 windStartPos, Vec3 inheritedVelocity, InterceptPlan coarse) {
        InterceptPlan bestResult = coarse;

        for (double yawOff = -AIM_OFFSET_RADIANS; yawOff <= AIM_OFFSET_RADIANS; yawOff += AIM_OFFSET_RADIANS) {
            for (double pitchOff = -AIM_OFFSET_RADIANS; pitchOff <= AIM_OFFSET_RADIANS; pitchOff += AIM_OFFSET_RADIANS) {
                Vec3 testAim = rotateVector(coarse.aimDirection, pitchOff, yawOff);
                InterceptPlan testPlan = validateAim(windStartPos, inheritedVelocity, testAim, coarse.pearlTick, coarse.travelTicks);
                bestResult = pickBetter(bestResult, testPlan);
            }
        }

        return bestResult;
    }

    private InterceptPlan buildInterceptPlan(Vec3 windStartPos, Vec3 inheritedVelocity, int pearlTick, int travelTicks) {
        Vec3 targetPearlPos = predictedPearlPath.get(pearlTick);
        Vec3 requiredProjectileMovement = targetPearlPos
            .subtract(windStartPos)
            .subtract(inheritedVelocity.scale(travelTicks));

        double requiredDistance = requiredProjectileMovement.length();
        if (requiredDistance < 1.0E-6) return null;

        double speedError = Math.abs(requiredDistance - WIND_CHARGE_SPEED * travelTicks);
        if (speedError > COARSE_ACCEPT_DISTANCE) return null;

        Vec3 aim = requiredProjectileMovement.scale(1.0 / requiredDistance);
        return validateAim(windStartPos, inheritedVelocity, aim, pearlTick, travelTicks);
    }

    private InterceptPlan validateAim(Vec3 windStartPos, Vec3 inheritedVelocity, Vec3 aim, int pearlTick, int travelTicks) {
        Vec3 windVelocity = aim.scale(WIND_CHARGE_SPEED).add(inheritedVelocity);
        WindChargeSimulation simulation = new WindChargeSimulation(windStartPos, windVelocity, mc.player);

        Vec3 windPos = windStartPos;
        for (int i = 0; i < travelTicks && !simulation.hasHit(); i++) {
            simulation.simulateTick();
            windPos = simulation.getPosition();
        }

        double missDistance = windPos.distanceTo(predictedPearlPath.get(pearlTick));
        if (missDistance > COARSE_ACCEPT_DISTANCE) return null;

        return new InterceptPlan(windStartPos.add(aim.scale(100.0)), aim, missDistance, pearlTick, travelTicks);
    }

    private InterceptPlan pickBetter(InterceptPlan current, InterceptPlan candidate) {
        if (candidate == null) return current;
        if (current == null) return candidate;
        return candidate.missDistance < current.missDistance ? candidate : current;
    }

    private Vec3 rotateVector(Vec3 vec, double pitchOffset, double yawOffset) {
        double x = vec.x;
        double y = vec.y;
        double z = vec.z;

        double cosYaw = Math.cos(yawOffset);
        double sinYaw = Math.sin(yawOffset);
        double newX = x * cosYaw - z * sinYaw;
        double newZ = x * sinYaw + z * cosYaw;

        double cosPitch = Math.cos(pitchOffset);
        double sinPitch = Math.sin(pitchOffset);
        double newY = y * cosPitch - newZ * sinPitch;
        newZ = y * sinPitch + newZ * cosPitch;

        Vec3 rotated = new Vec3(newX, newY, newZ);
        return rotated.lengthSqr() < 1.0E-8 ? vec : rotated.normalize();
    }

    private boolean isBlatantAim() {
        return aimMath.is(AimMath.BLATANT);
    }

    /** Per-tick aim at the intercept point; Blatant snaps, Regular/WindMouse track smoothly. */
    private void handleAim() {
        if (!autoAim.getValue()) return;

        if ((state == State.TRACKING || state == State.PRE_THROW) && targetAimPoint != null) {
            aimAt(targetAimPoint);

            if (state == State.TRACKING && hasReachedAimPoint(targetAimPoint)) {
                state = State.PRE_THROW;
                tickCounter = 0;
            }
        } else if (state == State.IDLE && wasTracking) {
            cleanupRotation();
        }
    }

    /**
     * Blatant snaps with no convergence, so the aim must be computed from where the
     * wind charge actually spawns (the eye position one tick ahead, moving with the
     * player's velocity) instead of the current eye position — the velocity-induced
     * angular offset would otherwise drift the launched charge off the solved aim.
     */
    private Vec3 getAimOrigin() {
        return isBlatantAim() ? getPredictedEyePos() : mc.player.getEyePosition();
    }

    /** Applies the aim toward the given point (silent when Silent Aim is on). */
    private void aimAt(Vec3 aimPoint) {
        float[] targetRot = RotationUtil.getRotationsTo(getAimOrigin(), aimPoint);
        float speed = getDynamicAimSpeed(aimPoint, targetRot);
        if (silentAim.getValue()) {
            RotationHandler.setSilent(targetRot[0], targetRot[1], speed, RotationHandler.PRIORITY_HIGH);
        } else {
            mc.player.setYRot(targetRot[0]);
            mc.player.setXRot(targetRot[1]);
        }
        wasTracking = true;
    }

    private void cleanupRotation() {
        if (!wasTracking) return;
        // No clearSilent here: at sequence end silentActive is still true from this
        // tick's aim, and clearSilent drags the real yaw to the silent yaw (visible
        // camera yank). endTick already drops silentActive after the last aim tick.
        wasTracking = false;
    }

    private float getDynamicAimSpeed(Vec3 aimPoint, float[] targetRot) {
        if (mc.player == null || aimPoint == null) return MIN_AIM_SPEED;
        if (isBlatantAim()) return 10.0F; // RotationHandler: speed >= 10 snaps

        float[] currentRot = getCurrentAimRotations();

        float yawDiff = Math.abs(Mth.wrapDegrees(targetRot[0] - currentRot[0]));
        float pitchDiff = Math.abs(targetRot[1] - currentRot[1]);
        float largestDiff = Math.max(yawDiff, pitchDiff);

        float seconds = getAimBudgetTicks() / 20.0F;
        float internalMultiplier = getRotationSpeedMultiplier();
        float requiredSpeed = largestDiff / Math.max(0.001F, seconds * internalMultiplier);
        float speed = Mth.clamp(requiredSpeed * AIM_SPEED_BUFFER, MIN_AIM_SPEED, MAX_AIM_SPEED);
        // echo's 400-1800 is its own engine's unit; RotationHandler treats >= 10 as snap,
        // so scale into its smooth range (1.0-9.9).
        return Mth.clamp(speed / 200.0F, 1.0F, 9.9F);
    }

    private int getAimBudgetTicks() {
        if (targetPlan == null) return 1;
        return Math.max(1, Math.min(4, targetPlan.travelTicks - 1));
    }

    private float getRotationSpeedMultiplier() {
        return silentAim.getValue() ? 2.5F : 0.5F;
    }

    private float[] getCurrentAimRotations() {
        // The silent rotation is the aim this module actually applied (RotationHandler
        // persists it even though isSilentActive() is only true between startTick and
        // endTick); the real rotation never moves under silent aim.
        if (silentAim.getValue()) {
            return new float[]{RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch()};
        }

        return new float[]{mc.player.getYRot(), mc.player.getXRot()};
    }

    private boolean hasReachedAimPoint(Vec3 aimPoint) {
        if (mc.player == null) return false;

        Vec3 origin;
        if (isBlatantAim()) {
            // Same origin as the snap aim so the reached-check compares the same
            // direction instead of a velocity-offset one.
            origin = getPredictedEyePos();
        } else {
            float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            origin = mc.player.getEyePosition(pt);
        }
        float[] targetRot = RotationUtil.getRotationsTo(origin, aimPoint);
        float[] currentRot = getCurrentAimRotations();

        float yawDiff = Math.abs(Mth.wrapDegrees(targetRot[0] - currentRot[0]));
        float pitchDiff = Math.abs(targetRot[1] - currentRot[1]);
        float threshold = isBlatantAim() ? 2.0f : 3.0f;
        return yawDiff <= threshold && pitchDiff <= threshold;
    }

    private boolean swapTo(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        if (PacketUtils.getSelectedSlot() == slot) return false;
        if (swapRootSlot == -1) swapRootSlot = PacketUtils.getSelectedSlot();
        PacketUtils.setSelectedSlot(slot);
        activeTargetSlot = slot;
        return true;
    }

    private boolean swapToIfNeeded(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return false;
        if (PacketUtils.getSelectedSlot() == slot) return true;
        return swapTo(slot);
    }

    private record InterceptPlan(Vec3 aimPoint, Vec3 aimDirection, double missDistance, int pearlTick, int travelTicks) {}
}
