package com.example.dimmobspawners.network;

import com.example.dimmobspawners.menu.SpawnerMenu;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Isolated client-only handler to avoid loading client classes on dedicated servers.
 */
public final class ClientPacketHandler {
    public static void handleSpawnerState(SpawnerStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.containerMenu instanceof SpawnerMenu menu
                    && menu.getBlockPos().equals(payload.pos())) {
                menu.applyClientSync(
                        payload.dimensionId(),
                        payload.spawnSize(),
                        payload.habitatMask(),
                        payload.useBlacklist(),
                        payload.spawnDelayTicks(),
                        payload.mobsPerWave(),
                        payload.warmupConfigTicks(),
                        payload.soundEnabled(),
                        payload.spawnLimit(),
                        payload.autoKillTicks(),
                        payload.autoKillWithLoot(),
                        payload.mobCanMove(),
                        payload.mobCanAttack(),
                        payload.spawnYOffset(),
                        payload.hpMode(),
                        payload.autoCollectLoot(),
                        payload.neverDespawn(),
                        payload.fireImmune(),
                        payload.xpMultiplier(),
                        payload.mobFormMode(),
                        payload.waveMode(),
                        payload.autoKillCount(),
                        payload.maxSizeConfig(),
                        payload.minDelayConfig(),
                        payload.maxPerWaveConfig(),
                        payload.availableMobs(),
                        payload.selectedMobs()
                );
            }
        });
    }

    public static void handleSpawnedMobsList(SpawnedMobsListPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.containerMenu instanceof SpawnerMenu menu
                    && menu.getBlockPos().equals(payload.pos())) {
                menu.applySpawnedMobsList(payload.mobIds(), payload.counts());
            }
        });
    }

    public static void handleSpawnerStats(SpawnerStatsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.player.containerMenu instanceof SpawnerMenu menu
                    && menu.getBlockPos().equals(payload.pos())) {
                menu.applySpawnerStats(payload.mobIds(), payload.totalCounts(), payload.aliveCounts());
            }
        });
    }

    private ClientPacketHandler() {}
}
