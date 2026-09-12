package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MaceKiller extends Module {

    private final NumberSetting fallHeight = new NumberSetting("Fall Height", "Simulates a fall from this distance. Values above 22 (with 4 spam packets) only work on Paper/Spigot — Paper allows 10 blocks per spam packet", 22.0, 1.0, 169.0, 1.0);
    private final NumberSetting paperPackets = new NumberSetting("Spam Packets", "4 required for the max vanilla teleport of 22 blocks; Paper allows 10 blocks of distance per packet", 4.0, 1.0, 17.0, 1.0);
    private final BooleanSetting swing = new BooleanSetting("Swing Arm", "Send the swing animation with the attack", true);
    private final BooleanSetting packetDisable = new BooleanSetting("Disable When Blocked", "Does not send movement packets if the attack was blocked — prevents death on failed hits", true);
    private final BooleanSetting attackSpam = new BooleanSetting("Bypass Totems", "Chained multi-attacks with rising fall height (Paper only). Example: 49 fall, 8 spam, 3 attacks, 9 height increase", false);
    private final NumberSetting attacks = new NumberSetting("Attacks", "Number of chained attacks per swing", 3.0, 1.0, 3.0, 1.0);
    private final NumberSetting increase = new NumberSetting("Height Increase", "Blocks added to the fall height per follow-up attack. Each hit must deal more damage than the last to beat invulnerability frames", 9.0, 1.0, 100.0, 1.0);
    private final BooleanSetting useOffset = new BooleanSetting("Use Offset", "Teleport to a tiny offset safe spot after the combo to prevent fall damage even on packet hiccups", true);
    private final NumberSetting offsetHorizontal = new NumberSetting("Horizontal Offset", "Horizontal offset applied after teleports", 0.05, 0.0, 0.99, 0.01);
    private final NumberSetting offsetY = new NumberSetting("Y Offset", "Vertical offset applied after teleports (some is needed to prevent death)", 0.01, 0.0, 0.99, 0.01);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", "Equip a mace from the hotbar before the fake-fall attack", true);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", "Restore the previous hotbar slot one tick after the smash", true);

    private Vec3 previouspos;
    private boolean sendingAttacks = false;
    private int originalSlot = -1;
    private int restoreTick = 0;

    private final BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
    private final Map<Vec3, Boolean> positionCache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Vec3, Boolean> eldest) {
            return size() > 256;
        }
    };

    public MaceKiller() {
        super("MaceKiller", "Makes the Mace powerful when swung — every attack becomes a huge spoofed-fall smash, can also bypass totem usage", Category.COMBAT);
        attacks.setVisibility(() -> attackSpam.getValue());
        increase.setVisibility(() -> attackSpam.getValue());
        offsetHorizontal.setVisibility(() -> useOffset.getValue());
        offsetY.setVisibility(() -> useOffset.getValue());
        addSettings(fallHeight, paperPackets, swing, packetDisable, attackSpam, attacks, increase, useOffset, offsetHorizontal, offsetY, autoSwitch, switchBack);
    }

    @Override
    protected void onEnable() {
        sendingAttacks = false;
        previouspos = null;
        originalSlot = -1;
        restoreTick = 0;
    }

    @Override
    protected void onDisable() {
        if (originalSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(originalSlot);
        }
        sendingAttacks = false;
        previouspos = null;
        originalSlot = -1;
        restoreTick = 0;
    }

    @EventHandler
    public void onTick(kat.respect.b2.event.events.TickEvent event) {
        if (!event.isPost()) return;
        if (mc.player == null) return;
        if (restoreTick > 0) {
            restoreTick--;
            if (restoreTick == 0 && originalSlot != -1) {
                PacketUtils.setSelectedSlot(originalSlot);
                originalSlot = -1;
            }
        }
    }

    @EventHandler
    public void onSendPacket(PacketEvent event) {
        if (sendingAttacks) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mc.player.isPassenger() || mc.player.isSpectator()) return;
        if (!(event.isSend() && event.getPacket() instanceof ServerboundAttackPacket packet)) return;

        Entity targetentity = mc.level.getEntity(packet.entityId());
        if (!(targetentity instanceof LivingEntity targetEntity)) return;
        if (packetDisable.getValue() && (targetEntity.isBlocking()
                || targetEntity.isInvulnerable()
                || targetEntity.hasInfiniteMaterials())) {
            return;
        }
        if (!targetEntity.isAlive()) return;

        AutoMace autoMace = ModuleManager.INSTANCE.getModule(AutoMace.class);
        if (autoMace != null && autoMace.isEnabled()
                && (AutoMace.isAutoAttacking() || autoMace.isFallSlamActive())) {
            return;
        }
        MaceSwap maceSwap = ModuleManager.INSTANCE.getModule(MaceSwap.class);
        if (maceSwap != null && maceSwap.isEnabled() && maceSwap.isStunSlamInProgress()) {
            return;
        }

        if (!hasMaceEquipped()) {
            if (!autoSwitch.getValue()) return;
            int maceSlot = findMaceSlot();
            if (maceSlot == -1) return;
            if (switchBack.getValue()) originalSlot = PacketUtils.getSelectedSlot();
            PacketUtils.setSelectedSlot(maceSlot);
        }

        int baseBlocks = fallHeight.getValue().intValue();

        event.cancel();

        previouspos = mc.player.position();
        int currentHeight = baseBlocks;
        int attackCount = attacks.getValue().intValue();
        if (!attackSpam.getValue()) attackCount = 1;
        for (int i2 = 0; i2 < paperPackets.getValue().intValue(); i2++) {
            PacketUtils.send(new ServerboundMovePlayerPacket.Rot(
                    mc.player.getYRot(), mc.player.getXRot(), false, mc.player.horizontalCollision));
        }

        try {
            for (int i = 0; i < attackCount; i++) {
                int blocks = (i == 0) ? baseBlocks : currentHeight;

                Vec3 targetPos = new Vec3(mc.player.getX(), mc.player.getY() + blocks, mc.player.getZ());

                sendMove(targetPos);
                sendMove(previouspos);
                mc.player.setPos(previouspos);

                sendingAttacks = true;
                if (swing.getValue()) {
                    PacketUtils.send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
                    mc.player.swing(InteractionHand.MAIN_HAND);
                }
                PacketUtils.send(new ServerboundAttackPacket(targetEntity.getId()));

                currentHeight += increase.getValue().intValue();
            }

            positionCache.clear();

            if (useOffset.getValue()) {
                Vec3 offsetHome = getOffset(previouspos);
                sendMove(offsetHome);
                mc.player.setPos(offsetHome);
            }
        } finally {
            sendingAttacks = false;
            if (switchBack.getValue() && originalSlot != -1) {
                restoreTick = 1;
            } else {
                originalSlot = -1;
            }
        }
    }

    private void sendMove(Vec3 pos) {
        if (mc.getConnection() == null) return;
        PacketUtils.send(new ServerboundMovePlayerPacket.PosRot(
                pos, mc.player.getYRot(), mc.player.getXRot(), false, mc.player.horizontalCollision));
    }

    private Vec3 getOffset(Vec3 base) {
        double dx = offsetHorizontal.getValue();
        double dy = offsetY.getValue();

        Vec3[] shuffledOffsets = new Vec3[]{
                base.add(dx, dy, 0),
                base.add(-dx, dy, 0),
                base.add(0, dy, dx),
                base.add(0, dy, -dx),
                base.add(dx, dy, dx),
                base.add(-dx, dy, -dx),
                base.add(-dx, dy, dx),
                base.add(dx, dy, -dx)
        };

        Collections.shuffle(Arrays.asList(shuffledOffsets));

        for (Vec3 pos : shuffledOffsets) {
            if (!invalid(pos)) return pos;
        }

        Vec3 noHorizontal = base.add(0, dy, 0);
        if (!invalid(noHorizontal)) return noHorizontal;

        return base;
    }

    private boolean invalid(Vec3 pos) {
        if (mc.level == null) return true;

        BlockPos floored = BlockPos.containing(pos);
        int chunkX = floored.getX() >> 4;
        int chunkZ = floored.getZ() >> 4;
        if (mc.level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) return true;

        if (positionCache.containsKey(pos)) return positionCache.get(pos);

        Entity entity = mc.player;
        Vec3 delta = pos.subtract(entity.position());
        AABB box = entity.getBoundingBox().move(delta);

        mutablePos.set(floored);
        for (int x = -1; x <= 1; x++) {
            mutablePos.setX(floored.getX() + x);
            for (int y = -1; y <= 1; y++) {
                mutablePos.setY(floored.getY() + y);
                for (int z = -1; z <= 1; z++) {
                    mutablePos.setZ(floored.getZ() + z);
                    BlockState state = mc.level.getBlockState(mutablePos);
                    if (state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                            || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)
                            || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW)) {
                        positionCache.put(pos, true);
                        return true;
                    }
                }
            }
        }

        for (Entity e : mc.level.getEntities(entity, box)) {
            if (e.canBeCollidedWith(entity)) {
                positionCache.put(pos, true);
                return true;
            }
        }

        boolean collides = mc.level.getBlockCollisions(entity, box).iterator().hasNext();
        positionCache.put(pos, collides);
        return collides;
    }

    private boolean hasMaceEquipped() {
        ItemStack held = mc.player.getMainHandItem();
        return !held.isEmpty() && held.is(Items.MACE);
    }

    private int findMaceSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.is(Items.MACE)) {
                return i;
            }
        }
        return -1;
    }
}
