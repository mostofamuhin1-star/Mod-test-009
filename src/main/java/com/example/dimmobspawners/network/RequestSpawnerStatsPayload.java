package com.example.dimmobspawners.network;

import com.example.dimmobspawners.DimensionMobSpawners;
import com.example.dimmobspawners.item.SpawnerRemoteItem;
import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * C2S payload requesting alive, dead, and total spawned stats for this spawner block.
 */
public record RequestSpawnerStatsPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<RequestSpawnerStatsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimensionMobSpawners.MOD_ID, "request_spawner_stats"));

    public static final StreamCodec<ByteBuf, RequestSpawnerStatsPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, RequestSpawnerStatsPayload::pos,
            RequestSpawnerStatsPayload::new
    );

    public static void handleServer(RequestSpawnerStatsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!SpawnerRemoteItem.isHoldingLinkedRemote(player, payload.pos) && player.distanceToSqr(payload.pos.getX() + 0.5, payload.pos.getY() + 0.5, payload.pos.getZ() + 0.5) > 64.0) {
                return;
            }
            if (player.level() instanceof ServerLevel serverLevel) {
                BlockEntity be = serverLevel.getBlockEntity(payload.pos);
                if (be instanceof AbstractDimensionSpawnerBlockEntity spawner) {
                    Map<ResourceLocation, Integer> aliveMap = spawner.getAliveSpawnedMobCounts(serverLevel);
                    Map<ResourceLocation, Integer> totalMap = spawner.getTotalSpawnedByType();

                    List<ResourceLocation> ids = new ArrayList<>();
                    List<Integer> totals = new ArrayList<>();
                    List<Integer> alives = new ArrayList<>();

                    for (Map.Entry<ResourceLocation, Integer> entry : totalMap.entrySet()) {
                        ResourceLocation id = entry.getKey();
                        int total = entry.getValue();
                        int alive = aliveMap.getOrDefault(id, 0);
                        ids.add(id);
                        totals.add(Math.max(total, alive));
                        alives.add(alive);
                    }
                    // Include any alive tagged mob not yet in totalMap (safety net)
                    for (Map.Entry<ResourceLocation, Integer> entry : aliveMap.entrySet()) {
                        if (!totalMap.containsKey(entry.getKey())) {
                            ids.add(entry.getKey());
                            totals.add(entry.getValue());
                            alives.add(entry.getValue());
                        }
                    }

                    PacketDistributor.sendToPlayer(player, new SpawnerStatsPayload(payload.pos, ids, totals, alives));
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
