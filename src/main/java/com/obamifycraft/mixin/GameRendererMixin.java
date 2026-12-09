package com.obamifycraft.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.obamifycraft.ObamifyCraftClient;
import com.obamifycraft.config.ObamifyConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks right after 3D world rendering (and before first-person held hand & 2D HUD/menus).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private RenderTarget mainRenderTarget;

    @Inject(method = "render3dHud", at = @At("HEAD"))
    private void obamifycraft$beforeHand(CallbackInfo ci) {
        ObamifyConfig cfg = ObamifyCraftClient.config();
        if (cfg != null && !cfg.affectHeldHand) {
            obamifycraft$applyEffect(cfg);
        }
    }

    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void obamifycraft$afterHand(CallbackInfo ci) {
        ObamifyConfig cfg = ObamifyCraftClient.config();
        if (cfg != null && cfg.affectHeldHand) {
            obamifycraft$applyEffect(cfg);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void obamifycraft$onClose(CallbackInfo ci) {
        ObamifyCraftClient.renderer().close();
    }

    private void obamifycraft$applyEffect(ObamifyConfig cfg) {
        if (this.minecraft.level == null) return;
        boolean inMenu = this.minecraft.gui.screen() != null;
        ObamifyCraftClient.renderer().renderPostWorld(this.mainRenderTarget, inMenu, cfg);
    }
}
