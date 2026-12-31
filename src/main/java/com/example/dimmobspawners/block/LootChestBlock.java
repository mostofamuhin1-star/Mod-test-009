package com.example.dimmobspawners.block;

import com.example.dimmobspawners.blockentity.LootChestBlockEntity;
import com.example.dimmobspawners.loot.LootChestLinkManager;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Custom Spawner Loot Chest block:
 * - Right-clicking selects it for linking to any Spawner block (hold a Loot Chest and right-click the spawner).
 * - Automatically merges with adjacent Loot Chests into Double (54) or Quad / Four Chest (108 slots).
 * - Compatible with Pipez, Hoppers, and Create pipes.
 */
public class LootChestBlock extends BaseEntityBlock {
    public static final MapCodec<LootChestBlock> CODEC = simpleCodec(LootChestBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    public LootChestBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LootChestBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
            LootChestLinkManager.setPlayerActiveChest(serverPlayer.getUUID(), serverLevel.dimension().location(), pos);
            if (serverLevel.getBlockEntity(pos) instanceof LootChestBlockEntity chest) {
                int totalSlots = chest.collectCluster(serverLevel).size() * LootChestBlockEntity.SLOTS_PER_CHEST;
                serverPlayer.openMenu(chest, buf -> {
                    buf.writeBlockPos(pos);
                    buf.writeVarInt(totalSlots);
                });
                serverPlayer.displayClientMessage(Component.literal("§aLoot Chest selected (" + totalSlots + " slots) — Right-click a spawner holding a Loot Chest to link!"), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof LootChestBlockEntity chest) {
                chest.dropOwnContents(level, pos);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
