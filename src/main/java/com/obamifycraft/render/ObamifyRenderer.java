package com.obamifycraft.render;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.SamplerCache;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.obamifycraft.ObamifyCraftClient;
import com.obamifycraft.config.ObamifyConfig;
import com.obamifycraft.core.SwapSchedule;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * 100% Blaze3D / RenderPearl (Vulkan + OpenGL + Sodium-compatible) port of our v4
 * Zero-Fluid Curl-Swirl Glide + 1-Pass Hardware Depth-Cone Voronoi Obamify pipeline.
 */
public final class ObamifyRenderer implements AutoCloseable {
    private static final int INIT_UBO_SIZE = new Std140SizeCalculator().putVec4().get();
    private static final int SWAP_UBO_SIZE = new Std140SizeCalculator().putVec4().putVec4().putVec4().get();
    private static final int INVERT_UBO_SIZE = new Std140SizeCalculator().putVec4().get();
    private static final int GLIDE_UBO_SIZE = new Std140SizeCalculator().putVec4().putVec4().get();
    private static final int CONE_UBO_SIZE = new Std140SizeCalculator().putVec4().putVec4().get();

    private static final BindGroupLayout COPY_LAYOUT = BindGroupLayout.builder()
            .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    private static final BindGroupLayout INIT_LAYOUT = BindGroupLayout.builder()
            .withUniform("InitParams", UniformType.UNIFORM_BUFFER)
            .build();

