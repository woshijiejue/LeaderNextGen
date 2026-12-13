package cn.leader.ui.skia;

import cn.leader.util.IMinecraft;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import org.jetbrains.skija.*;
import org.lwjgl.opengl.*;

public class Skia implements IMinecraft {
    private static final float[] OPAQUE_ALPHA = {0F, 0F, 0F, 1F};
    public BackendRenderTarget renderTarget;
    public DirectContext context;
    public Surface surface;
    public Canvas canvas;

    private int fbo = -1;
    private int stencilBuffer = -1;
    private int lastWidth = -1;
    private int lastHeight = -1;
    private int lastTexId = -1;

    private final int[] savedViewport = new int[4];
    private final int[] savedScissor = new int[4];
    private final int[] savedState = new int[19];
    private int[][] savedColorMasks;
    private boolean[] savedBlend;
    private int[] savedTextures;
    private int[] savedSamplers;
    private final boolean[] savedCaps = new boolean[5];

    public int getWidth() {
        return lastWidth;
    }

    public int getHeight() {
        return lastHeight;
    }

    public boolean isAvailable() {
        return currentTexture() != null;
    }

    private GlTexture currentTexture() {
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        if (target == null) return null;
        GpuTexture texture = target.getColorTexture();
        return texture instanceof GlTexture glTexture ? glTexture : null;
    }

