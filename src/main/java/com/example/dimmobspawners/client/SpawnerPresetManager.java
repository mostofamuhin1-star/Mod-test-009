package com.example.dimmobspawners.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.neoforged.fml.loading.FMLPaths;

import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Client-side preset storage supporting an unlimited number of saved spawner presets
 * persisted to config/dimmobspawners_presets.json.
 */
public final class SpawnerPresetManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<Preset>>() {}.getType();

    public record Preset(
            String name,
            int spawnSize,
            int habitatMask,
            int moddedHabitatMask,
            boolean useBlacklist,
            int spawnDelayTicks,
            int mobsPerWave,
            int warmupTicks,
            boolean soundEnabled,
            List<String> selectedMobIds
    ) {}

    private static Path getFile() {
        return FMLPaths.CONFIGDIR.get().resolve("dimmobspawners_presets.json");
    }

    public static List<Preset> loadAll() {
        Path file = getFile();
        if (!Files.exists(file)) {
            return new ArrayList<>();
        }
        try {
            String json = Files.readString(file);
            List<Preset> list = GSON.fromJson(json, LIST_TYPE);
            return list != null ? new ArrayList<>(list) : new ArrayList<>();
        } catch (Throwable ignored) {
            return new ArrayList<>();
        }
    }

    public static void saveAll(List<Preset> presets) {
        try {
            Path file = getFile();
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(presets));
        } catch (Throwable ignored) {}
    }

    public static void addOrReplace(Preset preset) {
        List<Preset> list = loadAll();
        list.removeIf(p -> p.name().equalsIgnoreCase(preset.name()));
        list.add(preset);
        saveAll(list);
    }

    public static void deleteByName(String name) {
        List<Preset> list = loadAll();
        list.removeIf(p -> p.name().equalsIgnoreCase(name));
        saveAll(list);
    }

    private SpawnerPresetManager() {}
}
