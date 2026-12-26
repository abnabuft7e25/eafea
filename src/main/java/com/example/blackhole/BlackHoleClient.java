package com.example.blackhole;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTranslucentRenderContext;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

public class BlackHoleClient implements ClientModInitializer {

    private static final RenderPipeline BLACK_HOLE_PIPELINE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(BlackHoleMod.MOD_ID, "pipeline/black_hole_sky"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withFragmentShader("core/position_color")
            .withCull(false)
            .withVertexShader("core/position_color")
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .build();

    private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
    private static final StagedVertexBuffer BUFFER = new StagedVertexBuffer(() -> "Black hole sky", 4 * 1024 * 1024);

    private static BlackHoleSky sky;                    // null when no black hole is showing
    private static StagedVertexBuffer.Draw drawHandle;  // this frame's draw, if any

    @Override
    public void onInitializeClient() {
        BlackHoleManager.clientHook = BlackHoleClient::showSky;

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (sky != null && !sky.tick()) {
                sky = null;
            }
        });
        LevelRenderEvents.BEFORE_RENDER_PASS.register(BlackHoleClient::prepare);
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(BlackHoleClient::draw);
        LevelRenderEvents.AFTER_RENDER_PASS.register(_ -> BUFFER.endFrame());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> BUFFER.close());
    }

    private static void showSky(BlockPos target) {
        if (sky == null) {
            sky = new BlackHoleSky(target);
        }
    }

    private static void prepare(LevelTerrainRenderContext context) {
        drawHandle = null;
        if (sky == null) return;

        VertexFormat format = BLACK_HOLE_PIPELINE.getVertexFormatBinding(0);
        assert format != null;
        PrimitiveTopology primitive = BLACK_HOLE_PIPELINE.getPrimitiveTopology();
        drawHandle = BUFFER.appendDraw(format, primitive,
                primitive == PrimitiveTopology.QUADS ? RenderSystem.getProjectionType().vertexSorting() : null);

        Vec3 camera = context.levelState().cameraRenderState.pos;
        sky.emit(camera, BUFFER.getVertexBuilder(drawHandle));
        BUFFER.upload();
    }

    private static void draw(LevelTranslucentRenderContext context) {
        // This event fires once per OIT stage when improved transparency is enabled.
        if (context.oitStage() != null) {
            return;
        }
        if (drawHandle == null) {
            return;
        }
        StagedVertexBuffer.ExecuteInfo info = BUFFER.getExecuteInfo(drawHandle);
        if (info == null) {
            return;
        }

        RenderPass renderPass = context.renderPass();
        GpuBufferSlice dynamicTransforms = RenderSystem.getDynamicUniforms()
                .writeTransform(RenderSystem.getModelViewMatrixCopy(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);

        renderPass.pushDebugGroup(() -> "Black hole sky");
        renderPass.setPipeline(RenderSystem.getCompiledPipeline(BLACK_HOLE_PIPELINE, renderPass.activeSubpass()));

        RenderSystem.bindDefaultUniforms(renderPass);
        renderPass.setUniform("DynamicTransforms", dynamicTransforms);

        renderPass.setVertexBuffer(0, info.vertexBuffer().slice());
        renderPass.setIndexBuffer(info.indexBuffer(), info.indexType());

        renderPass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
        renderPass.popDebugGroup();
    }
}
