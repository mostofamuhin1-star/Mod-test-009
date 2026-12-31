package com.example.dimmobspawners;

import com.example.dimmobspawners.config.ModConfig;
import com.example.dimmobspawners.network.ModNetworking;
import com.example.dimmobspawners.registry.ModBlockEntities;
import com.example.dimmobspawners.registry.ModBlocks;
import com.example.dimmobspawners.registry.ModCreativeTabs;
import com.example.dimmobspawners.registry.ModFluids;
import com.example.dimmobspawners.registry.ModItems;
import com.example.dimmobspawners.registry.ModMenus;
import com.example.dimmobspawners.spawner.DimensionMobPoolCache;
import com.example.dimmobspawners.loot.LootChestLinkManager;
import com.example.dimmobspawners.xp.XpTankLinkManager;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig.Type;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

/**
 * Main entrypoint for Dimension Mob Spawners (NeoForge 1.21.1).
 */
@Mod(DimensionMobSpawners.MOD_ID)
public class DimensionMobSpawners {
    public static final String MOD_ID = "dimmobspawners";
    public static final String TAG_NO_ATTACK = "dimmobspawners_noattack";
    public static final String TAG_NO_MOVE = "dimmobspawners_nomove";
    public static final String TAG_FIRE_IMMUNE = "dimmobspawners_fire_immune";
    public static final Logger LOGGER = LogUtils.getLogger();

    public DimensionMobSpawners(IEventBus modEventBus, ModContainer modContainer) {
        // Register DeferredRegisters
        ModBlocks.register(modEventBus);
        ModItems.register(modEventBus);
        ModFluids.register(modEventBus);
        ModBlockEntities.register(modEventBus);
        ModMenus.register(modEventBus);
        ModCreativeTabs.register(modEventBus);

        // Register networking payloads
        modEventBus.addListener(ModNetworking::register);
        // Expose XP Tank fluid capability for Pipez, Create, Mekanism, and other pipe mods
        modEventBus.addListener(this::registerCapabilities);

        // Register common server/client config
        modContainer.registerConfig(Type.COMMON, ModConfig.SPEC);

        // Clear cached dimension mob pools & link maps cleanly on server shutdown
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        // Cancel attacks from no-attack mobs & fire/sunburn damage for fire-immune mobs
        NeoForge.EVENT_BUS.addListener(this::onLivingIncomingDamage);
        // Route XP dropped by dead spawner mobs directly into their linked XP Tank
        NeoForge.EVENT_BUS.addListener(this::onLivingExperienceDrop);
        // Route dropped items from dead spawner mobs into linked Loot Chest or internal pipe buffer
        NeoForge.EVENT_BUS.addListener(this::onLivingDrops);

        LOGGER.info("Dimension Mob Spawners initialized.");
    }

    private void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                ModBlockEntities.XP_TANK.get(),
                (tank, side) -> tank.getFluidHandler(side)
        );
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.LOOT_CHEST.get(),
                (chest, side) -> chest.getItemHandler()
        );
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.MOB_SPAWNER_NORMAL.get(),
                (spawner, side) -> spawner.getInternalLootHandler()
        );
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.MOB_SPAWNER_CUSTOM.get(),
                (spawner, side) -> spawner.getInternalLootHandler()
        );
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.MOB_SPAWNER_ALL.get(),
                (spawner, side) -> spawner.getInternalLootHandler()
        );
    }

    private void onServerStopping(ServerStoppingEvent event) {
        DimensionMobPoolCache.clear();
        XpTankLinkManager.clear();
        LootChestLinkManager.clear();
    }

    private void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        Entity victim = event.getEntity();
        if (victim.getTags().contains(TAG_FIRE_IMMUNE) && event.getSource().is(DamageTypeTags.IS_FIRE)) {
            event.setCanceled(true);
            victim.clearFire();
            return;
        }
        Entity attacker = event.getSource().getEntity();
        if (attacker != null && attacker.getTags().contains(TAG_NO_ATTACK)) {
            event.setCanceled(true);
            return;
        }
        Entity direct = event.getSource().getDirectEntity();
        if (direct != null && direct.getTags().contains(TAG_NO_ATTACK)) {
            event.setCanceled(true);
        }
    }

    private void onLivingExperienceDrop(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel serverLevel) {
            int dropped = event.getDroppedExperience();
            if (dropped > 0 && XpTankLinkManager.tryRouteXpToTank(serverLevel, mob, dropped)) {
                // Cancel ground orb drop — all XP went directly into the linked XP Tank!
                event.setCanceled(true);
            }
        }
    }

    private void onLivingDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel serverLevel) {
            LootChestLinkManager.routeDrops(serverLevel, mob, event.getDrops());
        }
    }
}
