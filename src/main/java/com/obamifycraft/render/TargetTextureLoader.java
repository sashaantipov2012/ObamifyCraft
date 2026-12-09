package com.obamifycraft.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.obamifycraft.ObamifyCraftClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Loads bundled MIT obama_target.png + obama_weights.png or a user-uploaded custom target image
 * saved at config/obamifycraft_target.png (supporting PNG, JPG, JPEG, BMP, GIF).
 *
 * - Default Obama is strictly masked to obama_weights.png (zero office wall bleed).
 * - Custom transparent PNGs automatically use their alpha channel as the mask!
 * - Custom opaque images use full weight inside the target framing (1:1 or Wide Obama).
 */
public final class TargetTextureLoader {
    private static final Identifier DEFAULT_TARGET_ID =
            Identifier.fromNamespaceAndPath(ObamifyCraftClient.MOD_ID, "textures/obama_target.png");
    private static final Identifier DEFAULT_WEIGHTS_ID =
            Identifier.fromNamespaceAndPath(ObamifyCraftClient.MOD_ID, "textures/obama_weights.png");

    public static final Path CUSTOM_TARGET_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("obamifycraft_target.png");
    public static final Path CUSTOM_WEIGHTS_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("obamifycraft_weights.png");

    private TargetTextureLoader() {}

    public static boolean hasCustomTarget() {
        return Files.exists(CUSTOM_TARGET_PATH);
    }

    private static final int MAX_CUSTOM_DIM = 1024;

    /**
     * Imports any PNG/JPG/BMP/GIF image into config/obamifycraft_target.png cleanly as RGBA PNG,
     * downscaling oversized photos (e.g. 4K/12MP) to max 1024px so uploads & resizes stay instant.
     */
    public static boolean importCustomImage(Path sourcePath) {
        if (sourcePath == null || !Files.isRegularFile(sourcePath)) {
            return false;
        }
        try {
            Files.createDirectories(CUSTOM_TARGET_PATH.getParent());
            BufferedImage src = ImageIO.read(sourcePath.toFile());
            if (src != null) {
                int sw = src.getWidth();
                int sh = src.getHeight();
                int dw = sw;
                int dh = sh;
                if (sw > MAX_CUSTOM_DIM || sh > MAX_CUSTOM_DIM) {
                    double scale = (double) MAX_CUSTOM_DIM / Math.max(sw, sh);
                    dw = Math.max(1, (int) Math.round(sw * scale));
                    dh = Math.max(1, (int) Math.round(sh * scale));
                }
                BufferedImage rgba = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = rgba.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(src, 0, 0, dw, dh, null);
                g.dispose();
                ImageIO.write(rgba, "png", CUSTOM_TARGET_PATH.toFile());
                Files.deleteIfExists(CUSTOM_WEIGHTS_PATH);
                return true;
            }
            // Fallback for PNGs if ImageIO returns null
            try (InputStream in = Files.newInputStream(sourcePath);
                 NativeImage nativeImg = NativeImage.read(in)) {
                int sw = nativeImg.getWidth();
                int sh = nativeImg.getHeight();
                if (sw > MAX_CUSTOM_DIM || sh > MAX_CUSTOM_DIM) {
                    double scale = (double) MAX_CUSTOM_DIM / Math.max(sw, sh);
                    int dw = Math.max(1, (int) Math.round(sw * scale));
                    int dh = Math.max(1, (int) Math.round(sh * scale));
                    try (NativeImage resized = new NativeImage(NativeImage.Format.RGBA, dw, dh, false)) {
                        nativeImg.resizeSubRectTo(0, 0, sw, sh, resized);
                        resized.writeToFile(CUSTOM_TARGET_PATH);
                    }
                } else {
                    nativeImg.writeToFile(CUSTOM_TARGET_PATH);
                }
                Files.deleteIfExists(CUSTOM_WEIGHTS_PATH);
                return true;
            }
        } catch (Exception e) {
            ObamifyCraftClient.LOGGER.error("Failed to import custom target image: {}", sourcePath, e);
            return false;
        }
    }

    public static void clearCustomTarget() {
        try {
            Files.deleteIfExists(CUSTOM_TARGET_PATH);
            Files.deleteIfExists(CUSTOM_WEIGHTS_PATH);
        } catch (IOException e) {
            ObamifyCraftClient.LOGGER.warn("Failed to remove custom target image", e);
        }
    }

    public static void uploadTarget(
            CommandEncoder encoder,
            GpuTexture targetTexture,
            int gridW,
            int gridH,
            boolean wideObama
    ) {
        NativeImage targetImg = null;
        NativeImage weightsImg = null;
        try {
            boolean usingCustom = Files.exists(CUSTOM_TARGET_PATH);
            targetImg = usingCustom ? readFromFile(CUSTOM_TARGET_PATH) : readFromResource(DEFAULT_TARGET_ID);
            if (targetImg == null) {
                ObamifyCraftClient.LOGGER.error("Failed to load Obamify target image!");
                return;
            }
            if (Files.exists(CUSTOM_WEIGHTS_PATH)) {
                weightsImg = readFromFile(CUSTOM_WEIGHTS_PATH);
            } else if (!usingCustom) {
                weightsImg = readFromResource(DEFAULT_WEIGHTS_ID);
            }

            try (NativeImage baked = rasterize(targetImg, weightsImg, gridW, gridH, wideObama)) {
                baked.writeToGpuTexture(encoder, targetTexture);
            }
        } catch (Exception e) {
            ObamifyCraftClient.LOGGER.error("Error uploading Obamify target texture", e);
        } finally {
            if (targetImg != null) targetImg.close();
            if (weightsImg != null) weightsImg.close();
        }
    }

