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
 * S2C payload sending per-mob total spawned and currently alive counts for this spawner block.
 * Dead count is derived as max(0, total - alive).
 */
public record SpawnerStatsPayload(
        BlockPos pos,
        List<ResourceLocation> mobIds,
        List<Integer> totalCounts,
        List<Integer> aliveCounts
) implements CustomPacketPayload {

    public static final Type<SpawnerStatsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimensionMobSpawners.MOD_ID, "spawner_stats"));

    public static final StreamCodec<ByteBuf, SpawnerStatsPayload> STREAM_CODEC = StreamCodec.of(
            SpawnerStatsPayload::encode,
            SpawnerStatsPayload::decode
    );

    private static void encode(ByteBuf buf, SpawnerStatsPayload p) {
        BlockPos.STREAM_CODEC.encode(buf, p.pos);
        int size = Math.min(p.mobIds.size(), Math.min(p.totalCounts.size(), p.aliveCounts.size()));
        ByteBufCodecs.VAR_INT.encode(buf, size);
        for (int i = 0; i < size; i++) {
            ResourceLocation.STREAM_CODEC.encode(buf, p.mobIds.get(i));
            ByteBufCodecs.VAR_INT.encode(buf, p.totalCounts.get(i));
            ByteBufCodecs.VAR_INT.encode(buf, p.aliveCounts.get(i));
        }
    }

    private static SpawnerStatsPayload decode(ByteBuf buf) {
        BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
        int size = ByteBufCodecs.VAR_INT.decode(buf);
        List<ResourceLocation> ids = new ArrayList<>(Math.max(0, size));
        List<Integer> totals = new ArrayList<>(Math.max(0, size));
        List<Integer> alives = new ArrayList<>(Math.max(0, size));
        for (int i = 0; i < size; i++) {
            ids.add(ResourceLocation.STREAM_CODEC.decode(buf));
            totals.add(ByteBufCodecs.VAR_INT.decode(buf));
            alives.add(ByteBufCodecs.VAR_INT.decode(buf));
        }
        return new SpawnerStatsPayload(pos, ids, totals, alives);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
