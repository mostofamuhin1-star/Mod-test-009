package com.example.dimmobspawners.item;

import com.example.dimmobspawners.blockentity.AbstractDimensionSpawnerBlockEntity;
import com.example.dimmobspawners.network.SpawnerStatePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Remote controller for Dimension Mob Spawners.
 * - Plain Right-Click on any spawner block links it (no Shift needed).
 * - Right-Click in the air or on any other block opens the linked spawner's Main Menu remotely.
 */
public class SpawnerRemoteItem extends Item {
    public static final String KEY_DIM = "LinkedDim";
    public static final String KEY_X = "LinkedX";
    public static final String KEY_Y = "LinkedY";
    public static final String KEY_Z = "LinkedZ";

    public SpawnerRemoteItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static void linkTo(ItemStack stack, ResourceLocation dimId, BlockPos pos) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putString(KEY_DIM, dimId.toString());
            tag.putInt(KEY_X, pos.getX());
            tag.putInt(KEY_Y, pos.getY());
            tag.putInt(KEY_Z, pos.getZ());
        });
    }

    public static BlockPos getLinkedPos(ItemStack stack, ResourceLocation currentDim) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        if (!tag.contains(KEY_DIM) || !tag.contains(KEY_X) || !tag.contains(KEY_Y) || !tag.contains(KEY_Z)) {
            return null;
        }
        if (!currentDim.toString().equals(tag.getString(KEY_DIM))) {
            return null;
        }
        return new BlockPos(tag.getInt(KEY_X), tag.getInt(KEY_Y), tag.getInt(KEY_Z));
    }

    public static boolean isHoldingLinkedRemote(Player player, BlockPos pos) {
        ResourceLocation dim = player.level().dimension().location();
        for (ItemStack held : List.of(player.getMainHandItem(), player.getOffhandItem())) {
            if (held.getItem() instanceof SpawnerRemoteItem) {
                BlockPos linked = getLinkedPos(held, dim);
                if (pos.equals(linked)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos clickedPos = context.getClickedPos();
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();

        if (level.getBlockEntity(clickedPos) instanceof AbstractDimensionSpawnerBlockEntity) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                linkTo(stack, level.dimension().location(), clickedPos);
                serverPlayer.displayClientMessage(
                        Component.literal("§aLinked to Spawner at " + clickedPos.getX() + ", " + clickedPos.getY() + ", " + clickedPos.getZ()),
                        true
                );
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // Right-clicking any non-spawner block opens the linked spawner's Main Menu remotely!
        if (player != null) {
            return openLinkedSpawner(level, player, stack)
                    ? InteractionResult.sidedSuccess(level.isClientSide)
                    : InteractionResult.PASS;
        }
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (openLinkedSpawner(level, player, stack)) {
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        return InteractionResultHolder.pass(stack);
    }

    private boolean openLinkedSpawner(Level level, Player player, ItemStack stack) {
        BlockPos linked = getLinkedPos(stack, level.dimension().location());
        if (linked == null) {
            if (!level.isClientSide && player instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.literal("§eRight-click a Spawner block first to link."), true);
            }
            return false;
        }
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
            BlockEntity be = serverLevel.getBlockEntity(linked);
            if (be instanceof AbstractDimensionSpawnerBlockEntity spawner) {
                serverPlayer.openMenu(spawner, buf -> buf.writeBlockPos(linked));
                PacketDistributor.sendToPlayer(serverPlayer, SpawnerStatePayload.fromBlockEntity(spawner, serverLevel));
            } else {
                serverPlayer.displayClientMessage(Component.literal("§cLinked Spawner not found or chunk unloaded."), true);
            }
        }
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            CompoundTag tag = data.copyTag();
            if (tag.contains(KEY_X) && tag.contains(KEY_Y) && tag.contains(KEY_Z)) {
                tooltip.add(Component.literal("§aLinked: §f" + tag.getInt(KEY_X) + ", " + tag.getInt(KEY_Y) + ", " + tag.getInt(KEY_Z)));
                tooltip.add(Component.literal("§7Right-click to open spawner remotely"));
                return;
            }
        }
        tooltip.add(Component.literal("§eRight-click any Spawner block to link"));
    }
}
