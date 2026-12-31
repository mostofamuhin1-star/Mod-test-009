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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * C2S payload sent when the player clicks Done in the GUI.
 * Persists all spawner configuration including limit, auto-kill timer, behavior toggles,
 * spawn Y-offset, HP mode, auto-collect loot, and never-despawn protection.
 */
public record SaveSpawnerSettingsPayload(
        BlockPos pos,
        int spawnSize,
        int habitatMask,
        boolean useBlacklist,
        int spawnDelayTicks,
        int mobsPerWave,
        int warmupConfigTicks,
        boolean soundEnabled,
        int spawnLimit,
        int autoKillTicks,
        boolean autoKillWithLoot,
        boolean mobCanMove,
        boolean mobCanAttack,
        int spawnYOffset,
        int hpMode,
        boolean autoCollectLoot,
        boolean neverDespawn,
        boolean fireImmune,
        int xpMultiplier,
        int mobFormMode,
        boolean waveMode,
        int autoKillCount,
        List<ResourceLocation> selectedMobs
) implements CustomPacketPayload {

    public static final Type<SaveSpawnerSettingsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimensionMobSpawners.MOD_ID, "save_spawner_settings"));

    public static final StreamCodec<ByteBuf, SaveSpawnerSettingsPayload> STREAM_CODEC = StreamCodec.of(
            SaveSpawnerSettingsPayload::encode,
            SaveSpawnerSettingsPayload::decode
    );

    private static void encode(ByteBuf buf, SaveSpawnerSettingsPayload p) {
        BlockPos.STREAM_CODEC.encode(buf, p.pos);
        ByteBufCodecs.VAR_INT.encode(buf, p.spawnSize);
        ByteBufCodecs.VAR_INT.encode(buf, p.habitatMask);
        ByteBufCodecs.BOOL.encode(buf, p.useBlacklist);
        ByteBufCodecs.VAR_INT.encode(buf, p.spawnDelayTicks);
        ByteBufCodecs.VAR_INT.encode(buf, p.mobsPerWave);
        ByteBufCodecs.VAR_INT.encode(buf, p.warmupConfigTicks);
        ByteBufCodecs.BOOL.encode(buf, p.soundEnabled);
        ByteBufCodecs.VAR_INT.encode(buf, p.spawnLimit);
        ByteBufCodecs.VAR_INT.encode(buf, p.autoKillTicks);
        ByteBufCodecs.BOOL.encode(buf, p.autoKillWithLoot);
        ByteBufCodecs.BOOL.encode(buf, p.mobCanMove);
        ByteBufCodecs.BOOL.encode(buf, p.mobCanAttack);
        ByteBufCodecs.VAR_INT.encode(buf, p.spawnYOffset);
        ByteBufCodecs.VAR_INT.encode(buf, p.hpMode);
        ByteBufCodecs.BOOL.encode(buf, p.autoCollectLoot);
        ByteBufCodecs.BOOL.encode(buf, p.neverDespawn);
        ByteBufCodecs.BOOL.encode(buf, p.fireImmune);
        ByteBufCodecs.VAR_INT.encode(buf, p.xpMultiplier);
        ByteBufCodecs.VAR_INT.encode(buf, p.mobFormMode);
        ByteBufCodecs.BOOL.encode(buf, p.waveMode);
        ByteBufCodecs.VAR_INT.encode(buf, p.autoKillCount);
        ByteBufCodecs.VAR_INT.encode(buf, p.selectedMobs.size());
        for (ResourceLocation id : p.selectedMobs) {
            ResourceLocation.STREAM_CODEC.encode(buf, id);
        }
    }

    private static SaveSpawnerSettingsPayload decode(ByteBuf buf) {
        BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
        int size = ByteBufCodecs.VAR_INT.decode(buf);
        int mask = ByteBufCodecs.VAR_INT.decode(buf);
        boolean blacklist = ByteBufCodecs.BOOL.decode(buf);
        int delay = ByteBufCodecs.VAR_INT.decode(buf);
        int perWave = ByteBufCodecs.VAR_INT.decode(buf);
        int warmup = ByteBufCodecs.VAR_INT.decode(buf);
        boolean sound = ByteBufCodecs.BOOL.decode(buf);
        int limit = ByteBufCodecs.VAR_INT.decode(buf);
        int autoKill = ByteBufCodecs.VAR_INT.decode(buf);
        boolean autoKillLoot = ByteBufCodecs.BOOL.decode(buf);
        boolean canMove = ByteBufCodecs.BOOL.decode(buf);
        boolean canAttack = ByteBufCodecs.BOOL.decode(buf);
        int yOffset = ByteBufCodecs.VAR_INT.decode(buf);
        int hpMode = ByteBufCodecs.VAR_INT.decode(buf);
        boolean autoCollect = ByteBufCodecs.BOOL.decode(buf);
        boolean neverDespawn = ByteBufCodecs.BOOL.decode(buf);
        boolean fireImmune = ByteBufCodecs.BOOL.decode(buf);
        int xpMult = ByteBufCodecs.VAR_INT.decode(buf);
        int formMode = ByteBufCodecs.VAR_INT.decode(buf);
        boolean waveMode = ByteBufCodecs.BOOL.decode(buf);
        int autoKillCount = ByteBufCodecs.VAR_INT.decode(buf);
        int count = ByteBufCodecs.VAR_INT.decode(buf);
        List<ResourceLocation> mobs = new ArrayList<>(Math.max(0, count));
        for (int i = 0; i < count; i++) {
            mobs.add(ResourceLocation.STREAM_CODEC.decode(buf));
        }
        return new SaveSpawnerSettingsPayload(
                pos, size, mask, blacklist, delay, perWave, warmup, sound,
                limit, autoKill, autoKillLoot, canMove, canAttack,
                yOffset, hpMode, autoCollect, neverDespawn, fireImmune, xpMult, formMode, waveMode, autoKillCount, mobs
        );
    }

    public static void handleServer(SaveSpawnerSettingsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!SpawnerRemoteItem.isHoldingLinkedRemote(player, payload.pos) && player.distanceToSqr(payload.pos.getX() + 0.5, payload.pos.getY() + 0.5, payload.pos.getZ() + 0.5) > 64.0) {
                return;
            }
            BlockEntity be = player.level().getBlockEntity(payload.pos);
            if (be instanceof AbstractDimensionSpawnerBlockEntity spawner) {
                spawner.applySettingsAndArmWarmup(
                        payload.spawnSize,
                        payload.habitatMask,
                        payload.selectedMobs,
                        payload.useBlacklist,
                        payload.spawnDelayTicks,
                        payload.mobsPerWave,
                        payload.warmupConfigTicks,
                        payload.soundEnabled,
                        payload.spawnLimit,
                        payload.autoKillTicks,
                        payload.autoKillWithLoot,
                        payload.mobCanMove,
                        payload.mobCanAttack,
                        payload.spawnYOffset,
                        payload.hpMode,
                        payload.autoCollectLoot,
                        payload.neverDespawn,
                        payload.fireImmune,
                        payload.xpMultiplier,
                        payload.mobFormMode,
                        payload.waveMode,
                        payload.autoKillCount
                );
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
