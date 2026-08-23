package kat.respect.b2.util;

import it.unimi.dsi.fastutil.ints.Int2ObjectArrayMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class PacketUtils {

    private static final Minecraft mc = Minecraft.getInstance();

    private PacketUtils() {}

    public static void send(Packet<?> packet) {
        ClientPacketListener conn = getConnection();
        if (conn == null) return;
        conn.send(packet);
    }

    public static ClientPacketListener getConnection() {
        if (mc.player == null) return null;
        return mc.player.connection;
    }

    public static boolean isConnected() {
        return getConnection() != null;
    }

    public static void sendPositionAndRotation(double x, double y, double z, float yaw, float pitch, boolean onGround) {
        send(new ServerboundMovePlayerPacket.PosRot(x, y, z, yaw, pitch, onGround, false));
    }

    public static void sendPosition(double x, double y, double z, boolean onGround) {
        send(new ServerboundMovePlayerPacket.Pos(x, y, z, onGround, false));
    }

    public static void sendRotation(float yaw, float pitch, boolean onGround) {
        send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, onGround, false));
    }

    public static void sendGround(boolean onGround) {
        send(new ServerboundMovePlayerPacket.StatusOnly(onGround, false));
    }

    public static void sendCurrentPositionAndRotation() {
        if (mc.player == null) return;
        sendPositionAndRotation(
                mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                mc.player.getYRot(), mc.player.getXRot(),
                mc.player.onGround()
        );
    }

    public static void sendRelativePosition(double dx, double dy, double dz, boolean onGround) {
        if (mc.player == null) return;
        sendPosition(
                mc.player.getX() + dx,
                mc.player.getY() + dy,
                mc.player.getZ() + dz,
                onGround
        );
    }

    public static void sendAttack(Entity entity) {
        if (mc.player == null || entity == null) return;
        mc.player.attack(entity);
    }

    public static void sendInteract(Entity entity, InteractionHand hand) {
        if (entity == null || mc.player == null) return;
        send(new ServerboundInteractPacket(entity.getId(), hand, Vec3.ZERO, mc.player.isShiftKeyDown()));
    }

    public static void sendInteractAt(Entity entity, InteractionHand hand, Vec3 hitVec) {
        if (entity == null || mc.player == null) return;
        send(new ServerboundInteractPacket(entity.getId(), hand, hitVec, mc.player.isShiftKeyDown()));
    }

    public static void sendSwing(InteractionHand hand) {
        send(new ServerboundSwingPacket(hand));
    }

    public static void sendSwing() {
        sendSwing(InteractionHand.MAIN_HAND);
    }

    public static boolean isKeyPressed(int key) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_UNKNOWN) return false;
        if (mc.getWindow() == null) return false;

        long window = mc.getWindow().handle();
        if (window == 0L) return false;

        if (key < 8) {
            return org.lwjgl.glfw.GLFW.glfwGetMouseButton(window, key) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        } else {
            return org.lwjgl.glfw.GLFW.glfwGetKey(window, key) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        }
    }

    public static BlockHitResult findNeighborPlacement(BlockHitResult hit) {
        if (mc.level == null || hit == null) return hit;
        BlockPos pos = hit.getBlockPos();

        net.minecraft.world.level.block.state.BlockState state = mc.level.getBlockState(pos);
        if (!state.isAir() && state.canBeReplaced()) {
            return hit;
        }

        if (!state.isAir()) {
            return hit;
        }

        for (Direction dir : Direction.values()) {
            BlockPos neighbor = pos.relative(dir);
            net.minecraft.world.level.block.state.BlockState neighborState = mc.level.getBlockState(neighbor);
            if (!neighborState.isAir() && !neighborState.canBeReplaced()) {
                Direction face = dir.getOpposite();
                Vec3 hitVec = Vec3.atCenterOf(neighbor).add(
                        face.getStepX() * 0.5,
                        face.getStepY() * 0.5,
                        face.getStepZ() * 0.5
                );
                return new BlockHitResult(
                        hitVec,
                        face,
                        neighbor,
                        false
                );
            }
        }
        return hit;
    }

    public static boolean placeBlock(BlockHitResult hit) {
        return placeBlock(hit, InteractionHand.MAIN_HAND);
    }

    public static boolean placeBlock(BlockHitResult hit, InteractionHand hand) {
        if (mc.gameMode == null || mc.player == null || hit == null) return false;
        BlockHitResult placementHit = findNeighborPlacement(hit);
        if (CombatFailsafe.rotationPlaceMismatch(placementHit)) {
            return false;
        }
        if (mc.gameMode.useItemOn(mc.player, hand, placementHit).consumesAction()) {
            mc.player.swing(hand);
            return true;
        }
        return false;
    }

    public static void attackEntity(Entity entity) {
        if (mc.gameMode == null || mc.player == null || entity == null) return;
        if (CombatFailsafe.rotationBreakMismatch(entity)) return;
        mc.gameMode.attack(mc.player, entity);
        mc.player.swing(InteractionHand.MAIN_HAND);
    }

    public static boolean sendUseItemOn(BlockHitResult hitResult, InteractionHand hand) {
        if (hitResult == null) return false;
        if (CombatFailsafe.rotationPlaceMismatch(hitResult)) return false;
        markUseItemSent();
        send(new ServerboundUseItemOnPacket(hand, hitResult, 0));
        return true;
    }

    public static void sendStartDigging(BlockPos pos, Direction face) {
        if (pos == null) return;
        send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face));
    }

    public static void sendAbortDigging(BlockPos pos, Direction face) {
        if (pos == null) return;
        send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, pos, face));
    }

    public static void sendFinishDigging(BlockPos pos, Direction face) {
        if (pos == null) return;
        send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, face));
    }

    public static void sendDropItem(boolean fullStack) {
        ServerboundPlayerActionPacket.Action action = fullStack
                ? ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS
                : ServerboundPlayerActionPacket.Action.DROP_ITEM;
        send(new ServerboundPlayerActionPacket(action, BlockPos.ZERO, Direction.DOWN));
    }

    public static void sendHotbarSlot(int slot) {
        if (slot < 0 || slot > 8) return;
        send(new ServerboundSetCarriedItemPacket(slot));
    }

    private static java.lang.reflect.Field cachedSlotField = null;
    private static boolean slotFieldResolved = false;

    private static volatile int lastSlotChangeTick = -1;
    private static volatile int lastUseItemTick = -1;

    /**
     * True when a hotbar slot change happened during the current client tick.
     * Tick-based (not wall-clock): the client renders many frames per tick, so a
     * millisecond window would keep the flag set across several ticks and stall
     * "switch now, act next tick" flows like AutoMace's.
     */
    public static boolean slotChangedThisTick() {
        return mc.player != null && mc.player.tickCount == lastSlotChangeTick;
    }

    /** Records that a use-item packet went out this client tick. */
    public static void markUseItemSent() {
        if (mc.player != null) lastUseItemTick = mc.player.tickCount;
    }

    /** True when a use-item packet went out during the current client tick. */
    public static boolean useItemThisTick() {
        return mc.player != null && mc.player.tickCount == lastUseItemTick;
    }

    private static java.lang.reflect.Field resolveSlotField() {
        if (slotFieldResolved) return cachedSlotField;
        slotFieldResolved = true;
        try {
            java.lang.reflect.Field f = net.minecraft.world.entity.player.Inventory.class.getDeclaredField("selected");
            f.setAccessible(true);
            cachedSlotField = f;
        } catch (Exception e) {
            try {
                java.lang.reflect.Field f = net.minecraft.world.entity.player.Inventory.class.getDeclaredField("selectedSlot");
                f.setAccessible(true);
                cachedSlotField = f;
            } catch (Exception ex) {
                cachedSlotField = null;
            }
        }
        return cachedSlotField;
    }

    public static int getSelectedSlot() {
        if (mc.player == null) return 0;
        java.lang.reflect.Field f = resolveSlotField();
        if (f == null) return 0;
        try {
            return f.getInt(mc.player.getInventory());
        } catch (Exception e) {
            return 0;
        }
    }

    public static void setSelectedSlot(int slot) {
        if (mc.player == null) return;
        if (slot < 0 || slot > 8) return;
        if (getSelectedSlot() == slot) return;
        lastSlotChangeTick = mc.player.tickCount;
        java.lang.reflect.Field f = resolveSlotField();
        if (f != null) {
            try {
                f.setInt(mc.player.getInventory(), slot);
            } catch (Exception e) {}
        }

        if (mc.gameMode != null) {
            try {
                java.lang.reflect.Field fc = net.minecraft.client.multiplayer.MultiPlayerGameMode.class.getDeclaredField("carriedIndex");
                fc.setAccessible(true);
                fc.setInt(mc.gameMode, slot);
            } catch (Exception e) {
                try {
                    for (java.lang.reflect.Field field : net.minecraft.client.multiplayer.MultiPlayerGameMode.class.getDeclaredFields()) {
                        if (field.getType() == int.class) {
                            field.setAccessible(true);
                            int val = field.getInt(mc.gameMode);
                            if (val >= 0 && val <= 8) {
                                field.setInt(mc.gameMode, slot);
                            }
                        }
                    }
                } catch (Exception ex) {}
            }
        }

        send(new ServerboundSetCarriedItemPacket(slot));
    }

    public static void sendUseItem(InteractionHand hand) {
        if (mc.player == null) return;
        markUseItemSent();
        send(new ServerboundUseItemPacket(hand, 0, mc.player.getYRot(), mc.player.getXRot()));
    }

    /**
     * useItem with an explicit rotation — required when a silent rotation is in
     * effect: the packet's yaw/pitch must match what the server already saw in
     * the move packets, otherwise GrimAC BadPacketsJ flags the mismatch. This is
     * also the correct packet for bucket pickup; useItemOn against a fluid
     * source gets flagged as a liquid/air block place.
     */
    public static void sendUseItem(InteractionHand hand, float yaw, float pitch) {
        if (mc.player == null) return;
        markUseItemSent();
        send(new ServerboundUseItemPacket(hand, 0, yaw, pitch));
    }

    public static void sendUseItem() {
        sendUseItem(InteractionHand.MAIN_HAND);
    }

    public static void sendContainerClick(
            int containerId,
            int stateId,
            short slot,
            byte button,
            ContainerInput containerInput,
            Int2ObjectMap<HashedStack> changedSlots,
            HashedStack carriedItem
    ) {
        send(new ServerboundContainerClickPacket(
                containerId, stateId, slot, button, containerInput, changedSlots, carriedItem));
    }

    public static void sendContainerClick(int containerId, int stateId, short slot, byte button, ContainerInput input) {
        sendContainerClick(containerId, stateId, slot, button, input, new Int2ObjectArrayMap<>(), HashedStack.EMPTY);
    }

    public static void handleSlotClick(AbstractContainerMenu menu, int slotId, int button, ContainerInput input) {
        if (mc.player == null || menu == null) return;
        sendContainerClick(menu.containerId, menu.getStateId(), (short) slotId, (byte) button, input, new Int2ObjectArrayMap<>(), HashedStack.EMPTY);
        try {
            menu.clicked(slotId, button, input, mc.player);
        } catch (Exception ignored) {}
    }

    public static void sendCloseContainer() {
        if (mc.player == null) return;
        send(new ServerboundContainerClosePacket(mc.player.containerMenu.containerId));
    }

    public static void sendChat(String message) {
        if (mc.player == null || message == null || message.isEmpty()) return;
        mc.player.connection.sendChat(message);
    }

    public static void sendCommand(String command) {
        if (mc.player == null || command == null || command.isEmpty()) return;
        mc.player.connection.sendCommand(command.startsWith("/") ? command.substring(1) : command);
    }

    public static void sendAbilities() {
        if (mc.player == null) return;
        send(new ServerboundPlayerAbilitiesPacket(mc.player.getAbilities()));
    }

    public static void sendSprint(boolean sprinting) {
        if (mc.player == null) return;
        ServerboundPlayerCommandPacket.Action action = sprinting
                ? ServerboundPlayerCommandPacket.Action.START_SPRINTING
                : ServerboundPlayerCommandPacket.Action.STOP_SPRINTING;
        send(new ServerboundPlayerCommandPacket(mc.player, action));
    }

    public static void sendFallFlying() {
        if (mc.player == null) return;
        send(new ServerboundPlayerCommandPacket(mc.player,
                ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
    }

    public static void sendOpenInventory() {
        if (mc.player == null) return;
        send(new ServerboundPlayerCommandPacket(mc.player,
                ServerboundPlayerCommandPacket.Action.OPEN_INVENTORY));
    }
}
