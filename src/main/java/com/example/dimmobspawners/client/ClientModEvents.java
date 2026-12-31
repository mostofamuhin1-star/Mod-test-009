package com.example.dimmobspawners.client;

import com.example.dimmobspawners.DimensionMobSpawners;
import com.example.dimmobspawners.client.render.SpawnerBlockEntityRenderer;
import com.example.dimmobspawners.client.render.XpTankBlockEntityRenderer;
import com.example.dimmobspawners.client.render.XpTapBlockEntityRenderer;
import com.example.dimmobspawners.client.screen.LootChestScreen;
import com.example.dimmobspawners.client.screen.SpawnerScreen;
import com.example.dimmobspawners.registry.ModBlockEntities;
import com.example.dimmobspawners.registry.ModMenus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = DimensionMobSpawners.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientModEvents {
    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.SPAWNER_MENU.get(), SpawnerScreen::new);
        event.register(ModMenus.LOOT_CHEST_MENU.get(), LootChestScreen::new);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.MOB_SPAWNER_NORMAL.get(), SpawnerBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.MOB_SPAWNER_CUSTOM.get(), SpawnerBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.MOB_SPAWNER_ALL.get(), SpawnerBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.XP_TANK.get(), XpTankBlockEntityRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.XP_TAP.get(), XpTapBlockEntityRenderer::new);
    }

    private ClientModEvents() {}
}
