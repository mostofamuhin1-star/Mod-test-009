package com.example.dimmobspawners.blockentity;

import com.example.dimmobspawners.DimensionMobSpawners;
import com.example.dimmobspawners.config.ModConfig;
import com.example.dimmobspawners.menu.SpawnerMenu;
import com.example.dimmobspawners.spawner.DimensionMobPoolCache;
import com.example.dimmobspawners.spawner.HabitatType;
import com.example.dimmobspawners.spawner.SpawnerCategory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.NotNull;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Core BlockEntity handling:
 * - Dimension-wide all-biome pool filtering (Pool -> Category -> Habitat -> Checklist)
 * - 0.5-second (10-tick) startup warmup when redstone turns ON or after clicking Done
 * - Continuous spawning with 0 delay by default (or player-configured seconds/minutes)
 * - Day AND night spawning together while redstone is ON
 * - Safe habitat placement (Land, Water, Air) + anti-lag nearby entity cap
 * - Full NBT persistence
 */
public abstract class AbstractDimensionSpawnerBlockEntity extends BlockEntity implements MenuProvider {
    public static final int DATA_COUNT = 17;
    public static final int MAX_DELAY_TICKS = 72000; // 60 minutes

    private int spawnSize = 10;              // Default 10x10 horizontal area (+/-5)
    private int habitatMask = HabitatType.ALL_MASK;
    private final Set<ResourceLocation> checkedMobs = new LinkedHashSet<>();
    private boolean useBlacklist = false;
    private int spawnDelayTicks = 0;         // Default 0 = continuous, no delay
    private int mobsPerWave = 2;             // Default 2 mobs per selected type
    private int warmupConfigTicks = 10;      // Configurable startup delay after redstone ON (default 0.5s = 10 ticks)
    private int warmupRemainingTicks = 0;    // Active countdown ticks
    private int cooldownTicks = 0;
    private int waveCursor = 0;                // Round-robin rotation so no mob (like armadillo) hogs the wave budget
    private boolean powered = false;
    private boolean configured = false;
    private boolean stopped = false;
    private boolean soundEnabled = true;
    private int spawnLimit = 0;                // 0 = Unlimited (infinity)
    private int spawnedThisCycle = 0;          // Resets when redstone turns OFF -> ON or settings saved
    private int autoKillTicks = 0;             // 0 = Disabled
    private int autoKillCountdownTicks = 0;
    private int autoKillCount = 0;             // 0 = Disabled (kill all after N mobs spawned)
    private int autoKillSpawnedCounter = 0;    // Counts mobs spawned since last count-kill
    private boolean autoKillWithLoot = true;   // Default: drop loot
    private boolean mobCanMove = true;         // When false: MOVEMENT_SPEED=0 (water bucket still pushes!)
    private boolean mobCanAttack = true;       // When false: TAG_NO_ATTACK cancels all attacks
    private int spawnYOffset = 0;              // -5 to +10 vertical spawn offset
    private int hpMode = 0;                    // 0=Normal, 1=1-HP Farm, 2=2x HP, 3=5x HP
    private boolean autoCollectLoot = false;   // Insert killed loot into adjacent chest / player inv
    private boolean neverDespawn = false;      // Call setPersistenceRequired() on spawn
    private boolean fireImmune = false;        // No sunburn / fire / lava damage
    private int xpMultiplier = 0;              // 0=1x, 1=2x, 2=5x XP auto-collect
    private int mobFormMode = 0;               // 0=Normal, 1=Baby, 2=Giant (1.8x), 3=Mini (0.6x)
    private boolean waveMode = false;          // Arena wave progression (wait until wave cleared)
    private int currentWave = 0;
    @Nullable
    private BlockPos linkedXpTankPos = null;
    @Nullable
    private BlockPos linkedLootChestPos = null;
    private final NonNullList<ItemStack> internalLootBuffer = NonNullList.withSize(27, ItemStack.EMPTY);
    private final IItemHandler internalLootHandler = new IItemHandler() {
        @Override
        public int getSlots() { return internalLootBuffer.size(); }
        @Override
        public @NotNull ItemStack getStackInSlot(int slot) {
            return (slot >= 0 && slot < internalLootBuffer.size()) ? internalLootBuffer.get(slot) : ItemStack.EMPTY;
        }
        @Override
        public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            return stack; // Output-only buffer filled by dead spawner mobs
        }
        @Override
        public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0 || slot < 0 || slot >= internalLootBuffer.size()) return ItemStack.EMPTY;
            ItemStack existing = internalLootBuffer.get(slot);
            if (existing.isEmpty()) return ItemStack.EMPTY;
            int take = Math.min(amount, existing.getCount());
            ItemStack out = existing.copyWithCount(take);
            if (!simulate) {
                existing.shrink(take);
                if (existing.isEmpty()) internalLootBuffer.set(slot, ItemStack.EMPTY);
                setChanged();
            }
            return out;
        }
        @Override
        public int getSlotLimit(int slot) { return 64; }
        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) { return false; }
    };
    private final Map<ResourceLocation, Integer> totalSpawnedByType = new LinkedHashMap<>();

    protected final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> getCategory().ordinal();
                case 1 -> spawnSize;
                case 2 -> habitatMask;
                case 3 -> powered ? 1 : 0;
                case 4 -> warmupRemainingTicks;
                case 5 -> spawnDelayTicks;
                case 6 -> mobsPerWave;
                case 7 -> useBlacklist ? 1 : 0;
                case 8 -> warmupConfigTicks;
                case 9 -> soundEnabled ? 1 : 0;
                case 10 -> spawnLimit;
                case 11 -> autoKillTicks;
                case 12 -> (mobCanMove ? 1 : 0) | (mobCanAttack ? 2 : 0) | (autoKillWithLoot ? 4 : 0)
                        | (autoCollectLoot ? 8 : 0) | (neverDespawn ? 16 : 0)
                        | (fireImmune ? 32 : 0) | (waveMode ? 64 : 0);
                case 13 -> spawnYOffset + 5;
                case 14 -> hpMode;
                case 15 -> (mobFormMode & 0xF) | ((xpMultiplier & 0xF) << 4);
                case 16 -> autoKillCount;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case 1 -> spawnSize = value;
                case 2 -> habitatMask = value;
                case 3 -> powered = value != 0;
                case 4 -> warmupRemainingTicks = value;
                case 5 -> spawnDelayTicks = value;
                case 6 -> mobsPerWave = value;
                case 7 -> useBlacklist = value != 0;
                case 8 -> warmupConfigTicks = value;
                case 9 -> soundEnabled = value != 0;
                case 10 -> spawnLimit = Math.max(0, value);
                case 11 -> autoKillTicks = Math.max(0, value);
                case 12 -> {
                    mobCanMove = (value & 1) != 0;
                    mobCanAttack = (value & 2) != 0;
                    autoKillWithLoot = (value & 4) != 0;
                    autoCollectLoot = (value & 8) != 0;
                    neverDespawn = (value & 16) != 0;
                    fireImmune = (value & 32) != 0;
                    waveMode = (value & 64) != 0;
                }
                case 13 -> spawnYOffset = Mth.clamp(value - 5, -5, 10);
                case 14 -> hpMode = Mth.clamp(value, 0, 3);
                case 15 -> {
                    mobFormMode = Mth.clamp(value & 0xF, 0, 3);
                    xpMultiplier = Mth.clamp((value >> 4) & 0xF, 0, 2);
                }
                case 16 -> autoKillCount = Math.max(0, value);
                default -> {}
            }
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

    protected AbstractDimensionSpawnerBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public abstract SpawnerCategory getCategory();

    public ContainerData getDataAccess() {
        return dataAccess;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.dimmobspawners.mob_spawner_" + getCategory().getSerializedName());
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new SpawnerMenu(containerId, playerInventory, this, this.dataAccess);
    }

    // --- Settings Getters & Server-Authoritative Update ---

    public int getSpawnSize() { return spawnSize; }
    public int getHabitatMask() { return habitatMask; }
    public Set<ResourceLocation> getCheckedMobs() { return Collections.unmodifiableSet(checkedMobs); }
    public boolean isUseBlacklist() { return useBlacklist; }
    public int getSpawnDelayTicks() { return spawnDelayTicks; }
    public int getMobsPerWave() { return mobsPerWave; }
    public int getWarmupConfigTicks() { return warmupConfigTicks; }
    public int getWarmupRemainingTicks() { return warmupRemainingTicks; }
    public boolean isPowered() { return powered; }
    public boolean isConfigured() { return configured; }
    public boolean isSoundEnabled() { return soundEnabled; }
    public int getSpawnLimit() { return spawnLimit; }
    public int getSpawnedThisCycle() { return spawnedThisCycle; }
    public int getAutoKillTicks() { return autoKillTicks; }
    public int getAutoKillCount() { return autoKillCount; }
    public boolean isAutoKillWithLoot() { return autoKillWithLoot; }
    public boolean isMobCanMove() { return mobCanMove; }
    public boolean isMobCanAttack() { return mobCanAttack; }
    public int getAutoKillCountdownTicks() { return autoKillCountdownTicks; }
    public int getSpawnYOffset() { return spawnYOffset; }
    public int getHpMode() { return hpMode; }
    public boolean isAutoCollectLoot() { return autoCollectLoot; }
    public boolean isNeverDespawn() { return neverDespawn; }
    public boolean isFireImmune() { return fireImmune; }
    public int getXpMultiplier() { return xpMultiplier; }
    public int getMobFormMode() { return mobFormMode; }
    public boolean isWaveMode() { return waveMode; }
    public int getCurrentWave() { return currentWave; }
    @Nullable
    public BlockPos getLinkedXpTankPos() { return linkedXpTankPos; }
    public void setLinkedXpTankPos(@Nullable BlockPos pos) {
        this.linkedXpTankPos = pos == null ? null : pos.immutable();
        setChanged();
    }
    @Nullable
    public BlockPos getLinkedLootChestPos() { return linkedLootChestPos; }
    public void setLinkedLootChestPos(@Nullable BlockPos pos) {
        this.linkedLootChestPos = pos == null ? null : pos.immutable();
        setChanged();
    }
    public IItemHandler getInternalLootHandler() { return internalLootHandler; }
    public ItemStack insertIntoInternalBuffer(ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack remaining = stack.copy();
        for (int i = 0; i < internalLootBuffer.size() && !remaining.isEmpty(); i++) {
            ItemStack existing = internalLootBuffer.get(i);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, remaining)) {
                int space = existing.getMaxStackSize() - existing.getCount();
                if (space > 0) {
                    int move = Math.min(space, remaining.getCount());
                    existing.grow(move);
                    remaining.shrink(move);
                    setChanged();
                }
            }
        }
        for (int i = 0; i < internalLootBuffer.size() && !remaining.isEmpty(); i++) {
            if (internalLootBuffer.get(i).isEmpty()) {
                int move = Math.min(remaining.getCount(), remaining.getMaxStackSize());
                internalLootBuffer.set(i, remaining.split(move));
                setChanged();
            }
        }
        return remaining;
    }
    public Map<ResourceLocation, Integer> getTotalSpawnedByType() {
        return Collections.unmodifiableMap(totalSpawnedByType);
    }

    public void setPowered(boolean powered) {
        if (this.powered != powered) {
            this.powered = powered;
            if (powered) {
                // Start 0.5-second (10-tick) warmup whenever redstone turns ON
                this.warmupRemainingTicks = this.warmupConfigTicks;
                this.cooldownTicks = 0;
                this.spawnedThisCycle = 0;
                this.autoKillCountdownTicks = this.autoKillTicks;
                this.autoKillSpawnedCounter = 0;
                this.currentWave = 0;
            }
            setChanged();
        }
    }

    /**
     * Called when the player clicks Done in the GUI. Validates/clamps values against server config,
     * persists them, and arms/re-arms the 0.5-second (10-tick) startup warmup.
     */
    public void applySettingsAndArmWarmup(int size, int habitatMask, List<ResourceLocation> mobIds,
                                          boolean useBlacklist, int delayTicks, int perWave, int warmupTicks,
                                          boolean soundEnabled, int spawnLimit, int autoKillTicks,
                                          boolean autoKillWithLoot, boolean mobCanMove, boolean mobCanAttack,
                                          int spawnYOffset, int hpMode, boolean autoCollectLoot, boolean neverDespawn,
                                          boolean fireImmune, int xpMultiplier, int mobFormMode, boolean waveMode,
                                          int autoKillCount) {
        int maxSize = ModConfig.MAX_SPAWN_SIZE.get();
        int maxPerWave = ModConfig.MAX_MOBS_PER_WAVE.get();

        this.spawnSize = Mth.clamp(size, 1, maxSize);
        this.habitatMask = habitatMask & HabitatType.ALL_MASK;
        this.checkedMobs.clear();
        this.checkedMobs.addAll(mobIds);
        this.useBlacklist = useBlacklist;
        this.spawnDelayTicks = Mth.clamp(delayTicks, 0, MAX_DELAY_TICKS);
        this.mobsPerWave = Mth.clamp(perWave, 1, maxPerWave);
        this.warmupConfigTicks = Mth.clamp(warmupTicks, 0, MAX_DELAY_TICKS);
        this.warmupRemainingTicks = this.warmupConfigTicks;
        this.soundEnabled = soundEnabled;
        this.spawnLimit = Math.max(0, spawnLimit);
        this.spawnedThisCycle = 0;
        this.autoKillTicks = Mth.clamp(autoKillTicks, 0, MAX_DELAY_TICKS);
        this.autoKillCountdownTicks = this.autoKillTicks;
        this.autoKillCount = Math.max(0, autoKillCount);
        this.autoKillSpawnedCounter = 0;
        this.autoKillWithLoot = autoKillWithLoot;
        this.mobCanMove = mobCanMove;
        this.mobCanAttack = mobCanAttack;
        this.spawnYOffset = Mth.clamp(spawnYOffset, -5, 10);
        this.hpMode = Mth.clamp(hpMode, 0, 3);
        this.autoCollectLoot = autoCollectLoot;
        this.neverDespawn = neverDespawn;
        this.fireImmune = fireImmune;
        this.xpMultiplier = Mth.clamp(xpMultiplier, 0, 2);
        this.mobFormMode = Mth.clamp(mobFormMode, 0, 3);
        this.waveMode = waveMode;
        this.currentWave = 0;
        this.cooldownTicks = 0;
        this.configured = true;
        setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }


    public String getSpawnerEntityTag() {
        return "dimmobspawners_src_" + worldPosition.getX() + "_" + worldPosition.getY() + "_" + worldPosition.getZ();
    }

    public Map<ResourceLocation, Integer> getAliveSpawnedMobCounts(ServerLevel level) {
        String tag = getSpawnerEntityTag();
        AABB box = new AABB(worldPosition).inflate(64.0);
        Map<ResourceLocation, Integer> counts = new LinkedHashMap<>();
        for (Mob mob : level.getEntitiesOfClass(Mob.class, box, m -> m.isAlive() && m.getTags().contains(tag))) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
            if (id != null) {
                counts.merge(id, 1, Integer::sum);
            }
        }
        List<Map.Entry<ResourceLocation, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Comparator.comparing(e -> e.getKey().toString()));
        Map<ResourceLocation, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, Integer> entry : sorted) {
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    private void collectDroppedItems(ServerLevel level, AABB dropBox, @Nullable ServerPlayer player) {
        List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, dropBox);
        for (ItemEntity itemEntity : drops) {
            ItemStack stack = itemEntity.getItem();
            if (stack.isEmpty()) continue;

            // 1. Try inserting into any adjacent container (chest, barrel, hopper, etc.)
            for (Direction dir : Direction.values()) {
                if (stack.isEmpty()) break;
                BlockEntity adj = level.getBlockEntity(worldPosition.relative(dir));
                if (adj instanceof Container container) {
                    int size = container.getContainerSize();
                    for (int slot = 0; slot < size && !stack.isEmpty(); slot++) {
                        if (!container.canPlaceItem(slot, stack)) continue;
                        ItemStack existing = container.getItem(slot);
                        if (existing.isEmpty()) {
                            int move = Math.min(stack.getCount(), stack.getMaxStackSize());
                            container.setItem(slot, stack.split(move));
                            container.setChanged();
                        } else if (ItemStack.isSameItemSameComponents(existing, stack)
                                && existing.getCount() < existing.getMaxStackSize()) {
                            int move = Math.min(stack.getCount(), existing.getMaxStackSize() - existing.getCount());
                            existing.grow(move);
                            stack.shrink(move);
                            container.setChanged();
                        }
                    }
                }
            }

            // 2. Put any leftover loot directly into player inventory if online
            if (!stack.isEmpty() && player != null) {
                player.getInventory().add(stack);
            }

            if (stack.isEmpty()) {
                itemEntity.discard();
            } else {
                itemEntity.setItem(stack);
            }
        }
        // Note: XP is routed directly to the linked XP Tank (via LivingExperienceDropEvent), never straight to the player.
    }

    private void executeMobRemoval(ServerLevel level, Mob mob, @Nullable ServerPlayer player, boolean dropLoot) {
        if (dropLoot) {
            AABB dropBox = mob.getBoundingBox().inflate(2.5);
            if (player != null) {
                mob.hurt(level.damageSources().playerAttack(player), 1_000_000.0f);
            }
            if (mob.isAlive()) {
                mob.kill();
            }
            if (autoCollectLoot) {
                collectDroppedItems(level, dropBox, player);
            }
        } else {
            mob.discard();
        }
    }

    public int killSpawnedMobs(ServerLevel level, @Nullable ServerPlayer player, boolean dropLoot) {
        String tag = getSpawnerEntityTag();
        AABB box = new AABB(worldPosition).inflate(64.0);
        int removed = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, box, m -> m.getTags().contains(tag))) {
            executeMobRemoval(level, mob, player, dropLoot);
            removed++;
        }
        if (soundEnabled) {
            level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.4f, 1.4f);
        }
        return removed;
    }

    public int killSelectedSpawnedMobs(ServerLevel level, @Nullable ServerPlayer player, boolean dropLoot, List<ResourceLocation> targetMobIds) {
        if (targetMobIds == null || targetMobIds.isEmpty()) {
            return 0;
        }
        Set<ResourceLocation> targets = new HashSet<>(targetMobIds);
        String tag = getSpawnerEntityTag();
        AABB box = new AABB(worldPosition).inflate(64.0);
        int removed = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, box, m -> m.getTags().contains(tag))) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
            if (id != null && targets.contains(id)) {
                executeMobRemoval(level, mob, player, dropLoot);
                removed++;
            }
        }
        if (removed > 0 && soundEnabled) {
            level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.4f, 1.4f);
        }
        return removed;
    }

    private void spawnAreaBorderParticles(ServerLevel level) {
        double half = Math.max(1, spawnSize / 2);
        double minX = worldPosition.getX() - half + 0.5;
        double maxX = worldPosition.getX() + half + 0.5;
        double minZ = worldPosition.getZ() - half + 0.5;
        double maxZ = worldPosition.getZ() + half + 0.5;
        double y = worldPosition.getY() + 0.25;

        var particle = switch (getCategory()) {
            case NORMAL -> ParticleTypes.HAPPY_VILLAGER;
            case CUSTOM -> ParticleTypes.WITCH;
            case ALL -> ParticleTypes.END_ROD;
        };

        int steps = Math.min(12, Math.max(3, spawnSize));
        for (int i = 0; i <= steps; i++) {
            double frac = i / (double) steps;
            double px = minX + (maxX - minX) * frac;
            double pz = minZ + (maxZ - minZ) * frac;
            level.sendParticles(particle, px, y, minZ, 1, 0, 0, 0, 0);
            level.sendParticles(particle, px, y, maxZ, 1, 0, 0, 0, 0);
            level.sendParticles(particle, minX, y, pz, 1, 0, 0, 0, 0);
            level.sendParticles(particle, maxX, y, pz, 1, 0, 0, 0, 0);
        }
    }

    public void onSpawnerBroken() {
        this.stopped = true;
        this.warmupRemainingTicks = 0;
        this.cooldownTicks = 0;
    }

    // --- Core Server Tick ---

    public static void serverTick(Level level, BlockPos pos, BlockState state, AbstractDimensionSpawnerBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel) || be.stopped) {
            return;
        }
        // Sync redstone signal periodically as a safety net alongside neighborChanged
        if (level.getGameTime() % 10 == 0) {
            boolean hasSignal = level.hasNeighborSignal(pos);
            if (be.powered != hasSignal) {
                be.setPowered(hasSignal);
            }
        }
        // Only count down warmup and spawn when powered ON via redstone / Lever
        if (!be.powered || !be.configured) {
            return;
        }

        // Subtle in-world spawn area border preview & floating HUD sync every second while active
        if (level.getGameTime() % 20 == 0) {
            be.spawnAreaBorderParticles(serverLevel);
            serverLevel.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }

        // Enforce no-move / no-attack behavior softly every 10 ticks while keeping water bucket & knockback physics active
        if (level.getGameTime() % 10 == 0 && (!be.mobCanMove || !be.mobCanAttack || be.fireImmune)) {
            String tag = be.getSpawnerEntityTag();
            AABB box = new AABB(pos).inflate(64.0);
            for (Mob mob : serverLevel.getEntitiesOfClass(Mob.class, box, m -> m.isAlive() && m.getTags().contains(tag))) {
                if (!be.mobCanMove) {
                    mob.getNavigation().stop();
                }
                if (!be.mobCanAttack) {
                    mob.setTarget(null);
                    mob.setAggressive(false);
                }
                if (be.fireImmune) {
                    mob.clearFire();
                }
            }
        }

        // Auto-kill timer countdown (when enabled)
        if (be.autoKillTicks > 0) {
            if (be.autoKillCountdownTicks <= 0) {
                be.autoKillCountdownTicks = be.autoKillTicks;
            }
            be.autoKillCountdownTicks--;
            if (be.autoKillCountdownTicks <= 0) {
                be.killSpawnedMobs(serverLevel, null, be.autoKillWithLoot);
                be.autoKillCountdownTicks = be.autoKillTicks;
            }
        }

        if (be.warmupRemainingTicks > 0) {
            be.warmupRemainingTicks--;
            if (be.warmupRemainingTicks == 0 && be.soundEnabled) {
                serverLevel.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.5f, 1.2f);
            }
            be.setChanged();
            return;
        }

        // Per-block spawn limit check (resets when redstone turns OFF -> ON)
        if (be.spawnLimit > 0 && be.spawnedThisCycle >= be.spawnLimit) {
            return;
        }

        if (be.cooldownTicks > 0) {
            be.cooldownTicks--;
            return;
        }

        if (be.waveMode) {
            String tag = be.getSpawnerEntityTag();
            AABB waveBox = new AABB(pos).inflate(64.0);
            int alive = serverLevel.getEntitiesOfClass(Mob.class, waveBox, m -> m.isAlive() && m.getTags().contains(tag)).size();
            if (alive > 0) {
                return;
            }
            be.currentWave++;
        }

        be.cooldownTicks = Math.max(0, be.spawnDelayTicks);
        be.performSpawnWave(serverLevel);
    }

    private void performSpawnWave(ServerLevel level) {
        if (habitatMask == 0) {
            return;
        }

        // Anti-lag safety cap: check living mobs near this spawner
        int radius = Math.max(2, (spawnSize / 2) + 2);
        AABB scanBox = new AABB(worldPosition).inflate(radius, 8, radius);
        int nearbyCount = level.getEntitiesOfClass(Mob.class, scanBox).size();
        int maxNearby = ModConfig.MAX_NEARBY_MOBS.get();
        if (nearbyCount >= maxNearby) {
            return;
        }

        // Filter Evaluation Order:
        // 1. Current dimension's all-biome aggregated spawn pool
        // 2. Block category rule (Normal / Custom / All)
        // 3. Selected habitat filter(s) (Land / Water / Air)
        // 4. Checked/selected mob checklist (Whitelist or Blacklist)
        DimensionMobPoolCache.DimensionPool pool = DimensionMobPoolCache.getOrBuild(level);
        List<DimensionMobPoolCache.MobEntry> candidates = new ArrayList<>();

        for (DimensionMobPoolCache.MobEntry entry : pool.getFilteredForCategory(getCategory())) {
            if (!entry.habitat().isSelected(habitatMask)) {
                continue;
            }
            boolean inList = checkedMobs.contains(entry.id());
            if (useBlacklist ? inList : !inList) {
                continue;
            }
            candidates.add(entry);
        }

        if (candidates.isEmpty()) {
            return;
        }

        RandomSource random = level.random;
        int remainingBudget = maxNearby - nearbyCount;
        int size = candidates.size();
        int startIndex = Math.floorMod(waveCursor, size);

        // Rotate starting point every wave and spawn round-robin (1 of each selected mob per pass)
        // so ALL selected day & night mobs spawn together evenly, never only the first alphabetical mob (e.g. armadillo).
        for (int pass = 0; pass < mobsPerWave && remainingBudget > 0; pass++) {
            for (int offset = 0; offset < size && remainingBudget > 0; offset++) {
                int idx = (startIndex + offset) % size;
                DimensionMobPoolCache.MobEntry entry = candidates.get(idx);

                Optional<EntityType<?>> optType = BuiltInRegistries.ENTITY_TYPE.getOptional(entry.id());
                if (optType.isEmpty()) continue;
                EntityType<?> entityType = optType.get();

                BlockPos spawnPos = findSafePosition(level, random, entry.habitat());
                if (spawnPos != null) {
                    // EntityType.spawn(...) spawns BOTH day and night mobs regardless of light level or time of day,
                    // while preserving standard AI and natural despawning rules.
                    var spawned = entityType.spawn(level, spawnPos, MobSpawnType.NATURAL);
                    if (spawned != null) {
                        spawned.addTag(getSpawnerEntityTag());
                        if (spawned instanceof Mob spawnedMob) {
                            if (!mobCanMove) {
                                spawnedMob.addTag(DimensionMobSpawners.TAG_NO_MOVE);
                                spawnedMob.getNavigation().stop();
                                AttributeInstance speedAttr = spawnedMob.getAttribute(Attributes.MOVEMENT_SPEED);
                                if (speedAttr != null) {
                                    // Stops self-walking while preserving water bucket, piston & knockback physics!
                                    speedAttr.setBaseValue(0.0);
                                }
                            }
                            if (!mobCanAttack) {
                                spawnedMob.addTag(DimensionMobSpawners.TAG_NO_ATTACK);
                                spawnedMob.setTarget(null);
                                spawnedMob.setAggressive(false);
                            }
                            if (neverDespawn) {
                                spawnedMob.setPersistenceRequired();
                            }
                            if (fireImmune) {
                                spawnedMob.addTag(DimensionMobSpawners.TAG_FIRE_IMMUNE);
                                spawnedMob.clearFire();
                            }
                            if (mobFormMode == 1) {
                                if (spawnedMob instanceof AgeableMob ageable) {
                                    ageable.setBaby(true);
                                } else if (spawnedMob instanceof Zombie zombie) {
                                    zombie.setBaby(true);
                                } else {
                                    AttributeInstance scaleAttr = spawnedMob.getAttribute(Attributes.SCALE);
                                    if (scaleAttr != null) scaleAttr.setBaseValue(0.55);
                                }
                            } else if (mobFormMode == 2) {
                                AttributeInstance scaleAttr = spawnedMob.getAttribute(Attributes.SCALE);
                                if (scaleAttr != null) scaleAttr.setBaseValue(1.8);
                            } else if (mobFormMode == 3) {
                                AttributeInstance scaleAttr = spawnedMob.getAttribute(Attributes.SCALE);
                                if (scaleAttr != null) scaleAttr.setBaseValue(0.6);
                            }
                            if (hpMode != 0) {
                                AttributeInstance hpAttr = spawnedMob.getAttribute(Attributes.MAX_HEALTH);
                                if (hpAttr != null) {
                                    double baseHp = hpAttr.getBaseValue();
                                    double targetHp = switch (hpMode) {
                                        case 1 -> 1.0;
                                        case 2 -> baseHp * 2.0;
                                        case 3 -> baseHp * 5.0;
                                        default -> baseHp;
                                    };
                                    hpAttr.setBaseValue(Math.max(1.0, targetHp));
                                    spawnedMob.setHealth((float) Math.max(1.0, targetHp));
                                }
                            }
                        }
                        totalSpawnedByType.merge(entry.id(), 1, Integer::sum);
                        spawnedThisCycle++;
                        if (autoKillCount > 0) {
                            autoKillSpawnedCounter++;
                            if (autoKillSpawnedCounter >= autoKillCount) {
                                killSpawnedMobs(level, null, autoKillWithLoot);
                                autoKillSpawnedCounter = 0;
                            }
                        }
                        setChanged();
                        if (soundEnabled) {
                            level.sendParticles(ParticleTypes.POOF,
                                    spawnPos.getX() + 0.5, spawnPos.getY() + 0.5, spawnPos.getZ() + 0.5,
                                    2, 0.2, 0.2, 0.2, 0.01);
                        }
                        remainingBudget--;
                        if (spawnLimit > 0 && spawnedThisCycle >= spawnLimit) {
                            return;
                        }
                    }
                }
            }
        }

        // Advance cursor so the next wave starts on a different mob if budget runs low
        waveCursor = (startIndex + 1) % size;
    }

    /**
     * Picks a random X/Z within the configured horizontal area (default 10x10, +/-5)
     * and searches vertically for a safe, non-solid position matching the mob's habitat.
     * Ignores light level and time of day so both day and night mobs spawn together.
     */
    @Nullable
    private BlockPos findSafePosition(ServerLevel level, RandomSource random, HabitatType habitat) {
        int half = Math.max(1, spawnSize / 2);
        int baseX = worldPosition.getX();
        int baseY = worldPosition.getY() + spawnYOffset;
        int baseZ = worldPosition.getZ();

        for (int attempt = 0; attempt < 10; attempt++) {
            int x = baseX + random.nextInt(spawnSize) - half;
            int z = baseZ + random.nextInt(spawnSize) - half;

            for (int dy = -3; dy <= 5; dy++) {
                BlockPos candidate = new BlockPos(x, baseY + dy, z);
                if (!level.isInWorldBounds(candidate)) continue;

                switch (habitat) {
                    case WATER -> {
                        boolean inWater = level.getFluidState(candidate).is(Fluids.WATER);
                        boolean aboveClear = level.getFluidState(candidate.above()).is(Fluids.WATER)
                                || level.isEmptyBlock(candidate.above());
                        if (inWater && aboveClear) return candidate;
                    }
                    case AIR -> {
                        if (level.isEmptyBlock(candidate)
                                && level.isEmptyBlock(candidate.above())
                                && level.isEmptyBlock(candidate.above(2))) {
                            return candidate;
                        }
                    }
                    case LAND -> {
                        BlockPos below = candidate.below();
                        boolean solidFloor = level.getBlockState(below).isSolidRender(level, below);
                        boolean spaceClear = !level.getBlockState(candidate).blocksMotion()
                                && !level.getBlockState(candidate.above()).blocksMotion()
                                && level.getFluidState(candidate).isEmpty();
                        if (solidFloor && spaceClear) return candidate;
                    }
                }
            }
        }
        return null;
    }

    // --- NBT Persistence (NeoForge 1.21.1 HolderLookup.Provider API) ---

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("SpawnSize", spawnSize);
        tag.putInt("HabitatMask", habitatMask);
        tag.putBoolean("UseBlacklist", useBlacklist);
        tag.putInt("SpawnDelay", spawnDelayTicks);
        tag.putInt("MobsPerWave", mobsPerWave);
        tag.putInt("WarmupConfigTicks", warmupConfigTicks);
        tag.putInt("WarmupRemaining", warmupRemainingTicks);
        tag.putInt("Cooldown", cooldownTicks);
        tag.putBoolean("Powered", powered);
        tag.putBoolean("Configured", configured);
        tag.putBoolean("SoundEnabled", soundEnabled);
        tag.putInt("SpawnLimit", spawnLimit);
        tag.putInt("SpawnedThisCycle", spawnedThisCycle);
        tag.putInt("AutoKillTicks", autoKillTicks);
        tag.putInt("AutoKillCountdown", autoKillCountdownTicks);
        tag.putInt("AutoKillCount", autoKillCount);
        tag.putInt("AutoKillSpawnedCounter", autoKillSpawnedCounter);
        tag.putBoolean("WaveMode", waveMode);
        tag.putInt("CurrentWave", currentWave);
        if (linkedXpTankPos != null) {
            tag.putInt("LinkedTankX", linkedXpTankPos.getX());
            tag.putInt("LinkedTankY", linkedXpTankPos.getY());
            tag.putInt("LinkedTankZ", linkedXpTankPos.getZ());
        }
        if (linkedLootChestPos != null) {
            tag.putInt("LinkedChestX", linkedLootChestPos.getX());
            tag.putInt("LinkedChestY", linkedLootChestPos.getY());
            tag.putInt("LinkedChestZ", linkedLootChestPos.getZ());
        }
        CompoundTag bufTag = new CompoundTag();
        ContainerHelper.saveAllItems(bufTag, internalLootBuffer, registries);
        tag.put("InternalLootBuffer", bufTag);
        tag.putBoolean("AutoKillWithLoot", autoKillWithLoot);
        tag.putBoolean("MobCanMove", mobCanMove);
        tag.putBoolean("MobCanAttack", mobCanAttack);
        tag.putInt("SpawnYOffset", spawnYOffset);
        tag.putInt("HpMode", hpMode);
        tag.putBoolean("AutoCollectLoot", autoCollectLoot);
        tag.putBoolean("NeverDespawn", neverDespawn);
        tag.putBoolean("FireImmune", fireImmune);
        tag.putInt("XpMultiplier", xpMultiplier);
        tag.putInt("MobFormMode", mobFormMode);
        tag.putBoolean("WaveMode", waveMode);
        tag.putInt("CurrentWave", currentWave);

        CompoundTag statsTag = new CompoundTag();
        for (Map.Entry<ResourceLocation, Integer> e : totalSpawnedByType.entrySet()) {
            statsTag.putInt(e.getKey().toString(), e.getValue());
        }
        tag.put("TotalSpawnedByType", statsTag);

        ListTag mobList = new ListTag();
        for (ResourceLocation id : checkedMobs) {
            mobList.add(StringTag.valueOf(id.toString()));
        }
        tag.put("CheckedMobs", mobList);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("SpawnSize")) spawnSize = tag.getInt("SpawnSize");
        if (tag.contains("HabitatMask")) habitatMask = tag.getInt("HabitatMask");
        if (tag.contains("UseBlacklist")) useBlacklist = tag.getBoolean("UseBlacklist");
        if (tag.contains("SpawnDelay")) spawnDelayTicks = tag.getInt("SpawnDelay");
        if (tag.contains("MobsPerWave")) mobsPerWave = tag.getInt("MobsPerWave");
        if (tag.contains("WarmupConfigTicks")) warmupConfigTicks = tag.getInt("WarmupConfigTicks");
        if (tag.contains("WarmupRemaining")) warmupRemainingTicks = tag.getInt("WarmupRemaining");
        if (tag.contains("Cooldown")) cooldownTicks = tag.getInt("Cooldown");
        if (tag.contains("Powered")) powered = tag.getBoolean("Powered");
        if (tag.contains("Configured")) configured = tag.getBoolean("Configured");
        if (tag.contains("SoundEnabled")) soundEnabled = tag.getBoolean("SoundEnabled");
        if (tag.contains("SpawnLimit")) spawnLimit = Math.max(0, tag.getInt("SpawnLimit"));
        if (tag.contains("SpawnedThisCycle")) spawnedThisCycle = Math.max(0, tag.getInt("SpawnedThisCycle"));
        if (tag.contains("AutoKillTicks")) autoKillTicks = Math.max(0, tag.getInt("AutoKillTicks"));
        if (tag.contains("AutoKillCountdown")) autoKillCountdownTicks = Math.max(0, tag.getInt("AutoKillCountdown"));
        if (tag.contains("AutoKillCount")) autoKillCount = Math.max(0, tag.getInt("AutoKillCount"));
        if (tag.contains("AutoKillSpawnedCounter")) autoKillSpawnedCounter = Math.max(0, tag.getInt("AutoKillSpawnedCounter"));
        if (tag.contains("AutoKillWithLoot")) autoKillWithLoot = tag.getBoolean("AutoKillWithLoot");
        if (tag.contains("MobCanMove")) mobCanMove = tag.getBoolean("MobCanMove");
        if (tag.contains("MobCanAttack")) mobCanAttack = tag.getBoolean("MobCanAttack");
        if (tag.contains("SpawnYOffset")) spawnYOffset = Mth.clamp(tag.getInt("SpawnYOffset"), -5, 10);
        if (tag.contains("HpMode")) hpMode = Mth.clamp(tag.getInt("HpMode"), 0, 3);
        if (tag.contains("AutoCollectLoot")) autoCollectLoot = tag.getBoolean("AutoCollectLoot");
        if (tag.contains("NeverDespawn")) neverDespawn = tag.getBoolean("NeverDespawn");
        if (tag.contains("FireImmune")) fireImmune = tag.getBoolean("FireImmune");
        if (tag.contains("XpMultiplier")) xpMultiplier = Mth.clamp(tag.getInt("XpMultiplier"), 0, 2);
        if (tag.contains("MobFormMode")) mobFormMode = Mth.clamp(tag.getInt("MobFormMode"), 0, 3);
        if (tag.contains("WaveMode")) waveMode = tag.getBoolean("WaveMode");
        if (tag.contains("CurrentWave")) currentWave = Math.max(0, tag.getInt("CurrentWave"));
        if (tag.contains("LinkedTankX") && tag.contains("LinkedTankY") && tag.contains("LinkedTankZ")) {
            linkedXpTankPos = new BlockPos(tag.getInt("LinkedTankX"), tag.getInt("LinkedTankY"), tag.getInt("LinkedTankZ"));
        } else {
            linkedXpTankPos = null;
        }
        if (tag.contains("LinkedChestX") && tag.contains("LinkedChestY") && tag.contains("LinkedChestZ")) {
            linkedLootChestPos = new BlockPos(tag.getInt("LinkedChestX"), tag.getInt("LinkedChestY"), tag.getInt("LinkedChestZ"));
        } else {
            linkedLootChestPos = null;
        }
        internalLootBuffer.clear();
        if (tag.contains("InternalLootBuffer", Tag.TAG_COMPOUND)) {
            ContainerHelper.loadAllItems(tag.getCompound("InternalLootBuffer"), internalLootBuffer, registries);
        }

        totalSpawnedByType.clear();
        if (tag.contains("TotalSpawnedByType", Tag.TAG_COMPOUND)) {
            CompoundTag statsTag = tag.getCompound("TotalSpawnedByType");
            for (String key : statsTag.getAllKeys()) {
                ResourceLocation rl = ResourceLocation.tryParse(key);
                if (rl != null) {
                    totalSpawnedByType.put(rl, Math.max(0, statsTag.getInt(key)));
                }
            }
        }

        checkedMobs.clear();
        if (tag.contains("CheckedMobs", Tag.TAG_LIST)) {
            ListTag mobList = tag.getList("CheckedMobs", Tag.TAG_STRING);
            for (int i = 0; i < mobList.size(); i++) {
                ResourceLocation id = ResourceLocation.tryParse(mobList.getString(i));
                if (id != null) checkedMobs.add(id);
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putBoolean("Powered", powered);
        tag.putInt("SpawnLimit", spawnLimit);
        tag.putInt("SpawnedThisCycle", spawnedThisCycle);
        tag.putInt("AutoKillTicks", autoKillTicks);
        tag.putInt("AutoKillCountdown", autoKillCountdownTicks);
        tag.putInt("AutoKillCount", autoKillCount);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
