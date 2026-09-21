package kat.respect.b2.module.modules.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import kat.respect.b2.bridge.AnimationsBridge;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;

import java.util.List;

public class Animations extends Module implements AnimationsBridge.Hook {

    private final ModeSetting mode = new ModeSetting("Mode", "Hand swing animation preset", "Exhibition",
            List.of("Exhibition", "Katana", "Sigma", "Smooth", "Slash", "Spin360", "Slice", "Stab", "Push", "Bounce"));

    private final BooleanSetting customViewModel = new BooleanSetting("Custom Viewmodel", "Customize hand position and scaling", true);
    private final NumberSetting scale = new NumberSetting("Scale", "Item hand scale", 1.0, 0.4, 1.8, 0.05);
    private final NumberSetting posX = new NumberSetting("Pos X", "Horizontal offset", 0.0, -1.0, 1.0, 0.05);
    private final NumberSetting posY = new NumberSetting("Pos Y", "Vertical offset", 0.0, -1.0, 1.0, 0.05);
    private final NumberSetting posZ = new NumberSetting("Pos Z", "Depth offset", 0.0, -1.0, 1.0, 0.05);
    private final NumberSetting rotX = new NumberSetting("Rot X", "Pitch rotation", 0.0, -180.0, 180.0, 5.0);
    private final NumberSetting rotY = new NumberSetting("Rot Y", "Yaw rotation", 0.0, -180.0, 180.0, 5.0);
    private final NumberSetting rotZ = new NumberSetting("Rot Z", "Roll rotation", 0.0, -180.0, 180.0, 5.0);

    public Animations() {
        super("Animations", "Custom weapon swing animations and viewmodel editor", Category.RENDER);
        addSettings(mode, customViewModel, scale, posX, posY, posZ, rotX, rotY, rotZ);
    }

    @Override
    protected void onEnable() {
        AnimationsBridge.register(this);
    }

    @Override
    protected void onDisable() {
        AnimationsBridge.unregister(this);
    }

    @Override
    public boolean isCustomSwingActive() {
        return isEnabled();
    }

    @Override
    public void applySwing(float swingProgress, PoseStack matrices, int i, HumanoidArm arm) {
        if (!isEnabled()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && arm != mc.player.getMainArm()) {
            applyDefaultSwingOffset(matrices, arm, swingProgress);
            return;
        }

        String currentMode = mode.getValue();
        switch (currentMode) {
            case "Exhibition" -> {
                int armDir = arm == HumanoidArm.RIGHT ? 1 : -1;
                matrices.translate(armDir * -0.1f, 0.2f, 0.0f);
                float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                matrices.mulPose(Axis.ZP.rotationDegrees(armDir * g * 10.0f));
                matrices.mulPose(Axis.XP.rotationDegrees(g * -35.0f));
                matrices.mulPose(Axis.XP.rotationDegrees(-102.25f));
                matrices.mulPose((arm == HumanoidArm.RIGHT ? Axis.YP : Axis.YN).rotationDegrees(13.365f));
                matrices.mulPose((arm == HumanoidArm.RIGHT ? Axis.ZP : Axis.ZN).rotationDegrees(78.05f));
            }
            case "Katana" -> {
                float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                applyEquipOffset(matrices, arm, 0);
                matrices.mulPose(Axis.XP.rotationDegrees(50f));
                matrices.mulPose(Axis.YP.rotationDegrees(-30f * (1f - g) - 30f));
                matrices.mulPose(Axis.ZP.rotationDegrees(110f));
            }
            case "Sigma" -> {
                float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                applyEquipOffset(matrices, arm, 0);
                matrices.mulPose(Axis.XP.rotationDegrees(50f));
                matrices.mulPose(Axis.YP.rotationDegrees(-60f * g - 50));
                matrices.mulPose(Axis.ZP.rotationDegrees(110f));
            }
            case "Smooth" -> {
                applyEquipOffset(matrices, arm, 0);
                float g = Mth.sin(swingProgress * (float) Math.PI);
                matrices.mulPose(Axis.XP.rotationDegrees(-g * 45f));
                matrices.mulPose(Axis.YP.rotationDegrees(-g * 25f));
            }
            case "Slash" -> {
                applyEquipOffset(matrices, arm, 0);
                float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                matrices.mulPose(Axis.XP.rotationDegrees(-g * 80f));
                matrices.mulPose(Axis.YP.rotationDegrees(g * 30f));
            }
            case "Spin360" -> {
                applyEquipOffset(matrices, arm, 0);
                matrices.mulPose(Axis.YP.rotationDegrees(swingProgress * 360f));
            }
            case "Slice" -> {
                applyEquipOffset(matrices, arm, 0);
                float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                matrices.mulPose(Axis.ZP.rotationDegrees(g * 40f));
                matrices.mulPose(Axis.XP.rotationDegrees(-g * 30f));
            }
            case "Stab" -> {
                applyEquipOffset(matrices, arm, 0);
                float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                matrices.translate(0, 0, -g * 0.4f);
                matrices.mulPose(Axis.XP.rotationDegrees(-g * 20f));
            }
            case "Push" -> {
                applyEquipOffset(matrices, arm, 0);
                float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
                matrices.translate(0, 0, -g * 0.35f);
                matrices.mulPose(Axis.YP.rotationDegrees(-g * 20f));
            }
            case "Bounce" -> {
                applyEquipOffset(matrices, arm, 0);
                float g = Mth.sin(swingProgress * (float) Math.PI);
                matrices.translate(0, g * 0.2f, 0);
                matrices.mulPose(Axis.XP.rotationDegrees(-g * 30f));
            }
            default -> applyDefaultSwingOffset(matrices, arm, swingProgress);
        }
    }

    @Override
    public void applyTransform(InteractionHand hand, PoseStack matrices) {
        if (!isEnabled() || !customViewModel.getValue()) return;
        if (hand != InteractionHand.MAIN_HAND) return;

        matrices.translate(posX.getValue().floatValue(), posY.getValue().floatValue(), posZ.getValue().floatValue());
        matrices.mulPose(Axis.XP.rotationDegrees(rotX.getValue().floatValue()));
        matrices.mulPose(Axis.YP.rotationDegrees(rotY.getValue().floatValue()));
        matrices.mulPose(Axis.ZP.rotationDegrees(rotZ.getValue().floatValue()));
        float s = scale.getValue().floatValue();
        matrices.scale(s, s, s);
    }

    private void applyEquipOffset(PoseStack matrices, HumanoidArm arm, float equipProgress) {
        int i = arm == HumanoidArm.RIGHT ? 1 : -1;
        matrices.translate((float) i * 0.56F, -0.52F + equipProgress * -0.6F, -0.72F);
    }

    private void applyDefaultSwingOffset(PoseStack matrices, HumanoidArm arm, float swingProgress) {
        int i = arm == HumanoidArm.RIGHT ? 1 : -1;
        float f = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        matrices.mulPose(Axis.YP.rotationDegrees((float) i * (45.0F + f * -20.0F)));
        float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        matrices.mulPose(Axis.ZP.rotationDegrees((float) i * g * -20.0F));
        matrices.mulPose(Axis.XP.rotationDegrees(g * -80.0F));
        matrices.mulPose(Axis.YP.rotationDegrees((float) i * -45.0F));
    }
}
