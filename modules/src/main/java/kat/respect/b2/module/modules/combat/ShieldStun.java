package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.mixin.IInventoryAccessor;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * ShieldStun — Automatically breaks opponent shields with axes to disable them for 5 seconds.
 * Rebuilt with best-axe scoring, ItemTags.AXES compatibility, and Vape V4-inspired swap sequencing.
 */
public class ShieldStun extends Module {

    public enum Mode {
        CLICK,
        NORMAL,
        MMC
    }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Trigger mode for breaking shields", Mode.CLICK);

    // Normal mode settings
    private final NumberSetting reactionDelay = new NumberSetting("Reaction Delay", "Delay before reacting to target shield block (ms)", 0.0, 0.0, 500.0, 10.0);
    private final NumberSetting attackDelay = new NumberSetting("Attack Delay", "Delay between attacks when holding axe (ms)", 0.0, 0.0, 500.0, 10.0);
    private final BooleanSetting autoSwapToAxe = new BooleanSetting("Auto Swap", "Automatically swap to axe when target blocks", true);
    private final NumberSetting initialDelay = new NumberSetting("Initial Swap Delay", "Delay before swapping to axe (ms)", 50.0, 0.0, 500.0, 10.0);
    private final BooleanSetting unblockShield = new BooleanSetting("Unblock Own Shield", "Unblock offhand shield when target is blocking", true);

    // Common / Swap back settings
    private final BooleanSetting returnBack = new BooleanSetting("Swap Back", "Swap back to original weapon after attack", true);
    private final NumberSetting swapBackDelay = new NumberSetting("Swap Back Delay", "Delay before swapping back to weapon (ms)", 100.0, 0.0, 500.0, 10.0);
    private final BooleanSetting stun = new BooleanSetting("Stun", "Perform a follow-up attack after disabling the shield", false);
    private final NumberSetting stunDelay = new NumberSetting("Stun Delay", "Delay before performing follow-up attack (ms)", 50.0, 0.0, 500.0, 10.0);

    private static final Minecraft mc = Minecraft.getInstance();

    private enum State {
        IDLE,
        SWAPPING_TO_AXE,
        ATTACKING,
        AWAITING_SWAP_BACK,
        STUN_ATTACK,
        MMC_SWAP_BACK
    }

    private State state = State.IDLE;
    private long stateTimer = 0L;
    private long reactionTimer = 0L;
    private long lastAttackTime = 0L;
    private boolean isTargetShieldingLastTick = false;

    private LivingEntity targetEntity = null;
    private int originalSlot = -1;
    private int axeSlot = -1;
    private boolean hasPlayerUnblocked = false;
    /** True while the swap back to the original slot is owed; only restored when set. */
    private boolean pendingSwapBack = false;
    /** Mmc mode: ticks until the axe is swapped back (fixed 1-tick rhythm). */
    private int mmcSwapBackTicks = 0;

    public ShieldStun() {
        super("ShieldStun", "Anti-cheat compliant shield disable sequencer with GrimAC and MMC slot-switch discipline, unblock state tracking, and post-stun attack pacing", Category.COMBAT);

        reactionDelay.setVisibility(() -> mode.getValue() == Mode.NORMAL);
        attackDelay.setVisibility(() -> mode.getValue() == Mode.NORMAL);
        autoSwapToAxe.setVisibility(() -> mode.getValue() == Mode.NORMAL);
        initialDelay.setVisibility(() -> mode.getValue() == Mode.NORMAL && autoSwapToAxe.getValue());
        unblockShield.setVisibility(() -> mode.getValue() == Mode.NORMAL);

        // Mmc mode always swaps back on a fixed tick rhythm — ms delays and the
        // optional stun follow-up are grim-mode behavior.
        returnBack.setVisibility(() -> mode.getValue() != Mode.MMC);
        swapBackDelay.setVisibility(() -> mode.getValue() != Mode.MMC && returnBack.getValue());
        stun.setVisibility(() -> mode.getValue() != Mode.MMC);
        stunDelay.setVisibility(() -> mode.getValue() != Mode.MMC && stun.getValue());

        addSettings(mode, reactionDelay, attackDelay, autoSwapToAxe, initialDelay, unblockShield, returnBack, swapBackDelay, stun, stunDelay);
    }

