package kat.respect.b2.module.modules.render;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.ColorSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * JumpCircles — port of Starware's JumpCircles.
 *
 * Draws expanding translucent shapes (circle or block pattern) at the player's
 * position whenever they jump, fading out over a configurable lifespan.
 */
public class JumpCircles extends Module {

    public enum Mode {
        CIRCLE, BLOCK
    }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Visual pattern mode", Mode.CIRCLE);
    private final ColorSetting color = new ColorSetting("Color", "Circle/Block colors", 0x6600FFFF);
    private final NumberSetting maxRadius = new NumberSetting("Max Radius", "How wide the shape expands", 2.5, 0.5, 15.0, 0.1);
    private final NumberSetting duration = new NumberSetting("Duration", "Transition lifespan in milliseconds", 800.0, 200.0, 2000.0, 50.0);
    private final BooleanSetting outline = new BooleanSetting("Outline", "Render outlines", true);
    private final BooleanSetting filled = new BooleanSetting("Filled", "Render translucent fill", true);
    private final BooleanSetting glow = new BooleanSetting("Glow", "Render extra glow outlines", true);
    private final BooleanSetting vibrant = new BooleanSetting("Vibrant", "Make colors look extremely bright", false);

    private final List<Circle> circles = new ArrayList<>();
    private static final int CIRCLE_SEGMENTS = 32;
    private static final float[][] UNIT_POINTS = createUnitPoints();

    private static final Minecraft mc = Minecraft.getInstance();

    private boolean prevOnGround = true;

    private static float[][] createUnitPoints() {
        float[][] points = new float[CIRCLE_SEGMENTS + 1][2];
        for (int i = 0; i <= CIRCLE_SEGMENTS; i++) {
            double angle = (2.0 * Math.PI * i) / CIRCLE_SEGMENTS;
            points[i][0] = (float) Math.cos(angle);
            points[i][1] = (float) Math.sin(angle);
        }
        return points;
    }

    public JumpCircles() {
        super("JumpCircles", "Visualizes jump origins with expanding glassmorphic 3D world-space rings calculated via parametric sine-cosine matrices and cubic easing shaders", Category.RENDER);
        addSettings(mode, color, maxRadius, duration, outline, filled, glow, vibrant);
    }

    @Override
    protected void onDisable() {
        synchronized (circles) {
            circles.clear();
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null) return;

        boolean onGround = mc.player.onGround();
        if (!onGround && prevOnGround && mc.player.getDeltaMovement().y > 0.05) {
            synchronized (circles) {
                circles.add(new Circle(mc.player.position(), System.currentTimeMillis()));
            }
        }
        prevOnGround = onGround;
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        synchronized (circles) {
            long now = System.currentTimeMillis();
            circles.removeIf(c -> (now - c.startTime) > duration.getValue().longValue());

            if (circles.isEmpty()) return;

            Vec3 cameraPos = mc.gameRenderer.getMainCamera().position();
            boolean drawFilled = filled.getValue();
            boolean drawOutline = outline.getValue();
            PoseStack.Pose pose = new PoseStack.Pose();
            RenderType quadType = drawFilled ? RenderTypes.debugQuads() : null;
            RenderType lineType = drawOutline ? RenderTypes.lines() : null;
            VertexConsumer quadConsumer = drawFilled ? new BufferBuilder(new ByteBufferBuilder(256), quadType.mode(), quadType.format()) : null;
            VertexConsumer lineConsumer = drawOutline ? new BufferBuilder(new ByteBufferBuilder(256), lineType.mode(), lineType.format()) : null;
            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

            for (Circle c : circles) {
                double age = now - c.startTime;
                double pct = age / duration.getValue().doubleValue();

                double easePct = 1.0 - Math.pow(1.0 - pct, 3);
                float radius = (float) (easePct * maxRadius.getValue().doubleValue());

                float alphaMultiplier = (float) (1.0 - pct);

                float r = color.getRed() / 255f;
                float g = color.getGreen() / 255f;
                float b = color.getBlue() / 255f;

                if (vibrant.getValue()) {
                    float[] hsb = java.awt.Color.RGBtoHSB((int) (r * 255), (int) (g * 255), (int) (b * 255), null);
                    int rgb = java.awt.Color.HSBtoRGB(hsb[0], 1.0f, 1.0f);
                    r = ((rgb >> 16) & 0xFF) / 255f;
                    g = ((rgb >> 8) & 0xFF) / 255f;
                    b = (rgb & 0xFF) / 255f;
                    alphaMultiplier = (float) Math.min(1.0, alphaMultiplier * 1.35);
                }

                float baseAlpha = color.getAlpha() / 255f;
                float a = baseAlpha * alphaMultiplier;

                if (mode.getValue() == Mode.BLOCK) {
                    drawBlockPattern(pose, c, radius, a, r, g, b, cameraPos, drawFilled, drawOutline, quadConsumer, lineConsumer, mutablePos);
                } else {
                    drawCirclePattern(pose, c, radius, a, r, g, b, cameraPos, drawFilled, drawOutline, quadConsumer, lineConsumer);
                }
            }

            if (drawFilled && quadConsumer != null) {
                quadType.draw(((BufferBuilder) quadConsumer).buildOrThrow());
            }
            if (drawOutline && lineConsumer != null) {
                lineType.draw(((BufferBuilder) lineConsumer).buildOrThrow());
            }
        }
    }

