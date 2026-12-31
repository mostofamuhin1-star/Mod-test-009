package com.example.dimmobspawners.spawner;

import com.example.dimmobspawners.DimensionMobSpawners;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aggregates and caches the natural mob spawn pool across EVERY biome in a dimension
 * ({@code BiomeSource.possibleBiomes()}) PLUS all registered modded living mob entity types
 * from {@code BuiltInRegistries.ENTITY_TYPE}, automatically classifying every mob into
 * LAND, WATER, or AIR using MobCategory, live entity interfaces, and name heuristics.
 */
public final class DimensionMobPoolCache {
    private static final Map<ResourceKey<Level>, DimensionPool> CACHE = new ConcurrentHashMap<>();

    // Explicit vanilla flying/avian entity IDs that may use MONSTER/CREATURE categories
    private static final Set<String> KNOWN_FLYING_IDS = Set.of(
            "minecraft:bat",
            "minecraft:parrot",
            "minecraft:bee",
            "minecraft:phantom",
            "minecraft:ghast",
            "minecraft:blaze",
            "minecraft:vex",
            "minecraft:allay",
            "minecraft:ender_dragon",
            "minecraft:wither",
            "minecraft:breeze"
    );

    private static final String[] WATER_KEYWORDS = {
            "fish", "squid", "dolphin", "shark", "whale", "jelly", "octopus", "crab",
            "lobster", "shrimp", "eel", "ray", "manta", "seal", "walrus", "narwhal",
            "kraken", "leviathan", "piranha", "carp", "salmon", "cod", "trout",
            "otter", "mermaid", "siren", "angler", "seahorse", "starfish", "axolotl",
            "tadpole", "nautilus", "manatee", "orca", "porpoise", "clam", "barnacle",
            "urchin", "anemone", "barracuda", "catfish", "bass", "tuna", "marlin"
    };

    private static final String[] AIR_KEYWORDS = {
            "bird", "hawk", "eagle", "owl", "crow", "raven", "seagull", "parrot",
            "toucan", "hummingbird", "bat", "wyvern", "dragon", "griffin", "gryphon",
            "phoenix", "pixie", "fairy", "wasp", "bee", "hornet", "butterfly", "moth",
            "firefly", "mosquito", "locust", "phantom", "ghast", "wraith", "spectre",
            "banshee", "harpy", "pteranodon", "condor", "vulture", "flamingo", "falcon",
            "sparrow", "pigeon", "pelican", "swan", "crane", "stork", "roc", "angel",
            "seraph", "drake", "cockatoo", "bluejay", "magpie", "dragonfly", "beetle_wing"
    };

    private DimensionMobPoolCache() {}

    public static void clear() {
        CACHE.clear();
    }

    public static DimensionPool getOrBuild(ServerLevel level) {
        return CACHE.computeIfAbsent(level.dimension(), key -> buildPool(level));
    }

    private static DimensionPool buildPool(ServerLevel level) {
        Map<ResourceLocation, HabitatType> classified = new LinkedHashMap<>();

        // 1. Scan EVERY biome belonging to this dimension (vanilla + modded biomes)
        Set<Holder<Biome>> biomes = level.getChunkSource()
                .getGenerator()
                .getBiomeSource()
                .possibleBiomes();

        for (Holder<Biome> biomeHolder : biomes) {
            Biome biome = biomeHolder.value();
            MobSpawnSettings settings = biome.getMobSettings();

            for (MobCategory category : MobCategory.values()) {
                for (MobSpawnSettings.SpawnerData spawnerData : settings.getMobs(category).unwrap()) {
                    EntityType<?> entityType = spawnerData.type;
                    ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entityType);
                    if (id == null || classified.containsKey(id)) {
                        continue;
                    }
                    classified.put(id, classifyHabitat(level, entityType, category, id));
                }
            }
        }

