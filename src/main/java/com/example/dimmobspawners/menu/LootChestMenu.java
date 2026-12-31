package com.example.dimmobspawners.menu;

import com.example.dimmobspawners.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Scrollable Loot Chest menu supporting:
 * - Single Chest: 27 slots (3 rows)
 * - Double Chest: 54 slots (6 rows)
 * - Quad / Four Chest: 108 slots (12 rows, scrollable 6-row viewport)
 * Uses vanilla clickMenuButton for zero-packet server-authoritative scrolling.
 */
public class LootChestMenu extends AbstractContainerMenu {
    public static final int COLS = 9;
    public static final int MAX_VISIBLE_ROWS = 6;
    public static final int SLOT_SIZE = 18;
    public static final int CHEST_START_X = 8;
    public static final int CHEST_START_Y = 34; // Leaves clean room for Search Bar above slots

    private final Container backing;
    private final BlockPos blockPos;
    private final int totalRows;
    private final int visibleRows;
    private final int maxScrollRow;
    private int scrollRow = 0;

    // Client constructor (IMenuTypeExtension)
    public LootChestMenu(int containerId, Inventory playerInventory, FriendlyByteBuf buf) {
        this(containerId, playerInventory,
                new SimpleContainer(Math.max(27, buf.readVarInt())),
                buf.readBlockPos());
    }

    // Server constructor
    public LootChestMenu(int containerId, Inventory playerInventory, Container backing, BlockPos pos) {
        super(ModMenus.LOOT_CHEST_MENU.get(), containerId);
        this.backing = backing;
        this.blockPos = pos;
        int totalSlots = Math.max(27, backing.getContainerSize());
        this.totalRows = (totalSlots + COLS - 1) / COLS;
        this.visibleRows = Math.min(MAX_VISIBLE_ROWS, this.totalRows);
        this.maxScrollRow = Math.max(0, this.totalRows - this.visibleRows);

        // Sync scrollRow to client automatically via DataSlot
        this.addDataSlot(new DataSlot() {
            @Override
            public int get() { return scrollRow; }
            @Override
            public void set(int value) { scrollRow = Math.max(0, Math.min(maxScrollRow, value)); }
        });

        // Visible chest viewport slots
        for (int r = 0; r < visibleRows; r++) {
            for (int c = 0; c < COLS; c++) {
                int viewIdx = r * COLS + c;
                this.addSlot(new ViewportSlot(backing, viewIdx,
                        CHEST_START_X + c * SLOT_SIZE,
                        CHEST_START_Y + r * SLOT_SIZE));
            }
        }

        // Player inventory (3x9 + hotbar)
        int invY = CHEST_START_Y + visibleRows * SLOT_SIZE + 14;
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                this.addSlot(new Slot(playerInventory, c + r * 9 + 9,
                        CHEST_START_X + c * SLOT_SIZE, invY + r * SLOT_SIZE));
            }
        }
        int hotbarY = invY + 58;
        for (int c = 0; c < 9; c++) {
            this.addSlot(new Slot(playerInventory, c,
                    CHEST_START_X + c * SLOT_SIZE, hotbarY));
        }
    }

    public int getTotalSlots() { return backing.getContainerSize(); }
    public int getTotalRows() { return totalRows; }
    public int getVisibleRows() { return visibleRows; }
    public int getScrollRow() { return scrollRow; }
    public int getMaxScrollRow() { return maxScrollRow; }
    public BlockPos getBlockPos() { return blockPos; }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (maxScrollRow <= 0) return false;
        int next = scrollRow;
        if (id == 0) {
            next = Math.max(0, scrollRow - 1);
        } else if (id == 1) {
            next = Math.min(maxScrollRow, scrollRow + 1);
        } else if (id >= 100) {
            next = Math.max(0, Math.min(maxScrollRow, id - 100));
        }
        if (next != scrollRow) {
            scrollRow = next;
            this.broadcastChanges();
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        int viewportCount = visibleRows * COLS;
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;

        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();

        if (index < viewportCount) {
            if (!this.moveItemStackTo(stack, viewportCount, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            if (!this.moveItemStackTo(stack, 0, viewportCount, false)) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return this.backing.stillValid(player);
    }

    /**
     * Slot that maps its visible index through the current {@link #scrollRow} offset
     * into the underlying 27 / 54 / 81 / 108 slot backing container.
     */
    private class ViewportSlot extends Slot {
        private final int viewIndex;

        private ViewportSlot(Container container, int viewIndex, int x, int y) {
            super(container, viewIndex, x, y);
            this.viewIndex = viewIndex;
        }

        private int realIndex() {
            return scrollRow * COLS + viewIndex;
        }

        @Override
        public ItemStack getItem() {
            int idx = realIndex();
            return idx < container.getContainerSize() ? container.getItem(idx) : ItemStack.EMPTY;
        }

        @Override
        public void set(ItemStack stack) {
            int idx = realIndex();
            if (idx < container.getContainerSize()) {
                container.setItem(idx, stack);
                this.setChanged();
            }
        }

        @Override
        public void setByPlayer(ItemStack newStack, ItemStack oldStack) {
            this.set(newStack);
        }

        @Override
        public ItemStack remove(int amount) {
            int idx = realIndex();
            return idx < container.getContainerSize() ? container.removeItem(idx, amount) : ItemStack.EMPTY;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return realIndex() < container.getContainerSize();
        }
    }
}
