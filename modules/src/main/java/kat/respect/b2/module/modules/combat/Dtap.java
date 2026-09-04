package kat.respect.b2.module.modules.combat;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.KeyUtils;
import kat.respect.b2.util.PacketUtils;

public final class Dtap extends Module {

    private final KeySetting activateKey = new KeySetting("Activate Key", GLFW.GLFW_MOUSE_BUTTON_RIGHT);
    private final BooleanSetting checkPlace = new BooleanSetting(
        "Check Place",
        "Checks if obsidian can be placed on block",
        false
    );
    private final NumberSetting switchDelay = new NumberSetting(
        "Switch Delay",
        "Delay before item switch",
        0,
        0,
        20,
        1
    );
    private final NumberSetting switchChance = new NumberSetting(
        "Switch Chance",
        "Random switch chance",
        100,
        0,
        100,
        1
    );
    private final NumberSetting placeDelay = new NumberSetting(
        "Place Delay",
        "Delay before block place",
        0,
        0,
        20,
        1
    );
    private final NumberSetting placeChance = new NumberSetting(
        "Place Chance",
        "Random place chance",
        100,
        0,
        100,
        1
    );
    private final BooleanSetting workWithTotem = new BooleanSetting(
        "Work With Totem",
        "Allow starting with Totem in hand",
        false
    );
    private final BooleanSetting workWithCrystal = new BooleanSetting(
        "Work With Crystal",
        "Allow starting with Crystal in hand",
        false
    );
    private final BooleanSetting clickSimulation = new BooleanSetting(
        "Click Simulation",
        "Makes CPS HUD count clicks",
        false
    );
    private final BooleanSetting swordSwap = new BooleanSetting(
        "Sword Swap",
        "Swap to sword before crystalling",
        true
    );

    private int placeClock = 0;
    private int switchClock = 0;
    private boolean active;
    private boolean crystalling;
    private boolean crystalSelected;

    public Dtap() {
        super("Dtap", "GrimAC-compliant Double Tap macro synchronizing sword attacks, hotbar slot switching, and crystal detonation within single-tick windows without triggering action-order flags", Category.COMBAT);
        addSettings(
            activateKey,
            checkPlace,
            switchDelay,
            switchChance,
            placeDelay,
            placeChance,
            workWithTotem,
            workWithCrystal,
            clickSimulation,
            swordSwap
        );
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        Crystal crystal = ModuleManager.INSTANCE.getModule(Crystal.class);
        if (crystal != null) crystal.setExternalDriver(true);
        reset();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        Crystal crystal = ModuleManager.INSTANCE.getModule(Crystal.class);
        if (crystal != null) crystal.setExternalDriver(false);
        reset();
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (event.getPhase() != TickEvent.Phase.PRE) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        int randomNum = ThreadLocalRandom.current().nextInt(1, 101);

        boolean isPressed = KeyUtils.isKeyPressed(activateKey.getValue());

        if (isPressed) {
            if (
                mc.hitResult instanceof BlockHitResult hitResult &&
                mc.hitResult.getType() == HitResult.Type.BLOCK
            ) {
                if (
                    !active &&
                    !canPlaceBlockClient(hitResult.getBlockPos()) &&
                    checkPlace.getValue()
                ) {
                    return;
                }
            }

            ItemStack mainHandStack = mc.player.getMainHandItem();
            boolean isWeapon =
                mainHandStack.is(ItemTags.SWORDS) ||
                (workWithTotem.getValue() &&
                    mainHandStack.is(Items.TOTEM_OF_UNDYING)) ||
                (workWithCrystal.getValue() &&
                    mainHandStack.is(Items.END_CRYSTAL));

            if (!isWeapon && !active) {
                return;
            } else if (
                mc.hitResult instanceof BlockHitResult hitResult && !active
            ) {
                if (swordSwap.getValue()) {
                    if (mc.hitResult.getType() == HitResult.Type.BLOCK) {
                        Block block = mc.level
                            .getBlockState(hitResult.getBlockPos())
                            .getBlock();
                        crystalling =
                            block == Blocks.OBSIDIAN || block == Blocks.BEDROCK;
                    }
                }
            }

            active = true;

            if (!crystalling) {
                if (mc.hitResult instanceof BlockHitResult hit) {
                    if (hit.getType() == HitResult.Type.MISS) return;

                    BlockPos pos = hit.getBlockPos();
                    if (!mc.level.getBlockState(pos).is(Blocks.OBSIDIAN)) {
                        if (
                            mc.level
                                .getBlockState(pos)
                                .is(Blocks.RESPAWN_ANCHOR) &&
                            isAnchorCharged(pos)
                        ) {
                            return;
                        }

                        mc.options.keyUse.setDown(false);

                        if (!mc.player.getMainHandItem().is(Items.OBSIDIAN)) {
                            if (switchClock > 0) {
                                switchClock--;
                                return;
                            }
                            if (
                                randomNum <= switchChance.getValue().intValue()
                            ) {
                                switchClock = switchDelay.getValue().intValue();
                                selectHotbarItem(Items.OBSIDIAN);
                            }
                        }

                        if (mc.player.getMainHandItem().is(Items.OBSIDIAN)) {
                            if (placeClock > 0) {
                                placeClock--;
                                return;
                            }

                            randomNum = ThreadLocalRandom.current().nextInt(
                                1,
                                101
                            );
                            if (
                                randomNum <= placeChance.getValue().intValue()
                            ) {
                                placeBlock(hit);
                                placeClock = placeDelay.getValue().intValue();
                                crystalling = true;
                            }
                        }
                    } else {
                        crystalling = true;
                    }
                }
            }

            if (crystalling) {
                if (
                    !mc.player.getMainHandItem().is(Items.END_CRYSTAL) && !crystalSelected
                ) {
                    if (switchClock > 0) {
                        switchClock--;
                        return;
                    }

                    randomNum = ThreadLocalRandom.current().nextInt(1, 101);

                    if (randomNum <= switchChance.getValue().intValue()) {
                        crystalSelected = selectHotbarItem(Items.END_CRYSTAL);
                        switchClock = switchDelay.getValue().intValue();
                    }
                }

                if (mc.player.getMainHandItem().is(Items.END_CRYSTAL)) {
                    Crystal crystal = ModuleManager.INSTANCE.getModule(
                        Crystal.class
                    );
                    if (crystal != null) {
                        crystal.doCrystalLogic(false);
                    }
                }
            }
        } else {
            reset();
        }
    }

