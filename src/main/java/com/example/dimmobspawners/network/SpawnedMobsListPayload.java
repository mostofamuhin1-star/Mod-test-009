package com.example.dimmobspawners.network;

import com.example.dimmobspawners.DimensionMobSpawners;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * S2C payload sending the live list of living mobs spawned by this specific spawner block,
 * along with the alive count for each entity type.
 */
public record SpawnedMobsListPayload(
        BlockPos pos,
        List<ResourceLocation> mobIds,
        List<Integer> counts
) implements CustomPacketPayload {

    public static final Type<SpawnedMobsListPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimensionMobSpawners.MOD_ID, "spawned_mobs_list"));

    public static final StreamCodec<ByteBuf, SpawnedMobsListPayload> STREAM_CODEC = StreamCodec.of(
            SpawnedMobsListPayload::encode,
            SpawnedMobsListPayload::decode
    );

    private static void encode(ByteBuf buf, SpawnedMobsListPayload p) {
        BlockPos.STREAM_CODEC.encode(buf, p.pos);
        int size = Math.min(p.mobIds.size(), p.counts.size());
        ByteBufCodecs.VAR_INT.encode(buf, size);
        for (int i = 0; i < size; i++) {
            ResourceLocation.STREAM_CODEC.encode(buf, p.mobIds.get(i));
            ByteBufCodecs.VAR_INT.encode(buf, p.counts.get(i));
        }
    }

    private static SpawnedMobsListPayload decode(ByteBuf buf) {
        BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
        int size = ByteBufCodecs.VAR_INT.decode(buf);
        List<ResourceLocation> ids = new ArrayList<>(Math.max(0, size));
        List<Integer> counts = new ArrayList<>(Math.max(0, size));
        for (int i = 0; i < size; i++) {
            ids.add(ResourceLocation.STREAM_CODEC.decode(buf));
            counts.add(ByteBufCodecs.VAR_INT.decode(buf));
        }
        return new SpawnedMobsListPayload(pos, ids, counts);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
