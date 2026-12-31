package com.example.dimmobspawners.network;

import com.example.dimmobspawners.DimensionMobSpawners;
import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import com.example.dimmobspawners.config.ModConfig;
import com.example.dimmobspawners.menu.SpawnerMenu;
import com.example.dimmobspawners.spawner.DimensionMobPoolCache;
import com.example.dimmobspawners.spawner.HabitatType;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;

/**
 * S2C payload sending the current BlockEntity settings and the dimension's all-biome mob pool
 * (pre-filtered by the block's Normal/Custom/All category) when the player opens the GUI.
 */
public record SpawnerStatePayload(
        BlockPos pos,
        ResourceLocation dimensionId,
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
        int maxSizeConfig,
        int minDelayConfig,
        int maxPerWaveConfig,
        List<SpawnerMenu.ClientMobEntry> availableMobs,
        List<ResourceLocation> selectedMobs
) implements CustomPacketPayload {

    public static final Type<SpawnerStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(DimensionMobSpawners.MOD_ID, "spawner_state"));

    private static final StreamCodec<ByteBuf, SpawnerMenu.ClientMobEntry> ENTRY_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, SpawnerMenu.ClientMobEntry::id,
            ByteBufCodecs.VAR_INT.map(HabitatType::fromOrdinal, HabitatType::ordinal), SpawnerMenu.ClientMobEntry::habitat,
            SpawnerMenu.ClientMobEntry::new
    );

    public static final StreamCodec<ByteBuf, SpawnerStatePayload> STREAM_CODEC = StreamCodec.of(
            SpawnerStatePayload::encode,
            SpawnerStatePayload::decode
    );

    private static void encode(ByteBuf buf, SpawnerStatePayload p) {
        BlockPos.STREAM_CODEC.encode(buf, p.pos);
        ResourceLocation.STREAM_CODEC.encode(buf, p.dimensionId);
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
        ByteBufCodecs.VAR_INT.encode(buf, p.maxSizeConfig);
        ByteBufCodecs.VAR_INT.encode(buf, p.minDelayConfig);
        ByteBufCodecs.VAR_INT.encode(buf, p.maxPerWaveConfig);

        ByteBufCodecs.VAR_INT.encode(buf, p.availableMobs.size());
        for (SpawnerMenu.ClientMobEntry e : p.availableMobs) {
            ENTRY_CODEC.encode(buf, e);
        }
        ByteBufCodecs.VAR_INT.encode(buf, p.selectedMobs.size());
        for (ResourceLocation id : p.selectedMobs) {
            ResourceLocation.STREAM_CODEC.encode(buf, id);
        }
    }

    private static SpawnerStatePayload decode(ByteBuf buf) {
        BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
        ResourceLocation dimId = ResourceLocation.STREAM_CODEC.decode(buf);
        int size = ByteBufCodecs.VAR_INT.decode(buf);
        int mask = ByteBufCodecs.VAR_INT.decode(buf);
        boolean blacklist = ByteBufCodecs.BOOL.decode(buf);
        int delay = ByteBufCodecs.VAR_INT.decode(buf);
        int perWave = ByteBufCodecs.VAR_INT.decode(buf);
        int warmupCfg = ByteBufCodecs.VAR_INT.decode(buf);
        boolean soundOn = ByteBufCodecs.BOOL.decode(buf);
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
        int maxSize = ByteBufCodecs.VAR_INT.decode(buf);
        int minDelay = ByteBufCodecs.VAR_INT.decode(buf);
        int maxPerWave = ByteBufCodecs.VAR_INT.decode(buf);

        int availCount = ByteBufCodecs.VAR_INT.decode(buf);
        List<SpawnerMenu.ClientMobEntry> available = new ArrayList<>(availCount);
        for (int i = 0; i < availCount; i++) {
            available.add(ENTRY_CODEC.decode(buf));
        }
        int selCount = ByteBufCodecs.VAR_INT.decode(buf);
        List<ResourceLocation> selected = new ArrayList<>(selCount);
        for (int i = 0; i < selCount; i++) {
            selected.add(ResourceLocation.STREAM_CODEC.decode(buf));
        }
        return new SpawnerStatePayload(pos, dimId, size, mask, blacklist, delay, perWave, warmupCfg, soundOn,
                limit, autoKill, autoKillLoot, canMove, canAttack,
                yOffset, hpMode, autoCollect, neverDespawn, fireImmune, xpMult, formMode, waveMode, autoKillCount,
                maxSize, minDelay, maxPerWave, available, selected);
    }

    public static SpawnerStatePayload fromBlockEntity(AbstractDimensionSpawnerBlockEntity be, ServerLevel level) {
        DimensionMobPoolCache.DimensionPool pool = DimensionMobPoolCache.getOrBuild(level);
        List<SpawnerMenu.ClientMobEntry> entries = new ArrayList<>();
        for (DimensionMobPoolCache.MobEntry entry : pool.getFilteredForCategory(be.getCategory())) {
            entries.add(new SpawnerMenu.ClientMobEntry(entry.id(), entry.habitat()));
        }
        return new SpawnerStatePayload(
                be.getBlockPos(),
                level.dimension().location(),
                be.getSpawnSize(),
                be.getHabitatMask(),
                be.isUseBlacklist(),
                be.getSpawnDelayTicks(),
                be.getMobsPerWave(),
                be.getWarmupConfigTicks(),
                be.isSoundEnabled(),
                be.getSpawnLimit(),
                be.getAutoKillTicks(),
                be.isAutoKillWithLoot(),
                be.isMobCanMove(),
                be.isMobCanAttack(),
                be.getSpawnYOffset(),
                be.getHpMode(),
                be.isAutoCollectLoot(),
                be.isNeverDespawn(),
                be.isFireImmune(),
                be.getXpMultiplier(),
                be.getMobFormMode(),
                be.isWaveMode(),
                be.getAutoKillCount(),
                ModConfig.MAX_SPAWN_SIZE.get(),
                ModConfig.MIN_SPAWN_DELAY_TICKS.get(),
                ModConfig.MAX_MOBS_PER_WAVE.get(),
                entries,
                new ArrayList<>(be.getCheckedMobs())
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
