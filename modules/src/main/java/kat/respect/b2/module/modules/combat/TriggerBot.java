package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.AttackEvent;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.TargetSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWMouseButtonCallback;

/**
 * TriggerBot — port of Starware's TriggerBot.
 *
 * Attacks entities under the crosshair with humanized behavior: randomized
 * click speed (CPS), instant attack on target acquisition,
 * tiered attack-cooldown handling, vanilla critical conditions, and a
 * "Legit Click" mode that clicks through Minecraft's real MouseHandler via
 * GLFW so the input is indistinguishable from a physical click.
 */
public class TriggerBot extends Module {

    private final RangeSetting cps = new RangeSetting("CPS", 1.0, 20.0, 8.0, 12.0, 0.5);
    private final RangeSetting reactionDelay = new RangeSetting("Reaction Delay", 0.0, 500.0, 0.0, 0.0, 10.0);
    private final NumberSetting cooldown = new NumberSetting("Cooldown", "Attack cooldown threshold", 1.0, 0.0, 2.0, 0.01);
    private final BooleanSetting prioritizeCrit = new BooleanSetting("Prioritize Criticals", "Only attack when falling if in the air", false);
    private final BooleanSetting critOnly = new BooleanSetting("Crit Only", "Only ever attack when the hit would be a vanilla critical", false);
    private final BooleanSetting legitClick = new BooleanSetting("Legit Click", "Simulate real mouse clicks through GLFW instead of direct attacks", true);
    private final RangeSetting holdTime = new RangeSetting("Hold Time", 5.0, 150.0, 25.0, 55.0, 5.0);
    private final BooleanSetting weaponOnly = new BooleanSetting("Weapon Only", "Only attack when holding a sword or axe", false);
    private final BooleanSetting blockCheck = new BooleanSetting("Block Check", "Pause while breaking blocks", false);
    private final BooleanSetting targetsMobs = new BooleanSetting("Mobs", "Attack mobs in addition to players", false);
    private final BooleanSetting sameTarget = new BooleanSetting("Same Target", "Only attack the shared target locked by other combat modules", false);

    private static final Minecraft mc = Minecraft.getInstance();

    private long nextClickTime = 0L;
    private long targetTime = 0L;
    private boolean wasTargetingLastFrame = false;
    private long lastAttackTime = 0L;
    private long currentReactionDelay = 0L;

    // Legit click state
    private boolean pendingRelease = false;
    private long releaseAt = 0L;

    public TriggerBot() {
        super("TriggerBot", "Anti-cheat compliant crosshair trigger macro simulating humanized reaction intervals, raycast line-of-sight validation, and attack cooldowns to bypass GrimAC raytracing and Vulcan heuristics", Category.COMBAT);
        critOnly.setVisibility(prioritizeCrit::getValue);
        holdTime.setVisibility(legitClick::getValue);
        addSettings(cps, reactionDelay, cooldown, prioritizeCrit, critOnly, legitClick, holdTime, weaponOnly, blockCheck, targetsMobs, sameTarget);
    }

    @Override
    protected void onDisable() {
        if (pendingRelease) {
            releaseLeftClick();
            pendingRelease = false;
        }
        wasTargetingLastFrame = false;
    }

    @EventHandler
    public void onAttack(AttackEvent event) {
        if (event.getTarget() != null) {
            lastAttackTime = System.currentTimeMillis();
        }
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (!isEnabled() || event.getState() != MotionEvent.State.PRE) return;

        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null) {
            cancelPendingRelease();
            return;
        }

        // Finish a legit click that's currently held down
        if (pendingRelease && System.currentTimeMillis() >= releaseAt) {
            releaseLeftClick();
            pendingRelease = false;
        }

        if (blockCheck.getValue() && mc.gameMode != null && mc.gameMode.isDestroying()) {
            return;
        }

        if (weaponOnly.getValue()) {
            boolean isWeapon = player.getMainHandItem().is(ItemTags.SWORDS) || player.getMainHandItem().is(ItemTags.AXES);
            if (!isWeapon) {
                return;
            }
        }

