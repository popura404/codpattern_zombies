package com.cdp.codpattern.event.client.zombies;

import com.cdp.codpattern.client.gui.modern.UiCanvas;
import com.cdp.codpattern.client.render.CombatMarkerWorldRenderer;
import com.cdp.codpattern.client.zombies.ClientZombiesState;
import com.cdp.codpattern.zombiesaddon.ZombiesAddonConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import org.joml.Matrix4f;

import java.util.Set;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = ZombiesAddonConstants.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ZombiesCombatMarkerWorldRenderer {
    private static final double HEAD_CLEARANCE = 0.04D;

    private ZombiesCombatMarkerWorldRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        if (!"WAVE_ACTIVE".equals(ClientZombiesState.phaseKey())) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer localPlayer = minecraft.player;
        ClientLevel level = minecraft.level;
        Camera camera = event.getCamera();
        if (localPlayer == null || level == null || camera == null || !camera.isInitialized() || minecraft.gameRenderer == null) {
            return;
        }

        Set<UUID> activeZombieIds = ClientZombiesState.activeZombieEntityIds();
        if (activeZombieIds.isEmpty()) {
            return;
        }

        Vec3 cameraPos = camera.getPosition();
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix())
                .mul(RenderSystem.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
        CombatMarkerWorldRenderer markers = null;
        try {
            for (UUID entityId : activeZombieIds) {
                Entity entity = findClientEntity(level, entityId);
                if (!(entity instanceof LivingEntity livingEntity)
                        || !livingEntity.isAlive()
                        || livingEntity.isRemoved()) {
                    continue;
                }
                if (!event.getFrustum().isVisible(livingEntity.getBoundingBox().inflate(0.25D))
                        || !localPlayer.hasLineOfSight(livingEntity)) {
                    continue;
                }

                Vec3 anchor = livingEntity.getPosition(event.getPartialTick())
                        .add(0, livingEntity.getBbHeight() + HEAD_CLEARANCE, 0);
                if (markers == null) markers = new CombatMarkerWorldRenderer(minecraft);
                markers.drawEnemy(projection, anchor.subtract(cameraPos), livingEntity);
            }
            if (markers != null) markers.drawLabels();
        } finally {
            if (markers != null) UiCanvas.flush();
        }
    }

    private static Entity findClientEntity(ClientLevel level, UUID entityId) {
        if (level == null || entityId == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity != null && entityId.equals(entity.getUUID())) {
                return entity;
            }
        }
        return null;
    }
}
