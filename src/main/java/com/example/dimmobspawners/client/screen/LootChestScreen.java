package com.example.dimmobspawners.client.screen;

import com.example.dimmobspawners.menu.LootChestMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/**
 * Custom dark-emerald Loot Chest GUI with:
 * - Live Search Bar at the top (highlights matching items green, dims non-matching items)
 * - Scrollbar buttons & mouse wheel scrolling for Triple / Quad (108-slot) chests
 */
public class LootChestScreen extends AbstractContainerScreen<LootChestMenu> {
    private EditBox searchBox;
    private String searchQuery = "";

    public LootChestScreen(LootChestMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = menu.getMaxScrollRow() > 0 ? 194 : 176;
        this.imageHeight = LootChestMenu.CHEST_START_Y + menu.getVisibleRows() * LootChestMenu.SLOT_SIZE + 96;
        this.inventoryLabelX = 8;
        this.inventoryLabelY = LootChestMenu.CHEST_START_Y + menu.getVisibleRows() * LootChestMenu.SLOT_SIZE + 4;
        this.titleLabelX = 8;
        this.titleLabelY = 5;
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        searchBox = new EditBox(font, x + 8, y + 16, 160, 14, Component.literal("Search"));
        searchBox.setHint(Component.literal("§7Search items..."));
        searchBox.setMaxLength(40);
        searchBox.setValue(searchQuery);
        searchBox.setResponder(v -> searchQuery = v == null ? "" : v.trim().toLowerCase(Locale.ROOT));
        addRenderableWidget(searchBox);

        if (menu.getMaxScrollRow() > 0) {
            int btnX = x + 173;
            addRenderableWidget(Button.builder(Component.literal("▲"), b -> sendScroll(0))
                    .bounds(btnX, y + LootChestMenu.CHEST_START_Y, 15, 16).build());
            int botY = y + LootChestMenu.CHEST_START_Y + menu.getVisibleRows() * LootChestMenu.SLOT_SIZE - 16;
            addRenderableWidget(Button.builder(Component.literal("▼"), b -> sendScroll(1))
                    .bounds(btnX, botY, 15, 16).build());
        }
    }

    private void sendScroll(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (menu.getMaxScrollRow() > 0) {
            if (scrollY > 0) sendScroll(0);
            else if (scrollY < 0) sendScroll(1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            if (keyCode == 256) {
                this.onClose();
                return true;
            }
            searchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private boolean matchesSearch(ItemStack stack) {
        if (searchQuery.isEmpty() || stack.isEmpty()) return false;
        String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(Locale.ROOT);
        return name.contains(searchQuery) || id.contains(searchQuery);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        // Dark obsidian-emerald panel background
        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xFF1E242E);
        graphics.fill(x + 1, y + 1, x + imageWidth - 1, y + imageHeight - 1, 0xFF28303D);
        // Emerald border accent
        graphics.renderOutline(x, y, imageWidth, imageHeight, 0xFF18AF6E);

        // Chest viewport slots
        int visibleSlots = menu.getVisibleRows() * LootChestMenu.COLS;
        for (int i = 0; i < visibleSlots; i++) {
            Slot s = menu.slots.get(i);
            int sx = x + s.x - 1;
            int sy = y + s.y - 1;
            graphics.fill(sx, sy, sx + 18, sy + 18, 0xFF151922);
            graphics.renderOutline(sx, sy, 18, 18, 0xFF3E4A5E);

            if (!searchQuery.isEmpty()) {
                ItemStack st = s.getItem();
                if (matchesSearch(st)) {
                    graphics.renderOutline(sx, sy, 18, 18, 0xFF55FF88);
                } else if (!st.isEmpty()) {
                    graphics.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0x88101218);
                }
            }
        }

        // Player inventory slots
        for (int i = visibleSlots; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            int sx = x + s.x - 1;
            int sy = y + s.y - 1;
            graphics.fill(sx, sy, sx + 18, sy + 18, 0xFF1A1F29);
            graphics.renderOutline(sx, sy, 18, 18, 0xFF3C4657);
        }

        // Scroll indicator bar for Triple / Quad chests
        if (menu.getMaxScrollRow() > 0) {
            int trackX = x + 176;
            int trackTop = y + LootChestMenu.CHEST_START_Y + 18;
            int trackBot = y + LootChestMenu.CHEST_START_Y + menu.getVisibleRows() * LootChestMenu.SLOT_SIZE - 18;
            int trackH = Math.max(12, trackBot - trackTop);
            graphics.fill(trackX, trackTop, trackX + 9, trackBot, 0xFF11151C);
            float frac = menu.getScrollRow() / (float) menu.getMaxScrollRow();
            int thumbH = Math.max(10, trackH / (menu.getMaxScrollRow() + 1));
            int thumbY = trackTop + Math.round((trackH - thumbH) * frac);
            graphics.fill(trackX + 1, thumbY, trackX + 8, thumbY + thumbH, 0xFF18AF6E);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, this.title, this.titleLabelX, this.titleLabelY, 0xFF55FF88, false);
        if (menu.getMaxScrollRow() > 0) {
            String rowInfo = (menu.getScrollRow() + 1) + "-" + (menu.getScrollRow() + menu.getVisibleRows()) + "/" + menu.getTotalRows();
            graphics.drawString(font, "§7" + rowInfo, imageWidth - font.width(rowInfo) - 6, 5, 0xFFB0C0D8, false);
        }
        graphics.drawString(font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, 0xFFD0D8E8, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);
    }
}
