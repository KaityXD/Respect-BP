package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.crystalaura.*;
import kat.respect.b2.module.modules.render.FreeCam;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.rotation.RotationControlClaim;
import kat.respect.b2.rotation.RotationManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import java.util.Optional;

public final class CrystalAura extends Module {

    private final ModeSetting mode = new ModeSetting("Mode",
            "Auto - Automatically finds targets and places/breaks crystals\nManual - Hold right-click on obsidian with crystal to place and break crystals",
            "Auto", "Auto", "Manual");

    public final BooleanSetting killauraSync = new BooleanSetting("KillAura Sync",
            "Coordinate target selection and attacks with KillAura", true);
    public final BooleanSetting knockbackNetherite = new BooleanSetting("KB Netherite",
            "Attack full netherite targets with knockback sword before placing obsidian", true);
    public final BooleanSetting meleeAttack = new BooleanSetting("Melee Attack",
            "Attack target with weapon when in reach between crystal actions", true);

    private final CrystalAuraPlacementSubModule autoSubModule = new CrystalAuraPlacementSubModule(this);
    private final CrystalAuraTargetSubModule manualSubModule = new CrystalAuraTargetSubModule(this);
    private final RotationControlClaim rotationClaim = RotationManager.INSTANCE.rotationControlClaim;

    public CrystalAura() {
        super("CrystalAura", "Automatically places crystals on obsidian and breaks them for you.", Category.COMBAT);

        // Visibility bindings based on Mode
        autoSubModule.targetMode.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.targetPlayers.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.targetMobs.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.targetPassives.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.range.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.maxAngle.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.aimSpeed.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.minEfficiency.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.activationDelay.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.antiSuicide.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.maxSelfDamage.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.autoObsidian.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.optimizationMode.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.rapidMinEfficiency.setVisibility(() -> mode.isMode("Auto") && autoSubModule.optimizationMode.isMode("Rapid fire"));
        autoSubModule.predictAttackVelocity.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.centerScreen.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.showTarget.setVisibility(() -> mode.isMode("Auto"));
        autoSubModule.targetColor.setVisibility(() -> mode.isMode("Auto") && autoSubModule.showTarget.getValue());
        autoSubModule.attackColorSetting.setVisibility(() -> mode.isMode("Auto") && autoSubModule.showTarget.getValue());
        killauraSync.setVisibility(() -> mode.isMode("Auto"));
        knockbackNetherite.setVisibility(() -> mode.isMode("Auto"));
        meleeAttack.setVisibility(() -> mode.isMode("Auto"));

        manualSubModule.aimSpeed.setVisibility(() -> mode.isMode("Manual"));
        manualSubModule.antiSuicide.setVisibility(() -> mode.isMode("Manual"));
        manualSubModule.maxSelfDamage.setVisibility(() -> mode.isMode("Manual"));
        manualSubModule.delay.setVisibility(() -> mode.isMode("Manual"));
        manualSubModule.optimizationMode.setVisibility(() -> mode.isMode("Manual"));
        manualSubModule.placeObsidian.setVisibility(() -> mode.isMode("Manual"));
        manualSubModule.showTargetBlock.setVisibility(() -> mode.isMode("Manual"));

        addSettings(
                mode,
                // Auto mode settings
                autoSubModule.targetMode, autoSubModule.targetPlayers, autoSubModule.targetMobs, autoSubModule.targetPassives,
                autoSubModule.range, autoSubModule.maxAngle, autoSubModule.aimSpeed, autoSubModule.minEfficiency,
                autoSubModule.activationDelay, autoSubModule.antiSuicide, autoSubModule.maxSelfDamage, autoSubModule.autoObsidian,
                autoSubModule.optimizationMode, autoSubModule.rapidMinEfficiency, autoSubModule.predictAttackVelocity,
                autoSubModule.centerScreen, autoSubModule.showTarget, autoSubModule.targetColor, autoSubModule.attackColorSetting,
                killauraSync, knockbackNetherite, meleeAttack,
                // Manual mode settings
                manualSubModule.aimSpeed, manualSubModule.antiSuicide, manualSubModule.maxSelfDamage,
                manualSubModule.delay, manualSubModule.optimizationMode, manualSubModule.placeObsidian, manualSubModule.showTargetBlock
        );

        this.rotationClaim.setPriority(this, 6);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        this.rotationClaim.setPriority(this, 6);
        if (mode.isMode("Auto")) {
            autoSubModule.onEnable();
        } else {
            manualSubModule.onEnable();
        }
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        autoSubModule.onDisable();
        manualSubModule.onDisable();
        this.rotationClaim.release(this);
        RotationHandler.clearSilent();
    }

