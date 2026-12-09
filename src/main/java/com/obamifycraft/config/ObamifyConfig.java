package com.obamifycraft.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.obamifycraft.ObamifyCraftClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public class ObamifyConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("obamifycraft.json");

    public static final int MIN_PROXIMITY = 1;
    public static final int MAX_PROXIMITY = 60;

    public enum Quality {
        LOW(55_000, 48, 120, "Low"),
        MEDIUM(125_000, 40, 100, "Medium"),
        HIGH(0, 16, 40, "High");

        public final int targetCells; // 0 = exact native 1:1 viewport resolution
        public final int passesPerFrame;
        public final int initialSeedPasses;
        public final String label;

        Quality(int targetCells, int passesPerFrame, int initialSeedPasses, String label) {
            this.targetCells = targetCells;
            this.passesPerFrame = passesPerFrame;
            this.initialSeedPasses = initialSeedPasses;
            this.label = label;
        }
    }

    public boolean enabled = true;
    public Quality quality = Quality.MEDIUM;
    public boolean wideObama = false;
    public int proximityImportance = 13;
    public String customImageName = null;

    // Advanced tuning (editable in config/obamifycraft.json)
    public float swimSpeed = 1.0f;
    public float stabilityThreshold = 5000.0f;
    public float morphDurationSec = 3.5f;
    public boolean pauseInMenus = false;
    public boolean affectHeldHand = false;

    public void resetToDefaults() {
        enabled = true;
        quality = Quality.MEDIUM;
        wideObama = false;
        proximityImportance = 13;
        customImageName = null;
        swimSpeed = 1.0f;
        stabilityThreshold = 5000.0f;
        morphDurationSec = 3.5f;
        pauseInMenus = false;
        affectHeldHand = false;
    }

    public static ObamifyConfig load() {
        if (Files.exists(CONFIG_PATH)) {
            try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
                ObamifyConfig loaded = GSON.fromJson(reader, ObamifyConfig.class);
                if (loaded != null) {
                    loaded.clamp();
                    return loaded;
                }
            } catch (Exception e) {
                ObamifyCraftClient.LOGGER.warn("Failed to load config, resetting defaults", e);
            }
        }
        ObamifyConfig cfg = new ObamifyConfig();
        cfg.save();
        return cfg;
    }

    public void clamp() {
        if (quality == null) quality = Quality.MEDIUM;
        proximityImportance = Math.max(MIN_PROXIMITY, Math.min(MAX_PROXIMITY, proximityImportance));
        swimSpeed = Math.max(0.25f, Math.min(2.5f, swimSpeed));
        stabilityThreshold = Math.max(0.0f, Math.min(50000.0f, stabilityThreshold));
        morphDurationSec = Math.max(0.5f, Math.min(15.0f, morphDurationSec));
    }

    public void save() {
        clamp();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            ObamifyCraftClient.LOGGER.warn("Failed to save config", e);
        }
    }
}