    private static NativeImage readFromFile(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return NativeImage.read(in);
        }
    }

    private static NativeImage readFromResource(Identifier id) throws IOException {
        Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(id);
        if (res.isPresent()) {
            try (InputStream in = res.get().open()) {
                return NativeImage.read(in);
            }
        }
        String cp = "/assets/" + id.getNamespace() + "/" + id.getPath();
        try (InputStream in = TargetTextureLoader.class.getResourceAsStream(cp)) {
            if (in != null) {
                return NativeImage.read(in);
            }
        }
        return null;
    }

    private static NativeImage rasterize(
            NativeImage src,
            NativeImage weights,
            int gridW,
            int gridH,
            boolean wideObama
    ) {
        int tw = src.getWidth();
        int th = src.getHeight();
        int ox = 0;
        int oy = 0;
        int dw = gridW;
        int dh = gridH;

        if (!wideObama) {
            double scale = Math.min((double) gridW / tw, (double) gridH / th);
            dw = Math.max(1, (int) Math.round(tw * scale));
            dh = Math.max(1, (int) Math.round(th * scale));
            ox = (gridW - dw) / 2;
            oy = (gridH - dh) / 2;
        }

        NativeImage out = new NativeImage(NativeImage.Format.RGBA, gridW, gridH, false);

        for (int y = 0; y < gridH; y++) {
            int dstY = gridH - 1 - y;
            for (int x = 0; x < gridW; x++) {
                boolean inside = x >= ox && x < ox + dw && y >= oy && y < oy + dh;
                double u = inside
                        ? (x - ox + 0.5) / dw
                        : (x < ox ? 0.02 : (x >= ox + dw ? 0.98 : (x - ox + 0.5) / dw));
                double v = inside
                        ? (y - oy + 0.5) / dh
                        : (y < oy ? 0.02 : (y >= oy + dh ? 0.98 : (y - oy + 0.5) / dh));

                int argbSample = sampleBilinearArgb(src, u, v);
                int aSrc = (argbSample >>> 24) & 0xFF;
                int r = (argbSample >> 16) & 0xFF;
                int g = (argbSample >> 8) & 0xFF;
                int b = argbSample & 0xFF;

                int weight;
                if (weights != null) {
                    if (!inside) {
                        weight = 0;
                    } else {
                        int wSample = sampleBilinearArgb(weights, u, v);
                        int raw = (wSample >> 16) & 0xFF;
                        // Strictly mask to obama_weights.png face/head silhouette (zero wall bleed)
                        weight = raw <= 12 ? 0 : raw;
                    }
                } else {
                    // Custom image: use alpha channel automatically if transparent, else full 255 inside framing
                    weight = inside ? (aSrc <= 12 ? 0 : aSrc) : 0;
                }

                int argb = (weight << 24) | (r << 16) | (g << 8) | b;
                out.setPixel(x, dstY, argb);
            }
        }
        return out;
    }

    private static int sampleBilinearArgb(NativeImage img, double u, double v) {
        int w = img.getWidth();
        int h = img.getHeight();
        double fx = Math.max(0.0, Math.min(w - 1.0, u * w - 0.5));
        double fy = Math.max(0.0, Math.min(h - 1.0, v * h - 0.5));
        int x0 = (int) Math.floor(fx);
        int y0 = (int) Math.floor(fy);
        int x1 = Math.min(w - 1, x0 + 1);
        int y1 = Math.min(h - 1, y0 + 1);
        double tx = fx - x0;
        double ty = fy - y0;

        int p00 = img.getPixel(x0, y0);
        int p10 = img.getPixel(x1, y0);
        int p01 = img.getPixel(x0, y1);
        int p11 = img.getPixel(x1, y1);

        int a = bilerp((p00 >>> 24) & 0xFF, (p10 >>> 24) & 0xFF, (p01 >>> 24) & 0xFF, (p11 >>> 24) & 0xFF, tx, ty);
        int r = bilerp((p00 >> 16) & 0xFF, (p10 >> 16) & 0xFF, (p01 >> 16) & 0xFF, (p11 >> 16) & 0xFF, tx, ty);
        int g = bilerp((p00 >> 8) & 0xFF, (p10 >> 8) & 0xFF, (p01 >> 8) & 0xFF, (p11 >> 8) & 0xFF, tx, ty);
        int b = bilerp(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF, tx, ty);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int bilerp(int c00, int c10, int c01, int c11, double tx, double ty) {
        double top = c00 + (c10 - c00) * tx;
        double bot = c01 + (c11 - c01) * tx;
        return Math.max(0, Math.min(255, (int) Math.round(top + (bot - top) * ty)));
    }
}
