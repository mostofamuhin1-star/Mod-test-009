package com.example.dimmobspawners.blockentity;

import com.example.dimmobspawners.block.XpTapBlock;
import com.example.dimmobspawners.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Animated Tap / Faucet block attached to a tank.
 * While OPEN: valve wheel spins smoothly; ONLY XP pours out as orbs/stream (never Water or Lava).
 */
public class XpTapBlockEntity extends BlockEntity {
    private boolean open = false;
    private float valveAngle = 0.0f;

    public XpTapBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.XP_TAP.get(), pos, state);
    }

    public boolean isOpen() { return open; }
    public float getValveAngle() { return valveAngle; }

    public void setOpen(boolean open) {
        this.open = open;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public boolean isConnectedToXpTank() {
        if (level == null) return false;
        Direction facing = getBlockState().getValue(XpTapBlock.FACING);
        BlockPos tankPos = worldPosition.relative(facing.getOpposite());
        if (level.getBlockEntity(tankPos) instanceof XpTankBlockEntity tank) {
            return tank.getNetworkFluidKind() == XpTankBlockEntity.FLUID_XP && tank.getNetworkMb() > 0;
        }
        return false;
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, XpTapBlockEntity be) {
        if (be.open) {
            be.valveAngle = (be.valveAngle + 14.0f) % 360.0f;
            if (be.isConnectedToXpTank() && level.random.nextFloat() < 0.65f) {
                level.addParticle(
                        ParticleTypes.HAPPY_VILLAGER,
                        pos.getX() + 0.5 + (level.random.nextDouble() - 0.5) * 0.12,
                        pos.getY() + 0.35,
                        pos.getZ() + 0.5 + (level.random.nextDouble() - 0.5) * 0.12,
                        0.0, -0.08, 0.0
                );
            }
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, XpTapBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel) || !be.open) {
            return;
        }
        if (level.getGameTime() % 4 != 0) {
            return;
        }
        Direction facing = state.getValue(XpTapBlock.FACING);
        BlockPos tankPos = pos.relative(facing.getOpposite());
        if (!(serverLevel.getBlockEntity(tankPos) instanceof XpTankBlockEntity tank)) {
            be.setOpen(false);
            return;
        }
        // Only XP pours out freely when tap is open; Water/Lava require clicking with a bucket
        if (tank.getNetworkFluidKind() != XpTankBlockEntity.FLUID_XP) {
            return;
        }
        int extracted = tank.extractXpFromNetwork(serverLevel, 25);
        if (extracted <= 0) {
            return;
        }
        ExperienceOrb orb = new ExperienceOrb(
                serverLevel,
                pos.getX() + 0.5,
                pos.getY() + 0.15,
                pos.getZ() + 0.5,
                extracted
        );
        orb.setDeltaMovement(0.0, -0.15, 0.0);
        serverLevel.addFreshEntity(orb);

        serverLevel.sendParticles(
                ParticleTypes.ENCHANT,
                pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5,
                3, 0.08, 0.15, 0.08, 0.02
        );
        if (level.getGameTime() % 16 == 0) {
            serverLevel.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.2f, 1.3f);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Open", open);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Open")) open = tag.getBoolean("Open");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putBoolean("Open", open);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
