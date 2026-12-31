package com.example.dimmobspawners.blockentity;

import com.example.dimmobspawners.registry.ModBlockEntities;
import com.example.dimmobspawners.registry.ModFluids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Create-mod style expandable multiblock tank supporting:
 * - Liquid XP (1 XP = 20 mB, 5,000 XP / 100,000 mB per block)
 * - Water (100 buckets / 100,000 mB per block)
 * - Lava (100 buckets / 100,000 mB per block)
 * Exposes side-aware NeoForge {@link IFluidHandler} for Pipez and all other pipe mods.
 */
public class XpTankBlockEntity extends BlockEntity {
    public static final int FLUID_EMPTY = 0;
    public static final int FLUID_XP = 1;
    public static final int FLUID_WATER = 2;
    public static final int FLUID_LAVA = 3;

    public static final int XP_PER_BLOCK = 5000;
    public static final int MB_PER_BLOCK = XP_PER_BLOCK * ModFluids.MB_PER_XP; // 100,000 mB = 100 buckets
    public static final int MAX_MULTIBLOCK_SIZE = 512;
    // Tight active window so rain stops right after automatic XP intake stops
    public static final long AUTO_RAIN_WINDOW_TICKS = 22L;
    public static final long PIPE_POUR_WINDOW_TICKS = 30L;

    private int storedMb = 0;
    private int storedFluidKind = FLUID_EMPTY;

    // Client-synced snapshot of the entire connected tank network
    private int networkMb = 0;
    private int networkCapacityMb = MB_PER_BLOCK;
    private int networkBlockCount = 1;
    private int networkFluidKind = FLUID_EMPTY;

    // Animation state (synced via getUpdateTag / sendBlockUpdated)
    private long lastAutoFillGameTime = -9999L;
    private int lastAutoFillRate = 0;
    private int lastPipeFillSide = -1;
    private long lastPipeFillGameTime = -9999L;

    private final IFluidHandler defaultFluidHandler = new XpTankFluidHandler(null);
    private final EnumMap<Direction, IFluidHandler> sideFluidHandlers = new EnumMap<>(Direction.class);

