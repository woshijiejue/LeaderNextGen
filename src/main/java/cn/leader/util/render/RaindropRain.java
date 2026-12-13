package cn.leader.util.render;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

public final class RaindropRain {
    private static final RenderPipeline DEPTH = create(true);
    private static final RenderPipeline TRANSLUCENT = create(false);

    private static RenderPipeline create(boolean depthWrite) {
        return RenderPipeline.builder(RenderPipelines.WEATHER_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("leadernextgen",
                        depthWrite ? "pipeline/light_rain_depth" : "pipeline/light_rain"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("leadernextgen", "core/light_rain"))
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, depthWrite))
                .build();
    }

    public static RenderPipeline pipeline(RenderPipeline original) {
        if (original == RenderPipelines.WEATHER_DEPTH_WRITE) return DEPTH;
        if (original == RenderPipelines.WEATHER_NO_DEPTH_WRITE) return TRANSLUCENT;
        return original;
    }

    public static boolean keepColumn(int x, int z, float density) {
        int hash = x * 0x9E3779B9 ^ Integer.rotateLeft(z * 0x85EBCA6B, 13);
        hash ^= hash >>> 16;
        hash *= 0x7FEB352D;
        hash ^= hash >>> 15;
        return Integer.reverse(hash) >>> 16 < density * 65536F;
    }

    private RaindropRain() {}
}
