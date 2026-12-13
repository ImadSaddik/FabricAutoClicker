package com.imadsaddik.autoclicker;

import com.mojang.blaze3d.platform.InputConstants;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

public class AutoClickerClient implements ClientModInitializer {
    public static final String MOD_ID = "auto_clicker";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private KeyPressState toggleKey;
    private KeyPressState switchModeKey;
    private double toggleKeyTime = 0.0;
    private boolean isModEnabled = false;
    private AutoClickerMode currentMode = AutoClickerMode.SMART;

    private enum AutoClickerMode {
        SMART("Smart", true, true),
        ATTACK_ONLY("Attack only", false, true),
        MINE_ONLY("Mine only", true, false);

        private final String label;
        private final boolean canMine;
        private final boolean canAttack;

        AutoClickerMode(String label, boolean canMine, boolean canAttack) {
            this.label = label;
            this.canMine = canMine;
            this.canAttack = canAttack;
        }

        private AutoClickerMode next() {
            AutoClickerMode[] modes = values();
            return modes[(ordinal() + 1) % modes.length];
        }
    }

    /**
     * Tracks edge-triggered presses so holding a key does not repeatedly fire
     * toggles.
     */
    private static final class KeyPressState {
        private final KeyMapping keyMapping;
        private boolean wasDown = false;

        private KeyPressState(KeyMapping keyMapping) {
            this.keyMapping = keyMapping;
        }

        private boolean justPressed() {
            boolean isDown = keyMapping.isDown();
            boolean pressed = isDown && !wasDown;
            wasDown = isDown;
            return pressed;
        }
    }

    @Override
    public void onInitializeClient() {
        LOGGER.info("Initializing the " + MOD_ID + " mod");

        registerKeyBinds();
        registerEvents();
        registerHudOverlay();
    }

    private void registerKeyBinds() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(MOD_ID, "main"));

        toggleKey = new KeyPressState(
                registerKeyMapping("toggle", InputConstants.KEY_R, category));
        switchModeKey = new KeyPressState(
                registerKeyMapping("switch_mode", InputConstants.KEY_K, category));
    }

    private KeyMapping registerKeyMapping(String keyName, int defaultKey, KeyMapping.@NonNull Category category) {
        return KeyMappingHelper.registerKeyMapping(
                new KeyMapping(
                        "key." + MOD_ID + "." + keyName,
                        InputConstants.Type.KEYBOARD,
                        defaultKey,
                        category));
    }

    private void registerEvents() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            handleKeyPress(client);
            handleAutoClicker(client);
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            toggleKeyTime = Util.getMillis();
        });
    }

    private void registerHudOverlay() {
        HudElementRegistry.addLast(
                Identifier.fromNamespaceAndPath(MOD_ID, "status_overlay"),
                (guiGraphics, deltaTracker) -> renderAutoClickerStatus(guiGraphics));
    }

    private void handleKeyPress(Minecraft client) {
        if (client.player == null) {
            return;
        }

        if (toggleKey.justPressed()) {
            isModEnabled = !isModEnabled;
            toggleKeyTime = Util.getMillis();

            if (!isModEnabled) {
                client.options.keyAttack.setDown(false);
            }
        }

        if (switchModeKey.justPressed()) {
            currentMode = currentMode.next();
            toggleKeyTime = Util.getMillis();
            client.options.keyAttack.setDown(false);
        }
    }

    private void handleAutoClicker(Minecraft client) {
        ClientLevel level = client.level;
        LocalPlayer player = client.player;

        if (!isModEnabled || player == null || level == null) {
            return;
        }

        if (currentMode.canMine && isLookingAtType(client, HitResult.Type.BLOCK)) {
            client.options.keyAttack.setDown(true);
            return;
        }

        // Release held mining input when not actively mining (e.g. targeting an entity
        // or air).
        client.options.keyAttack.setDown(false);

        if (currentMode.canAttack && isLookingAtType(client, HitResult.Type.ENTITY)) {
            EntityHitResult entityHitResult = (EntityHitResult) client.hitResult;
            if (entityHitResult == null) {
                return;
            }

            Entity targetEntity = entityHitResult.getEntity();
            if (targetEntity instanceof LivingEntity && player.getAttackStrengthScale(0.0F) >= 1.0F) {
                InputConstants.Key attackKey = KeyMappingHelper.getBoundKeyOf(client.options.keyAttack);
                KeyMapping.click(attackKey);
            }
        }
    }

    private void renderAutoClickerStatus(GuiGraphicsExtractor guiGraphics) {
        double currentTime = Util.getMillis();
        double timeDifference = currentTime - toggleKeyTime;

        double fadeInDuration = 500.0;
        double solidDuration = 4000.0;
        double fadeOutDuration = 500.0;

        double fadeOutStartTime = fadeInDuration + solidDuration;
        double totalDuration = fadeOutStartTime + fadeOutDuration;

        if (timeDifference >= totalDuration) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        if (client.getDebugOverlay().showDebugScreen()) {
            return;
        }

        int alpha;
        if (timeDifference < fadeInDuration) {
            double fadeProgress = timeDifference / fadeInDuration;
            alpha = (int) (255.0 * fadeProgress);
        } else if (timeDifference < fadeOutStartTime) {
            alpha = 255;
        } else {
            double fadeProgress = (timeDifference - fadeOutStartTime) / fadeOutDuration;
            alpha = (int) (255.0 * (1.0 - fadeProgress));
        }

        int textPositionX = 10;
        int textPositionY = 10;
        int greenColor = 0x00FF00;
        int redColor = 0xFF0000;

        int baseColor = isModEnabled ? greenColor : redColor;
        int color = (alpha << 24) | baseColor;

        String statusText = "Auto clicker: "
                + (isModEnabled ? "ON" : "OFF")
                + " (" + currentMode.label + ")";

        guiGraphics.text(client.font, statusText, textPositionX, textPositionY, color, true);
    }

    private boolean isLookingAtType(Minecraft client, HitResult.Type type) {
        if (client.hitResult != null && client.player != null) {
            HitResult.Type hitResultType = client.hitResult.getType();
            return hitResultType == type;
        }

        return false;
    }
}
