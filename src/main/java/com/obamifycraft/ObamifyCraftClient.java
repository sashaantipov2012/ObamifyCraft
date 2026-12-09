package com.obamifycraft;

import com.mojang.blaze3d.platform.InputConstants;
import com.obamifycraft.config.ObamifyConfig;
import com.obamifycraft.gui.ObamifySettingsScreen;
import com.obamifycraft.render.ObamifyRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ObamifyCraftClient implements ClientModInitializer {
    public static final String MOD_ID = "obamifycraft";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static ObamifyConfig config;
    private static final ObamifyRenderer RENDERER = new ObamifyRenderer();

    private static KeyMapping keyToggle;
    private static KeyMapping keySettings;

    private Level lastLevel = null;

    public static ObamifyConfig config() {
        return config;
    }

    public static ObamifyRenderer renderer() {
        return RENDERER;
    }

    @Override
    public void onInitializeClient() {
        config = ObamifyConfig.load();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(MOD_ID, "main")
        );

        keyToggle = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.obamifycraft.toggle", InputConstants.Type.KEYBOARD, InputConstants.KEY_U, category
        ));
        keySettings = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.obamifycraft.settings", InputConstants.Type.KEYBOARD, InputConstants.KEY_G, category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        LOGGER.info("ObamifyCraft initialized (v4 Depth-Cone Voronoi, High/Native default)!");
    }

    private void onClientTick(Minecraft client) {
        if (client.level != lastLevel) {
            lastLevel = client.level;
            RENDERER.resetMorph();
        }

        while (keyToggle.consumeClick()) {
            config.enabled = !config.enabled;
            config.save();
            if (config.enabled) {
                RENDERER.resetMorph();
            }
            if (client.gui != null && client.gui.hud != null) {
                client.gui.hud.setOverlayMessage(
                        Component.literal("ObamifyCraft: " + (config.enabled ? "ON" : "OFF")), false
                );
            }
        }

        while (keySettings.consumeClick()) {
            if (client.gui != null && client.gui.screen() == null) {
                client.gui.setScreen(new ObamifySettingsScreen(null));
            }
        }
    }
}
