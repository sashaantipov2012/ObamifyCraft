package com.obamifycraft.gui;

import com.obamifycraft.ObamifyCraftClient;
import com.obamifycraft.config.ObamifyConfig;
import com.obamifycraft.render.TargetTextureLoader;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Clean native Minecraft 26.4 screen for ObamifyCraft (zero external UI dependencies).
 * Supports native SDL3 OS file picker AND drag-and-drop for custom target images!
 */
public final class ObamifySettingsScreen extends Screen {
    private static final int CONTROL_WIDTH = 240;

    private final @Nullable Screen parent;
    private HeaderAndFooterLayout layout;
    private final AtomicBoolean dialogOpen = new AtomicBoolean(false);
    private @Nullable String statusMessage = null;

    public ObamifySettingsScreen(@Nullable Screen parent) {
        super(Component.literal("ObamifyCraft"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ObamifyConfig cfg = ObamifyCraftClient.config();
        this.layout = new HeaderAndFooterLayout(this, 40, 36);
        this.layout.addToHeader(new StringWidget(this.title, this.font));

        LinearLayout body = this.layout.addToContents(LinearLayout.vertical().spacing(8));
        body.defaultCellSetting().alignHorizontallyCenter();

        // 1. Master Toggle
        body.addChild(
                CycleButton.onOffBuilder(cfg.enabled)
                        .create(0, 0, CONTROL_WIDTH, 20, Component.literal("Obamify"), (btn, value) -> {
                            cfg.enabled = value;
                            cfg.save();
                            if (value) {
                                ObamifyCraftClient.renderer().resetMorph();
                            }
                        })
        );

        // 2. Quality: Low / Medium (default) / High (Native)
        body.addChild(
                CycleButton.<ObamifyConfig.Quality>builder(q -> Component.literal(q.label), cfg.quality)
                        .withValues(ObamifyConfig.Quality.values())
                        .create(0, 0, CONTROL_WIDTH, 20, Component.literal("Quality"), (btn, value) -> {
                            cfg.quality = value;
                            cfg.save();
                        })
        );

        // 3. Wide Obama
        body.addChild(
                CycleButton.onOffBuilder(cfg.wideObama)
                        .create(0, 0, CONTROL_WIDTH, 20, Component.literal("Wide Obama"), (btn, value) -> {
                            cfg.wideObama = value;
                            cfg.save();
                            ObamifyCraftClient.renderer().invalidateTarget();
                        })
        );

        // 4. Custom Target Image + Reset to Obama row
        LinearLayout imageRow = body.addChild(LinearLayout.horizontal().spacing(8));
        imageRow.addChild(
                Button.builder(Component.literal("Custom Image..."), b -> this.openImageFileDialog())
                        .width(116)
                        .build()
        );
        Button resetObamaBtn = imageRow.addChild(
                Button.builder(Component.literal("Reset to Obama"), b -> this.resetToObama())
                        .width(116)
                        .build()
        );
        boolean hasCustom = TargetTextureLoader.hasCustomTarget();
        resetObamaBtn.active = hasCustom;

        // 5. Active image indicator
        String activeLabel;
        if (statusMessage != null) {
            activeLabel = statusMessage;
        } else if (hasCustom) {
            String name = cfg.customImageName != null && !cfg.customImageName.isBlank()
                    ? cfg.customImageName : "Custom Image";
            activeLabel = "Target: " + name;
        } else {
            activeLabel = "Target: Default Obama (or drag & drop PNG/JPG)";
        }
        body.addChild(new StringWidget(Component.literal(activeLabel), this.font));

        // 6. Reset All Settings
        body.addChild(
                Button.builder(Component.literal("Reset All Settings"), b -> this.resetAllSettings())
                        .width(CONTROL_WIDTH)
                        .build()
        );

        this.layout.addToFooter(
                Button.builder(CommonComponents.GUI_DONE, b -> this.onClose()).width(200).build()
        );

        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    @Override
    protected void repositionElements() {
        if (this.layout != null) {
            this.layout.arrangeElements();
        }
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (files == null || files.isEmpty()) return;
        applyCustomImage(files.getFirst());
    }

    private void openImageFileDialog() {
        if (this.minecraft == null || !dialogOpen.compareAndSet(false, true)) {
            return;
        }
        try {
            ByteBuffer filterName = MemoryUtil.memUTF8("Image Files (PNG, JPG, BMP, GIF)");
            ByteBuffer filterPattern = MemoryUtil.memUTF8("png;jpg;jpeg;bmp;gif");
            SDL_DialogFileFilter.Buffer filters = SDL_DialogFileFilter.calloc(1);
            filters.get(0).name(filterName).pattern(filterPattern);

            final SDL_DialogFileCallback[] cbHolder = new SDL_DialogFileCallback[1];
            cbHolder[0] = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
                String pickedPath = null;
                if (filelist != 0L) {
                    long firstPtr = MemoryUtil.memGetAddress(filelist);
                    if (firstPtr != 0L) {
                        pickedPath = MemoryUtil.memUTF8(firstPtr);
                    }
                }
                final String finalPath = pickedPath;
                this.minecraft.execute(() -> {
                    try {
                        filters.free();
                        MemoryUtil.memFree(filterName);
                        MemoryUtil.memFree(filterPattern);
                        if (cbHolder[0] != null) {
                            cbHolder[0].free();
                        }
                    } finally {
                        dialogOpen.set(false);
                    }
                    if (finalPath != null && !finalPath.isBlank()) {
                        applyCustomImage(Path.of(finalPath));
                    }
                });
            });

            long windowHandle = this.minecraft.getWindow().handle();
            SDLDialog.SDL_ShowOpenFileDialog(cbHolder[0], 0L, windowHandle, filters, (CharSequence) null, false);
        } catch (Throwable t) {
            dialogOpen.set(false);
            ObamifyCraftClient.LOGGER.error("Failed to open SDL file dialog", t);
            this.statusMessage = "Dialog failed — drag & drop a PNG/JPG onto this screen!";
            this.rebuildWidgets();
        }
    }

    private void applyCustomImage(Path file) {
        if (TargetTextureLoader.importCustomImage(file)) {
            ObamifyConfig cfg = ObamifyCraftClient.config();
            cfg.customImageName = file.getFileName().toString();
            cfg.save();
            ObamifyCraftClient.renderer().invalidateTarget();
            ObamifyCraftClient.renderer().resetMorph();
            this.statusMessage = null;
        } else {
            this.statusMessage = "Unsupported image file!";
        }
        this.rebuildWidgets();
    }

    private void resetToObama() {
        TargetTextureLoader.clearCustomTarget();
        ObamifyConfig cfg = ObamifyCraftClient.config();
        cfg.customImageName = null;
        cfg.save();
        ObamifyCraftClient.renderer().invalidateTarget();
        ObamifyCraftClient.renderer().resetMorph();
        this.statusMessage = null;
        this.rebuildWidgets();
    }

    private void resetAllSettings() {
        TargetTextureLoader.clearCustomTarget();
        ObamifyConfig cfg = ObamifyCraftClient.config();
        cfg.resetToDefaults();
        cfg.save();
        ObamifyCraftClient.renderer().invalidateTarget();
        ObamifyCraftClient.renderer().resetMorph();
        this.statusMessage = null;
        this.rebuildWidgets();
    }

    @Override
    public void onClose() {
        ObamifyCraftClient.config().save();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }
}
