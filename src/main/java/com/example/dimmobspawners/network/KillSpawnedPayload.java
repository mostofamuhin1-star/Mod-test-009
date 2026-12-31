package com.example.dimmobspawners.network;

import com.example.dimmobspawners.DimensionMobSpawners;
import com.example.dimmobspawners.item.SpawnerRemoteItem;
import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * C2S payload triggered by Kill All Spawned Mobs or Kill Selected Mobs,
 * with or without loot drops. Only affects mobs spawned by this spawner block.
 */
public record KillSpawnedPayload(
        BlockPos pos,
        boolean killAll,
        boolean dropLoot,
        List<ResourceLocation> targetMobIds
) implements CustomPacketPayload {
    public static final Type<KillSpawnedPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimensionMobSpawners.MOD_ID, "kill_spawned"));

    public static final StreamCodec<ByteBuf, KillSpawnedPayload> STREAM_CODEC = StreamCodec.of(
            KillSpawnedPayload::encode,
            KillSpawnedPayload::decode
    );

    private static void encode(ByteBuf buf, KillSpawnedPayload p) {
        BlockPos.STREAM_CODEC.encode(buf, p.pos);
        ByteBufCodecs.BOOL.encode(buf, p.killAll);
        ByteBufCodecs.BOOL.encode(buf, p.dropLoot);
        ByteBufCodecs.VAR_INT.encode(buf, p.targetMobIds.size());
        for (ResourceLocation id : p.targetMobIds) {
            ResourceLocation.STREAM_CODEC.encode(buf, id);
        }
    }

    private static KillSpawnedPayload decode(ByteBuf buf) {
        BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
        boolean killAll = ByteBufCodecs.BOOL.decode(buf);
        boolean dropLoot = ByteBufCodecs.BOOL.decode(buf);
        int count = ByteBufCodecs.VAR_INT.decode(buf);
        List<ResourceLocation> ids = new ArrayList<>(Math.max(0, count));
        for (int i = 0; i < count; i++) {
            ids.add(ResourceLocation.STREAM_CODEC.decode(buf));
        }
        return new KillSpawnedPayload(pos, killAll, dropLoot, ids);
    }

    public static void handleServer(KillSpawnedPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!SpawnerRemoteItem.isHoldingLinkedRemote(player, payload.pos) && player.distanceToSqr(payload.pos.getX() + 0.5, payload.pos.getY() + 0.5, payload.pos.getZ() + 0.5) > 64.0) {
                return;
            }
            if (player.level() instanceof ServerLevel serverLevel) {
                BlockEntity be = serverLevel.getBlockEntity(payload.pos);
                if (be instanceof AbstractDimensionSpawnerBlockEntity spawner) {
                    if (payload.killAll) {
                        spawner.killSpawnedMobs(serverLevel, player, payload.dropLoot);
                    } else {
                        spawner.killSelectedSpawnedMobs(serverLevel, player, payload.dropLoot, payload.targetMobIds);
                    }
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
