package com.example.dimmobspawners.menu;

import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import com.example.dimmobspawners.item.SpawnerRemoteItem;
import com.example.dimmobspawners.registry.ModMenus;
import com.example.dimmobspawners.spawner.HabitatType;
import com.example.dimmobspawners.spawner.SpawnerCategory;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Unified menu container for all three spawner blocks.
 * Syncs live integers via ContainerData and receives the dimension's mob pool via SpawnerStatePayload.
 */
public class SpawnerMenu extends AbstractContainerMenu {
    private final BlockPos blockPos;
    private final ContainerData data;
    private final ContainerLevelAccess access;

    // Client-synced snapshot populated by SpawnerStatePayload
    private ResourceLocation dimensionId = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
    private final List<ClientMobEntry> availableMobs = new ArrayList<>();
    private final Set<ResourceLocation> selectedMobs = new LinkedHashSet<>();
    private final List<SpawnedMobEntry> aliveSpawnedMobs = new ArrayList<>();
    private final List<MobStatEntry> spawnerStats = new ArrayList<>();
    private int maxSizeConfig = 10;
    private int minDelayConfig = 20;
    private int maxPerWaveConfig = 8;
    private Runnable onStateSynced;
    private Runnable onSpawnedMobsSynced;
    private Runnable onStatsSynced;

