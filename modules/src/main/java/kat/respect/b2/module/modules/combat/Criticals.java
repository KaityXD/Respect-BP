package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Criticals — port of LiquidBounce's ModuleCriticals (Jump + Packet modes).
 *
 * JUMP: while on the ground with a full attack strength and an enemy in range, jumps so
 * the next attack lands mid-fall. Sprinting is dropped while prepping the crit (sprinting
 * kills crits). PACKET: right before every attack sends a rotation packet claiming
 * onGround=false, so the server credits the fall-damage crit without any jump.
 */
public final class Criticals extends Module {

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.JUMP);
    private final BooleanSetting onlyWithEnemy = new BooleanSetting("Only With Enemy", true);
    private final NumberSetting enemyRange = new NumberSetting("Enemy Range", 4.0, 0.0, 10.0, 0.5);

    public enum Mode {
        OFF, JUMP, PACKET
    }

    private static final Minecraft mc = Minecraft.getInstance();

    public Criticals() {
        super("Criticals", "Forces critical strike damage on every hit by spoofing airborne on-ground state packets or timing jump trajectories to deceive anti-cheat fall checks", Category.COMBAT);
        enemyRange.setVisibility(() -> onlyWithEnemy.getValue());
        addSettings(mode, onlyWithEnemy, enemyRange);
    }

    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mode.getValue() != Mode.JUMP) return;

        if (!mc.player.onGround()) return;
        if (mc.player.getAttackStrengthScale(0.5f) < 0.9f) return;
        if (onlyWithEnemy.getValue() && !isEnemyInRange()) return;
        if (!canCrit()) return;

        // Sprinting prevents critical hits — drop it while prepping.
        mc.player.setSprinting(false);
        mc.player.jumpFromGround();
    }

    @EventHandler
    public void onClickAttack(ClickAttackEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mode.getValue() != Mode.PACKET) return;
        if (!canCrit()) return;

        // Claim airborne right before the attack: the server credits the crit without a jump.
        PacketUtils.send(new ServerboundMovePlayerPacket.Rot(
                mc.player.getYRot(), mc.player.getXRot(), false, mc.player.horizontalCollision
        ));
    }

    private boolean isEnemyInRange() {
        if (mc.hitResult instanceof EntityHitResult ehr && isEnemy(ehr.getEntity())) {
            return mc.player.distanceToSqr(ehr.getEntity()) <= enemyRange.getValue() * enemyRange.getValue();
        }
        return false;
    }

    private boolean isEnemy(Entity entity) {
        return entity instanceof LivingEntity living && living != mc.player && living.isAlive()
                && !AntiBot.isBot(living);
    }

    /** Nothing blocking the crit: no liquids, climbing, effects, flying, hands busy. */
    private boolean canCrit() {
        if (mc.player == null) return false;
        if (mc.player.isInLiquid() || mc.player.isPassenger()) return false;
        if (mc.player.onClimbable() || mc.player.isNoGravity()) return false;
        if (mc.player.getAbilities().flying) return false;
        if (mc.player.isHandsBusy()) return false;
        if (mc.player.hasEffect(MobEffects.LEVITATION)
                || mc.player.hasEffect(MobEffects.BLINDNESS)
                || mc.player.hasEffect(MobEffects.SLOW_FALLING)) return false;
        if (mc.level != null && mc.level.getBlockState(mc.player.blockPosition().above()).getBlock() instanceof WebBlock) {
            return false;
        }
        return true;
    }
}