    @Override
    protected void onDisable() {
        if (hasPlayerUnblocked) {
            reShield();
        }
        resetState();
    }

    /** True while the shield-break sequence (swap, attack, swap back, stun attack) is running. */
    public boolean isBusy() {
        return state != State.IDLE;
    }

    /** Slot the player held before this module swapped to the axe, or -1 when not mid-break. */
    public int getOriginalSlot() {
        return originalSlot;
    }

    /** StunWeb actually engaged on this shield break — it will swap back itself. */
    private boolean isStunWebEngaged() {
        StunWeb stunWeb = ModuleManager.INSTANCE.getModule(StunWeb.class);
        return stunWeb != null && stunWeb.isEngaged();
    }

    private void resetState() {
        if (pendingSwapBack && originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        pendingSwapBack = false;
        state = State.IDLE;
        targetEntity = null;
        originalSlot = -1;
        axeSlot = -1;
        stateTimer = 0L;
        reactionTimer = 0L;
        isTargetShieldingLastTick = false;
        mmcSwapBackTicks = 0;
    }

    private boolean isTargetShielding(LivingEntity target) {
        if (target == null) return false;
        if (target.isBlocking()) return true;
        boolean hasShield = target.getMainHandItem().getItem() instanceof ShieldItem ||
                target.getOffhandItem().getItem() instanceof ShieldItem;
        return hasShield && target.isUsingItem() && target.getUseItem().getItem() instanceof ShieldItem;
    }

    /**
     * Checks if target's shield is facing towards the player (so it would block attacks).
     */
    private boolean isShieldFacingPlayer(LivingEntity target) {
        if (mc.player == null || target == null) return false;

        Vec3 playerPos = mc.player.getEyePosition();
        Vec3 targetPos = target.position();

        Vec3 toPlayer = playerPos.subtract(targetPos);
        Vec3 toPlayerHorizontal = new Vec3(toPlayer.x, 0.0, toPlayer.z);
        if (toPlayerHorizontal.lengthSqr() == 0.0) return false;
        toPlayerHorizontal = toPlayerHorizontal.normalize();

        Vec3 facing = target.calculateViewVector(0.0F, target.getYHeadRot());

        double dot = facing.dot(toPlayerHorizontal);
        return dot >= 0.0;
    }

    private boolean isPlayerShieldingOffhand() {
        if (mc.player == null) return false;
        ItemStack offhand = mc.player.getOffhandItem();
        return offhand.getItem() instanceof ShieldItem && mc.player.isUsingItem();
    }

    private void reShield() {
        if (mc.player == null || mc.level == null) return;
        long window = mc.getWindow().handle();
        if (window != 0L && GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS) {
            if (mc.player.getOffhandItem().getItem() instanceof ShieldItem) {
                mc.options.keyUse.setDown(true);
            }
        }
        hasPlayerUnblocked = false;
    }

    private boolean isAutoMaceHandlingShields() {
        AutoMace autoMace = ModuleManager.INSTANCE.getModule(AutoMace.class);
        if (autoMace == null || !autoMace.isEnabled() || autoMace.getShieldMode() == AutoMace.ShieldMode.NONE) return false;
        return mc.player != null && !mc.player.onGround() && mc.player.getDeltaMovement().y < -0.1;
    }

    private boolean isMaceSwapHandlingShields() {
        MaceSwap maceSwap = ModuleManager.INSTANCE.getModule(MaceSwap.class);
        return maceSwap != null && maceSwap.isEnabled() && maceSwap.isStunSlamEnabled();
    }

    public boolean startShieldBreak(AttackEvent event, LivingEntity target) {
        return startShieldBreak(event, target, true);
    }

    public boolean startShieldBreak(AttackEvent event, LivingEntity target, boolean runSequence) {
        if (state != State.IDLE) return false;

        if (target == null || !isTargetShielding(target) || !isShieldFacingPlayer(target)) return false;

        ItemStack held = mc.player.getMainHandItem();
        if (held.is(ItemTags.AXES)) return false;

        int foundAxe = findBestAxeSlot();
        int currentSlot = PacketUtils.getSelectedSlot();
        if (foundAxe == -1 || foundAxe == currentSlot) return false;

        event.cancel();

        this.targetEntity = target;
        this.originalSlot = currentSlot;
        this.axeSlot = foundAxe;

        PacketUtils.setSelectedSlot(axeSlot);

        if (mc.gameMode != null && targetEntity.isAlive()) {
            mc.gameMode.attack(mc.player, targetEntity);
            mc.player.swing(InteractionHand.MAIN_HAND);
            lastAttackTime = System.currentTimeMillis();
        }

        if (runSequence) {
            if (returnBack.getValue() && !isStunWebEngaged()) {
                state = State.AWAITING_SWAP_BACK;
                pendingSwapBack = true;
                stateTimer = System.currentTimeMillis();
            } else if (stun.getValue()) {
                state = State.STUN_ATTACK;
                stateTimer = System.currentTimeMillis();
            } else {
                resetState();
            }
        } else {
            resetState();
        }
        return true;
    }

    /**
     * Mmc mode — attribute swap through the vanilla flow. The player's attack is
     * NOT cancelled: the axe slot is swapped client-side only, and the in-flight
     * MultiPlayerGameMode.attack continues — its ensureHasSentCarriedItem() emits
     * the carried-item packet (the vanilla path, same as a real hotbar swap)
     * before the interact packet, so the hit lands with the axe and the shield
     * stuns. No cancel, no re-attack, no extra swing — the packet sequence is
     * exactly what vanilla itself would emit, nothing to fingerprint. The axe is
     * swapped back on the next tick (tick 1 attack+swap, tick 2 swap back).
     */
    public boolean startShieldBreakMmc(AttackEvent event, LivingEntity target) {
        if (state != State.IDLE) return false;

        if (target == null || !isTargetShielding(target) || !isShieldFacingPlayer(target)) return false;

        ItemStack held = mc.player.getMainHandItem();
        if (held.is(ItemTags.AXES)) return false;

        int foundAxe = findBestAxeSlot();
        int currentSlot = PacketUtils.getSelectedSlot();
        if (foundAxe == -1 || foundAxe == currentSlot) return false;

        this.targetEntity = target;
        this.originalSlot = currentSlot;
        this.axeSlot = foundAxe;

        // Client-side swap only — no packet here. The vanilla attack flow sends
        // the carried-item packet before the interact packet.
        swapToSlotClient(axeSlot);
        lastAttackTime = System.currentTimeMillis();

        state = State.MMC_SWAP_BACK;
        pendingSwapBack = true;
        mmcSwapBackTicks = 1;
        return true;
    }

    /** Swaps the selected slot client-side without sending any packet. */
    private void swapToSlotClient(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return;
        try {
            ((IInventoryAccessor) mc.player.getInventory()).setSelected(slot);
        } catch (Throwable t) {
            PacketUtils.setSelectedSlot(slot);
        }
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (!isEnabled() || mc.player == null) return;
        if (AutoMace.isAutoAttacking()) return;
        if (isMaceSwapHandlingShields()) return;
        if (isAutoMaceHandlingShields()) return;

        if (mode.getValue() == Mode.CLICK) {
            startShieldBreak(event, event.getTarget());
        } else if (mode.getValue() == Mode.MMC) {
            startShieldBreakMmc(event, event.getTarget());
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (!isEnabled() || mc.player == null || mc.level == null) return;
        if (mc.screen != null) return;

        long elapsed = System.currentTimeMillis() - stateTimer;

        switch (state) {
            case SWAPPING_TO_AXE:
                if (elapsed >= initialDelay.getValue().longValue()) {
                    if (targetEntity != null && targetEntity.isAlive()) {
                        if (mc.gameMode != null) {
                            mc.gameMode.attack(mc.player, targetEntity);
                            mc.player.swing(InteractionHand.MAIN_HAND);
                            lastAttackTime = System.currentTimeMillis();
                        }
                        if (returnBack.getValue() && !isStunWebEngaged()) {
                            state = State.AWAITING_SWAP_BACK;
                            pendingSwapBack = true;
                            stateTimer = System.currentTimeMillis();
                        } else if (stun.getValue()) {
                            state = State.STUN_ATTACK;
                            stateTimer = System.currentTimeMillis();
                        } else {
                            if (hasPlayerUnblocked) reShield();
                            resetState();
                        }
                    } else {
                        if (hasPlayerUnblocked) reShield();
                        resetState();
                    }
                }
                break;

            case AWAITING_SWAP_BACK:
                if (elapsed >= swapBackDelay.getValue().longValue()) {
                    if (originalSlot != -1) {
                        PacketUtils.setSelectedSlot(originalSlot);
                    }
                    if (hasPlayerUnblocked) {
                        reShield();
                    }
                    if (stun.getValue() && targetEntity != null && targetEntity.isAlive()) {
                        state = State.STUN_ATTACK;
                        stateTimer = System.currentTimeMillis();
                    } else {
                        resetState();
                    }
                }
                break;

            case STUN_ATTACK:
                if (elapsed >= stunDelay.getValue().longValue()) {
                    if (targetEntity != null && targetEntity.isAlive() && mc.gameMode != null) {
                        mc.gameMode.attack(mc.player, targetEntity);
                        mc.player.swing(InteractionHand.MAIN_HAND);
                    }
                    if (hasPlayerUnblocked) reShield();
                    resetState();
                }
                break;

            case MMC_SWAP_BACK:
                // Tick 2: axe held for exactly one tick, then back to the weapon.
                if (--mmcSwapBackTicks <= 0) {
                    resetState(); // restores the original slot via pendingSwapBack
                }
                break;

            case IDLE:
                if (mode.getValue() == Mode.NORMAL) {
                    handleNormalMode();
                }
                break;
        }
    }

    private void handleNormalMode() {
        if (isMaceSwapHandlingShields()) return;
        if (isAutoMaceHandlingShields()) return;

        LivingEntity target = null;
        if (mc.hitResult instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof LivingEntity living) {
            target = living;
        }

        if (target != null && isTargetShielding(target) && isShieldFacingPlayer(target)) {
            if (!isTargetShieldingLastTick) {
                reactionTimer = System.currentTimeMillis();
                isTargetShieldingLastTick = true;
            }

            if (System.currentTimeMillis() - reactionTimer < reactionDelay.getValue().longValue()) {
                return;
            }

            if (unblockShield.getValue() && isPlayerShieldingOffhand()) {
                mc.options.keyUse.setDown(false);
                hasPlayerUnblocked = true;
            }

            boolean holdingAxe = mc.player.getMainHandItem().is(ItemTags.AXES);
            if (holdingAxe) {
                // StunWeb handles the follow-up hit and keeps the axe — don't
                // spam extra attacks while its web placement sequence runs.
                if (isStunWebEngaged()) return;
                if (System.currentTimeMillis() - lastAttackTime >= attackDelay.getValue().longValue()) {
                    if (mc.gameMode != null && target.isAlive()) {
                        mc.gameMode.attack(mc.player, target);
                        mc.player.swing(InteractionHand.MAIN_HAND);
                        lastAttackTime = System.currentTimeMillis();
                    }
                }
            } else if (autoSwapToAxe.getValue()) {
                int foundAxe = findBestAxeSlot();
                int currentSlot = PacketUtils.getSelectedSlot();
                if (foundAxe != -1 && foundAxe != currentSlot) {
                    this.targetEntity = target;
                    this.originalSlot = currentSlot;
                    this.axeSlot = foundAxe;

                    PacketUtils.setSelectedSlot(axeSlot);
                    state = State.SWAPPING_TO_AXE;
                    stateTimer = System.currentTimeMillis();
                }
            }
        } else {
            if (isTargetShieldingLastTick) {
                isTargetShieldingLastTick = false;
                reactionTimer = 0L;
                if (hasPlayerUnblocked) {
                    reShield();
                }
            }
        }
    }

    private int findBestAxeSlot() {
        if (mc.player == null) return -1;
        int bestSlot = -1;
        int bestScore = -1;

        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(ItemTags.AXES)) {
                int score = scoreAxe(stack);
                if (score > bestScore) {
                    bestScore = score;
                    bestSlot = i;
                }
            }
        }
        return bestSlot;
    }

    private int scoreAxe(ItemStack stack) {
        if (stack.is(Items.NETHERITE_AXE)) return 60;
        if (stack.is(Items.DIAMOND_AXE)) return 50;
        if (stack.is(Items.IRON_AXE)) return 40;
        if (stack.is(Items.STONE_AXE)) return 30;
        if (stack.is(Items.GOLDEN_AXE)) return 20;
        if (stack.is(Items.WOODEN_AXE)) return 10;
        return 5;
    }
}