    // Client constructor (IMenuTypeExtension)
    public SpawnerMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        this(containerId, playerInventory, extraData.readBlockPos(),
                new SimpleContainerData(AbstractDimensionSpawnerBlockEntity.DATA_COUNT),
                ContainerLevelAccess.NULL);
    }

    // Server constructor
    public SpawnerMenu(int containerId, Inventory playerInventory, AbstractDimensionSpawnerBlockEntity be,
                       ContainerData data) {
        this(containerId, playerInventory, be.getBlockPos(), data,
                ContainerLevelAccess.create(be.getLevel(), be.getBlockPos()));
    }

    private SpawnerMenu(int containerId, Inventory playerInventory, BlockPos blockPos,
                        ContainerData data, ContainerLevelAccess access) {
        super(ModMenus.SPAWNER_MENU.get(), containerId);
        this.blockPos = blockPos;
        this.data = data;
        this.access = access;
        checkContainerDataCount(data, AbstractDimensionSpawnerBlockEntity.DATA_COUNT);
        this.addDataSlots(data);
    }

    public BlockPos getBlockPos() { return blockPos; }
    public SpawnerCategory getCategory() { return SpawnerCategory.fromOrdinal(data.get(0)); }
    public int getSpawnSize() { return data.get(1); }
    public int getHabitatMask() { return data.get(2); }
    public boolean isPowered() { return data.get(3) != 0; }
    public int getWarmupRemainingTicks() { return data.get(4); }
    public int getSpawnDelayTicks() { return data.get(5); }
    public int getMobsPerWave() { return data.get(6); }
    public boolean isUseBlacklist() { return data.get(7) != 0; }
    public int getWarmupConfigTicks() { return data.get(8); }
    public boolean isSoundEnabled() { return data.get(9) != 0; }
    public int getSpawnLimit() { return data.get(10); }
    public int getAutoKillTicks() { return data.get(11); }
    public boolean isMobCanMove() { return (data.get(12) & 1) != 0; }
    public boolean isMobCanAttack() { return (data.get(12) & 2) != 0; }
    public boolean isAutoKillWithLoot() { return (data.get(12) & 4) != 0; }
    public boolean isAutoCollectLoot() { return (data.get(12) & 8) != 0; }
    public boolean isNeverDespawn() { return (data.get(12) & 16) != 0; }
    public boolean isFireImmune() { return (data.get(12) & 32) != 0; }
    public boolean isWaveMode() { return (data.get(12) & 64) != 0; }
    public int getSpawnYOffset() { return data.get(13) - 5; }
    public int getHpMode() { return data.get(14); }
    public int getMobFormMode() { return data.get(15) & 0xF; }
    public int getXpMultiplier() { return (data.get(15) >> 4) & 0xF; }
    public int getAutoKillCount() { return data.get(16); }

    public ResourceLocation getDimensionId() { return dimensionId; }
    public List<ClientMobEntry> getAvailableMobs() { return availableMobs; }
    public Set<ResourceLocation> getSelectedMobs() { return selectedMobs; }
    public List<SpawnedMobEntry> getAliveSpawnedMobs() { return aliveSpawnedMobs; }
    public List<MobStatEntry> getSpawnerStats() { return spawnerStats; }
    public int getMaxSizeConfig() { return maxSizeConfig; }
    public int getMinDelayConfig() { return minDelayConfig; }
    public int getMaxPerWaveConfig() { return maxPerWaveConfig; }

    public void setOnStateSynced(Runnable callback) {
        this.onStateSynced = callback;
    }

    public void setOnSpawnedMobsSynced(Runnable callback) {
        this.onSpawnedMobsSynced = callback;
    }

    public void setOnStatsSynced(Runnable callback) {
        this.onStatsSynced = callback;
    }

    public void applySpawnedMobsList(List<ResourceLocation> ids, List<Integer> counts) {
        this.aliveSpawnedMobs.clear();
        int size = Math.min(ids.size(), counts.size());
        for (int i = 0; i < size; i++) {
            this.aliveSpawnedMobs.add(new SpawnedMobEntry(ids.get(i), counts.get(i)));
        }
        if (this.onSpawnedMobsSynced != null) {
            this.onSpawnedMobsSynced.run();
        }
    }

    public void applySpawnerStats(List<ResourceLocation> ids, List<Integer> totals, List<Integer> alives) {
        this.spawnerStats.clear();
        int size = Math.min(ids.size(), Math.min(totals.size(), alives.size()));
        for (int i = 0; i < size; i++) {
            int total = Math.max(totals.get(i), alives.get(i));
            int alive = Math.max(0, alives.get(i));
            int dead = Math.max(0, total - alive);
            this.spawnerStats.add(new MobStatEntry(ids.get(i), total, alive, dead));
        }
        if (this.onStatsSynced != null) {
            this.onStatsSynced.run();
        }
    }

    public void applyClientSync(ResourceLocation dimensionId, int size, int habitatMask,
                                boolean useBlacklist, int delayTicks, int perWave, int warmupConfigTicks, boolean soundEnabled,
                                int spawnLimit, int autoKillTicks, boolean autoKillWithLoot,
                                boolean mobCanMove, boolean mobCanAttack,
                                int spawnYOffset, int hpMode, boolean autoCollectLoot, boolean neverDespawn,
                                boolean fireImmune, int xpMultiplier, int mobFormMode, boolean waveMode, int autoKillCount,
                                int maxSize, int minDelay, int maxPerWave,
                                List<ClientMobEntry> available, List<ResourceLocation> selected) {
        this.dimensionId = dimensionId;
        this.data.set(1, size);
        this.data.set(2, habitatMask);
        this.data.set(5, delayTicks);
        this.data.set(6, perWave);
        this.data.set(7, useBlacklist ? 1 : 0);
        this.data.set(8, warmupConfigTicks);
        this.data.set(9, soundEnabled ? 1 : 0);
        this.data.set(10, spawnLimit);
        this.data.set(11, autoKillTicks);
        int flags = (mobCanMove ? 1 : 0) | (mobCanAttack ? 2 : 0) | (autoKillWithLoot ? 4 : 0)
                | (autoCollectLoot ? 8 : 0) | (neverDespawn ? 16 : 0) | (fireImmune ? 32 : 0) | (waveMode ? 64 : 0);
        this.data.set(12, flags);
        this.data.set(13, spawnYOffset + 5);
        this.data.set(14, hpMode);
        this.data.set(15, (mobFormMode & 0xF) | ((xpMultiplier & 0xF) << 4));
        this.data.set(16, Math.max(0, autoKillCount));
        this.maxSizeConfig = maxSize;
        this.minDelayConfig = minDelay;
        this.maxPerWaveConfig = maxPerWave;

        this.availableMobs.clear();
        this.availableMobs.addAll(available);
        this.selectedMobs.clear();
        this.selectedMobs.addAll(selected);

        if (this.onStateSynced != null) {
            this.onStateSynced.run();
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return this.access.evaluate((Level level, BlockPos pos) -> {
            BlockEntity be = level.getBlockEntity(pos);
            return be instanceof AbstractDimensionSpawnerBlockEntity
                    && (SpawnerRemoteItem.isHoldingLinkedRemote(player, pos)
                        || player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0);
        }, true);
    }

    public record ClientMobEntry(ResourceLocation id, HabitatType habitat) {}
    public record SpawnedMobEntry(ResourceLocation id, int count) {}
    public record MobStatEntry(ResourceLocation id, int total, int alive, int dead) {}
}
