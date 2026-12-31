package com.example.dimmobspawners.loot;

import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import com.example.dimmobspawners.blockentity.LootChestBlockEntity;
import com.example.dimmobspawners.xp.XpTankLinkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks each player's last-placed / last-clicked Loot Chest so right-clicking
 * any of the 3 Dimension Mob Spawner blocks links them effortlessly.
 * Also routes dead mob drops:
 * 1) Directly into the spawner's linked Loot Chest network (Single / Double / Quad).
 * 2) Otherwise into the spawner block's internal 27-slot item buffer so Pipez / item pipes
 *    can extract and carry them into any connected chest.
 */
public final class LootChestLinkManager {
    private static final Map<UUID, LinkedTarget> PLAYER_LAST_CHEST = new ConcurrentHashMap<>();

    public record LinkedTarget(ResourceLocation dimension, BlockPos pos) {}

    public static void setPlayerActiveChest(UUID playerId, ResourceLocation dim, BlockPos pos) {
        PLAYER_LAST_CHEST.put(playerId, new LinkedTarget(dim, pos.immutable()));
    }

    public static LinkedTarget getPlayerActiveChest(UUID playerId) {
        return PLAYER_LAST_CHEST.get(playerId);
    }

    public static void clear() {
        PLAYER_LAST_CHEST.clear();
    }

    /**
     * Routes all drops from a dead spawner-tagged mob into the linked Loot Chest
     * or the spawner's internal pipe buffer. Any items inserted are removed from {@code drops}.
     */
    public static void routeDrops(ServerLevel level, Mob mob, Collection<ItemEntity> drops) {
        if (drops == null || drops.isEmpty()) return;
        BlockPos spawnerPos = XpTankLinkManager.parseSpawnerPosFromEntity(mob);
        if (spawnerPos == null) return;

        BlockEntity spawnerBe = level.getBlockEntity(spawnerPos);
        if (!(spawnerBe instanceof AbstractDimensionSpawnerBlockEntity spawner)) {
            return;
        }

        LootChestBlockEntity linkedChest = null;
        BlockPos chestPos = spawner.getLinkedLootChestPos();
        if (chestPos != null && level.getBlockEntity(chestPos) instanceof LootChestBlockEntity chest) {
            linkedChest = chest;
        }

        Iterator<ItemEntity> it = drops.iterator();
        while (it.hasNext()) {
            ItemEntity entity = it.next();
            ItemStack stack = entity.getItem();
            if (stack.isEmpty()) {
                it.remove();
                continue;
            }

            // 1. Direct link -> Loot Chest cluster (27 / 54 / 108 slots)
            if (linkedChest != null) {
                stack = linkedChest.insertIntoCluster(level, stack);
            }

            // 2. Fallback / pipe mode -> Spawner block's internal 27-slot buffer (pulled by Pipez/Hoppers)
            if (!stack.isEmpty()) {
                stack = spawner.insertIntoInternalBuffer(stack);
            }

            if (stack.isEmpty()) {
                it.remove();
            } else {
                entity.setItem(stack);
            }
        }
    }

    private LootChestLinkManager() {}
}