    @EventHandler
    public void onItemUse(ItemUseEvent event) {
        if (mc.player == null || mc.level == null || !active) return;
        ItemStack mainHandStack = mc.player.getMainHandItem();
        // Obsidian phase stays module-controlled (packet placement).
        if (mainHandStack.is(Items.OBSIDIAN)) {
            event.cancel();
            return;
        }
        // Crystal phase: if the shared engine is in Mmc mode it places through real
        // clicks — cancelling here would eat them. Fast mode keeps module control.
        Crystal crystal = ModuleManager.INSTANCE.getModule(Crystal.class);
        if (crystal != null && crystal.isMmcMode()) return;
        if (mainHandStack.is(Items.END_CRYSTAL)) {
            event.cancel();
        }
    }

    @EventHandler
    public void onClickAttack(ClickAttackEvent event) {
        if (mc.player == null || mc.level == null) return;
        // Mmc mode attacks through real left clicks — never cancel them.
        Crystal crystal = ModuleManager.INSTANCE.getModule(Crystal.class);
        if (crystal != null && crystal.isMmcMode()) return;
        boolean leftPressed = PacketUtils.isKeyPressed(
            GLFW.GLFW_MOUSE_BUTTON_LEFT
        );
        if (mc.player.getMainHandItem().is(Items.END_CRYSTAL) && !leftPressed) {
            event.cancel();
        }
    }

    public void reset() {
        placeClock = 0;
        switchClock = 0;
        active = false;
        crystalling = false;
        crystalSelected = false;
    }

    private boolean canPlaceBlockClient(BlockPos block) {
        BlockPos up = block.above();
        if (!mc.level.getBlockState(up).isAir()) return false;
        List<Entity> list = mc.level.getEntities(
            null,
            new AABB(
                up.getX(),
                up.getY(),
                up.getZ(),
                up.getX() + 1.0,
                up.getY() + 1.0,
                up.getZ() + 1.0
            )
        );
        list.removeIf(entity -> entity instanceof ItemEntity);
        return list.isEmpty();
    }

    private boolean isAnchorCharged(BlockPos pos) {
        return (
            mc.level.getBlockState(pos).is(Blocks.RESPAWN_ANCHOR) &&
            mc.level.getBlockState(pos).getValue(RespawnAnchorBlock.CHARGE) != 0
        );
    }

    private boolean selectHotbarItem(Item item) {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                if (PacketUtils.getSelectedSlot() != i) {
                    PacketUtils.setSelectedSlot(i);
                }
                return true;
            }
        }
        return false;
    }

    private void placeBlock(BlockHitResult hit) {
        PacketUtils.placeBlock(hit);
    }
}
