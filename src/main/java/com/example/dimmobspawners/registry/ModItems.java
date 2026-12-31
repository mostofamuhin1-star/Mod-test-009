package com.example.dimmobspawners.registry;

import com.example.dimmobspawners.DimensionMobSpawners;
import com.example.dimmobspawners.item.SpawnerRemoteItem;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(DimensionMobSpawners.MOD_ID);

    public static final DeferredItem<SpawnerRemoteItem> SPAWNER_REMOTE = ITEMS.register(
            "spawner_remote",
            () -> new SpawnerRemoteItem(new Item.Properties())
    );

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }

    private ModItems() {}
}