    private static final BindGroupLayout SWAP_LAYOUT = BindGroupLayout.builder()
            .withUniform("PermSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("SeedColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("TargetSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("SwapParams", UniformType.UNIFORM_BUFFER)
            .build();

    private static final BindGroupLayout INVERT_LAYOUT = BindGroupLayout.builder()
            .withUniform("PermSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("InvertParams", UniformType.UNIFORM_BUFFER)
            .build();

    private static final BindGroupLayout GLIDE_LAYOUT = BindGroupLayout.builder()
            .withUniform("PosSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("DstSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("GlideParams", UniformType.UNIFORM_BUFFER)
            .build();

    private static final BindGroupLayout CONE_LAYOUT = BindGroupLayout.builder()
            .withUniform("PosSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("DstSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("SeedColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("ConeParams", UniformType.UNIFORM_BUFFER)
            .build();

    private static final Identifier FULLSCREEN_VSH = id("core/obamify_fullscreen");

    private static final RenderPipeline COPY_PIPELINE = RenderPipeline.builder()
            .withLocation(id("pipeline/obamify_copy"))
            .withVertexShader(FULLSCREEN_VSH)
            .withFragmentShader(id("core/obamify_copy"))
            .withBindGroupLayout(COPY_LAYOUT)
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    private static final RenderPipeline BG_DEPTH_PIPELINE = RenderPipeline.builder()
            .withLocation(id("pipeline/obamify_bg_depth"))
            .withVertexShader(FULLSCREEN_VSH)
            .withFragmentShader(id("core/obamify_copy"))
            .withBindGroupLayout(COPY_LAYOUT)
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .build();

    private static final RenderPipeline INIT_PIPELINE = RenderPipeline.builder()
            .withLocation(id("pipeline/obamify_init"))
            .withVertexShader(FULLSCREEN_VSH)
            .withFragmentShader(id("core/obamify_init"))
            .withBindGroupLayout(INIT_LAYOUT)
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    private static final RenderPipeline SWAP_PIPELINE = RenderPipeline.builder()
            .withLocation(id("pipeline/obamify_swap"))
            .withVertexShader(FULLSCREEN_VSH)
            .withFragmentShader(id("core/obamify_swap"))
            .withBindGroupLayout(SWAP_LAYOUT)
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    private static final RenderPipeline INVERT_DST_PIPELINE = RenderPipeline.builder()
            .withLocation(id("pipeline/obamify_invert_dst"))
            .withVertexShader(id("core/obamify_invert_dst"))
            .withFragmentShader(id("core/obamify_invert_dst"))
            .withBindGroupLayout(INVERT_LAYOUT)
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    private static final RenderPipeline GLIDE_PIPELINE = RenderPipeline.builder()
            .withLocation(id("pipeline/obamify_glide"))
            .withVertexShader(FULLSCREEN_VSH)
            .withFragmentShader(id("core/obamify_glide"))
            .withBindGroupLayout(GLIDE_LAYOUT)
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    private static final RenderPipeline CONE_VORONOI_PIPELINE = RenderPipeline.builder()
            .withLocation(id("pipeline/obamify_cone_voronoi"))
            .withVertexShader(id("core/obamify_cone_voronoi"))
            .withFragmentShader(id("core/obamify_cone_voronoi"))
            .withBindGroupLayout(CONE_LAYOUT)
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN, true))
            .build();

    private int renderW = 0;
    private int renderH = 0;
    private int gridW = 0;
    private int gridH = 0;
    private boolean activeWideObama = false;
    private boolean targetDirty = true;

    private GpuTexture worldSnapshotTex;
    private GpuTextureView worldSnapshotView;

    private GpuTexture coneDepthTex;
    private GpuTextureView coneDepthView;

    private GpuTexture seedColorTex;
    private GpuTextureView seedColorView;

    private GpuTexture targetTex;
    private GpuTextureView targetView;

    private GpuTexture permTexA;
    private GpuTextureView permViewA;
    private GpuTexture permTexB;
    private GpuTextureView permViewB;
    private boolean permReadA = true;

    private GpuTexture dstTex;
    private GpuTextureView dstView;

    private GpuTexture posTexA;
    private GpuTextureView posViewA;
    private GpuTexture posTexB;
    private GpuTextureView posViewB;
    private boolean posReadA = true;

    private boolean initialized = false;
    private boolean loggedError = false;
    private float morphProgress = 0.0f;
    private long lastFrameNanos = 0L;
    private int frameCounter = 0;

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(ObamifyCraftClient.MOD_ID, path);
    }

    public void resetMorph() {
        morphProgress = 0.0f;
        initialized = false;
        lastFrameNanos = 0L;
    }

    public void invalidateTarget() {
        targetDirty = true;
    }

    public void renderPostWorld(RenderTarget mainTarget, boolean inMenu, ObamifyConfig cfg) {
        if (!cfg.enabled || mainTarget == null) return;
        if (inMenu && cfg.pauseInMenus) {
            lastFrameNanos = System.nanoTime();
            return;
        }

        int w = mainTarget.width;
        int h = mainTarget.height;
        if (w <= 0 || h <= 0) return;

        long now = System.nanoTime();
        float dtSec = lastFrameNanos == 0L ? (1.0f / 60.0f) : (now - lastFrameNanos) * 1e-9f;
        lastFrameNanos = now;
        dtSec = Math.max(0.0005f, Math.min(0.05f, dtSec));

        if (morphProgress < 1.0f) {
            float rate = cfg.swimSpeed / Math.max(0.5f, cfg.morphDurationSec);
            morphProgress = Math.min(1.0f, morphProgress + dtSec * rate);
        }

        try {
            GpuDevice device = RenderSystem.getDevice();
            CommandEncoder encoder = device.createCommandEncoder();
            int uboAlign = Math.max(16, device.getDeviceInfo().limits().minUniformOffsetAlignment());

            boolean resized = ensureTextures(device, encoder, w, h, cfg);
            if (!initialized || resized) {
                initializeState(encoder, mainTarget, uboAlign, cfg);
                initialized = true;
            }

            SamplerCache samplers = RenderSystem.getSamplerCache();
            GpuSampler linearClamp = samplers.getClampToEdge(FilterMode.LINEAR);
            GpuSampler nearestClamp = samplers.getClampToEdge(FilterMode.NEAREST);

            // 1. Snapshot crisp live 3D world color texture
            encoder.copyTextureToTexture(
                    mainTarget.getColorTexture(), worldSnapshotTex,
                    0, 0, 0, 0, 0, w, h
            );

            // 2. Sample live colors -> seedColorTex (gridW x gridH)
            try (RenderPass pass = encoder.createRenderPass(
                    () -> "Obamify Sample Colors", RenderPassLayouts.COLOR_ONLY, seedColorView
            )) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(COPY_PIPELINE, pass.activeSubpass()));
                pass.setUniform("InSampler", worldSnapshotView, linearClamp);
                pass.draw(3, 1, 0, 0);
            }

            // 3. Persistent exact-Obamify swaps (adaptive pass budget per quality tier)
            int passCount = cfg.quality.passesPerFrame;
            int seed = 12345 + (frameCounter % 64) * 7919;
            frameCounter++;
            List<SwapSchedule.Pass> passes = SwapSchedule.generate(
                    gridW, gridH, passCount, cfg.proximityImportance, true, seed
            );
            float coordScale = 128.0f / Math.min(gridW, gridH);
            runSwapPasses(encoder, passes, cfg.proximityImportance, coordScale, cfg.stabilityThreshold, nearestClamp, uboAlign);

            // 4. Invert permTex[dst] = src -> dstTex[src] = dstNorm
            int totalCells = gridW * gridH;
            GpuBufferSlice invertUbo = uploadVec4Ubo(encoder, INVERT_UBO_SIZE, uboAlign, gridW, gridH, 0.0f, 0.0f);
            try (RenderPass pass = encoder.createRenderPass(
                    () -> "Obamify Invert Dst", RenderPassLayouts.COLOR_ONLY, dstView
            )) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(INVERT_DST_PIPELINE, pass.activeSubpass()));
                pass.setUniform("PermSampler", currentPermView(), nearestClamp);
                pass.setUniform("InvertParams", invertUbo);
                pass.draw(6, totalCells, 0, 0);
            }

            // 5. 1-Pass Zero-Fluid Curl-Swirl Exponential Glide (smooth flowing live morph)
            float cellW = (float) w / gridW;
            float cellH = (float) h / gridH;
            float cellSize = Math.max(cellW, cellH);
            float glideRate = (morphProgress > 0.85f ? 3.2f : 9.0f) * cfg.swimSpeed;
            float alpha = 1.0f - (float) Math.exp(-glideRate * dtSec);
            float swirlAmp = cellSize * 3.8f;

            GpuBufferSlice glideUbo = uploadTwoVec4Ubo(
                    encoder, GLIDE_UBO_SIZE, uboAlign,
                    gridW, gridH, w, h,
                    morphProgress, alpha, swirlAmp, 1.0f
            );
            GpuTextureView posSrc = currentPosView();
            GpuTextureView posDst = nextPosView();
            try (RenderPass pass = encoder.createRenderPass(
                    () -> "Obamify Curl-Swirl Glide", RenderPassLayouts.COLOR_ONLY, posDst
            )) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(GLIDE_PIPELINE, pass.activeSubpass()));
                pass.setUniform("PosSampler", posSrc, nearestClamp);
                pass.setUniform("DstSampler", dstView, nearestClamp);
                pass.setUniform("GlideParams", glideUbo);
                pass.draw(3, 1, 0, 0);
            }
            posReadA = !posReadA;

            // 6. 1-Pass Hardware Depth-Cone Voronoi straight onto mainRenderTarget
            // Untouched background cells are vertex-culled -> 100% native Minecraft outside Obama!
            float swirlEnv = (float) Math.sin(Math.PI * morphProgress);
            float baseSettled = cellSize <= 1.5f ? 0.72f : 0.95f;
            float movedHalfR = (1.65f + 1.10f * swirlEnv) * cellSize;
            float settledHalfR = (baseSettled + (2.40f - baseSettled) * swirlEnv) * cellSize;
            float maxR = Math.max(movedHalfR, settledHalfR);
            float invMaxDistSq = 1.0f / (2.0f * maxR * maxR + 1.0f);

            GpuBufferSlice coneUbo = uploadTwoVec4Ubo(
                    encoder, CONE_UBO_SIZE, uboAlign,
                    gridW, gridH, w, h,
                    movedHalfR, settledHalfR, invMaxDistSq, 0.0f
            );

            try (RenderPass pass = encoder.createRenderPass(
                    () -> "Obamify 1-Pass Depth-Cone Voronoi",
                    RenderPassLayouts.COLOR_DEPTH,
                    mainTarget.getColorTextureView(),
                    Optional.empty(),
                    coneDepthView,
                    OptionalDouble.of(1.0)
            )) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(BG_DEPTH_PIPELINE, pass.activeSubpass()));
                pass.setUniform("InSampler", worldSnapshotView, nearestClamp);
                pass.draw(3, 1, 0, 0);

                pass.setPipeline(RenderSystem.getCompiledPipeline(CONE_VORONOI_PIPELINE, pass.activeSubpass()));
                pass.setUniform("PosSampler", currentPosView(), nearestClamp);
                pass.setUniform("DstSampler", dstView, nearestClamp);
                pass.setUniform("SeedColorSampler", seedColorView, nearestClamp);
                pass.setUniform("ConeParams", coneUbo);
                pass.draw(6, totalCells, 0, 0);
            }
            loggedError = false;
        } catch (Exception e) {
            if (!loggedError) {
                ObamifyCraftClient.LOGGER.error("ObamifyCraft render error", e);
                loggedError = true;
            }
        }
    }

    private void initializeState(CommandEncoder encoder, RenderTarget mainTarget, int uboAlign, ObamifyConfig cfg) {
        SamplerCache samplers = RenderSystem.getSamplerCache();
        GpuSampler linearClamp = samplers.getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearestClamp = samplers.getClampToEdge(FilterMode.NEAREST);

        encoder.copyTextureToTexture(
                mainTarget.getColorTexture(), worldSnapshotTex,
                0, 0, 0, 0, 0, renderW, renderH
        );

        try (RenderPass pass = encoder.createRenderPass(
                () -> "Obamify Init Sample", RenderPassLayouts.COLOR_ONLY, seedColorView
        )) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(COPY_PIPELINE, pass.activeSubpass()));
            pass.setUniform("InSampler", worldSnapshotView, linearClamp);
            pass.draw(3, 1, 0, 0);
        }

        runInitPass(encoder, permViewA, 0.0f, uboAlign);
        permReadA = true;
        runInitPass(encoder, posViewA, 1.0f, uboAlign);
        posReadA = true;

        List<SwapSchedule.Pass> seedPasses = SwapSchedule.generate(
                gridW, gridH, cfg.quality.initialSeedPasses, cfg.proximityImportance, true, 12345
        );
        float coordScale = 128.0f / Math.min(gridW, gridH);
        runSwapPasses(encoder, seedPasses, cfg.proximityImportance, coordScale, 0.0f, nearestClamp, uboAlign);
    }

    private void runInitPass(CommandEncoder encoder, GpuTextureView dst, float mode, int uboAlign) {
        GpuBufferSlice ubo = uploadVec4Ubo(encoder, INIT_UBO_SIZE, uboAlign, gridW, gridH, mode, 0.0f);
        try (RenderPass pass = encoder.createRenderPass(
                () -> "Obamify Init State", RenderPassLayouts.COLOR_ONLY, dst
        )) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(INIT_PIPELINE, pass.activeSubpass()));
            pass.setUniform("InitParams", ubo);
            pass.draw(3, 1, 0, 0);
        }
    }

    private void runSwapPasses(
            CommandEncoder encoder,
            List<SwapSchedule.Pass> passes,
            float proxImportance,
            float coordScale,
            float minImprove,
            GpuSampler nearestClamp,
            int uboAlign
    ) {
        for (SwapSchedule.Pass p : passes) {
            GpuBufferSlice ubo = uploadSwapUbo(
                    encoder, uboAlign,
                    gridW, gridH, p.dx(), p.dy(),
                    p.majorAxis(), p.phaseShift(), proxImportance, coordScale,
                    minImprove
            );
            GpuTextureView src = currentPermView();
            GpuTextureView dst = nextPermView();
            try (RenderPass pass = encoder.createRenderPass(
                    () -> "Obamify Swap", RenderPassLayouts.COLOR_ONLY, dst
            )) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(SWAP_PIPELINE, pass.activeSubpass()));
                pass.setUniform("PermSampler", src, nearestClamp);
                pass.setUniform("SeedColorSampler", seedColorView, nearestClamp);
                pass.setUniform("TargetSampler", targetView, nearestClamp);
                pass.setUniform("SwapParams", ubo);
                pass.draw(3, 1, 0, 0);
            }
            permReadA = !permReadA;
        }
    }

    private boolean ensureTextures(
            GpuDevice device,
            CommandEncoder encoder,
            int w,
            int h,
            ObamifyConfig cfg
    ) {
        int gw;
        int gh;
        if (cfg.quality.targetCells <= 0) {
            gw = w;
            gh = h;
        } else {
            double aspect = (double) w / Math.max(1, h);
            int targetCells = cfg.quality.targetCells;
            gw = (int) Math.round(Math.sqrt(targetCells * aspect));
            gh = (int) Math.round(gw / aspect);
            gw = Math.max(32, Math.min(w, Math.round(gw / 8.0f) * 8));
            gh = Math.max(32, Math.min(h, Math.round(gh / 8.0f) * 8));
        }

        boolean needResize = (w != renderW || h != renderH || gw != gridW || gh != gridH || worldSnapshotTex == null);
        boolean needTarget = needResize || targetDirty || cfg.wideObama != activeWideObama;

        if (needResize) {
            closeTextures();
            renderW = w;
            renderH = h;
            gridW = gw;
            gridH = gh;

            int colorUsage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST;
            int snapUsage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST;
            int depthUsage = GpuTexture.USAGE_RENDER_ATTACHMENT;

            worldSnapshotTex = device.createTexture("Obamify World Snapshot", snapUsage, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
            worldSnapshotView = device.createTextureView(worldSnapshotTex);

            coneDepthTex = device.createTexture("Obamify Cone Depth", depthUsage, GpuFormat.D32_FLOAT, w, h, 1, 1);
            coneDepthView = device.createTextureView(coneDepthTex);

            seedColorTex = device.createTexture("Obamify Seed Colors", colorUsage, GpuFormat.RGBA8_UNORM, gw, gh, 1, 1);
            seedColorView = device.createTextureView(seedColorTex);

            targetTex = device.createTexture("Obamify Target", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM, gw, gh, 1, 1);
            targetView = device.createTextureView(targetTex);

            permTexA = device.createTexture("Obamify Perm A", colorUsage, GpuFormat.RGBA8_UNORM, gw, gh, 1, 1);
            permViewA = device.createTextureView(permTexA);
            permTexB = device.createTexture("Obamify Perm B", colorUsage, GpuFormat.RGBA8_UNORM, gw, gh, 1, 1);
            permViewB = device.createTextureView(permTexB);

            dstTex = device.createTexture("Obamify Dst", colorUsage, GpuFormat.RGBA8_UNORM, gw, gh, 1, 1);
            dstView = device.createTextureView(dstTex);

            posTexA = device.createTexture("Obamify Pos A", colorUsage, GpuFormat.RGBA8_UNORM, gw, gh, 1, 1);
            posViewA = device.createTextureView(posTexA);
            posTexB = device.createTexture("Obamify Pos B", colorUsage, GpuFormat.RGBA8_UNORM, gw, gh, 1, 1);
            posViewB = device.createTextureView(posTexB);

            ObamifyCraftClient.LOGGER.info("ObamifyCraft initialized GPU grid {}x{} ({} cells) for {}x{} viewport",
                    gw, gh, gw * gh, w, h);
        }

        if (needTarget) {
            TargetTextureLoader.uploadTarget(encoder, targetTex, gridW, gridH, cfg.wideObama);
            activeWideObama = cfg.wideObama;
            targetDirty = false;
        }

        return needResize;
    }

    private GpuBufferSlice uploadVec4Ubo(CommandEncoder encoder, int size, int align, float x, float y, float z, float w) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Std140Builder b = Std140Builder.onStack(stack, size);
            b.putVec4(x, y, z, w);
            return encoder.transientMemory().uploadGpu(b.get(), align, GpuBuffer.USAGE_UNIFORM);
        }
    }

    private GpuBufferSlice uploadTwoVec4Ubo(
            CommandEncoder encoder, int size, int align,
            float x0, float y0, float z0, float w0,
            float x1, float y1, float z1, float w1
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Std140Builder b = Std140Builder.onStack(stack, size);
            b.putVec4(x0, y0, z0, w0);
            b.putVec4(x1, y1, z1, w1);
            return encoder.transientMemory().uploadGpu(b.get(), align, GpuBuffer.USAGE_UNIFORM);
        }
    }

    private GpuBufferSlice uploadThreeVec4Ubo(
            CommandEncoder encoder, int size, int align,
            float x0, float y0, float z0, float w0,
            float x1, float y1, float z1, float w1,
            float x2, float y2, float z2, float w2
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Std140Builder b = Std140Builder.onStack(stack, size);
            b.putVec4(x0, y0, z0, w0);
            b.putVec4(x1, y1, z1, w1);
            b.putVec4(x2, y2, z2, w2);
            return encoder.transientMemory().uploadGpu(b.get(), align, GpuBuffer.USAGE_UNIFORM);
        }
    }

    private GpuBufferSlice uploadSwapUbo(
            CommandEncoder encoder, int align,
            float gw, float gh, float dx, float dy,
            float majorAxis, float phaseShift, float prox, float coordScale,
            float minImprove
    ) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Std140Builder b = Std140Builder.onStack(stack, SWAP_UBO_SIZE);
            b.putVec4(gw, gh, dx, dy);
            b.putVec4(majorAxis, phaseShift, prox, coordScale);
            b.putVec4(minImprove, 0.0f, 0.0f, 0.0f);
            return encoder.transientMemory().uploadGpu(b.get(), align, GpuBuffer.USAGE_UNIFORM);
        }
    }

    private GpuTextureView currentPermView() {
        return permReadA ? permViewA : permViewB;
    }

    private GpuTextureView nextPermView() {
        return permReadA ? permViewB : permViewA;
    }

    private GpuTextureView currentPosView() {
        return posReadA ? posViewA : posViewB;
    }

    private GpuTextureView nextPosView() {
        return posReadA ? posViewB : posViewA;
    }

    private void closeTextures() {
        closeQuiet(worldSnapshotView); worldSnapshotView = null;
        closeQuiet(worldSnapshotTex); worldSnapshotTex = null;
        closeQuiet(coneDepthView); coneDepthView = null;
        closeQuiet(coneDepthTex); coneDepthTex = null;
        closeQuiet(seedColorView); seedColorView = null;
        closeQuiet(seedColorTex); seedColorTex = null;
        closeQuiet(targetView); targetView = null;
        closeQuiet(targetTex); targetTex = null;
        closeQuiet(permViewA); permViewA = null;
        closeQuiet(permTexA); permTexA = null;
        closeQuiet(permViewB); permViewB = null;
        closeQuiet(permTexB); permTexB = null;
        closeQuiet(dstView); dstView = null;
        closeQuiet(dstTex); dstTex = null;
        closeQuiet(posViewA); posViewA = null;
        closeQuiet(posTexA); posTexA = null;
        closeQuiet(posViewB); posViewB = null;
        closeQuiet(posTexB); posTexB = null;
    }

    private static void closeQuiet(AutoCloseable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void close() {
        closeTextures();
        renderW = 0;
        renderH = 0;
        gridW = 0;
        gridH = 0;
        initialized = false;
    }
}
