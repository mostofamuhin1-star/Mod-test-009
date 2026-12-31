package com.example.dimmobspawners.xp;

import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import com.example.dimmobspawners.blockentity.XpTankBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks each player's last-placed / last-clicked XP Tank so right-clicking
 * any of the 3 Dimension Mob Spawner blocks links them effortlessly.
 * Also routes XP from dead spawner-tagged mobs directly into their linked XP Tank.
 */
public final class XpTankLinkManager {
    private static final Map<UUID, LinkedTarget> PLAYER_LAST_TANK = new ConcurrentHashMap<>();

    public record LinkedTarget(ResourceLocation dimension, BlockPos pos) {}

    public static void setPlayerActiveTank(UUID playerId, ResourceLocation dim, BlockPos pos) {
        PLAYER_LAST_TANK.put(playerId, new LinkedTarget(dim, pos.immutable()));
    }

    public static LinkedTarget getPlayerActiveTank(UUID playerId) {
        return PLAYER_LAST_TANK.get(playerId);
    }

    public static void clear() {
        PLAYER_LAST_TANK.clear();
    }

    /**
     * Parses a spawner entity tag ("dimmobspawners_src_x_y_z") back into its BlockPos.
     */
    public static BlockPos parseSpawnerPosFromEntity(Entity entity) {
        for (String tag : entity.getTags()) {
            if (tag.startsWith("dimmobspawners_src_")) {
                String coords = tag.substring("dimmobspawners_src_".length());
                String[] parts = coords.split("_");
                if (parts.length == 3) {
                    try {
                        int x = Integer.parseInt(parts[0]);
                        int y = Integer.parseInt(parts[1]);
                        int z = Integer.parseInt(parts[2]);
                        return new BlockPos(x, y, z);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return null;
    }

    /**
     * Attempts to route dropped XP from a dead mob into its spawner's linked XP Tank.
     * Returns true if XP was deposited into a tank (so the caller should cancel ground orb drops).
     */
    public static boolean tryRouteXpToTank(ServerLevel level, Mob mob, int baseXp) {
        if (baseXp <= 0) return false;
        BlockPos spawnerPos = parseSpawnerPosFromEntity(mob);
        if (spawnerPos == null) return false;

        BlockEntity spawnerBe = level.getBlockEntity(spawnerPos);
        if (!(spawnerBe instanceof AbstractDimensionSpawnerBlockEntity spawner)) {
            return false;
        }
        BlockPos tankPos = spawner.getLinkedXpTankPos();
        if (tankPos == null) {
            return false;
        }
        BlockEntity tankBe = level.getBlockEntity(tankPos);
        if (!(tankBe instanceof XpTankBlockEntity tank)) {
            return false;
        }

        int mult = switch (spawner.getXpMultiplier()) {
            case 1 -> 2;
            case 2 -> 5;
            default -> 1;
        };
        int finalXp = Math.max(1, baseXp * mult);
        int inserted = tank.addXpToNetwork(level, finalXp);
        return inserted > 0;
    }

    private XpTankLinkManager() {}
}
