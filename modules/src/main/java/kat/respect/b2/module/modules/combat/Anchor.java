package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class Anchor extends Module {

    private final KeySetting activateKey = new KeySetting("Activate Key", GLFW.GLFW_MOUSE_BUTTON_RIGHT);
    private final KeySetting placeKey = new KeySetting("Place Key", GLFW.GLFW_KEY_UNKNOWN);
    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", 0.0, 20.0, 0.0, 1.0);
    private final NumberSetting glowstoneDelay = new NumberSetting("Glowstone Delay", 0.0, 20.0, 0.0, 1.0);
    private final NumberSetting explodeDelay = new NumberSetting("Explode Delay", 0.0, 20.0, 0.0, 1.0);
    private final NumberSetting totemSlot = new NumberSetting("Totem Slot", 1.0, 9.0, 1.0, 1.0);

    private final BooleanSetting doubleAnchor = new BooleanSetting("Double Anchor", false);
    private final ModeSetting doubleAnchorCondition = new ModeSetting("Double Condition", "ALWAYS", "ALWAYS", "HOLD_SLOT", "KEY_BIND");
    private final KeySetting doubleAnchorKey = new KeySetting("Double Anchor Key", GLFW.GLFW_KEY_UNKNOWN);
    private final NumberSetting doubleAnchorCount = new NumberSetting("Double Anchor Count", 2.0, 5.0, 2.0, 1.0);

    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final NumberSetting switchBackDelay = new NumberSetting("Switch Back Delay", 0.0, 20.0, 5.0, 1.0);
    private final BooleanSetting pauseOnKill = new BooleanSetting("Pause On Kill", true);
    private final NumberSetting pauseTime = new NumberSetting("Pause Time", 0.5, 10.0, 2.0, 0.5);
    private final BooleanSetting fastMode = new BooleanSetting("Fast Mode", "Switch slot and act in the same tick for faster spam", false);
    private final ModeSetting activation = new ModeSetting("Activation", "HOLD", "HOLD", "CLICK");
    private final BooleanSetting repeat = new BooleanSetting("Repeat", "Keep re-placing and exploding anchors while the Activate Key is held", true);
    private final NumberSetting repeatDelay = new NumberSetting("Repeat Delay", "Delay between repeat cycles in ticks (0 = as fast as possible)", 2.0, 0.0, 10.0, 1.0);

    private int switchCounter;
    private int glowstoneCounter;
    private int explodeCounter;
    private int switchBackCounter;
    private int pauseCounter;
    private int chargeTimeout;
    private int currentDoubleAnchorCount;
    private int repeatCooldown;
    private boolean chargedGlowstone;
    private boolean exploded;
    private boolean needsSwitchBack;
    private boolean activateLatched;
    private boolean activateWasDown;
    private int latchWaitTicks;
    private BlockPos placedAnchorPos;
    private BlockPos fireBreakPending;
    private int fireBreakTicks;
    private int placeTimeout;
    private int noAimTicks;
    private final List<Player> deadPlayers = new ArrayList<>();

    public Anchor() {
        super("Anchor", "Charges and explodes respawn anchors (Double Anchor Macro)", Category.COMBAT);
        repeat.setVisibility(() -> activation.isMode("HOLD"));
        repeatDelay.setVisibility(() -> activation.isMode("HOLD"));
        addSettings(activation, activateKey, placeKey, switchDelay, glowstoneDelay, explodeDelay, totemSlot, fastMode, repeat, repeatDelay, doubleAnchor, doubleAnchorCondition, doubleAnchorKey, doubleAnchorCount, switchBack, switchBackDelay, pauseOnKill, pauseTime);
    }

    @Override
    protected void onEnable() {
        resetState();
    }

    @Override
    protected void onDisable() {
        resetState();
    }

    private void resetState() {
        switchCounter = 0;
        glowstoneCounter = 0;
        explodeCounter = 0;
        switchBackCounter = 0;
        pauseCounter = 0;
        chargeTimeout = 0;
        currentDoubleAnchorCount = 0;
        repeatCooldown = 0;
        chargedGlowstone = false;
        exploded = false;
        needsSwitchBack = false;
        activateLatched = false;
        activateWasDown = false;
        latchWaitTicks = 0;
        placedAnchorPos = null;
        fireBreakPending = null;
        fireBreakTicks = 0;
        placeTimeout = 0;
        noAimTicks = 0;
        deadPlayers.clear();
    }

    private boolean shouldDoubleAnchor() {
        if (!doubleAnchor.getValue()) return false;

        String cond = doubleAnchorCondition.getValue();
        if ("ALWAYS".equals(cond)) {
            return true;
        } else if ("HOLD_SLOT".equals(cond)) {
            int anchorSlot = -1;
            for (int i = 0; i < 9; i++) {
                if (mc.player.getInventory().getItem(i).is(Items.RESPAWN_ANCHOR)) {
                    anchorSlot = i;
                    break;
                }
            }
            return anchorSlot != -1 && anchorSlot < mc.options.keyHotbarSlots.length
                    && mc.options.keyHotbarSlots[anchorSlot].isDown();
        } else if ("KEY_BIND".equals(cond)) {
            return KeyUtils.isKeyPressed(doubleAnchorKey.getValue());
        }
        return false;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null || mc.screen != null || mc.gameMode == null) return;

        if (pauseCounter > 0) {
            pauseCounter--;
            return;
        }

        if (pauseOnKill.getValue() && checkDeadPlayers()) {
            pauseCounter = (int) (pauseTime.getValue() * 20);
            return;
        }

        if (isEatingOrBlocking()) return;

        if (needsSwitchBack && switchBack.getValue()) {
            if (switchBackCounter < switchBackDelay.getValue().intValue()) {
                switchBackCounter++;
                return;
            }
            switchBackCounter = 0;
            swapTo(Items.RESPAWN_ANCHOR);
            needsSwitchBack = false;
            return;
        }

        boolean activateKeyDown = KeyUtils.isKeyPressed(activateKey.getValue());
        boolean placeHeld = KeyUtils.isKeyPressed(placeKey.getValue());

        // CLICK mode: one press latches a single place→charge→explode cycle;
        // HOLD mode: the macro follows the key state like before.
        boolean activateHeld;
        if (activation.isMode("CLICK")) {
            if (activateKeyDown && !activateWasDown) {
                activateLatched = true;
                latchWaitTicks = 0;
            }
            activateHeld = activateLatched;
        } else {
            activateHeld = activateKeyDown;
        }
        activateWasDown = activateKeyDown;

        if (!activateHeld && !placeHeld) {
            activateLatched = false;
            latchWaitTicks = 0;
            chargedGlowstone = false;
            exploded = false;
            needsSwitchBack = false;
            currentDoubleAnchorCount = 0;
            placedAnchorPos = null;
            placeTimeout = 0;
            return;
        }

        BlockPos targetPos = null;

        if (placeHeld && !activateHeld) {
            if (placedAnchorPos != null && exploded && currentDoubleAnchorCount == 0) {
                placedAnchorPos = null;
                placeTimeout = 0;
                chargedGlowstone = false;
                exploded = false;
            }

            if (placedAnchorPos == null) {
                if (!(mc.hitResult instanceof BlockHitResult hit)) return;
                BlockPos hitPos = hit.getBlockPos();

                if (mc.level.getBlockState(hitPos).is(Blocks.RESPAWN_ANCHOR)) {
                    placedAnchorPos = hitPos;
                    placeTimeout = 0;
                } else {
                    mc.options.keyUse.setDown(false);
                    // The physical click that triggered us also queued a click edge in keyUse;
                    // discard it so handleKeybinds can't fire a second vanilla use this tick.
                    mc.options.keyUse.consumeClick();
                    if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) {
                    if (switchCounter < switchDelay.getValue().intValue()) {
                        switchCounter++;
                        return;
                    }
                    switchCounter = 0;
                    swapTo(Items.RESPAWN_ANCHOR);
                }
                BlockPos expectedPos = mc.level.getBlockState(hitPos).canBeReplaced() ? hitPos : hitPos.relative(hit.getDirection());
                    if (waitForFireClear(expectedPos)) return;
                    ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                    placedAnchorPos = expectedPos;
                    placeTimeout = 0;
                    chargedGlowstone = false;
                    exploded = false;
                    return;
                }
            } else {
                if (!mc.level.getBlockState(placedAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
                    placeTimeout++;
                    if (placeTimeout > 10) {
                        placedAnchorPos = null;
                        placeTimeout = 0;
                    }
                    return;
                }
            }
            targetPos = placedAnchorPos;
        } else {
            // Activate mode — vanilla, crosshair-driven cycle (looks like a real
            // player): place, charge, explode, then re-place after a human pause.
            BlockPos aimed = mc.hitResult instanceof BlockHitResult h
                    && mc.level.getBlockState(h.getBlockPos()).is(Blocks.RESPAWN_ANCHOR)
                    ? h.getBlockPos() : null;
            if (aimed != null) {
                placedAnchorPos = aimed;
                targetPos = aimed;
                latchWaitTicks = 0;
            } else if (placedAnchorPos != null
                    && mc.level.getBlockState(placedAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
                targetPos = placedAnchorPos;
            } else if (exploded && placedAnchorPos != null
                    && (activation.isMode("CLICK") || repeat.getValue())) {
                // Cycle finished.
                if (activation.isMode("CLICK") && currentDoubleAnchorCount == 0) {
                    // One click = one cycle — stop here instead of re-placing.
                    activateLatched = false;
                    return;
                }
                // Dig out the fire like a human, then click to place the next
                // anchor where the crosshair points.
                if (repeatCooldown > 0) {
                    repeatCooldown--;
                    return;
                }
                repeatCooldown = repeatDelay.getValue().intValue();

                if (waitForFireClear(placedAnchorPos)) return;
                // The fire just vanished — give the crosshair a tick to refresh
                // so the click goes at the spot, not into the air.
                if (mc.hitResult instanceof BlockHitResult h
                        && mc.level.getBlockState(h.getBlockPos()).is(Blocks.FIRE)) {
                    return;
                }

                mc.options.keyUse.setDown(false);
                mc.options.keyUse.consumeClick();
                if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) {
                    if (switchCounter < switchDelay.getValue().intValue()) {
                        switchCounter++;
                        return;
                    }
                    switchCounter = 0;
                    swapTo(Items.RESPAWN_ANCHOR);
                }
                ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                placedAnchorPos = null;
                placeTimeout = 0;
                chargedGlowstone = false;
                exploded = false;
                return;
            } else {
                if (placedAnchorPos != null) {
                    if (!exploded) {
                        // Placement never confirmed — give up and retry.
                        if (++placeTimeout > 10) {
                            placedAnchorPos = null;
                            placeTimeout = 0;
                        }
                    }
                    return;
                }
                // No anchor yet. A CLICK-mode press with nothing to act on
                // expires on its own so a stray click can't latch the macro.
                if (activation.isMode("CLICK") && ++latchWaitTicks > 20) {
                    activateLatched = false;
                    latchWaitTicks = 0;
                }
                // When the Activate Key is the Use Key the player's own click
                // does the placement — just wait. With a custom key we place
                // it ourselves at the crosshair.
                if (keyUseIsActivateKey()) return;
                if (!(mc.hitResult instanceof BlockHitResult hit)) return;
                BlockPos hitPos = hit.getBlockPos();
                if (mc.level.getBlockState(hitPos).is(Blocks.RESPAWN_ANCHOR)) return;

                mc.options.keyUse.setDown(false);
                mc.options.keyUse.consumeClick();
                if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) {
                    if (switchCounter < switchDelay.getValue().intValue()) {
                        switchCounter++;
                        return;
                    }
                    switchCounter = 0;
                    swapTo(Items.RESPAWN_ANCHOR);
                }
                BlockPos expectedPos = mc.level.getBlockState(hitPos).canBeReplaced() ? hitPos : hitPos.relative(hit.getDirection());
                if (waitForFireClear(expectedPos)) return;
                ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                placedAnchorPos = expectedPos;
                placeTimeout = 0;
                latchWaitTicks = 0;
                chargedGlowstone = false;
                exploded = false;
                return;
            }
        }

        if (targetPos == null || !mc.level.getBlockState(targetPos).is(Blocks.RESPAWN_ANCHOR)) return;

        mc.options.keyUse.setDown(false);
        // setDown only clears the held state -- the press also queued a click edge
        // (KeyMapping.clickCount) that handleKeybinds turns into a second, vanilla
        // startUseItem later this tick. Discard it: 2 actions/tick = anticheat flag.
        mc.options.keyUse.consumeClick();

        if (activation.isMode("CLICK")) {
            if (aimOnTarget(targetPos)) {
                noAimTicks = 0;
            } else if (++noAimTicks > 15) {
                // The crosshair left the anchor mid-cycle: the macro can't charge
                // or explode without it. Abandon the cycle so the player keeps
                // control of their clicks (they can still use the anchor manually).
                activateLatched = false;
                latchWaitTicks = 0;
                chargedGlowstone = false;
                exploded = false;
                needsSwitchBack = false;
                currentDoubleAnchorCount = 0;
                placedAnchorPos = null;
                placeTimeout = 0;
                noAimTicks = 0;
                if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) {
                    swapTo(Items.RESPAWN_ANCHOR);
                }
                return;
            }
        }

        int charges = mc.level.getBlockState(targetPos).getValue(RespawnAnchorBlock.CHARGE);

        if (charges == 0) {
            exploded = false;
            if (!chargedGlowstone) {
                if (!mc.player.getMainHandItem().is(Items.GLOWSTONE)) {
                    if (switchCounter < switchDelay.getValue().intValue()) {
                        switchCounter++;
                        return;
                    }
                    switchCounter = 0;
                    swapTo(Items.GLOWSTONE);
                }
                if (glowstoneCounter < glowstoneDelay.getValue().intValue()) {
                    glowstoneCounter++;
                    return;
                }
                glowstoneCounter = 0;
                // The anchor is only ever charged with the crosshair on it —
                // no silent/packet charging. Swap + click in the same tick.
                if (aimOnTarget(targetPos)) {
                    ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                    chargedGlowstone = true;
                    chargeTimeout = 0;
                }
            } else if (++chargeTimeout > 10) {
                chargedGlowstone = false;
                chargeTimeout = 0;
            }
        } else if (charges > 0 && !exploded) {
            chargedGlowstone = false;
            chargeTimeout = 0;
            if (shouldDoubleAnchor()) {
                int targetMax = doubleAnchorCount.getValue().intValue();
                int nextCount = currentDoubleAnchorCount + 1;

                if (nextCount < targetMax) {
                    if (!mc.player.getMainHandItem().is(Items.RESPAWN_ANCHOR)) {
                        if (switchCounter < switchDelay.getValue().intValue()) {
                            switchCounter++;
                            return;
                        }
                        switchCounter = 0;
                        swapTo(Items.RESPAWN_ANCHOR);
                    }
                    if (explodeCounter < explodeDelay.getValue().intValue()) {
                        explodeCounter++;
                        return;
                    }
                    explodeCounter = 0;
                    if (aimOnTarget(targetPos)) {
                        ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                        ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                    }
                    currentDoubleAnchorCount = nextCount;
                    exploded = true;
                } else {
                    int slot = totemSlot.getValue().intValue() - 1;
                    if (PacketUtils.getSelectedSlot() != slot) {
                        if (switchCounter < switchDelay.getValue().intValue()) {
                            switchCounter++;
                            return;
                        }
                        switchCounter = 0;
                        PacketUtils.setSelectedSlot(slot);
                    }
                    if (explodeCounter < explodeDelay.getValue().intValue()) {
                        explodeCounter++;
                        return;
                    }
                    explodeCounter = 0;
                    if (aimOnTarget(targetPos)) {
                        ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                    }
                    exploded = true;
                    currentDoubleAnchorCount = 0;
                    if (switchBack.getValue() && (!repeat.getValue() || activation.isMode("CLICK"))) {
                        needsSwitchBack = true;
                        switchBackCounter = 0;
                    }
                }
            } else {
                int slot = totemSlot.getValue().intValue() - 1;
                if (PacketUtils.getSelectedSlot() != slot) {
                    if (switchCounter < switchDelay.getValue().intValue()) {
                        switchCounter++;
                        return;
                    }
                    switchCounter = 0;
                    PacketUtils.setSelectedSlot(slot);
                }
                if (explodeCounter < explodeDelay.getValue().intValue()) {
                    explodeCounter++;
                    return;
                }
                explodeCounter = 0;
                if (aimOnTarget(targetPos)) {
                    ((kat.respect.b2.mixin.IMinecraftAccessor) mc).invokeStartUseItem();
                }
                exploded = true;
                if (switchBack.getValue() && (!repeat.getValue() || activation.isMode("CLICK"))) {
                    needsSwitchBack = true;
                    switchBackCounter = 0;
                }
            }
        }
    }

    private boolean checkDeadPlayers() {
        for (Player p : mc.level.players()) {
            if (p != mc.player && (p.isDeadOrDying() || p.getHealth() <= 0) && !deadPlayers.contains(p)) {
                deadPlayers.add(p);
                return true;
            }
        }
        deadPlayers.removeIf(p -> !p.isDeadOrDying() && p.getHealth() > 0);
        return false;
    }

    private boolean isEatingOrBlocking() {
        boolean shield = mc.player.getMainHandItem().getItem() instanceof ShieldItem
                || mc.player.getOffhandItem().getItem() instanceof ShieldItem;
        boolean keyHeld = KeyUtils.isKeyPressed(activateKey.getValue())
                || activateLatched
                || KeyUtils.isKeyPressed(placeKey.getValue());
        return shield && keyHeld;
    }

    /** Whether the Activate Key is bound to the vanilla Use Key (right click). */
    private boolean keyUseIsActivateKey() {
        int bind = activateKey.getValue();
        if (bind < 0) return false;
        com.mojang.blaze3d.platform.InputConstants.Key useKey = KeyUtils.keyOf(mc.options.keyUse);
        return useKey != null && useKey.getValue() == bind;
    }

    private void swapTo(Item item) {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                PacketUtils.setSelectedSlot(i);
                return;
            }
        }
    }

    /**
     * A block can't be placed into fire, and anchor explosions leave fire on
     * flammable surfaces (netherrack never goes out). Returns true while the
     * spot is being cleared: drives the vanilla breaking sequence through the
     * client game mode (start + continue), which waits out the destroy delay
     * and only then sends the real break — raw START/STOP packets get cancelled
     * server-side because the server tracks destroy progress itself.
     */
    private boolean waitForFireClear(BlockPos pos) {
        if (mc.level == null || pos == null) return false;
        BlockState state = mc.level.getBlockState(pos);
        if (!state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE)) {
            fireBreakPending = null;
            fireBreakTicks = 0;
            return false;
        }
        if (!pos.equals(fireBreakPending)) {
            fireBreakPending = pos;
            fireBreakTicks = 0;
        }
        if (fireBreakTicks > 8) fireBreakTicks = 0;
        if (fireBreakTicks == 0) {
            mc.gameMode.startDestroyBlock(pos, Direction.UP);
            mc.player.swing(InteractionHand.MAIN_HAND);
        } else {
            mc.gameMode.continueDestroyBlock(pos, Direction.UP);
        }
        fireBreakTicks++;
        return true;
    }

    /** Whether the crosshair is directly on the tracked anchor block. */
    private boolean aimOnTarget(BlockPos pos) {
        if (mc.level == null || pos == null) return false;
        if (!mc.level.getBlockState(pos).is(Blocks.RESPAWN_ANCHOR)) return false;
        return mc.hitResult instanceof BlockHitResult h && h.getBlockPos().equals(pos);
    }
}
