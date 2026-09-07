package kat.respect.b2.module.modules.render;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * World-space render types without a depth test, cloned from vanilla's
 * LINES / DEBUG_QUADS pipelines with the depth state swapped to
 * ALWAYS_PASS + no depth write. Everything drawn through these shows up
 * through walls (ESP boxes, tracers, block highlights).
 *
 * Vanilla keeps both the snippet fields on RenderPipelines and
 * RenderType.create(...) package-private, so they're reached by reflection
 * (the game runs as an unnamed module, setAccessible is fine). Built lazily
 * on first use because RenderPipelines is only initialized once the renderer
 * is up.
 */
final class WorldXray {

    private static RenderType quadsType;
    private static RenderType linesType;
    private static RenderPipeline.Snippet debugFilledSnippet;
    private static RenderPipeline.Snippet linesSnippet;
    private static Method renderTypeCreate;

    private WorldXray() {
    }

    static synchronized RenderType quads() {
        if (quadsType == null) {
            RenderPipeline pipeline = RenderPipeline.builder(debugFilledSnippet())
                    .withLocation("respect/esp_fill")
                    .withCull(false)
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                    .build();
            RenderSetup setup = RenderSetup.builder(pipeline)
                    .sortOnUpload()
                    .createRenderSetup();
            quadsType = (RenderType) invokeCreate("respect_esp_fill", setup);
        }
        return quadsType;
    }

    static synchronized RenderType lines() {
        if (linesType == null) {
            RenderPipeline pipeline = RenderPipeline.builder(linesSnippet())
                    .withLocation("respect/esp_lines")
                    .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                    .build();
            RenderSetup setup = RenderSetup.builder(pipeline)
                    .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                    .setOutputTarget(OutputTarget.ITEM_ENTITY_TARGET)
                    .createRenderSetup();
            linesType = (RenderType) invokeCreate("respect_esp_lines", setup);
        }
        return linesType;
    }

    private static RenderPipeline.Snippet debugFilledSnippet() {
        if (debugFilledSnippet == null) {
            debugFilledSnippet = (RenderPipeline.Snippet) readPrivate(RenderPipelines.class, "DEBUG_FILLED_SNIPPET");
        }
        return debugFilledSnippet;
    }

    private static RenderPipeline.Snippet linesSnippet() {
        if (linesSnippet == null) {
            linesSnippet = (RenderPipeline.Snippet) readPrivate(RenderPipelines.class, "LINES_SNIPPET");
        }
        return linesSnippet;
    }

    private static Object readPrivate(Class<?> clazz, String fieldName) {
        try {
            Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("WorldXray: cannot read " + clazz.getName() + "." + fieldName, e);
        }
    }

    private static Object invokeCreate(String name, RenderSetup setup) {
        try {
            if (renderTypeCreate == null) {
                renderTypeCreate = RenderType.class.getDeclaredMethod("create", String.class, RenderSetup.class);
                renderTypeCreate.setAccessible(true);
            }
            return renderTypeCreate.invoke(null, name, setup);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("WorldXray: cannot create RenderType " + name, e);
        }
    }
}
