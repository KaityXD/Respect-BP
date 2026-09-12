package kat.respect.b2.module.modules.combat.killaura;

import kat.respect.b2.module.modules.combat.KillAura;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.ShieldItem;

public class AutoBlockHandler {

    private static final Minecraft mc = Minecraft.getInstance();

    private final KillAura parent;
    private boolean isBlockingState = false;
    private int blockTicks = 0;

    public AutoBlockHandler(KillAura parent) {
        this.parent = parent;
    }

    public boolean isBlocking() {
        return isBlockingState;
    }

    public void reset() {
        isBlockingState = false;
        blockTicks = 0;
    }

    public void handleAutoBlockPre(LocalPlayer player) {
        KillAura.AutoBlockMode mode = parent.getAutoBlockMode();
        if (mode == KillAura.AutoBlockMode.NONE || mc.gameMode == null) return;

        switch (mode) {
            case HYPIXEL_NCP:
                if (isBlockingState) {
                    stopBlock(player);
                    spoofSlot(player);
                }
                break;
            case DELAYED:
                if (blockTicks > 0) {
                    blockTicks--;
                    if (blockTicks == 0) {
                        startBlock(player);
                    }
                }
                break;
            case VANILLA:
            case PACKET:
                if (!isBlockingState) {
                    startBlock(player);
                }
                break;
            default:
                break;
        }
    }

    public void handleAutoBlockPost(LocalPlayer player, boolean attacked) {
        KillAura.AutoBlockMode mode = parent.getAutoBlockMode();
        if (mode == KillAura.AutoBlockMode.NONE || mc.gameMode == null) return;

        switch (mode) {
            case HYPIXEL_NCP:
            case POST_ATTACK:
                if (attacked) {
                    startBlock(player);
                }
                break;
            case SWAP:
                if (attacked) {
                    swapBlock(player);
                }
                break;
            case SPOOF:
                if (attacked) {
                    spoofSlot(player);
                    startBlock(player);
                }
                break;
            case DELAYED:
                if (attacked) {
                    blockTicks = 2;
                    stopBlock(player);
                }
                break;
            default:
                break;
        }
    }

    public void startBlock(LocalPlayer player) {
        if (parent.getAutoBlockMode() == KillAura.AutoBlockMode.NONE || mc.gameMode == null) return;
        InteractionHand hand = getBlockHand(player);
        if (hand != null) {
            if (parent.getAutoBlockMode() == KillAura.AutoBlockMode.PACKET) {
                float silentYaw = RotationHandler.getSilentYaw();
                float silentPitch = RotationHandler.getSilentPitch();
                if (player.connection != null) {
                    player.connection.send(new ServerboundUseItemPacket(hand, 0, silentYaw, silentPitch));
                }
            } else {
                mc.gameMode.useItem(player, hand);
            }
            isBlockingState = true;
        }
    }

    public void stopBlock(LocalPlayer player) {
        if (mc.gameMode == null) return;

        if (isBlockingState) {
            if (player.isUsingItem()) {
                mc.gameMode.releaseUsingItem(player);
            } else if (player.connection != null) {
                player.connection.send(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                        BlockPos.ZERO,
                        Direction.DOWN
                ));
            }
            isBlockingState = false;
        }
    }

    private void spoofSlot(LocalPlayer player) {
        int slot = player.getInventory().getSelectedSlot();
        int nextSlot = (slot + 1) % 9;
        PacketUtils.setSelectedSlot(nextSlot);
        PacketUtils.setSelectedSlot(slot);
    }

    private void swapBlock(LocalPlayer player) {
        int slot = player.getInventory().getSelectedSlot();
        int altSlot = -1;
        for (int i = 0; i < 9; i++) {
            if (i != slot) {
                altSlot = i;
                break;
            }
        }
        if (altSlot != -1) {
            PacketUtils.setSelectedSlot(altSlot);
            startBlock(player);
            PacketUtils.setSelectedSlot(slot);
        }
    }

    private InteractionHand getBlockHand(LocalPlayer player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (!stack.isEmpty() && (stack.getItem().getUseAnimation(stack) == ItemUseAnimation.BLOCK || stack.getItem() instanceof ShieldItem)) {
                return hand;
            }
        }
        return null;
    }
}
