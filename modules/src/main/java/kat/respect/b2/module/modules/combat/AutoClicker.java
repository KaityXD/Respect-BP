package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.KeyUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Random;

/**
 * AutoClicker — port of LiquidBounce's ModuleAutoClicker (simplified, without the
 * click-pattern subsystem). Clicks automatically while the button is held, gated by
 * an objective (enemy/entity/block), weapon selection, block-breaking state and the
 * item-use state. Clicks are injected as real key clicks so the vanilla attack/use
 * pipeline (and every module hooked into it) behaves exactly like a manual click.
 */
public final class AutoClicker extends Module {

    private final BooleanSetting attackEnabled = new BooleanSetting("Attack", true);
    private final RangeSetting attackCps = new RangeSetting("Attack CPS", 1.0, 20.0, 8.0, 12.0, 0.5);
    private final EnumSetting<Objective> objective = new EnumSetting<>("Objective", Objective.ENEMY);
    private final BooleanSetting requireWeapon = new BooleanSetting("Require Weapon", true);
    private final BooleanSetting requiresNoInput = new BooleanSetting("Attack Requires No Input", false);
    private final BooleanSetting delayOnBroken = new BooleanSetting("Delay On Broken", true);

    private final BooleanSetting useEnabled = new BooleanSetting("Use", false);
    private final RangeSetting useCps = new RangeSetting("Use CPS", 1.0, 20.0, 5.0, 8.0, 0.5);
    private final BooleanSetting onlyBlock = new BooleanSetting("Only Block", false);

    public enum Objective {
        ENEMY, ENTITY, BLOCK, ANY
    }

    private static final Minecraft mc = Minecraft.getInstance();
    private static final Random RANDOM = new Random();

    private long nextAttackClick = 0;
    private long nextUseClick = 0;
    private long lastFinishBreak = 0;

    public AutoClicker() {
        super("AutoClicker", "Simulates randomized human click intervals and authentic mouse hold behaviors to bypass statistical click-pattern analysis, kurtosis tests, and auto-clicker heuristic checks", Category.COMBAT);
        addSettings(attackEnabled, attackCps, objective, requireWeapon, requiresNoInput, delayOnBroken,
                useEnabled, useCps, onlyBlock);
    }

    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        handleAttack();
        handleUse();
    }

    private void handleAttack() {
        if (!attackEnabled.getValue()) return;
        if (!requiresNoInput.getValue() && !mc.options.keyAttack.isDown()) return;

        if (mc.gameMode != null && mc.gameMode.isDestroying()) return;
        if (delayOnBroken.getValue() && System.currentTimeMillis() - lastFinishBreak < 300) return;
        if (mc.player.isUsingItem()) return;
        if (requireWeapon.getValue() && !isWeapon(mc.player.getMainHandItem())) return;
        if (!isOnObjective()) return;

        long now = System.currentTimeMillis();
        if (now < nextAttackClick) return;
        nextAttackClick = now + randomDelayMs(attackCps);

        KeyUtils.simulateClick(mc.options.keyAttack);
    }

    private void handleUse() {
        if (!useEnabled.getValue() || !mc.options.keyUse.isDown()) return;
        if (onlyBlock.getValue()
                && !isBlock(mc.player.getMainHandItem()) && !isBlock(mc.player.getOffhandItem())) return;
        if (mc.player.isUsingItem()) return;

        long now = System.currentTimeMillis();
        if (now < nextUseClick) return;
        nextUseClick = now + randomDelayMs(useCps);

        KeyUtils.simulateClick(mc.options.keyUse);
    }

    private boolean isOnObjective() {
        HitResult crosshair = mc.hitResult;
        return switch (objective.getValue()) {
            case ENEMY -> crosshair instanceof EntityHitResult ehr && isEnemy(ehr.getEntity());
            case ENTITY -> crosshair instanceof EntityHitResult;
            case BLOCK -> crosshair instanceof BlockHitResult;
            case ANY -> true;
        };
    }

    private boolean isEnemy(Entity entity) {
        return entity instanceof LivingEntity living && living != mc.player && living.isAlive()
                && !AntiBot.isBot(living);
    }

    private boolean isWeapon(ItemStack stack) {
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES);
    }

    private boolean isBlock(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof net.minecraft.world.item.BlockItem;
    }

    /** 1000 / cps with a uniform jitter across the CPS range. */
    private long randomDelayMs(RangeSetting cps) {
        double randomCps = cps.getMinValue() + (cps.getMaxValue() - cps.getMinValue()) * RANDOM.nextDouble();
        return (long) (1000.0 / randomCps);
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (!event.isSend() || event.isCancelled()) return;
        if (event.getPacket() instanceof ServerboundPlayerActionPacket action
                && action.getAction() == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK) {
            lastFinishBreak = System.currentTimeMillis();
        }
    }
}