    public XpTankBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.XP_TANK.get(), pos, state);
        for (Direction dir : Direction.values()) {
            sideFluidHandlers.put(dir, new XpTankFluidHandler(dir));
        }
    }

    public IFluidHandler getFluidHandler() {
        return defaultFluidHandler;
    }

    public IFluidHandler getFluidHandler(@Nullable Direction side) {
        return side == null ? defaultFluidHandler : sideFluidHandlers.getOrDefault(side, defaultFluidHandler);
    }

    public int getStoredMb() { return storedMb; }
    public int getStoredFluidKind() { return storedFluidKind; }
    public int getNetworkMb() { return networkMb; }
    public int getNetworkCapacityMb() { return Math.max(MB_PER_BLOCK, networkCapacityMb); }
    public int getNetworkBlockCount() { return Math.max(1, networkBlockCount); }
    public int getNetworkFluidKind() { return networkFluidKind; }

    public int getNetworkXp() { return networkFluidKind == FLUID_XP ? networkMb / ModFluids.MB_PER_XP : 0; }
    public int getNetworkCapacity() { return getNetworkCapacityMb() / ModFluids.MB_PER_XP; }

    public float getFillRatio() {
        return Math.min(1.0f, (float) getNetworkMb() / (float) getNetworkCapacityMb());
    }

    public boolean isAutoFillAnimating(long gameTime) {
        return lastAutoFillGameTime >= 0L && gameTime >= lastAutoFillGameTime
                && (gameTime - lastAutoFillGameTime) <= AUTO_RAIN_WINDOW_TICKS;
    }

    public int getLastAutoFillRate() {
        return Math.max(1, lastAutoFillRate);
    }

    @Nullable
    public Direction getActivePipeFillSide(long gameTime) {
        if (lastPipeFillSide < 0 || lastPipeFillSide >= 6) return null;
        if (lastPipeFillGameTime < 0L || gameTime < lastPipeFillGameTime) return null;
        if ((gameTime - lastPipeFillGameTime) > PIPE_POUR_WINDOW_TICKS) return null;
        return Direction.from3DDataValue(lastPipeFillSide);
    }

    public static int classifyFluid(Fluid fluid) {
        if (fluid == Fluids.WATER) return FLUID_WATER;
        if (fluid == Fluids.LAVA) return FLUID_LAVA;
        if (ModFluids.isXpFluid(fluid)) return FLUID_XP;
        return FLUID_EMPTY;
    }

    public static Fluid fluidForKind(int kind) {
        return switch (kind) {
            case FLUID_WATER -> Fluids.WATER;
            case FLUID_LAVA -> Fluids.LAVA;
            case FLUID_XP -> ModFluids.LIQUID_XP.get();
            default -> Fluids.EMPTY;
        };
    }

    public List<XpTankBlockEntity> collectNetwork(Level level) {
        List<XpTankBlockEntity> result = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(worldPosition);
        visited.add(worldPosition);

        while (!queue.isEmpty() && result.size() < MAX_MULTIBLOCK_SIZE) {
            BlockPos cur = queue.poll();
            BlockEntity be = level.getBlockEntity(cur);
            if (be instanceof XpTankBlockEntity tank) {
                result.add(tank);
                for (Direction dir : Direction.values()) {
                    BlockPos next = cur.relative(dir);
                    if (visited.add(next) && level.getBlockEntity(next) instanceof XpTankBlockEntity) {
                        queue.add(next);
                    }
                }
            }
        }
        return result;
    }

    public int detectNetworkFluidKind(List<XpTankBlockEntity> network) {
        for (XpTankBlockEntity t : network) {
            if (t.storedMb > 0 && t.storedFluidKind != FLUID_EMPTY) {
                return t.storedFluidKind;
            }
        }
        return FLUID_EMPTY;
    }

    public int addFluidMbToNetwork(ServerLevel level, int fluidKind, int amountMb, @Nullable Direction fromPipeSide) {
        if (amountMb <= 0 || fluidKind == FLUID_EMPTY) return 0;
        List<XpTankBlockEntity> network = collectNetwork(level);
        int currentKind = detectNetworkFluidKind(network);
        if (currentKind != FLUID_EMPTY && currentKind != fluidKind) {
            return 0; // Don't mix incompatible fluids
        }
        int remaining = amountMb;
        for (XpTankBlockEntity tank : network) {
            if (remaining <= 0) break;
            if (tank.storedMb > 0 && tank.storedFluidKind != fluidKind) continue;
            int space = Math.max(0, MB_PER_BLOCK - tank.storedMb);
            if (space > 0) {
                int add = Math.min(space, remaining);
                tank.storedMb += add;
                tank.storedFluidKind = fluidKind;
                remaining -= add;
                tank.setChanged();
            }
        }
        int inserted = amountMb - remaining;
        if (inserted > 0) {
            long now = level.getGameTime();
            if (fromPipeSide != null) {
                this.lastPipeFillSide = fromPipeSide.get3DDataValue();
                this.lastPipeFillGameTime = now;
            } else {
                for (XpTankBlockEntity tank : network) {
                    tank.lastAutoFillGameTime = now;
                    tank.lastAutoFillRate = Math.max(1, inserted / ModFluids.MB_PER_XP);
                }
            }
        }
        syncNetwork(level, network);
        return inserted;
    }

    public int extractFluidMbFromNetwork(ServerLevel level, int maxAmountMb, int requiredKind) {
        if (maxAmountMb <= 0) return 0;
        List<XpTankBlockEntity> network = collectNetwork(level);
        int currentKind = detectNetworkFluidKind(network);
        if (currentKind == FLUID_EMPTY || (requiredKind != FLUID_EMPTY && currentKind != requiredKind)) {
            return 0;
        }
        int extracted = 0;
        for (int i = network.size() - 1; i >= 0 && extracted < maxAmountMb; i--) {
            XpTankBlockEntity tank = network.get(i);
            if (tank.storedMb > 0 && tank.storedFluidKind == currentKind) {
                int take = Math.min(tank.storedMb, maxAmountMb - extracted);
                tank.storedMb -= take;
                if (tank.storedMb <= 0) {
                    tank.storedMb = 0;
                    tank.storedFluidKind = FLUID_EMPTY;
                }
                extracted += take;
                tank.setChanged();
            }
        }
        if (extracted > 0) {
            syncNetwork(level, network);
        }
        return extracted;
    }

    public int addXpToNetwork(ServerLevel level, int amount) {
        int insertedMb = addFluidMbToNetwork(level, FLUID_XP, amount * ModFluids.MB_PER_XP, null);
        return insertedMb / ModFluids.MB_PER_XP;
    }

    public int extractXpFromNetwork(ServerLevel level, int amount) {
        int extractedMb = extractFluidMbFromNetwork(level, amount * ModFluids.MB_PER_XP, FLUID_XP);
        return extractedMb / ModFluids.MB_PER_XP;
    }

    public void syncNetwork(ServerLevel level, List<XpTankBlockEntity> network) {
        int kind = detectNetworkFluidKind(network);
        int totalMb = 0;
        for (XpTankBlockEntity t : network) {
            if (t.storedFluidKind == kind) {
                totalMb += t.storedMb;
            }
        }
        int count = Math.max(1, network.size());
        int capMb = count * MB_PER_BLOCK;
        for (XpTankBlockEntity t : network) {
            t.networkMb = totalMb;
            t.networkCapacityMb = capMb;
            t.networkBlockCount = count;
            t.networkFluidKind = kind;
            t.setChanged();
            level.sendBlockUpdated(t.worldPosition, t.getBlockState(), t.getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public void refreshNetwork(ServerLevel level) {
        syncNetwork(level, collectNetwork(level));
    }

    private class XpTankFluidHandler implements IFluidHandler {
        @Nullable
        private final Direction side;

        private XpTankFluidHandler(@Nullable Direction side) {
            this.side = side;
        }

        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            if (level instanceof ServerLevel sl) {
                List<XpTankBlockEntity> net = collectNetwork(sl);
                int kind = detectNetworkFluidKind(net);
                if (kind == FLUID_EMPTY) return FluidStack.EMPTY;
                int total = 0;
                for (XpTankBlockEntity t : net) {
                    if (t.storedFluidKind == kind) total += t.storedMb;
                }
                return total <= 0 ? FluidStack.EMPTY : new FluidStack(fluidForKind(kind), total);
            }
            if (networkFluidKind == FLUID_EMPTY || networkMb <= 0) return FluidStack.EMPTY;
            return new FluidStack(fluidForKind(networkFluidKind), networkMb);
        }

        @Override
        public int getTankCapacity(int tank) {
            if (level instanceof ServerLevel sl) {
                long cap = (long) Math.max(1, collectNetwork(sl).size()) * MB_PER_BLOCK;
                return (int) Math.min(Integer.MAX_VALUE, cap);
            }
            return networkCapacityMb;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            if (stack.isEmpty()) return false;
            int incoming = classifyFluid(stack.getFluid());
            if (incoming == FLUID_EMPTY) return false;
            int current = networkFluidKind;
            if (level instanceof ServerLevel sl) {
                current = detectNetworkFluidKind(collectNetwork(sl));
            }
            return current == FLUID_EMPTY || current == incoming;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            if (resource.isEmpty() || !(level instanceof ServerLevel sl)) return 0;
            int incomingKind = classifyFluid(resource.getFluid());
            if (incomingKind == FLUID_EMPTY) return 0;
            int amount = resource.getAmount();
            if (incomingKind == FLUID_XP) {
                amount = (amount / ModFluids.MB_PER_XP) * ModFluids.MB_PER_XP;
            }
            if (amount <= 0) return 0;

            if (action.simulate()) {
                List<XpTankBlockEntity> net = collectNetwork(sl);
                int curKind = detectNetworkFluidKind(net);
                if (curKind != FLUID_EMPTY && curKind != incomingKind) return 0;
                int free = 0;
                for (XpTankBlockEntity t : net) {
                    free += Math.max(0, MB_PER_BLOCK - t.storedMb);
                }
                return Math.min(amount, free);
            }
            return addFluidMbToNetwork(sl, incomingKind, amount, this.side);
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            if (resource.isEmpty() || !(level instanceof ServerLevel sl)) return FluidStack.EMPTY;
            int reqKind = classifyFluid(resource.getFluid());
            if (reqKind == FLUID_EMPTY) return FluidStack.EMPTY;
            return drainInternal(sl, resource.getAmount(), reqKind, action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            if (maxDrain <= 0 || !(level instanceof ServerLevel sl)) return FluidStack.EMPTY;
            return drainInternal(sl, maxDrain, FLUID_EMPTY, action);
        }

        private FluidStack drainInternal(ServerLevel sl, int maxDrain, int reqKind, FluidAction action) {
            List<XpTankBlockEntity> net = collectNetwork(sl);
            int curKind = detectNetworkFluidKind(net);
            if (curKind == FLUID_EMPTY || (reqKind != FLUID_EMPTY && curKind != reqKind)) return FluidStack.EMPTY;
            int amt = curKind == FLUID_XP ? (maxDrain / ModFluids.MB_PER_XP) * ModFluids.MB_PER_XP : maxDrain;
            if (amt <= 0) return FluidStack.EMPTY;
            if (action.simulate()) {
                int avail = 0;
                for (XpTankBlockEntity t : net) {
                    if (t.storedFluidKind == curKind) avail += t.storedMb;
                }
                int take = Math.min(avail, amt);
                return take <= 0 ? FluidStack.EMPTY : new FluidStack(fluidForKind(curKind), take);
            }
            int taken = extractFluidMbFromNetwork(sl, amt, curKind);
            return taken <= 0 ? FluidStack.EMPTY : new FluidStack(fluidForKind(curKind), taken);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("StoredMb", storedMb);
        tag.putInt("StoredFluidKind", storedFluidKind);
        tag.putInt("NetworkMb", networkMb);
        tag.putInt("NetworkCapMb", networkCapacityMb);
        tag.putInt("NetworkCount", networkBlockCount);
        tag.putInt("NetworkFluidKind", networkFluidKind);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("StoredMb")) {
            storedMb = Math.max(0, tag.getInt("StoredMb"));
            storedFluidKind = tag.getInt("StoredFluidKind");
        } else if (tag.contains("StoredXp")) {
            int xp = Math.max(0, tag.getInt("StoredXp"));
            storedMb = xp * ModFluids.MB_PER_XP;
            storedFluidKind = xp > 0 ? FLUID_XP : FLUID_EMPTY;
        }
        if (tag.contains("NetworkMb")) {
            networkMb = Math.max(0, tag.getInt("NetworkMb"));
            networkCapacityMb = Math.max(MB_PER_BLOCK, tag.getInt("NetworkCapMb"));
            networkFluidKind = tag.getInt("NetworkFluidKind");
        } else if (tag.contains("NetworkXp")) {
            int xp = Math.max(0, tag.getInt("NetworkXp"));
            networkMb = xp * ModFluids.MB_PER_XP;
            networkCapacityMb = Math.max(MB_PER_BLOCK, tag.getInt("NetworkCap") * ModFluids.MB_PER_XP);
            networkFluidKind = xp > 0 ? FLUID_XP : FLUID_EMPTY;
        }
        if (tag.contains("NetworkCount")) networkBlockCount = Math.max(1, tag.getInt("NetworkCount"));
        if (tag.contains("LastAutoFill")) lastAutoFillGameTime = tag.getLong("LastAutoFill");
        if (tag.contains("LastAutoFillRate")) lastAutoFillRate = tag.getInt("LastAutoFillRate");
        if (tag.contains("LastPipeSide")) lastPipeFillSide = tag.getInt("LastPipeSide");
        if (tag.contains("LastPipeFill")) lastPipeFillGameTime = tag.getLong("LastPipeFill");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putInt("StoredMb", storedMb);
        tag.putInt("StoredFluidKind", storedFluidKind);
        tag.putInt("NetworkMb", networkMb);
        tag.putInt("NetworkCapMb", networkCapacityMb);
        tag.putInt("NetworkCount", networkBlockCount);
        tag.putInt("NetworkFluidKind", networkFluidKind);
        tag.putLong("LastAutoFill", lastAutoFillGameTime);
        tag.putInt("LastAutoFillRate", lastAutoFillRate);
        tag.putInt("LastPipeSide", lastPipeFillSide);
        tag.putLong("LastPipeFill", lastPipeFillGameTime);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
