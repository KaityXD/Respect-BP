package kat.respect.b2.module.modules.combat;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.combat.silentaura.SilentAuraAimJitter;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.util.RaytraceUtil;
import kat.respect.b2.util.Rotation;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.TargetSync;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

public final class SilentAura extends Module {

    public static LivingEntity target = null;

    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "How fast aiming will be done silently", 7.0, 1.0, 10.0, 0.1);
    private final NumberSetting range = new NumberSetting("Range", "Base attack range", 3.0, 2.0, 6.0, 0.1);
    private final NumberSetting extraSwingDistance = new NumberSetting("Extra Distance", "Extra distance past range at which aura begins to engage", 1.0, 0.0, 3.0, 0.1);
    private final NumberSetting maxAngle = new NumberSetting("Max Angle", "FOV angle for acquiring targets", 120.0, 10.0, 360.0, 5.0);

    private final ModeSetting timingMode = new ModeSetting("Timing Mode", "Attack rate timing mode", "Cooldown", "Cooldown", "CPS");
    private final NumberSetting minCps = new NumberSetting("Min CPS", "Minimum clicks per second in CPS mode", 8.0, 1.0, 20.0, 0.5);
    private final NumberSetting maxCps = new NumberSetting("Max CPS", "Maximum clicks per second in CPS mode", 12.0, 1.0, 20.0, 0.5);

    private final ModeSetting targetMode = new ModeSetting("Target Mode", "How Aura prioritizes targets", "Distance", "Distance", "Yaw", "Armor", "Health");
    private final ModeSetting targetArea = new ModeSetting("Target Area", "Where Aura aims: Center or Closest hitbox point", "Center", "Center", "Closest");

    private final BooleanSetting targetPlayers = new BooleanSetting("Players", "Target other players", true);
    private final BooleanSetting targetMobs = new BooleanSetting("Mobs", "Target hostile mobs", false);
    private final BooleanSetting targetPassives = new BooleanSetting("Passives", "Target passive animals", false);

    private final BooleanSetting requireMouseDown = new BooleanSetting("Require Mouse Down", "Only attack while holding left click", false);
    private final BooleanSetting switchTargets = new BooleanSetting("Switch", "Switch targets on hit cooldown", false);
    private final BooleanSetting limitToItems = new BooleanSetting("Limit to Items", "Only function while holding weapon (sword/axe/mace)", false);
    private final BooleanSetting breakBlocks = new BooleanSetting("Break Blocks", "Prevents aiming while attempting to break blocks", false);
    private final BooleanSetting disableOnDeath = new BooleanSetting("Disable on Death", "Automatically disables module on death", false);

    private final BooleanSetting showTarget = new BooleanSetting("Show Target", "Render ESP highlight on current target", true);
    private final ModeSetting renderType = new ModeSetting("Render Type", "ESP visual style", "Box", "Box", "Ring");
    private final ColorSetting targetColor = new ColorSetting("Target Color", "Target marker color", 0x44FFC870);
    private final ColorSetting attackColor = new ColorSetting("Attack Color", "Color when locked on and ready to attack", 0x66FF2020);

    private final Random random = new Random();
    private final SilentAuraAimJitter pitchJitter = new SilentAuraAimJitter(-0.3, 0.25);
    private final SilentAuraAimJitter xJitter = new SilentAuraAimJitter(-0.15, 0.15);
    private final SilentAuraAimJitter zJitter = new SilentAuraAimJitter(-0.15, 0.15);

    private float pitchIntegral = 0.0f;
    private float yawIntegral = 0.0f;
    private float previousPitchStep = 0.0f;
    private float previousYawStep = 0.0f;
    private float pitchProportionalScale = 1.0f;
    private float pitchIntegralScale = 1.0f;
    private float yawProportionalScale = 1.0f;
    private float yawIntegralScale = 1.0f;

    private boolean onTarget = false;
    private long lastAttackTime = 0L;
    private long nextClickDelayMs = 100L;

    public SilentAura() {
        super("SilentAura", "Simulates feel of KillAura. Attacks and aims safely using silent rotations", Category.COMBAT);

        minCps.setVisibility(() -> timingMode.isMode("CPS"));
        maxCps.setVisibility(() -> timingMode.isMode("CPS"));
        targetColor.setVisibility(showTarget::getValue);
        attackColor.setVisibility(showTarget::getValue);
        renderType.setVisibility(showTarget::getValue);

        addSettings(
                aimSpeed, range, extraSwingDistance, maxAngle,
                timingMode, minCps, maxCps,
                targetMode, targetArea,
                targetPlayers, targetMobs, targetPassives,
                requireMouseDown, switchTargets, limitToItems, breakBlocks, disableOnDeath,
                showTarget, renderType, targetColor, attackColor
        );
    }

    @Override
    protected void onEnable() {
        randomizeGainFactors();
        resetTargeting();
    }

    @Override
    protected void onDisable() {
        resetTargeting();
    }

    private void randomizeGainFactors() {
        this.pitchProportionalScale = 0.85f + this.random.nextFloat() * 0.3f;
        this.pitchIntegralScale = 0.85f + this.random.nextFloat() * 0.3f;
        this.yawProportionalScale = 0.8f + this.random.nextFloat() * 0.4f;
        this.yawIntegralScale = 0.85f + this.random.nextFloat() * 0.3f;
    }

    private void resetTargeting() {
        if (target != null && TargetSync.isCurrent(target)) {
            TargetSync.clear();
        }
        target = null;
        this.onTarget = false;
        this.pitchIntegral = 0.0f;
        this.yawIntegral = 0.0f;
        this.previousPitchStep = 0.0f;
        this.previousYawStep = 0.0f;
    }

    private boolean isHoldingWeapon(LocalPlayer player) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) return false;
        return stack.is(ItemTags.SWORDS)
                || stack.is(ItemTags.AXES)
                || stack.is(Items.MACE)
                || stack.is(Items.TRIDENT);
    }

    private float getAngleToEntity(LocalPlayer player, LivingEntity entity) {
        double dx = entity.getX() - player.getX();
        double dz = entity.getZ() - player.getZ();
        float targetYaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        return Math.abs(Mth.wrapDegrees(targetYaw - player.getYRot()));
    }

    private boolean isValidTarget(LivingEntity candidate, LocalPlayer player) {
        if (candidate == null || candidate.equals(player)) return false;
        if (!candidate.isAlive() || candidate.isRemoved() || candidate.getHealth() <= 0.0f) return false;
        if (candidate.isSpectator()) return false;

        if (AntiBot.isBot(candidate)) return false;

        Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
        if (teams != null && teams.isEnabled() && teams.isTeammate(candidate)) return false;

        if (candidate instanceof Player p && FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;

        if (candidate instanceof Player && !targetPlayers.getValue()) return false;
        if (candidate instanceof Monster && !targetMobs.getValue()) return false;
        if ((candidate instanceof Animal || candidate instanceof AmbientCreature) && !targetPassives.getValue()) return false;

        double maxReach = range.getValue() + extraSwingDistance.getValue();
        if (player.distanceTo(candidate) > maxReach) return false;

        float angle = getAngleToEntity(player, candidate);
        if (angle > maxAngle.getValue() * 0.5f) return false;

        return true;
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;

        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.screen != null) {
            resetTargeting();
            return;
        }

        if (disableOnDeath.getValue() && (player.isDeadOrDying() || player.getHealth() <= 0.0f)) {
            setEnabled(false);
            return;
        }

        if (breakBlocks.getValue() && mc.gameMode != null && mc.gameMode.isDestroying()) {
            resetTargeting();
            return;
        }

        if (requireMouseDown.getValue() && !mc.options.keyAttack.isDown()) {
            resetTargeting();
            return;
        }

        if (limitToItems.getValue() && !isHoldingWeapon(player)) {
            resetTargeting();
            return;
        }

        double maxReach = range.getValue() + extraSwingDistance.getValue();
        List<LivingEntity> candidates = level.getEntitiesOfClass(
                LivingEntity.class,
                player.getBoundingBox().inflate(maxReach),
                e -> isValidTarget(e, player)
        );

        if (candidates.isEmpty()) {
            resetTargeting();
            return;
        }

        switch (targetMode.getValue()) {
            case "Yaw" -> candidates.sort(Comparator.comparingDouble(e -> getAngleToEntity(player, e)));
            case "Armor" -> candidates.sort(Comparator.comparingDouble(LivingEntity::getArmorValue));
            case "Health" -> candidates.sort(Comparator.comparingDouble(e -> e.getHealth() + e.getAbsorptionAmount()));
            case "Distance" -> candidates.sort(Comparator.comparingDouble(player::distanceTo));
            default -> candidates.sort(Comparator.comparingDouble(player::distanceTo));
        }

        if (switchTargets.getValue()) {
            candidates.sort(Comparator.comparingInt(Entity::getId));
        }

        LivingEntity selectedTarget = candidates.get(0);
        boolean targetChanged = target != null && !target.equals(selectedTarget);
        if (target == null || targetChanged) {
            randomizeGainFactors();
        }
        target = selectedTarget;
        TargetSync.set(target);

        // Compute aim point (Center or Closest)
        double targetX;
        double targetY;
        double targetZ;

        if ("Closest".equalsIgnoreCase(targetArea.getValue())) {
            Vec3 eyePos = player.getEyePosition();
            AABB bb = target.getBoundingBox();
            targetX = Mth.clamp(eyePos.x, bb.minX, bb.maxX);
            targetY = Mth.clamp(eyePos.y, bb.minY, bb.maxY);
            targetZ = Mth.clamp(eyePos.z, bb.minZ, bb.maxZ);
        } else {
            targetX = target.getX();
            targetY = target.getY() + target.getEyeHeight() * 0.5;
            targetZ = target.getZ();
        }

        // Apply Vape-v4 micro aim jitters
        xJitter.update();
        pitchJitter.update();
        zJitter.update();

        double aimX = targetX + xJitter.getCurrentOffset();
        double aimY = targetY + pitchJitter.getCurrentOffset();
        double aimZ = targetZ + zJitter.getCurrentOffset();

        Vec3 playerEye = player.getEyePosition();
        double dx = aimX - playerEye.x;
        double dy = aimY - playerEye.y;
        double dz = aimZ - playerEye.z;
        double distXZ = Math.sqrt(dx * dx + dz * dz);

        float desiredYaw = (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f;
        float desiredPitch = (float) (-(Math.atan2(dy, distXZ) * 180.0 / Math.PI));

        // Adaptive rotation speed (Vape-v4 Gaussian distribution)
        double uniform1 = Math.random();
        if (uniform1 < 1.0E-4) uniform1 = 1.0E-4;
        double uniform2 = Math.random();
        double gaussian = Math.sqrt(-2.0 * Math.log(uniform1)) * Math.cos(Math.PI * 2 * uniform2);
        double multiplier = Math.exp(0.65 + 0.25 * gaussian);
        multiplier = Math.max(1.4, Math.min(3.0, multiplier));
        double calculatedSpeed = aimSpeed.getValue() * multiplier;

        double distanceToTarget = player.distanceTo(target);
        if (distanceToTarget < 0.8) {
            calculatedSpeed *= (distanceToTarget / 0.8);
        }

        // PID gain factors and error integration (Vape-v4 lines 537-576)
        float currentYaw = RotationHandler.getSilentYaw();
        float currentPitch = RotationHandler.getSilentPitch();
        float yawError = Mth.wrapDegrees(desiredYaw - currentYaw);
        float pitchError = Mth.wrapDegrees(desiredPitch - currentPitch);

        float integrationStep = 0.05f;
        float pitchControlError = pitchError - previousPitchStep;
        float yawControlError = yawError - previousYawStep;

        pitchIntegral += pitchControlError * integrationStep;
        yawIntegral += yawControlError * integrationStep;

        if (Math.abs(yawError) > 120.0f) {
            yawIntegral = 0.0f;
        }

        float pitchProportionalGain = 0.45f * pitchProportionalScale;
        float pitchIntegralGain = 0.91f * pitchIntegralScale;
        float yawProportionalGain = (onTarget ? 0.05f : 0.1f) * yawProportionalScale;
        float yawIntegralGain = 0.33f * yawIntegralScale;

        float pitchAdj = pitchProportionalGain * pitchControlError + pitchIntegralGain * pitchIntegral;
        float yawAdj = yawProportionalGain * yawControlError + yawIntegralGain * yawIntegral;

        float finalYaw = desiredYaw + yawAdj / 3.0f;
        float finalPitch = desiredPitch + pitchAdj;

        previousYawStep = yawError;
        previousPitchStep = pitchError;

        RotationHandler.setSilent(finalYaw, finalPitch, (float) calculatedSpeed, RotationHandler.PRIORITY_HIGH);

        // Raycast hit alignment check
        Rotation rotation = new Rotation(RotationHandler.getSilentYaw(), RotationHandler.getSilentPitch());
        EntityHitResult hitResult = RaytraceUtil.raycastEntity(rotation, range.getValue());
        boolean hitting = (hitResult != null && hitResult.getEntity() == target)
                || (Math.abs(yawError) < 4.5f && distanceToTarget <= range.getValue());
        this.onTarget = hitting;

        // Attack execution
        if (hitting && distanceToTarget <= range.getValue()) {
            boolean ready = false;
            if (timingMode.isMode("Cooldown")) {
                ready = player.getAttackStrengthScale(0.0f) >= 0.95f;
            } else {
                ready = System.currentTimeMillis() - lastAttackTime >= nextClickDelayMs;
            }

            if (ready) {
                mc.gameMode.attack(player, target);
                player.swing(InteractionHand.MAIN_HAND);
                lastAttackTime = System.currentTimeMillis();

                double min = minCps.getValue();
                double max = Math.max(min, maxCps.getValue());
                double cps = min + Math.random() * (max - min);
                nextClickDelayMs = (long) (1000.0 / Math.max(1.0, cps));
            }
        }
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (!showTarget.getValue() || target == null || mc.screen != null) return;

        Color color = onTarget ? new Color(attackColor.getValue(), true) : new Color(targetColor.getValue(), true);
        AABB box = target.getBoundingBox();

        if ("Ring".equalsIgnoreCase(renderType.getValue())) {
            // Render ring / cylinder highlight around feet
            drawEntityBox(new AABB(box.minX, box.minY, box.minZ, box.maxX, box.minY + 0.15, box.maxZ), color);
        } else {
            // Render full 3D highlight box
            drawEntityBox(box, color);
        }
    }

    public static void drawEntityBox(AABB box, Color color) {
        if (box == null || color == null) return;
        Vec3 cameraPos = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().position();
        PoseStack.Pose pose = new PoseStack.Pose();
        var renderType = RenderTypes.debugQuads();
        BufferBuilder builder = new BufferBuilder(new ByteBufferBuilder(256), renderType.mode(), renderType.format());

        double minX = box.minX - cameraPos.x;
        double minY = box.minY - cameraPos.y;
        double minZ = box.minZ - cameraPos.z;
        double maxX = box.maxX - cameraPos.x;
        double maxY = box.maxY - cameraPos.y;
        double maxZ = box.maxZ - cameraPos.z;

        float r = color.getRed() / 255.0f;
        float g = color.getGreen() / 255.0f;
        float b = color.getBlue() / 255.0f;
        float a = color.getAlpha() / 255.0f;

        drawQuad(pose, builder, minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);
        drawQuad(pose, builder, minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, r, g, b, a);
        drawQuad(pose, builder, maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, r, g, b, a);
        drawQuad(pose, builder, maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, r, g, b, a);
        drawQuad(pose, builder, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, r, g, b, a);
        drawQuad(pose, builder, minX, maxY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, minX, maxY, maxZ, r, g, b, a);

        renderType.draw(builder.buildOrThrow());
    }

    private static void drawQuad(PoseStack.Pose pose, VertexConsumer consumer,
                                 double x1, double y1, double z1,
                                 double x2, double y2, double z2,
                                 double x3, double y3, double z3,
                                 double x4, double y4, double z4,
                                 float r, float g, float b, float a) {
        consumer.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) x3, (float) y3, (float) z3).setColor(r, g, b, a);
        consumer.addVertex(pose, (float) x4, (float) y4, (float) z4).setColor(r, g, b, a);
    }
}
