package com.example.dimmobspawners.block;

import com.example.dimmobspawners.blockentity.XpTankBlockEntity;
import com.example.dimmobspawners.blockentity.XpTapBlockEntity;
import com.example.dimmobspawners.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Animated pipe/faucet block attached to the side of a tank.
 * - Right-click with empty hand: toggles ON/OFF. When ON, ONLY XP pours out (never Water or Lava).
 * - Right-click with an empty Bucket: opens tap and fills Water or Lava from the connected tank.
 */
public class XpTapBlock extends BaseEntityBlock {
    public static final MapCodec<XpTapBlock> CODEC = simpleCodec(XpTapBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    private static final VoxelShape SHAPE_NORTH = Block.box(4, 3, 6, 12, 12, 16);
    private static final VoxelShape SHAPE_SOUTH = Block.box(4, 3, 0, 12, 12, 10);
    private static final VoxelShape SHAPE_WEST = Block.box(6, 3, 4, 16, 12, 12);
    private static final VoxelShape SHAPE_EAST = Block.box(0, 3, 4, 10, 12, 12);

    public XpTapBlock(Properties properties) {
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
        Direction face = context.getClickedFace();
        if (face.getAxis().isHorizontal()) {
            return this.defaultBlockState().setValue(FACING, face);
        }
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SHAPE_SOUTH;
            case WEST -> SHAPE_WEST;
            case EAST -> SHAPE_EAST;
            default -> SHAPE_NORTH;
        };
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new XpTapBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return createTickerHelper(type, ModBlockEntities.XP_TAP.get(), XpTapBlockEntity::clientTick);
        }
        return createTickerHelper(type, ModBlockEntities.XP_TAP.get(), XpTapBlockEntity::serverTick);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (!stack.is(Items.BUCKET)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!(level instanceof ServerLevel serverLevel) || !(level.getBlockEntity(pos) instanceof XpTapBlockEntity tap)) {
            return ItemInteractionResult.SUCCESS;
        }

        Direction facing = state.getValue(FACING);
        BlockPos tankPos = pos.relative(facing.getOpposite());
        if (!(serverLevel.getBlockEntity(tankPos) instanceof XpTankBlockEntity tank)) {
            return ItemInteractionResult.FAIL;
        }

        int kind = tank.getNetworkFluidKind();
        if (kind == XpTankBlockEntity.FLUID_WATER && tank.getNetworkMb() >= 1000) {
            int taken = tank.extractFluidMbFromNetwork(serverLevel, 1000, XpTankBlockEntity.FLUID_WATER);
            if (taken >= 1000) {
                tap.setOpen(true);
                giveBucket(player, hand, stack, new ItemStack(Items.WATER_BUCKET));
                serverLevel.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 1.0f, 1.0f);
                return ItemInteractionResult.CONSUME;
            }
        } else if (kind == XpTankBlockEntity.FLUID_LAVA && tank.getNetworkMb() >= 1000) {
            int taken = tank.extractFluidMbFromNetwork(serverLevel, 1000, XpTankBlockEntity.FLUID_LAVA);
            if (taken >= 1000) {
                tap.setOpen(true);
                giveBucket(player, hand, stack, new ItemStack(Items.LAVA_BUCKET));
                serverLevel.playSound(null, pos, SoundEvents.BUCKET_FILL_LAVA, SoundSource.BLOCKS, 1.0f, 1.0f);
                return ItemInteractionResult.CONSUME;
            }
        } else if (kind == XpTankBlockEntity.FLUID_XP) {
            tap.setOpen(true);
            if (player instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.literal("§aTap: ON (Pouring XP — buckets fill Water/Lava)"), true);
            }
            return ItemInteractionResult.SUCCESS;
        }
        return ItemInteractionResult.FAIL;
    }

    private static void giveBucket(Player player, InteractionHand hand, ItemStack current, ItemStack filled) {
        if (player.getAbilities().instabuild) return;
        if (current.getCount() == 1) {
            player.setItemInHand(hand, filled);
        } else {
            current.shrink(1);
            if (!player.getInventory().add(filled)) {
                player.drop(filled, false);
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hitResult) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof XpTapBlockEntity tap) {
            boolean next = !tap.isOpen();
            tap.setOpen(next);
            if (player instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.literal(next ? "§aTap: ON" : "§cTap: OFF"), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
