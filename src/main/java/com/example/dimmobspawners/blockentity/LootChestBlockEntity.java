package com.example.dimmobspawners.blockentity;

import com.example.dimmobspawners.menu.LootChestMenu;
import com.example.dimmobspawners.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Expandable Spawner Loot Chest:
 * - 1 chest  = 27 slots (Single Chest)
 * - 2 chests = 54 slots (Double Chest, placed side-by-side)
 * - 4 chests = 108 slots (Quad / Four Chest, e.g. 2 double chests front & back)
 * Exposes NeoForge {@link IItemHandler} across the connected cluster so Pipez, Hoppers,
 * and Create pipes can move items freely between chests and spawners.
 */
public class LootChestBlockEntity extends BlockEntity implements MenuProvider {
    public static final int SLOTS_PER_CHEST = 27;
    public static final int MAX_CLUSTER_CHESTS = 4;

    private final NonNullList<ItemStack> items = NonNullList.withSize(SLOTS_PER_CHEST, ItemStack.EMPTY);
    private final IItemHandler itemHandler = new ClusterItemHandler();

    public LootChestBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.LOOT_CHEST.get(), pos, state);
    }

    public IItemHandler getItemHandler() {
        return itemHandler;
    }

    public NonNullList<ItemStack> getOwnItems() {
        return items;
    }

    /**
     * Collects horizontally connected LootChestBlockEntity blocks (1, 2, or up to 4 chests)
     * in a stable X/Z order so slot indices never shuffle randomly.
     */
    public List<LootChestBlockEntity> collectCluster(Level level) {
        List<LootChestBlockEntity> result = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(worldPosition);
        visited.add(worldPosition);

        while (!queue.isEmpty() && result.size() < MAX_CLUSTER_CHESTS) {
            BlockPos cur = queue.poll();
            if (level.getBlockEntity(cur) instanceof LootChestBlockEntity chest) {
                result.add(chest);
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    BlockPos next = cur.relative(dir);
                    if (visited.add(next) && level.getBlockEntity(next) instanceof LootChestBlockEntity) {
                        queue.add(next);
                    }
                }
            }
        }
        result.sort(Comparator.<LootChestBlockEntity>comparingInt(c -> c.worldPosition.getZ())
                .thenComparingInt(c -> c.worldPosition.getX()));
        return result;
    }

    public Container createClusterContainer(Level level) {
        List<LootChestBlockEntity> cluster = collectCluster(level);
        return new ClusterContainer(cluster);
    }

    /**
     * Inserts a stack into this chest cluster (merging existing stacks first, then empty slots).
     * Returns any leftover stack that did not fit.
     */
    public ItemStack insertIntoCluster(Level level, ItemStack stack) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack remaining = stack.copy();
        List<LootChestBlockEntity> cluster = collectCluster(level);

        // Pass 1: merge into matching stacks
        for (LootChestBlockEntity chest : cluster) {
            for (int i = 0; i < SLOTS_PER_CHEST && !remaining.isEmpty(); i++) {
                ItemStack existing = chest.items.get(i);
                if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, remaining)) {
                    int space = existing.getMaxStackSize() - existing.getCount();
                    if (space > 0) {
                        int move = Math.min(space, remaining.getCount());
                        existing.grow(move);
                        remaining.shrink(move);
                        chest.setChanged();
                    }
                }
            }
        }

        // Pass 2: fill empty slots
        for (LootChestBlockEntity chest : cluster) {
            for (int i = 0; i < SLOTS_PER_CHEST && !remaining.isEmpty(); i++) {
                if (chest.items.get(i).isEmpty()) {
                    int move = Math.min(remaining.getCount(), remaining.getMaxStackSize());
                    chest.items.set(i, remaining.split(move));
                    chest.setChanged();
                }
            }
        }
        return remaining;
    }

    public void dropOwnContents(Level level, BlockPos pos) {
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack.copy());
            }
        }
        items.clear();
    }

    @Override
    public Component getDisplayName() {
        int count = level != null ? collectCluster(level).size() : 1;
        String suffix = switch (count) {
            case 2 -> " (Double - 54)";
            case 3 -> " (Triple - 81)";
            case 4 -> " (Quad - 108)";
            default -> " (27)";
        };
        return Component.literal("Loot Chest" + suffix);
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        Container container = level != null ? createClusterContainer(level) : new ClusterContainer(List.of(this));
        return new LootChestMenu(containerId, playerInventory, container, worldPosition);
    }

    private class ClusterItemHandler implements IItemHandler {
        private List<LootChestBlockEntity> getCluster() {
            return level != null ? collectCluster(level) : List.of(LootChestBlockEntity.this);
        }

        @Override
        public int getSlots() {
            return getCluster().size() * SLOTS_PER_CHEST;
        }

        @Override
        public @NotNull ItemStack getStackInSlot(int slot) {
            List<LootChestBlockEntity> c = getCluster();
            int chestIdx = slot / SLOTS_PER_CHEST;
            int local = slot % SLOTS_PER_CHEST;
            if (chestIdx < 0 || chestIdx >= c.size()) return ItemStack.EMPTY;
            return c.get(chestIdx).items.get(local);
        }

        @Override
        public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            if (stack.isEmpty()) return ItemStack.EMPTY;
            List<LootChestBlockEntity> c = getCluster();
            int chestIdx = slot / SLOTS_PER_CHEST;
            int local = slot % SLOTS_PER_CHEST;
            if (chestIdx < 0 || chestIdx >= c.size()) return stack;
            LootChestBlockEntity chest = c.get(chestIdx);
            ItemStack existing = chest.items.get(local);
            if (existing.isEmpty()) {
                int move = Math.min(stack.getCount(), stack.getMaxStackSize());
                if (!simulate) {
                    chest.items.set(local, stack.copyWithCount(move));
                    chest.setChanged();
                }
                return stack.getCount() == move ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - move);
            }
            if (!ItemStack.isSameItemSameComponents(existing, stack)) return stack;
            int space = existing.getMaxStackSize() - existing.getCount();
            if (space <= 0) return stack;
            int move = Math.min(space, stack.getCount());
            if (!simulate) {
                existing.grow(move);
                chest.setChanged();
            }
            return stack.getCount() == move ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - move);
        }

        @Override
        public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0) return ItemStack.EMPTY;
            List<LootChestBlockEntity> c = getCluster();
            int chestIdx = slot / SLOTS_PER_CHEST;
            int local = slot % SLOTS_PER_CHEST;
            if (chestIdx < 0 || chestIdx >= c.size()) return ItemStack.EMPTY;
            LootChestBlockEntity chest = c.get(chestIdx);
            ItemStack existing = chest.items.get(local);
            if (existing.isEmpty()) return ItemStack.EMPTY;
            int take = Math.min(amount, existing.getCount());
            ItemStack out = existing.copyWithCount(take);
            if (!simulate) {
                existing.shrink(take);
                if (existing.isEmpty()) chest.items.set(local, ItemStack.EMPTY);
                chest.setChanged();
            }
            return out;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, @NotNull ItemStack stack) {
            return true;
        }
    }

    private static class ClusterContainer implements Container {
        private final List<LootChestBlockEntity> chests;

        private ClusterContainer(List<LootChestBlockEntity> chests) {
            this.chests = chests;
        }

        @Override
        public int getContainerSize() {
            return chests.size() * SLOTS_PER_CHEST;
        }

        @Override
        public boolean isEmpty() {
            for (LootChestBlockEntity c : chests) {
                for (ItemStack s : c.items) {
                    if (!s.isEmpty()) return false;
                }
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            int idx = slot / SLOTS_PER_CHEST;
            int local = slot % SLOTS_PER_CHEST;
            if (idx < 0 || idx >= chests.size()) return ItemStack.EMPTY;
            return chests.get(idx).items.get(local);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            int idx = slot / SLOTS_PER_CHEST;
            int local = slot % SLOTS_PER_CHEST;
            if (idx < 0 || idx >= chests.size()) return ItemStack.EMPTY;
            ItemStack res = ContainerHelper.removeItem(chests.get(idx).items, local, amount);
            if (!res.isEmpty()) chests.get(idx).setChanged();
            return res;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            int idx = slot / SLOTS_PER_CHEST;
            int local = slot % SLOTS_PER_CHEST;
            if (idx < 0 || idx >= chests.size()) return ItemStack.EMPTY;
            return ContainerHelper.takeItem(chests.get(idx).items, local);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            int idx = slot / SLOTS_PER_CHEST;
            int local = slot % SLOTS_PER_CHEST;
            if (idx < 0 || idx >= chests.size()) return;
            chests.get(idx).items.set(local, stack);
            chests.get(idx).setChanged();
        }

        @Override
        public void setChanged() {
            for (LootChestBlockEntity c : chests) {
                c.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            if (chests.isEmpty()) return false;
            LootChestBlockEntity first = chests.get(0);
            return first.level != null && first.level.getBlockEntity(first.worldPosition) == first
                    && player.distanceToSqr(first.worldPosition.getX() + 0.5, first.worldPosition.getY() + 0.5, first.worldPosition.getZ() + 0.5) <= 64.0;
        }

        @Override
        public void clearContent() {
            for (LootChestBlockEntity c : chests) {
                c.items.clear();
                c.setChanged();
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
    }
}