        // 2. Also auto-discover ALL registered modded living mobs (non-minecraft namespace)
        //    so structure/dungeon/boss/event mobs from ANY added mod appear automatically in Land/Water/Air!
        int discoveredModded = 0;
        for (EntityType<?> entityType : BuiltInRegistries.ENTITY_TYPE) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entityType);
            if (id == null || "minecraft".equals(id.getNamespace()) || classified.containsKey(id)) {
                continue;
            }
            MobCategory category = entityType.getCategory();
            // Skip non-mob entities (projectiles, boats, minecarts, items, particles, etc.)
            if (category == MobCategory.MISC) {
                continue;
            }
            // Extra safety check: verify the entity actually extends LivingEntity
            if (!isLivingMobType(level, entityType)) {
                continue;
            }
            classified.put(id, classifyHabitat(level, entityType, category, id));
            discoveredModded++;
        }

        // Sort deterministically by mob ResourceLocation string
        List<MobEntry> entries = new ArrayList<>();
        for (Map.Entry<ResourceLocation, HabitatType> e : classified.entrySet()) {
            entries.add(new MobEntry(e.getKey(), e.getValue()));
        }
        entries.sort(Comparator.comparing(m -> m.id().toString()));

        DimensionMobSpawners.LOGGER.info(
                "Cached {} mobs for {} across {} biomes (auto-discovered {} extra modded mobs).",
                entries.size(), level.dimension().location(), biomes.size(), discoveredModded);

        return new DimensionPool(Collections.unmodifiableList(entries));
    }

    private static boolean isLivingMobType(ServerLevel level, EntityType<?> type) {
        try {
            Entity probe = type.create(level);
            if (probe == null) {
                return false;
            }
            boolean living = probe instanceof LivingEntity;
            probe.discard();
            return living;
        } catch (Throwable ignored) {
            // If a mod entity fails to instantiate outside normal spawn context, keep it if non-MISC
            return type.getCategory() != MobCategory.MISC;
        }
    }

    /**
     * Classifies an EntityType into LAND, WATER, or AIR using:
     * - MobCategory
     * - actual Java entity interfaces (WaterAnimal / AbstractFish / FlyingAnimal / FlyingMob)
     * - expanded registry path keywords for modded mobs.
     */
    public static HabitatType classifyHabitat(ServerLevel level, EntityType<?> type, MobCategory category, ResourceLocation id) {
        // Priority 1: Explicit MobCategory
        if (category == MobCategory.WATER_AMBIENT
                || category == MobCategory.WATER_CREATURE
                || category == MobCategory.UNDERGROUND_WATER_CREATURE
                || category == MobCategory.AXOLOTLS) {
            return HabitatType.WATER;
        }
        if (category == MobCategory.AMBIENT || KNOWN_FLYING_IDS.contains(id.toString())) {
            return HabitatType.AIR;
        }

        // Priority 2: Inspect actual entity class hierarchy (works reliably for most modded mobs!)
        try {
            Entity probe = type.create(level);
            if (probe != null) {
                try {
                    if (probe instanceof WaterAnimal || probe instanceof AbstractFish) {
                        return HabitatType.WATER;
                    }
                    if (probe instanceof FlyingAnimal || probe instanceof FlyingMob) {
                        return HabitatType.AIR;
                    }
                } finally {
                    probe.discard();
                }
            }
        } catch (Throwable ignored) {
            // Fallback gracefully to keyword heuristics below
        }

        // Priority 3: Expanded keyword detection for modded mobs using custom base classes
        String path = id.getPath().toLowerCase(Locale.ROOT);
        for (String kw : WATER_KEYWORDS) {
            if (path.contains(kw)) {
                return HabitatType.WATER;
            }
        }
        for (String kw : AIR_KEYWORDS) {
            if (path.contains(kw)) {
                return HabitatType.AIR;
            }
        }

        return HabitatType.LAND;
    }

    public record MobEntry(ResourceLocation id, HabitatType habitat) {}

    public record DimensionPool(List<MobEntry> allMobs) {
        public List<MobEntry> getFilteredForCategory(SpawnerCategory category) {
            List<MobEntry> out = new ArrayList<>();
            for (MobEntry entry : allMobs) {
                if (category.allowsNamespace(entry.id())) {
                    out.add(entry);
                }
            }
            return out;
        }
    }
}
