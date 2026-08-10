package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.equipment.Equippable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Predicate;

public class InventoryUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    public static void swap(final int selectedSlot) {
        if (selectedSlot < 0 || selectedSlot > 8) {
            return;
        }
        PacketUtils.setSelectedSlot(selectedSlot);
    }

    public static boolean swapStack(final Predicate<ItemStack> predicate) {
        if (mc.player == null) return false;
        var inventory = mc.player.getInventory();
        for (int i = 0; i < 9; ++i) {
            if (predicate.test(inventory.getItem(i))) {
                PacketUtils.setSelectedSlot(i);
                return true;
            }
        }
        return false;
    }

    public static boolean swapItem(final Predicate<Item> predicate) {
        if (mc.player == null) return false;
        var inventory = mc.player.getInventory();
        for (int i = 0; i < 9; ++i) {
            if (predicate.test(inventory.getItem(i).getItem())) {
                PacketUtils.setSelectedSlot(i);
                return true;
            }
        }
        return false;
    }

    public static boolean swap(Item item) {
        return InventoryUtil.swapItem((Item item2) -> item2 == item);
    }

    public static int findTotemSlot() {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 9; i < 36; i++) {
            if (inv.getItem(i).getItem() == Items.TOTEM_OF_UNDYING) {
                return i;
            }
        }
        return -1;
    }

    public static int findRandomTotemSlot() {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        List<Integer> slots = new ArrayList<>();
        for (int i = 9; i < 36; i++) {
            if (inv.getItem(i).getItem() == Items.TOTEM_OF_UNDYING) {
                slots.add(i);
            }
        }
        if (slots.isEmpty()) return -1;
        return slots.get(new Random().nextInt(slots.size()));
    }

    public static int countItemExceptHotbar(Item item) {
        return countItemExceptHotbar(i -> i == item);
    }

    public static int countItemExceptHotbar(Predicate<Item> predicate) {
        if (mc.player == null) return 0;
        var inv = mc.player.getInventory();
        int count = 0;
        for (int i = 9; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (predicate.test(stack.getItem())) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static boolean isThatSplash(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect, ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof SplashPotionItem)) return false;
        net.minecraft.world.item.alchemy.PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return false;
        for (net.minecraft.world.effect.MobEffectInstance instance : contents.getAllEffects()) {
            if (instance.getEffect().equals(effect)) {
                return true;
            }
        }
        return false;
    }

    public static int findSplash(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (isThatSplash(effect, inv.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    public static int findPot(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
        if (mc.player == null) return -1;
        var inv = mc.player.getInventory();
        for (int i = 9; i < 36; i++) {
            if (isThatSplash(effect, inv.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    /** Finds a splash potion matching the predicate in the hotbar, or -1. */
    public static int findSplashPotionInHotbar(Predicate<Holder<Potion>> predicate) {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() != Items.SPLASH_POTION) continue;
            PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            if (contents == null) continue;
            Optional<Holder<Potion>> potion = contents.potion();
            if (potion.isPresent() && predicate.test(potion.get())) return i;
        }
        return -1;
    }

    /** Finds the first hotbar slot holding a stack matching the predicate, or -1. */
    public static int findItemWithPredicateInHotbar(Predicate<ItemStack> predicate) {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (predicate.test(mc.player.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    /** True if the offhand holds a splash potion matching the predicate. */
    public static boolean hasPotionInOffhand(Predicate<Holder<Potion>> predicate) {
        if (mc.player == null) return false;
        ItemStack stack = mc.player.getOffhandItem();
        if (stack.getItem() != Items.SPLASH_POTION) return false;
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return false;
        Optional<Holder<Potion>> potion = contents.potion();
        return potion.isPresent() && predicate.test(potion.get());
    }

    public static boolean isTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Item item = stack.getItem();
        boolean isSword = stack.is(ItemTags.SWORDS) || item == Items.WOODEN_SWORD || item == Items.STONE_SWORD || item == Items.IRON_SWORD || item == Items.GOLDEN_SWORD || item == Items.DIAMOND_SWORD || item == Items.NETHERITE_SWORD;
        return stack.get(DataComponents.TOOL) != null || isSword || getArmorSlot(stack) != null;
    }

    public static boolean hasInventorySpace() {
        if (mc.player == null) return false;
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getItem(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public static List<Slot> findItemsInContainer(AbstractContainerScreen<?> screen) {
        List<Slot> items = new ArrayList<>();
        for (Slot slot : screen.getMenu().slots) {
            if (!slot.getItem().isEmpty() && slot.container != mc.player.getInventory()) {
                items.add(slot);
            }
        }
        return items;
    }

    public static int getContainerSize(AbstractContainerScreen<?> screen) {
        return screen.getMenu().slots.size() - 36;
    }

    public static int findFirstEmptyContainerSlot(AbstractContainerScreen<?> screen) {
        int containerSize = getContainerSize(screen);
        for (int i = 0; i < containerSize; i++) {
            if (screen.getMenu().slots.get(i).getItem().isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    public static double getItemScore(ItemStack stack) {
        if (stack.isEmpty()) return 0.0;
        double score = 0.0;

        ItemAttributeModifiers mods = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (var entry : mods.modifiers()) {
                if (entry.attribute().is(Attributes.ATTACK_DAMAGE) || entry.attribute().is(Attributes.ARMOR)) {
                    score += entry.modifier().amount();
                } else if (entry.attribute().is(Attributes.ARMOR_TOUGHNESS)) {
                    score += entry.modifier().amount() * 0.5;
                }
            }
        }

        Tool tool = stack.get(DataComponents.TOOL);
        if (tool != null) {
            score += tool.defaultMiningSpeed();
        }

        ItemEnchantments ench = stack.get(DataComponents.ENCHANTMENTS);
        if (ench != null) {
            for (var entry : ench.entrySet()) {
                score += entry.getIntValue() * 0.5;
            }
        }

        return score;
    }

    public static double getArmorScore(ItemStack stack) {
        if (stack.isEmpty()) return 0.0;
        double score = 0.0;

        ItemAttributeModifiers mods = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (var entry : mods.modifiers()) {
                if (entry.attribute().is(Attributes.ARMOR)) {
                    score += entry.modifier().amount();
                } else if (entry.attribute().is(Attributes.ARMOR_TOUGHNESS)) {
                    score += entry.modifier().amount() * 0.5;
                }
            }
        }

        ItemEnchantments ench = stack.get(DataComponents.ENCHANTMENTS);
        if (ench != null) {
            for (var entry : ench.entrySet()) {
                score += entry.getIntValue();
            }
        }

        return score;
    }

    public static EquipmentSlot getArmorSlot(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null) return null;
        EquipmentSlot slot = equippable.slot();
        return slot.isArmor() ? slot : null;
    }

    public static boolean isJunk(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Item item = stack.getItem();
        return item == Items.DIRT
                || item == Items.GRAVEL
                || item == Items.SAND
                || item == Items.COBBLESTONE
                || item == Items.NETHERRACK
                || item == Items.ROTTEN_FLESH
                || item == Items.POISONOUS_POTATO
                || item == Items.BONE
                || item == Items.STICK
                || item == Items.SPIDER_EYE
                || item == Items.STRING
                || item == Items.WHEAT_SEEDS;
    }

    public static boolean isItemUseful(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Item item = stack.getItem();

        if (isJunk(stack)) return false;

        if (item instanceof BlockItem
                || item instanceof PotionItem
                || item instanceof SplashPotionItem
                || item instanceof LingeringPotionItem
                || item == Items.GOLDEN_APPLE
                || item == Items.ENCHANTED_GOLDEN_APPLE
                || item == Items.ENDER_PEARL
                || item == Items.ENDER_EYE
                || item == Items.TOTEM_OF_UNDYING
                || item == Items.WATER_BUCKET
                || item == Items.TRIDENT
                || item == Items.MACE
                || item == Items.BOW
                || item == Items.CROSSBOW
                || item == Items.ARROW
                || item == Items.ELYTRA
                || item == Items.SHIELD
                || item == Items.IRON_INGOT
                || item == Items.DIAMOND
                || item == Items.EMERALD
                || item == Items.GOLD_INGOT
                || item == Items.NETHERITE_INGOT
                || item == Items.EXPERIENCE_BOTTLE) {
            return true;
        }

        return getItemScore(stack) > 0 || getArmorSlot(stack) != null;
    }
}
