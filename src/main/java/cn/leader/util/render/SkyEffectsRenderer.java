package cn.leader.util.render;

import cn.leader.Client;
import cn.leader.module.impl.visual.SkyEffects;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryStack;

import java.lang.ref.WeakReference;
import java.util.Optional;

public final class SkyEffectsRenderer {
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("leadernextgen", "core/sky_effects");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/sky_effects"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("SkyEffects", UniformType.UNIFORM_BUFFER).build())
            .withVertexBinding(0, DefaultVertexFormat.POSITION)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withDepthStencilState(Optional.empty())
            .withCull(false)
            .build();

    private boolean loggedFailure;
    private float phase;
    private double lastGameTime = Double.NaN;
    private WeakReference<ClientLevel> parallaxLevel = new WeakReference<>(null);
    private Vec3 parallaxOrigin;

    public void prepareParallax(ClientLevel level) {
        if (!parallaxLevel.refersTo(level)) {
            parallaxLevel = new WeakReference<>(level);
            parallaxOrigin = null;
        }
    }

    public boolean draw(RenderTarget target, LevelRenderState state, SkyEffects effect, float partialTick) {
        if (loggedFailure) return false;
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(3 * DefaultVertexFormat.POSITION.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION);
            builder.addVertex(-1F, -1F, 0F);
            builder.addVertex(3F, -1F, 0F);
            builder.addVertex(-1F, 3F, 0F);
            try (MeshData mesh = builder.buildOrThrow()) {
                CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
                GpuBufferSlice vertices = encoder.transientMemory().uploadGpu(mesh.vertexBuffer(),
                        DefaultVertexFormat.POSITION.getVertexSize(), GpuBuffer.USAGE_VERTEX);
                GpuBufferSlice uniforms = uploadUniforms(encoder, state, effect, partialTick);
                try (RenderPass pass = encoder.createRenderPass(
                        () -> "Leader sky effects", target.getColorTextureView(), Optional.empty())) {
                    pass.setPipeline(PIPELINE);
                    RenderSystem.bindDefaultUniforms(pass);
                    pass.setUniform("DynamicTransforms",
                            RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy()));
                    pass.setUniform("SkyEffects", uniforms);
                    pass.setVertexBuffer(0, vertices);
                    pass.draw(3, 1, 0, 0);
                }
            }
            return true;
        } catch (RuntimeException error) {
            loggedFailure = true;
            Client.logger.warn("Sky Effects rendering failed; using the vanilla sky", error);
            return false;
        }
    }

    private GpuBufferSlice uploadUniforms(CommandEncoder encoder, LevelRenderState state, SkyEffects effect, float partialTick) {
        double gameTime = state.gameTime + (double) partialTick;
        if (gameTime >= lastGameTime && gameTime - lastGameTime < 20D) {
            phase += (float) ((gameTime - lastGameTime) / 20D) * effect.animationSpeed();
        }
        lastGameTime = gameTime;
        var fogColor = state.cameraRenderState.fogData.color;
        Vec3 offset = cameraOffset(state.cameraRenderState.pos);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var device = RenderSystem.getDevice().getDeviceInfo();
            var data = Std140Builder.onStack(stack, 48)
                    .putVec4(phase, effect.intensity(), effect.preset().ordinal(), 0F)
                    .putVec4(fogColor.x, fogColor.y, fogColor.z, 1F)
                    .putVec4((float) offset.x, (float) offset.y, (float) offset.z, (float) offset.length());
            return encoder.transientMemory().uploadGpu(data.get(), device.limits().minUniformOffsetAlignment(),
                    GpuBuffer.USAGE_UNIFORM);
        }
    }

    private Vec3 cameraOffset(Vec3 position) {
        if (parallaxLevel.refersTo(null)) return Vec3.ZERO;
        if (parallaxOrigin == null) parallaxOrigin = position;
        return position.subtract(parallaxOrigin);
    }
}