    private void drawBlockPattern(PoseStack.Pose pose, Circle c, float radius, float a,
                                  float r, float g, float b, Vec3 cameraPos,
                                  boolean drawFilled, boolean drawOutline,
                                  VertexConsumer quadConsumer, VertexConsumer lineConsumer,
                                  BlockPos.MutableBlockPos mutablePos) {
        int centerX = (int) Math.floor(c.pos.x);
        int centerY = (int) Math.floor(c.pos.y - 0.1);
        int centerZ = (int) Math.floor(c.pos.z);
        int rLimit = (int) Math.ceil(maxRadius.getValue().doubleValue());

        for (int dx = -rLimit; dx <= rLimit; dx++) {
            for (int dz = -rLimit; dz <= rLimit; dz++) {
                int x = centerX + dx;
                int z = centerZ + dz;

                double blockCenterX = x + 0.5;
                double blockCenterZ = z + 0.5;
                double diffX = blockCenterX - c.pos.x;
                double diffZ = blockCenterZ - c.pos.z;
                double distSq = diffX * diffX + diffZ * diffZ;

                if (distSq <= radius * radius) {
                    double dist = Math.sqrt(distSq);

                    double diff = radius - dist;
                    float waveAlpha = diff < 0.8 ? (float) (diff / 0.8) : 1.0F;
                    float blockAlpha = a * waveAlpha;

                    int actualY = centerY;
                    if (mc.level != null) {
                        for (int dy = 4; dy >= -5; dy--) {
                            mutablePos.set(x, centerY + dy, z);
                            if (!mc.level.getBlockState(mutablePos).isAir()) {
                                actualY = centerY + dy;
                                break;
                            }
                        }
                    }

                    float minX = (float) (x - cameraPos.x);
                    float maxX = minX + 1.0F;
                    float maxZ = (float) (z - cameraPos.z + 1.0F);
                    float minZ = (float) (z - cameraPos.z);
                    float topY = (float) (actualY + 1.0F - cameraPos.y) + 0.02F;

                    if (drawFilled && quadConsumer != null) {
                        quadConsumer.addVertex(pose, minX, topY, minZ).setColor(r, g, b, blockAlpha * 0.25F);
                        quadConsumer.addVertex(pose, minX, topY, maxZ).setColor(r, g, b, blockAlpha * 0.25F);
                        quadConsumer.addVertex(pose, maxX, topY, maxZ).setColor(r, g, b, blockAlpha * 0.25F);
                        quadConsumer.addVertex(pose, maxX, topY, minZ).setColor(r, g, b, blockAlpha * 0.25F);
                    }

                    if (drawOutline && lineConsumer != null) {
                        drawTopBorder(pose, minX, maxX, minZ, maxZ, topY, r, g, b, blockAlpha * 0.7F, lineConsumer);

                        if (glow.getValue()) {
                            drawTopBorder(pose, minX - 0.02F, maxX + 0.02F, minZ - 0.02F, maxZ + 0.02F, topY, r, g, b, blockAlpha * 0.35F, lineConsumer);
                            drawTopBorder(pose, minX + 0.02F, maxX - 0.02F, minZ + 0.02F, maxZ - 0.02F, topY, r, g, b, blockAlpha * 0.35F, lineConsumer);
                            drawTopBorder(pose, minX - 0.04F, maxX + 0.04F, minZ - 0.04F, maxZ + 0.04F, topY, r, g, b, blockAlpha * 0.15F, lineConsumer);
                        }
                    }
                }
            }
        }
    }

