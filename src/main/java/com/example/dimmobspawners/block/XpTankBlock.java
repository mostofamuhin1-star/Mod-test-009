package com.example.dimmobspawners.block;

import com.example.dimmobspawners.blockentity.XpTankBlockEntity;
import com.example.dimmobspawners.xp.XpTankLinkManager;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Create-mod style expandable tank block supporting XP, Water, and Lava.
 * Right-click with a Water/Lava bucket to fill, or an empty bucket to extract.
 */
public class XpTankBlock extends BaseEntityBlock {
    public static final MapCodec<XpTankBlock> CODEC = simpleCodec(XpTankBlock::new);

    public XpTankBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new XpTankBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
            if (level.getBlockEntity(pos) instanceof XpTankBlockEntity tank) {
                tank.refreshNetwork(serverLevel);
            }
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!state.is(newState.getBlock()) && !level.isClientSide && level instanceof ServerLevel serverLevel) {
            for (var dir : net.minecraft.core.Direction.values()) {
                if (serverLevel.getBlockEntity(pos.relative(dir)) instanceof XpTankBlockEntity neighbor) {
                    neighbor.refreshNetwork(serverLevel);
                }
            }
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (!(level instanceof ServerLevel serverLevel) || !(level.getBlockEntity(pos) instanceof XpTankBlockEntity tank)) {
            if (stack.is(Items.WATER_BUCKET) || stack.is(Items.LAVA_BUCKET) || stack.is(Items.BUCKET)) {
                return ItemInteractionResult.SUCCESS;
            }
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        if (stack.is(Items.WATER_BUCKET)) {
            int added = tank.addFluidMbToNetwork(serverLevel, XpTankBlockEntity.FLUID_WATER, 1000, hitResult.getDirection());
            if (added >= 1000) {
                if (!player.getAbilities().instabuild) {
                    player.setItemInHand(hand, new ItemStack(Items.BUCKET));
                }
                serverLevel.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0f, 1.0f);
                return ItemInteractionResult.CONSUME;
            }
            return ItemInteractionResult.FAIL;
        }

        if (stack.is(Items.LAVA_BUCKET)) {
            int added = tank.addFluidMbToNetwork(serverLevel, XpTankBlockEntity.FLUID_LAVA, 1000, hitResult.getDirection());
            if (added >= 1000) {
                if (!player.getAbilities().instabuild) {
                    player.setItemInHand(hand, new ItemStack(Items.BUCKET));
                }
                serverLevel.playSound(null, pos, SoundEvents.BUCKET_EMPTY_LAVA, SoundSource.BLOCKS, 1.0f, 1.0f);
                return ItemInteractionResult.CONSUME;
            }
            return ItemInteractionResult.FAIL;
        }

        if (stack.is(Items.BUCKET)) {
            int kind = tank.getNetworkFluidKind();
            if (kind == XpTankBlockEntity.FLUID_WATER && tank.getNetworkMb() >= 1000) {
                int taken = tank.extractFluidMbFromNetwork(serverLevel, 1000, XpTankBlockEntity.FLUID_WATER);
                if (taken >= 1000) {
                    giveBucket(player, hand, stack, new ItemStack(Items.WATER_BUCKET));
                    serverLevel.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 1.0f, 1.0f);
                    return ItemInteractionResult.CONSUME;
                }
            } else if (kind == XpTankBlockEntity.FLUID_LAVA && tank.getNetworkMb() >= 1000) {
                int taken = tank.extractFluidMbFromNetwork(serverLevel, 1000, XpTankBlockEntity.FLUID_LAVA);
                if (taken >= 1000) {
                    giveBucket(player, hand, stack, new ItemStack(Items.LAVA_BUCKET));
                    serverLevel.playSound(null, pos, SoundEvents.BUCKET_FILL_LAVA, SoundSource.BLOCKS, 1.0f, 1.0f);
                    return ItemInteractionResult.CONSUME;
                }
            }
        }

        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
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
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer && level instanceof ServerLevel serverLevel) {
            XpTankLinkManager.setPlayerActiveTank(serverPlayer.getUUID(), serverLevel.dimension().location(), pos);
            if (serverLevel.getBlockEntity(pos) instanceof XpTankBlockEntity tank) {
                tank.refreshNetwork(serverLevel);
                String msg = switch (tank.getNetworkFluidKind()) {
                    case XpTankBlockEntity.FLUID_WATER -> String.format("§9Tank: §b%,d / %,d mB Water §7(%d blocks)",
                            tank.getNetworkMb(), tank.getNetworkCapacityMb(), tank.getNetworkBlockCount());
                    case XpTankBlockEntity.FLUID_LAVA -> String.format("§6Tank: §e%,d / %,d mB Lava §7(%d blocks)",
                            tank.getNetworkMb(), tank.getNetworkCapacityMb(), tank.getNetworkBlockCount());
                    default -> String.format("§aXP Tank: §e%,d / %,d XP §7(%d blocks) — Ready to link!",
                            tank.getNetworkXp(), tank.getNetworkCapacity(), tank.getNetworkBlockCount());
                };
                serverPlayer.displayClientMessage(Component.literal(msg), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