        HitResult hit = mc.hitResult;
        if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof LivingEntity target && isValidTarget(player, target)) {
            if (AntiBot.isBot(target)) {
                return;
            }
            if (sameTarget.getValue()) {
                Entity synced = TargetSync.get();
                if (synced != null) {
                    if (synced != target) {
                        return;
                    }
                } else {
                    TargetSync.set(target);
                }
            }
            if (!wasTargetingLastFrame) {
                targetTime = System.currentTimeMillis();
                currentReactionDelay = (long) (reactionDelay.getMinValue() + Math.random() * (reactionDelay.getMaxValue() - reactionDelay.getMinValue()));
                wasTargetingLastFrame = true;
            }

            long now = System.currentTimeMillis();
            if (now - targetTime >= currentReactionDelay && now >= nextClickTime && !pendingRelease) {
                double threshold = cooldown.getValue();
                boolean canAttack = false;
                if (threshold <= 0.0) {
                    canAttack = true;
                } else {
                    float scale = player.getAttackStrengthScale(0.0F);
                    if (threshold <= 1.0) {
                        canAttack = scale >= threshold;
                    } else {
                        if (scale >= 1.0F) {
                            double delayMs = player.getCurrentItemAttackStrengthDelay() * 50.0;
                            canAttack = (System.currentTimeMillis() - lastAttackTime) >= (delayMs * threshold);
                        }
                    }
                }

                    if (prioritizeCrit.getValue()) {
                        if (critOnly.getValue()) {
                            // Crit Only: never attack unless this hit is a real vanilla crit
                            canAttack = canCrit(player);
                        } else if (!player.onGround()) {
                            boolean isFalling = player.getDeltaMovement().y < 0 && player.fallDistance > 0 && !player.onClimbable() && !player.isInWater() && !player.isInLava();
                            if (!isFalling) {
                                canAttack = false;
                            }
                        }
                    }

                    if (canAttack) {
                        if (legitClick.getValue()) {
                            pressLeftClick();
                            pendingRelease = true;
                            releaseAt = now + randomRange(holdTime);
                        } else {
                            if (mc.gameMode != null) {
                                mc.gameMode.attack(mc.player, target);
                            }
                            mc.player.swing(InteractionHand.MAIN_HAND);
                        }
                        lastAttackTime = now;
                        if (sameTarget.getValue()) {
                            TargetSync.set(target);
                        }
                        double randomCps = cps.getMinValue() + Math.random() * (cps.getMaxValue() - cps.getMinValue());
                        long delay = (long) (1000.0 / randomCps);
                        nextClickTime = now + delay;
                    }
                }
        } else {
            wasTargetingLastFrame = false;
        }
    }

    /**
     * Vanilla critical-hit conditions (mirrors Player.attack): fully charged,
     * falling, airborne, not climbing/in liquid/blind/slow-falling/riding.
     */
    private boolean canCrit(LocalPlayer player) {
        return player.getAttackStrengthScale(0.0F) > 0.9F
                && player.fallDistance > 0.0F
                && !player.onGround()
                && !player.onClimbable()
                && !player.isInWater()
                && !player.isInLava()
                && !player.hasEffect(MobEffects.BLINDNESS)
                && !player.hasEffect(MobEffects.SLOW_FALLING)
                && !player.isPassenger();
    }

    // ==================== Legit GLFW clicks ====================

    private void pressLeftClick() {
        invokeMouseCallback(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_PRESS);
    }

    private void releaseLeftClick() {
        invokeMouseCallback(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_RELEASE);
    }

    private void cancelPendingRelease() {
        if (pendingRelease) {
            releaseLeftClick();
            pendingRelease = false;
        }
    }

    private void invokeMouseCallback(int button, int action) {
        long window = mc.getWindow().handle();
        if (window == 0L) return;
        // Goes through Minecraft's real MouseHandler — identical to a physical click
        GLFWMouseButtonCallback callback = GLFW.glfwSetMouseButtonCallback(window, null);
        GLFW.glfwSetMouseButtonCallback(window, callback);
        if (callback != null) {
            callback.invoke(window, button, action, 0);
        }
    }

    private long randomRange(RangeSetting setting) {
        return (long) (setting.getMinValue() + Math.random() * (setting.getMaxValue() - setting.getMinValue()));
    }

    private boolean isValidTarget(LocalPlayer player, LivingEntity entity) {
        if (entity.isRemoved() || entity.deathTime > 5 || entity == player || entity == mc.getCameraEntity()) return false;
        if (!(entity instanceof Player) && !targetsMobs.getValue()) return false;
        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }
}