    private void drawCirclePattern(PoseStack.Pose pose, Circle c, float radius, float a,
                                   float r, float g, float b, Vec3 cameraPos,
                                   boolean drawFilled, boolean drawOutline,
                                   VertexConsumer quadConsumer, VertexConsumer lineConsumer) {
        float cx = (float) (c.pos.x - cameraPos.x);
        float cy = (float) (c.pos.y - cameraPos.y) + 0.05F;
        float cz = (float) (c.pos.z - cameraPos.z);

        if (drawFilled && quadConsumer != null) {
            for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
                float x1 = UNIT_POINTS[i][0] * radius;
                float z1 = UNIT_POINTS[i][1] * radius;
                float x2 = UNIT_POINTS[i + 1][0] * radius;
                float z2 = UNIT_POINTS[i + 1][1] * radius;

                float innerAlpha = a * 0.75f;
                float outerAlpha = a * 0.35f;

                quadConsumer.addVertex(pose, cx, cy, cz).setColor(r, g, b, innerAlpha);
                quadConsumer.addVertex(pose, cx + x1, cy, cz + z1).setColor(r, g, b, outerAlpha);
                quadConsumer.addVertex(pose, cx + x2, cy, cz + z2).setColor(r, g, b, outerAlpha);
                quadConsumer.addVertex(pose, cx, cy, cz).setColor(r, g, b, innerAlpha);
            }
        }

        if (drawOutline && lineConsumer != null) {
            drawCircleOutline(pose, cx, cy, cz, radius, r, g, b, a, lineConsumer);

            if (glow.getValue()) {
                drawCircleOutline(pose, cx, cy, cz, radius - 0.03F, r, g, b, a * 0.4F, lineConsumer);
                drawCircleOutline(pose, cx, cy, cz, radius + 0.03F, r, g, b, a * 0.4F, lineConsumer);
                drawCircleOutline(pose, cx, cy, cz, radius - 0.06F, r, g, b, a * 0.15F, lineConsumer);
                drawCircleOutline(pose, cx, cy, cz, radius + 0.06F, r, g, b, a * 0.15F, lineConsumer);
            }
        }
    }

    private void drawTopBorder(PoseStack.Pose pose, float minX, float maxX, float minZ, float maxZ,
                               float topY, float r, float g, float b, float a, VertexConsumer lineConsumer) {
        lineConsumer.addVertex(pose, minX, topY, minZ).setColor(r, g, b, a);
        lineConsumer.addVertex(pose, minX, topY, maxZ).setColor(r, g, b, a);

        lineConsumer.addVertex(pose, minX, topY, maxZ).setColor(r, g, b, a);
        lineConsumer.addVertex(pose, maxX, topY, maxZ).setColor(r, g, b, a);

        lineConsumer.addVertex(pose, maxX, topY, maxZ).setColor(r, g, b, a);
        lineConsumer.addVertex(pose, maxX, topY, minZ).setColor(r, g, b, a);

        lineConsumer.addVertex(pose, maxX, topY, minZ).setColor(r, g, b, a);
        lineConsumer.addVertex(pose, minX, topY, minZ).setColor(r, g, b, a);
    }

    private void drawCircleOutline(PoseStack.Pose pose, float cx, float cy, float cz, float radius,
                                   float r, float g, float b, float a, VertexConsumer lineConsumer) {
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            float x1 = UNIT_POINTS[i][0] * radius;
            float z1 = UNIT_POINTS[i][1] * radius;
            float x2 = UNIT_POINTS[i + 1][0] * radius;
            float z2 = UNIT_POINTS[i + 1][1] * radius;

            lineConsumer.addVertex(pose, cx + x1, cy, cz + z1).setColor(r, g, b, a);
            lineConsumer.addVertex(pose, cx + x2, cy, cz + z2).setColor(r, g, b, a);
        }
    }

    private static class Circle {
        final Vec3 pos;
        final long startTime;

        Circle(Vec3 pos, long startTime) {
            this.pos = pos;
            this.startTime = startTime;
        }
    }
}