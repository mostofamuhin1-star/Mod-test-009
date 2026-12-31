package com.example.dimmobspawners.registry;

import com.example.dimmobspawners.DimensionMobSpawners;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Registers Liquid XP fluid for NeoForge fluid capability compatibility
 * (Pipez, Create, Mekanism, Industrial Foregoing, etc.).
 * Conversion ratio: 1 XP point = 20 mB.
 */
public final class ModFluids {
    public static final int MB_PER_XP = 20;

    public static final DeferredRegister<FluidType> FLUID_TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, DimensionMobSpawners.MOD_ID);

    public static final DeferredRegister<Fluid> FLUIDS =
            DeferredRegister.create(Registries.FLUID, DimensionMobSpawners.MOD_ID);

    public static final DeferredHolder<FluidType, FluidType> LIQUID_XP_TYPE = FLUID_TYPES.register(
            "liquid_xp",
            () -> new FluidType(FluidType.Properties.create()
                    .descriptionId("fluid.dimmobspawners.liquid_xp")
                    .density(1000)
                    .viscosity(1000)
                    .lightLevel(12)
                    .canSwim(true)
                    .canDrown(false))
    );

    public static final DeferredHolder<Fluid, Fluid> LIQUID_XP = FLUIDS.register(
            "liquid_xp",
            LiquidXpFluid::new
    );

    /**
     * Checks whether a foreign fluid (from Pipez, Create, Mob Grinding Utils, Ender IO, etc.)
     * represents experience fluid so it can be pumped directly into our XP Tank.
     */
    public static boolean isXpFluid(Fluid fluid) {
        if (fluid == LIQUID_XP.get()) {
            return true;
        }
        ResourceLocation key = net.minecraft.core.registries.BuiltInRegistries.FLUID.getKey(fluid);
        if (key == null) return false;
        String path = key.getPath().toLowerCase(java.util.Locale.ROOT);
        return path.contains("xp") || path.contains("experience") || path.equals("essence");
    }

    public static void register(IEventBus eventBus) {
        FLUID_TYPES.register(eventBus);
        FLUIDS.register(eventBus);
    }

    private static class LiquidXpFluid extends FlowingFluid {
        @Override
        public Fluid getFlowing() { return this; }

        @Override
        public Fluid getSource() { return this; }

        @Override
        public FluidType getFluidType() { return LIQUID_XP_TYPE.get(); }

        @Override
        protected boolean canConvertToSource(Level level) { return false; }

        @Override
        protected void beforeDestroyingBlock(LevelAccessor level, BlockPos pos, BlockState state) {}

        @Override
        protected int getSlopeFindDistance(LevelReader level) { return 2; }

        @Override
        protected int getDropOff(LevelReader level) { return 1; }

        @Override
        public Item getBucket() { return Items.AIR; }

        @Override
        protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid fluid, Direction direction) {
            return false;
        }

        @Override
        public int getTickDelay(LevelReader level) { return 5; }

        @Override
        protected float getExplosionResistance() { return 100.0F; }

        @Override
        protected BlockState createLegacyBlock(FluidState state) { return Blocks.AIR.defaultBlockState(); }

        @Override
        public boolean isSource(FluidState state) { return true; }

        @Override
        public int getAmount(FluidState state) { return 8; }

        @Override
        public Vec3 getFlow(BlockGetter level, BlockPos pos, FluidState state) { return Vec3.ZERO; }

        @Override
        public VoxelShape getShape(FluidState state, BlockGetter level, BlockPos pos) { return Shapes.empty(); }
    }

    private ModFluids() {}
}