    private void createSurface(int width, int height, int texId) {
        if (surface != null) {
            surface.close();
        }
        if (renderTarget != null) {
            renderTarget.close();
        }

        if (fbo == -1) {
            fbo = GL30.glGenFramebuffers();
            stencilBuffer = GL30.glGenRenderbuffers();
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texId, 0);
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, stencilBuffer);
        if (lastWidth != width || lastHeight != height) {
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_STENCIL_INDEX8, width, height);
        }
        GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER, stencilBuffer);
        int stencilBits = 8;
        if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER, 0);
            stencilBits = 0;
        }
        context.resetGLAll();
        renderTarget = BackendRenderTarget.makeGL(width, height, 0, stencilBits, fbo, GL11.GL_RGBA8);
        surface = Surface.makeFromBackendRenderTarget(context, renderTarget, SurfaceOrigin.BOTTOM_LEFT, SurfaceColorFormat.RGBA_8888, ColorSpace.getSRGB());
        canvas = surface.getCanvas();

        lastWidth = width;
        lastHeight = height;
        lastTexId = texId;
    }

    private void saveState() {
        if (savedTextures == null) {
            int units = GL11.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS);
            savedTextures = new int[units];
            savedSamplers = new int[units];
            int buffers = GL11.glGetInteger(GL20.GL_MAX_DRAW_BUFFERS);
            savedColorMasks = new int[buffers][4];
            savedBlend = new boolean[buffers];
        }

        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, savedScissor);
        for (int buffer = 0; buffer < savedColorMasks.length; buffer++) {
            GL30.glGetIntegeri_v(GL11.GL_COLOR_WRITEMASK, buffer, savedColorMasks[buffer]);
            savedBlend[buffer] = GL30.glIsEnabledi(GL11.GL_BLEND, buffer);
        }
        savedState[0] = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        savedState[1] = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        savedState[2] = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        savedState[3] = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        savedState[4] = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        savedState[5] = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        for (int unit = 0; unit < savedTextures.length; unit++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            savedTextures[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            savedSamplers[unit] = GL30.glGetIntegeri(GL33.GL_SAMPLER_BINDING, unit);
        }
        savedState[6] = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        savedState[7] = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        savedState[8] = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        savedState[9] = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        savedState[10] = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        savedState[11] = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        savedState[12] = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        savedState[13] = GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK);
        savedState[14] = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        savedState[15] = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        savedState[16] = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        savedState[17] = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        savedState[18] = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        savedCaps[0] = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        savedCaps[1] = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        savedCaps[2] = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        savedCaps[3] = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        savedCaps[4] = GL11.glIsEnabled(GL30.GL_FRAMEBUFFER_SRGB);
    }

    private static void setCap(int cap, boolean enabled) {
        if (enabled) {
            GL11.glEnable(cap);
        } else {
            GL11.glDisable(cap);
        }
    }

    private void restoreState() {
        GL20.glUseProgram(savedState[0]);
        GL30.glBindVertexArray(savedState[1]);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, savedState[2]);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, savedState[3]);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, savedState[4]);
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, savedState[6]);
        for (int unit = 0; unit < savedTextures.length; unit++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedTextures[unit]);
            GL33.glBindSampler(unit, savedSamplers[unit]);
        }
        GL13.glActiveTexture(savedState[5]);
        GL14.glBlendFuncSeparate(savedState[7], savedState[8], savedState[9], savedState[10]);
        GL20.glBlendEquationSeparate(savedState[11], savedState[12]);
        GL11.glDepthMask(savedState[13] != 0);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, savedState[14]);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, savedState[15]);
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, savedState[16]);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, savedState[17]);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, savedState[18]);
        setCap(GL11.GL_STENCIL_TEST, savedCaps[0]);
        setCap(GL11.GL_DEPTH_TEST, savedCaps[1]);
        setCap(GL11.GL_CULL_FACE, savedCaps[2]);
        GL11.glScissor(savedScissor[0], savedScissor[1], savedScissor[2], savedScissor[3]);
        setCap(GL11.GL_SCISSOR_TEST, savedCaps[3]);
        setCap(GL30.GL_FRAMEBUFFER_SRGB, savedCaps[4]);
        for (int buffer = 0; buffer < savedColorMasks.length; buffer++) {
            int[] mask = savedColorMasks[buffer];
            GL30.glColorMaski(buffer, mask[0] != 0, mask[1] != 0, mask[2] != 0, mask[3] != 0);
            if (savedBlend[buffer]) GL30.glEnablei(GL11.GL_BLEND, buffer);
            else GL30.glDisablei(GL11.GL_BLEND, buffer);
        }
        GL11.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3]);
    }

    public void beginFrame() {
        RenderSystem.assertOnRenderThread();
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        GlTexture texture = (GlTexture) target.getColorTexture();
        saveState();
        try {
            prepareSurface(target.width, target.height, texture.glId());
        } catch (RuntimeException | Error error) {
            restoreState();
            throw error;
        }
    }

    private void prepareSurface(int width, int height, int texId) {
        GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);

        if (context == null) context = DirectContext.makeGL();
        if (surface == null || lastWidth != width || lastHeight != height || lastTexId != texId) {
            createSurface(width, height, texId);
        }
        context.resetGLAll();
        // Minecraft has drawn into the wrapped attachment since the previous Skia pass.
        surface.notifyContentWillChange(ContentChangeMode.RETAIN);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL11.glViewport(0, 0, lastWidth, lastHeight);
        GL30.glColorMaski(0, false, false, false, true);
        GL30.glClearBufferfv(GL11.GL_COLOR, 0, OPAQUE_ALPHA);
        GL30.glColorMaski(0, true, true, true, true);
        context.resetGLAll();
    }

    public void endFrame() {
        RenderSystem.assertOnRenderThread();

        try {
            if (surface != null) surface.flushAndSubmit();
        } finally {
            restoreState();
        }
    }

    public void cleanup() {
        if (surface != null) {
            surface.close();
        }
        if (renderTarget != null) {
            renderTarget.close();
        }
        if (context != null) {
            context.abandon();
        }
        if (fbo != -1) {
            GL30.glDeleteFramebuffers(fbo);
        }
        if (stencilBuffer != -1) {
            GL30.glDeleteRenderbuffers(stencilBuffer);
        }

        surface = null;
        renderTarget = null;
        context = null;
        canvas = null;
        fbo = -1;
        stencilBuffer = -1;
        lastWidth = -1;
        lastHeight = -1;
        lastTexId = -1;
    }
}
