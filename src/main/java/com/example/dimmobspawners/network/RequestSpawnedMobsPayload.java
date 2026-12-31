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
 * C2S payload requesting the live list of living mobs currently spawned by this spawner block.
 */
public record RequestSpawnedMobsPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<RequestSpawnedMobsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimensionMobSpawners.MOD_ID, "request_spawned_mobs"));

    public static final StreamCodec<ByteBuf, RequestSpawnedMobsPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, RequestSpawnedMobsPayload::pos,
            RequestSpawnedMobsPayload::new
    );

    public static void handleServer(RequestSpawnedMobsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!SpawnerRemoteItem.isHoldingLinkedRemote(player, payload.pos) && player.distanceToSqr(payload.pos.getX() + 0.5, payload.pos.getY() + 0.5, payload.pos.getZ() + 0.5) > 64.0) {
                return;
            }
            if (player.level() instanceof ServerLevel serverLevel) {
                BlockEntity be = serverLevel.getBlockEntity(payload.pos);
                if (be instanceof AbstractDimensionSpawnerBlockEntity spawner) {
                    Map<ResourceLocation, Integer> aliveCounts = spawner.getAliveSpawnedMobCounts(serverLevel);
                    List<ResourceLocation> ids = new ArrayList<>(aliveCounts.size());
                    List<Integer> counts = new ArrayList<>(aliveCounts.size());
                    for (Map.Entry<ResourceLocation, Integer> entry : aliveCounts.entrySet()) {
                        ids.add(entry.getKey());
                        counts.add(entry.getValue());
                    }
                    PacketDistributor.sendToPlayer(player, new SpawnedMobsListPayload(payload.pos, ids, counts));
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
