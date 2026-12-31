package com.example.dimmobspawners.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetworking {
    public static void register(RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar("1");

        // Server -> Client: Initial spawner settings + dimension-wide categorized mob pool
        registrar.playToClient(
                SpawnerStatePayload.TYPE,
                SpawnerStatePayload.STREAM_CODEC,
                ClientPacketHandler::handleSpawnerState
        );

        // Client -> Server: Save updated settings and arm/re-arm the warmup timer
        registrar.playToServer(
                SaveSpawnerSettingsPayload.TYPE,
                SaveSpawnerSettingsPayload.STREAM_CODEC,
                SaveSpawnerSettingsPayload::handleServer
        );

        // Client -> Server: Remove all or selected mobs spawned by this specific spawner block
        registrar.playToServer(
                KillSpawnedPayload.TYPE,
                KillSpawnedPayload.STREAM_CODEC,
                KillSpawnedPayload::handleServer
        );

        // Client -> Server: Request live list of living mobs spawned by this spawner block
        registrar.playToServer(
                RequestSpawnedMobsPayload.TYPE,
                RequestSpawnedMobsPayload.STREAM_CODEC,
                RequestSpawnedMobsPayload::handleServer
        );

        // Server -> Client: Return live list of living mobs spawned by this spawner block
        registrar.playToClient(
                SpawnedMobsListPayload.TYPE,
                SpawnedMobsListPayload.STREAM_CODEC,
                ClientPacketHandler::handleSpawnedMobsList
        );

        // Client -> Server: Request alive, dead, and total spawned stats for this spawner block
        registrar.playToServer(
                RequestSpawnerStatsPayload.TYPE,
                RequestSpawnerStatsPayload.STREAM_CODEC,
                RequestSpawnerStatsPayload::handleServer
        );

        // Server -> Client: Return alive, dead, and total spawned stats for this spawner block
        registrar.playToClient(
                SpawnerStatsPayload.TYPE,
                SpawnerStatsPayload.STREAM_CODEC,
                ClientPacketHandler::handleSpawnerStats
        );
    }

    private ModNetworking() {}
}
