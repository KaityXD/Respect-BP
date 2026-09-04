package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.modules.misc.AutoInventoryTotem;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.InventoryUtil;
import kat.respect.b2.util.ItemUseUtil;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public final class PearlCatch extends Module {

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
    // LAND_AIM: converge to the throw angle over this many ticks (human look).
    private static final float THROW_AIM_BUDGET_TICKS = 10.0F;
    private static final int THROW_AIM_TIMEOUT_TICKS = 80;
    private static final int LAND_AIM_MAX_SIM_TICKS = 400;
    private static final double LAND_AIM_ACCEPT_MISS = 1.5;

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

    public enum AimMath {
        REGULAR, BLATANT, WINDMOUSE
    }

    public enum PearlAim {
        FOLLOW_CAM, LAND_AIM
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
        THROWING,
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
    // Throws queued for the next MotionEvent PRE ticks (instead of keybind-time clicks,
    // which send the use packet outside the tick's movement-packet cycle and flag Grim
    // Post/TickTimer order checks).
    private int pendingInstantThrows = 0;

    // Swap tracking (SwapStateManager replacement).
    private int swapRootSlot = -1;
    private int activeTargetSlot = -1;

    private Vec3 targetAimPoint;
    private InterceptPlan targetPlan;
    private final List<Vec3> predictedPearlPath = new ArrayList<>();

    // LAND_AIM throw solution: throw the pearl at these angles so it lands on landTarget.
    private float throwYaw = 0.0F;
    private float throwPitch = 0.0F;
    private Vec3 landTarget;
    private boolean hasThrowSolution = false;

    public PearlCatch() {
        super("PearlCatch", "Intercepts thrown ender pearls in mid-air via Newtonian ballistic trajectory simulation and silent aim interpolation, bypassing physics desync detection", Category.MOVEMENT);
        silentAim.setVisibility(() -> autoAim.getValue());
        addSettings(autoAim, aimMath, pearlAim, silentAim, highDelay, predictionTicks, switchBack,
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

        // Instant-sequence throws fire from MotionEvent PRE so the use packet lands
        // inside the tick's packet cycle (after the aims, before the position packet)
        // instead of at keybind time before the tick — that out-of-cycle timing flags
        // Grim Post/TickTimer and the rotation checks.
        if (pendingInstantThrows > 0) {
            pendingInstantThrows--;
            ItemUseUtil.useItemInAir();
            return;
        }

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

        if (pearlAim.is(PearlAim.LAND_AIM)) {
            computeLandAimThrow();
        }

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

        // LAND_AIM: rotate to the computed throw angle first (silent packets or the
        // real camera) and only throw once the aim is on it — otherwise the pearl
        // leaves at a partially-rotated angle and misses the landing point.
        if (pearlAim.is(PearlAim.LAND_AIM) && hasThrowSolution) {
            aimAtAngles(throwYaw, throwPitch, getThrowAimSpeed());
            if (!hasReachedAngles(throwYaw, throwPitch)) {
                if (++tickCounter > THROW_AIM_TIMEOUT_TICKS) {
                    resetState(false);
                }
                return;
            }
            tickCounter = 0;
        }

        updatePearlPrediction();
        pearlThrowTick = mc.player.tickCount;

        ItemUseUtil.useItemInAir();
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

        // Throw at the deadline even if the camera is a few degrees off — the
        // charge's 1.5-block acceptance absorbs the residual lag. Without this
        // the check bounces TRACKING/PRE_THROW until the tracking timeout and
        // the catch fires seconds late (or misses entirely).
        boolean deadlineReached = targetPlan != null
                && ticksSinceThrow >= targetPlan.pearlTick - targetPlan.travelTicks - 1;

        // Aim at the fresh solution this tick, then check reach against it. Comparing
        // against last tick's aim fails every tick for a falling pearl (its angular
        // motion exceeds the 2-3 degree threshold) and stalls the catch until the
        // tracking timeout.
        aimAt(targetAimPoint);
        if (!hasReachedAimPoint(targetAimPoint) && !deadlineReached) {
            state = State.TRACKING;
            return;
        }

        tickCounter++;
        if (tickCounter >= PRE_THROW_AIM_TICKS) {
            handleThrowWindCharge();
        }
    }

    private void handleThrowWindCharge() {
        ItemUseUtil.useItemInAir();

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

    /**
     * LAND_AIM: raycasts the crosshair for the target landing point, then scans
     * launch pitches (highest first) simulating the pearl until it finds the arc
     * that drops it on the target — the throw angle ends up higher than the view,
     * which is exactly the "aim there, land there" behavior. Falls back to
     * FOLLOW_CAM when nothing is in the crosshair or no arc lands close enough.
     */
    private void computeLandAimThrow() {
        hasThrowSolution = false;
        landTarget = null;
        if (mc.player == null || mc.level == null) return;
        throwYaw = mc.player.getYRot();
        throwPitch = mc.player.getXRot();

        Vec3 eye = mc.player.getEyePosition(1.0F);
        Vec3 end = eye.add(mc.player.getViewVector(1.0F).scale(300.0));
        HitResult hit = mc.level.clip(new ClipContext(
            eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player
        ));
        if (hit.getType() != HitResult.Type.BLOCK) return;

        landTarget = hit.getLocation();

        Vec3 spawnPos = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        Vec3 inherited = TrajectoryLaunchUtils.getInheritedVelocity(mc.player);
        double targetDistXZ = Math.hypot(landTarget.x - spawnPos.x, landTarget.z - spawnPos.z);

        float bestPitch = throwPitch;
        double bestMiss = Double.MAX_VALUE;

        // Coarse scan high -> low; the first arc landing within the accept distance
        // wins, so the highest working arc (the one aimed above the crosshair) is
        // preferred over a flatter one.
        for (float pitch = 80.0F; pitch >= -80.0F; pitch -= 1.0F) {
            double miss = simulatePearlLandingMiss(pitch, spawnPos, inherited, targetDistXZ);
            if (miss < bestMiss) {
                bestMiss = miss;
                bestPitch = pitch;
                if (miss < LAND_AIM_ACCEPT_MISS) break;
            }
        }

        if (bestMiss > LAND_AIM_ACCEPT_MISS * 2.0) return;

        // Refine around the coarse winner for a precise landing point.
        float refineHigh = Math.min(80.0F, bestPitch + 2.0F);
        float refineLow = Math.max(-80.0F, bestPitch - 2.0F);
        for (float pitch = refineHigh; pitch >= refineLow; pitch -= 0.25F) {
            double miss = simulatePearlLandingMiss(pitch, spawnPos, inherited, targetDistXZ);
            if (miss < bestMiss) {
                bestMiss = miss;
                bestPitch = pitch;
            }
        }

        throwPitch = bestPitch;
        hasThrowSolution = true;
    }

    /** Simulates a pearl thrown at {@code pitch} (fixed yaw) and scores its landing miss. */
    private double simulatePearlLandingMiss(float pitch, Vec3 spawnPos, Vec3 inherited, double targetDistXZ) {
        Vec3 dir = Vec3.directionFromRotation(pitch, throwYaw);
        PearlSimulation simulation = new PearlSimulation(spawnPos, dir.scale(PEARL_SPEED).add(inherited), mc.player);

        for (int i = 0; i < LAND_AIM_MAX_SIM_TICKS; i++) {
            if (simulation.hasHit()) break;
            // The pearl never comes back horizontally; once clearly past the target
            // this pitch cannot land on it.
            if (i > 0) {
                Vec3 pos = simulation.getPosition();
                if (Math.hypot(pos.x - spawnPos.x, pos.z - spawnPos.z) > targetDistXZ + 4.0) break;
            }
            simulation.simulateTick();
        }

        Vec3 landPos = simulation.getPosition();
        return Math.hypot(landPos.x - landTarget.x, landPos.z - landTarget.z)
            + Math.abs(landPos.y - landTarget.y) * 0.25;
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
        throwYaw = 0.0F;
        throwPitch = 0.0F;
        landTarget = null;
        hasThrowSolution = false;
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
            pendingInstantThrows = 1;
            setInstantState(InstantState.THROWING);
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
                // One throw per MotionEvent PRE tick: main hand pearl first, then the
                // offhand wind charge (pearl cooldown makes vanilla fall back to it).
                pendingInstantThrows = 2;
                setInstantState(InstantState.THROWING);
            }
            case THROWING -> {
                if (pendingInstantThrows > 0) return;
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
        pendingInstantThrows = 0;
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

    private void updatePearlPrediction() {
        predictedPearlPath.clear();

        Vec3 spawnPos = TrajectoryLaunchUtils.getProjectileSpawnPos(mc.player, 1.0F);
        Vec3 direction;
        if (pearlAim.is(PearlAim.LAND_AIM) && hasThrowSolution) {
            // The throw leaves at the computed (higher) angle, not the camera view.
            direction = Vec3.directionFromRotation(throwPitch, throwYaw);
        } else {
            direction = TrajectoryLaunchUtils.getLaunchDirection(mc.player, 1.0F);
        }
        Vec3 velocity = direction.scale(PEARL_SPEED)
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

        targetAimPoint = result.aimPoint;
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
        aimAtAngles(targetRot[0], targetRot[1], getDynamicAimSpeed(targetRot[0], targetRot[1]));
    }

    /**
     * Rotates toward the given angles through the RotationHandler engine. Silent
     * mode only rewrites the packets; camera mode additionally steps the real view
     * to the exact per-tick rotation the engine produced — the same damp, noise and
     * sensitivity-GCD snap as the KillAura silent aim — so the camera turns smoothly
     * and humanly instead of teleporting to the target. yRotO is left to vanilla's
     * baseTick so the rendered camera lerps between ticks (per-frame smoothness).
     */
    private void aimAtAngles(float targetYaw, float targetPitch, float speed) {
        RotationHandler.setSilent(targetYaw, targetPitch, speed, RotationHandler.PRIORITY_HIGH);
        if (!silentAim.getValue()) {
            mc.player.setYRot(RotationHandler.getSilentYaw());
            mc.player.setXRot(RotationHandler.getSilentPitch());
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

    private float getDynamicAimSpeed(float targetYaw, float targetPitch) {
        if (mc.player == null) return MIN_AIM_SPEED;
        // Only the silent engine snaps (Blatant); the camera always rotates smoothly.
        if (isBlatantAim() && silentAim.getValue()) return 10.0F; // RotationHandler: speed >= 10 snaps

        // With the camera driven by the real view, the aim must keep up with a
        // falling pearl or the convergence check never passes and the catch
        // stalls until the tracking timeout. Near-instant convergence still
        // looks like a fast flick (GCD-grid snapped) and keeps the catch alive.
        if (!silentAim.getValue()) return 9.9F;

        float[] currentRot = getCurrentAimRotations();
        float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - currentRot[0]));
        float pitchDiff = Math.abs(targetPitch - currentRot[1]);
        return computeAimSpeed(yawDiff, pitchDiff, getAimBudgetTicks());
    }

    /** LAND_AIM throw phase: converge to the throw angle over a fixed human budget. */
    private float getThrowAimSpeed() {
        float[] currentRot = getCurrentAimRotations();
        float yawDiff = Math.abs(Mth.wrapDegrees(throwYaw - currentRot[0]));
        float pitchDiff = Math.abs(throwPitch - currentRot[1]);
        return computeAimSpeed(yawDiff, pitchDiff, THROW_AIM_BUDGET_TICKS);
    }

    private float computeAimSpeed(float yawDiff, float pitchDiff, float budgetTicks) {
        float largestDiff = Math.max(yawDiff, pitchDiff);
        float seconds = budgetTicks / 20.0F;
        float internalMultiplier = getRotationSpeedMultiplier();
        float requiredSpeed = largestDiff / Math.max(0.001F, seconds * internalMultiplier);
        float speed = Mth.clamp(requiredSpeed * AIM_SPEED_BUFFER, MIN_AIM_SPEED, MAX_AIM_SPEED);
        // echo's 400-1800 is its own engine's unit; RotationHandler treats >= 10 as snap,
        // so scale into its smooth range (1.0-9.9).
        return Mth.clamp(speed / 200.0F, 1.0F, 9.9F);
    }

    private int getAimBudgetTicks() {
        if (targetPlan == null) return 1;
        // Converge before the charge must leave: the plan meets the pearl at
        // pearlTick, the charge needs travelTicks to get there, so the launch
        // happens at pearlTick - travelTicks. Budget = remaining ticks until
        // launch, clamped — slow when there is time, fast near the deadline.
        int launchTick = targetPlan.pearlTick - targetPlan.travelTicks;
        int remaining = launchTick - Math.max(0, mc.player.tickCount - pearlThrowTick);
        return Mth.clamp(remaining, 1, 8);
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
        // The camera aim trails a falling pearl by a few degrees per tick; the
        // charge's acceptance absorbs it, so allow a looser lock when the real
        // view is driven instead of the packets.
        float threshold = !silentAim.getValue() ? 5.0f : (isBlatantAim() ? 2.0f : 3.0f);
        return yawDiff <= threshold && pitchDiff <= threshold;
    }

    /** True when the applied rotation (silent or real camera) is on the target angles. */
    private boolean hasReachedAngles(float targetYaw, float targetPitch) {
        float[] currentRot = getCurrentAimRotations();
        float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - currentRot[0]));
        float pitchDiff = Math.abs(targetPitch - currentRot[1]);
        return yawDiff <= 1.5f && pitchDiff <= 1.5f;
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