    public boolean isAutoMode() {
        return mode.isMode("Auto");
    }

    public boolean shouldPause() {
        FreeCam freecam = ModuleManager.INSTANCE.getModule(FreeCam.class);
        return (freecam != null && freecam.isEnabled())
                || (this.rotationClaim.isBlockedFor(this) && !this.rotationClaim.acquire(this, true));
    }

    public boolean isObsidian(ItemStack itemStack) {
        return !itemStack.isEmpty() && itemStack.is(Items.OBSIDIAN);
    }

    public boolean isEndCrystal(ItemStack itemStack) {
        return !itemStack.isEmpty() && itemStack.is(Items.END_CRYSTAL);
    }

    public boolean isCrystalBaseBlock(BlockState blockState) {
        if (blockState == null) return false;
        return blockState.is(Blocks.OBSIDIAN) || blockState.is(Blocks.BEDROCK) || blockState.is(Blocks.CRYING_OBSIDIAN);
    }

    public int findObsidianSlot(LivingEntity player) {
        if (player == null) return -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = ((net.minecraft.world.entity.player.Player) player).getInventory().getItem(slot);
            if (this.isObsidian(stack)) {
                return slot;
            }
        }
        return -1;
    }

    public int findCrystalSlot(LivingEntity player) {
        if (player == null) return -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = ((net.minecraft.world.entity.player.Player) player).getInventory().getItem(slot);
            if (this.isEndCrystal(stack)) {
                return slot;
            }
        }
        return -1;
    }

    public int countCrystalsInHotbar(LivingEntity player) {
        if (player == null) return 0;
        int count = 0;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = ((net.minecraft.world.entity.player.Player) player).getInventory().getItem(slot);
            if (this.isEndCrystal(stack)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static float reduceDamageByArmor(float damage, float armor, float armorToughness) {
        float toughnessScale = 2.0f + armorToughness / 4.0f;
        float effectiveArmor = Mth.clamp(armor - damage / toughnessScale, armor * 0.2f, 20.0f);
        return damage * (1.0f - effectiveArmor / 25.0f);
    }

    public static float reduceDamageByBlastProtection(float damage, float protectionLevel) {
        float clampedProtection = Mth.clamp(protectionLevel, 0.0f, 20.0f);
        return damage * (1.0f - clampedProtection / 25.0f);
    }

    public static float getBlastProtectionLevel(LivingEntity entity) {
        int protectionLevel = 0;
        EquipmentSlot[] armorSlots = new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (EquipmentSlot slot : armorSlots) {
            ItemStack armor = entity.getItemBySlot(slot);
            if (armor.isEmpty()) continue;
            ItemEnchantments ench = armor.get(DataComponents.ENCHANTMENTS);
            if (ench == null) continue;
            for (var entry : ench.entrySet()) {
                if (entry.getKey().is(Enchantments.PROTECTION)) {
                    protectionLevel += entry.getIntValue();
                } else if (entry.getKey().is(Enchantments.BLAST_PROTECTION)) {
                    protectionLevel += 2 * entry.getIntValue();
                }
            }
        }
        return protectionLevel;
    }

    protected float applyArmorReduction(LivingEntity player, float damage) {
        float armor = (float) player.getAttributeValue(Attributes.ARMOR);
        float toughness = (float) player.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        return reduceDamageByArmor(damage, armor, toughness);
    }

    protected float applyPotionAndEnchantmentReductions(LivingEntity player, float damage) {
        MobEffectInstance resistance = player.getEffect(MobEffects.RESISTANCE);
        if (resistance != null) {
            int resistanceReduction = (resistance.getAmplifier() + 1) * 5;
            int remainingPercent = 25 - resistanceReduction;
            damage = Math.max(damage * (float) remainingPercent / 25.0f, 0.0f);
        }
        if (damage <= 0.0f) {
            return 0.0f;
        }
        float blastProtection = getBlastProtectionLevel(player);
        if (blastProtection > 0.0f) {
            damage = reduceDamageByBlastProtection(damage, blastProtection);
        }
        return damage;
    }

    public float applyDamageReductions(LivingEntity player, float damage) {
        damage = this.applyArmorReduction(player, damage);
        damage = this.applyPotionAndEnchantmentReductions(player, damage);
        return Math.max(damage, 0.0f);
    }

    public float calculateRawExplosionDamage(float explosionDiameter, double normalizedDistance, float blockDensity) {
        double impact = (1.0 - normalizedDistance) * (double) blockDensity;
        double damageScale = 8.0;
        return (float) ((impact * impact + impact) / 2.0 * damageScale * (double) explosionDiameter + 1.0);
    }

    public static float calculateBlockDensity(Vec3 explosionPosition, Entity entity, Level level) {
        AABB bounds = entity.getBoundingBox();
        double minimumX = bounds.minX;
        double minimumY = bounds.minY;
        double minimumZ = bounds.minZ;
        double maximumX = bounds.maxX;
        double maximumY = bounds.maxY;
        double maximumZ = bounds.maxZ;
        double xStep = 1.0 / ((maximumX - minimumX) * 2.0 + 1.0);
        double yStep = 1.0 / ((maximumY - minimumY) * 2.0 + 1.0);
        double zStep = 1.0 / ((maximumZ - minimumZ) * 2.0 + 1.0);
        double xOffset = (1.0 - Math.floor(1.0 / xStep) * xStep) / 2.0;
        double zOffset = (1.0 - Math.floor(1.0 / zStep) * zStep) / 2.0;
        if (!(xStep < 0.0 || yStep < 0.0 || zStep < 0.0)) {
            int unobstructedSamples = 0;
            int totalSamples = 0;
            for (double xFraction = 0.0; xFraction <= 1.0; xFraction += xStep) {
                for (double yFraction = 0.0; yFraction <= 1.0; yFraction += yStep) {
                    for (double zFraction = 0.0; zFraction <= 1.0; zFraction += zStep) {
                        double sampleX = minimumX + xFraction * (maximumX - minimumX);
                        double sampleY = minimumY + yFraction * (maximumY - minimumY);
                        double sampleZ = minimumZ + zFraction * (maximumZ - minimumZ);
                        Vec3 samplePoint = new Vec3(sampleX + xOffset, sampleY, sampleZ + zOffset);
                        BlockHitResult hit = level.clip(new ClipContext(samplePoint, explosionPosition,
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
                        if (hit.getType() == HitResult.Type.MISS) {
                            ++unobstructedSamples;
                        }
                        ++totalSamples;
                    }
                }
            }
            return totalSamples == 0 ? 0.0f : (float) unobstructedSamples / (float) totalSamples;
        }
        return 0.0f;
    }

    public float calculateExplosionDamage(LivingEntity player, ExplosionType explosionType, Vec3 explosionPosition, Level level) {
        float explosionDiameter = explosionType.getExplosionPower() * 2.0f;
        double explosionX = explosionPosition.x;
        double explosionY = explosionPosition.y;
        double explosionZ = explosionPosition.z;
        int minimumX = Mth.floor(explosionX - (double) explosionDiameter - 1.0);
        int maximumX = Mth.floor(explosionX + (double) explosionDiameter + 1.0);
        int minimumY = Mth.floor(explosionY - (double) explosionDiameter - 1.0);
        int maximumY = Mth.floor(explosionY + (double) explosionDiameter + 1.0);
        int minimumZ = Mth.floor(explosionZ - (double) explosionDiameter - 1.0);
        int maximumZ = Mth.floor(explosionZ + (double) explosionDiameter + 1.0);
        boolean insideExplosionBounds = player.getX() >= minimumX && player.getX() <= maximumX
                && player.getY() >= minimumY && player.getY() <= maximumY
                && player.getZ() >= minimumZ && player.getZ() <= maximumZ;
        if (insideExplosionBounds) {
            double normalizedDistance = Math.sqrt(player.distanceToSqr(explosionPosition)) / (double) explosionDiameter;
            if (normalizedDistance <= 1.0) {
                float blockDensity = calculateBlockDensity(explosionPosition, player, level);
                float rawDamage = this.calculateRawExplosionDamage(explosionDiameter, normalizedDistance, blockDensity);
                return this.applyDamageReductions(player, rawDamage);
            }
        }
        return -1.0f;
    }

    public boolean isSelfDamageSafe(Vec3 explosionPosition, ExplosionType explosionType, LivingEntity player, Level level, boolean preventSuicide, double maximumDamage) {
        float explosionDamage = this.calculateExplosionDamage(player, explosionType, explosionPosition, level);
        if (explosionDamage <= 0.0f) {
            return true;
        }
        float effectiveHealth = player.getHealth() + player.getAbsorptionAmount();
        if (preventSuicide && effectiveHealth <= explosionDamage) {
            return false;
        }
        return (double) explosionDamage <= maximumDamage;
    }

    public Vec3 getInteractionPoint(DirectionalPosition directionalPosition) {
        return switch (directionalPosition.getFacingIndex()) {
            case 1 -> // UP
                    new Vec3((double) directionalPosition.getX() + 0.5, directionalPosition.getY() + 1.0, (double) directionalPosition.getZ() + 0.5);
            case 0 -> // DOWN
                    new Vec3((double) directionalPosition.getX() + 0.5, directionalPosition.getY(), (double) directionalPosition.getZ() + 0.5);
            case 2 -> // NORTH
                    new Vec3((double) directionalPosition.getX() + 0.5, (double) directionalPosition.getY() + 0.75, directionalPosition.getZ());
            case 3 -> // SOUTH
                    new Vec3((double) directionalPosition.getX() + 0.5, (double) directionalPosition.getY() + 0.75, (double) directionalPosition.getZ() + 1.0);
            case 4 -> // WEST
                    new Vec3(directionalPosition.getX(), (double) directionalPosition.getY() + 0.75, (double) directionalPosition.getZ() + 0.5);
            case 5 -> // EAST
                    new Vec3(directionalPosition.getX() + 1.0, (double) directionalPosition.getY() + 0.75, (double) directionalPosition.getZ() + 0.5);
            default ->
                    new Vec3((double) directionalPosition.getX() + 0.5, directionalPosition.getY() + 1.0, (double) directionalPosition.getZ() + 0.5);
        };
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!isEnabled()) return;
        if (event.isPre()) {
            if (mode.isMode("Auto")) {
                autoSubModule.onTick(event);
            } else {
                manualSubModule.onTick(event);
            }
        } else if (event.isPost()) {
            if (mode.isMode("Auto")) {
                autoSubModule.onPostTick(event);
            } else {
                manualSubModule.onPostTick(event);
            }
        }
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (!isEnabled()) return;
        if (mode.isMode("Auto")) {
            autoSubModule.onMotion(event);
        } else {
            manualSubModule.onMotion(event);
        }
    }

    @EventHandler
    public void onPacketSend(PacketEvent event) {
        if (!isEnabled()) return;
        if (mode.isMode("Auto")) {
            autoSubModule.onPacketSend(event);
        } else {
            manualSubModule.onPacketSend(event);
        }
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (!isEnabled()) return;
        if (mode.isMode("Auto")) {
            autoSubModule.onRender3D(event);
        } else {
            manualSubModule.onRender3D(event);
        }
    }

    public boolean isActivelyWorking() {
        if (!isEnabled()) return false;
        return isAutoMode() ? autoSubModule.isActivelyWorking() : manualSubModule.isActivelyWorking();
    }

    public LivingEntity getCurrentTarget() {
        return isAutoMode() ? autoSubModule.getTarget() : null;
    }

    public BlockPos getActiveObsidianPos() {
        return isAutoMode() ? autoSubModule.getTargetObsidianPos() : manualSubModule.getTargetObsidian();
    }

    public static boolean isFullNetherite(LivingEntity entity) {
        if (entity == null) return false;
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (EquipmentSlot slot : slots) {
            ItemStack stack = entity.getItemBySlot(slot);
            if (stack.isEmpty()) return false;
            if (!stack.is(Items.NETHERITE_HELMET) && !stack.is(Items.NETHERITE_CHESTPLATE)
                    && !stack.is(Items.NETHERITE_LEGGINGS) && !stack.is(Items.NETHERITE_BOOTS)) {
                return false;
            }
        }
        return true;
    }

    public static int findKnockbackSwordSlot(LivingEntity player) {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        if (player == null || client.level == null) return -1;
        var reg = client.level.registryAccess().get(Enchantments.KNOCKBACK);
        if (reg.isEmpty()) return -1;
        var holder = reg.get();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = ((net.minecraft.world.entity.player.Player) player).getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(net.minecraft.tags.ItemTags.SWORDS)) {
                if (EnchantmentHelper.getItemEnchantmentLevel(holder, stack) > 0) {
                    return slot;
                }
            }
        }
        return -1;
    }

    public static int findWeaponSlot(LivingEntity player) {
        if (player == null) return -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = ((net.minecraft.world.entity.player.Player) player).getInventory().getItem(slot);
            if (!stack.isEmpty() && (stack.is(net.minecraft.tags.ItemTags.SWORDS) || stack.is(net.minecraft.tags.ItemTags.AXES) || stack.is(Items.MACE))) {
                return slot;
            }
        }
        return -1;
    }
}
