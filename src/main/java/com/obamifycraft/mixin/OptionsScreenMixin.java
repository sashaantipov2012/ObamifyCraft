package com.obamifycraft.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.obamifycraft.gui.ObamifySettingsScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds a clean native "ObamifyCraft..." button inside Minecraft's Options menu
 * (Esc -> Options -> ObamifyCraft...) with zero external mod dependencies.
 */
@Mixin(OptionsScreen.class)
public abstract class OptionsScreenMixin extends Screen {
    protected OptionsScreenMixin(Component title) {
        super(title);
    }

    @Inject(
            method = "init",
            require = 0,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/layouts/HeaderAndFooterLayout;addToContents(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;"
            )
    )
    private void obamifycraft$addOptionsButton(CallbackInfo ci, @Local GridLayout.RowHelper helper) {
        helper.addChild(
                Button.builder(
                        Component.literal("ObamifyCraft"),
                        btn -> this.minecraft.gui.setScreen(new ObamifySettingsScreen(this))
                ).width(308).build(),
                2
        );
    }
}
