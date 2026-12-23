// The game's side of parity/neighbors.blood. Ticks are recorded with the block or the fluid that asks for them.
import java.util.*;
import java.lang.reflect.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.ticks.*;

class NeighborsOracle {
    static final Set<Block> SKIPPED = Set.of(Blocks.NOTE_BLOCK, Blocks.REDSTONE_WIRE, Blocks.REPEATER, Blocks.NETHER_PORTAL);
    static final String[] EVERYWHERE = {"cobblestone_wall", "oak_fence", "nether_brick_fence", "iron_bars", "oak_leaves"};
    static final List<Fluid> FLUIDS = List.of(Fluids.EMPTY, Fluids.WATER, Fluids.FLOWING_WATER, Fluids.LAVA, Fluids.FLOWING_LAVA);
    static final List<Object> TICKS = new ArrayList<>();
    static WorldGenLevel level;

    static void tick(Object what) {
        if (TICKS.contains(what)) return;
        TICKS.add(what);
    }

    @SuppressWarnings("unchecked")
    static <T> LevelTickAccess<T> ticks() {
        return (LevelTickAccess<T>) Proxy.newProxyInstance(NeighborsOracle.class.getClassLoader(), new Class<?>[] {LevelTickAccess.class}, (self, method, args) -> switch (method.getName()) {
            case "hasScheduledTick" -> TICKS.contains(args[1]);
            default -> throw new IllegalStateException(method.getName());
        });
    }

    static WorldGenLevel wrap(WorldGenLevel inner) {
        return (WorldGenLevel) Proxy.newProxyInstance(NeighborsOracle.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, (self, method, args) -> switch (method.getName()) {
            case "scheduleTick" -> {
                tick(args[1]);
                yield null;
            }
            case "getBlockTicks" -> ticks();
            case "getBlockEntity" -> null;
            case "getRawBrightness" -> SurvivalOracle.sky;
            default -> method.isDefault() ? InvocationHandler.invokeDefault(self, method, args) : method.invoke(inner, args);
        });
    }

    static long change(BlockState state, Direction side, RandomSource random, long hash) {
        BlockPos p = SurvivalOracle.CENTER;
        BlockState above = level.getBlockState(p.above());
        if (state.getBlock() instanceof WallBlock && (above.getBlock() instanceof SpeleothemBlock || above.is(Blocks.BAMBOO))) return hash;
        TICKS.clear();
        BlockPos near = p.relative(side);
        BlockState found = state.updateShape(level, level, p, side, near, level.getBlockState(near), random);
        hash = FeaturesOracle.mix(hash, Block.getId(found));
        for (Object what : TICKS) if (what instanceof Block) hash = FeaturesOracle.mix(hash, Block.getId(state));
        for (Object what : TICKS) if (what instanceof Fluid) hash = FeaturesOracle.mix(hash, 1000000 + FLUIDS.indexOf(what));
        return hash;
    }

    static void run(WorldOracle.Server server) {
        level = wrap(SurvivalOracle.level(server.overworld()));
        RandomSource shared = new XoroshiroRandomSource(7);
        RandomSource random = new XoroshiroRandomSource(43);
        SurvivalOracle.BLOCKS.clear();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (SKIPPED.contains(block)) continue;
            long hash = 0;
            for (int i = 0; i < 60; i++) {
                SurvivalOracle.scene(random, block);
                SurvivalOracle.sky = i % 2 == 0 ? 15 : 0;
                BlockState state = SurvivalOracle.random(random, block);
                SurvivalOracle.BLOCKS.put(SurvivalOracle.CENTER, state);
                for (Direction side : Direction.values()) hash = change(state, side, shared, hash);
            }
            Oracle.line("reshaped", hash);
        }
        for (String name : EVERYWHERE) {
            long hash = 0;
            Block block = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name));
            for (int id = 0; id < Block.BLOCK_STATE_REGISTRY.size(); id++) {
                BlockState state = SurvivalOracle.random(random, block);
                for (Direction d : Direction.values()) SurvivalOracle.BLOCKS.put(SurvivalOracle.CENTER.relative(d), Block.stateById(id));
                for (Direction side : List.of(Direction.UP, Direction.NORTH, Direction.EAST)) hash = change(state, side, shared, hash);
                if (id % 256 == 255) Oracle.line("reshaped_beside", hash);
            }
        }
        Oracle.line("reshaped_random", shared.nextLong());
    }
}
