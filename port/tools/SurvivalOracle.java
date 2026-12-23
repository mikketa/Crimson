// The game's side of parity/survival.blood. The scenes are held by a level that has nothing else and no light but the sky.
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

class SurvivalOracle {
    static final BlockPos CENTER = new BlockPos(8, 250, 8);
    static final String[] EVERYWHERE = {
        "sea_pickle", "torch", "redstone_wire", "spore_blossom", "snow", "fire", "rail", "cake", "cactus_flower", "brown_mushroom", "kelp",
        "oak_pressure_plate", "farmland", "pointed_dripstone"};
    static final Map<BlockPos, BlockState> BLOCKS = new HashMap<>();
    static int sky;

    static WorldGenLevel level(ServerLevel real, Class<?>... more) {
        List<Class<?>> types = new ArrayList<>(List.of(more));
        types.add(WorldGenLevel.class);
        return (WorldGenLevel) Proxy.newProxyInstance(SurvivalOracle.class.getClassLoader(), types.toArray(Class[]::new), (self, method, args) -> switch (method.getName()) {
            case "getBlockState" -> BLOCKS.getOrDefault(args[0], Blocks.AIR.defaultBlockState());
            case "getFluidState" -> BLOCKS.getOrDefault(args[0], Blocks.AIR.defaultBlockState()).getFluidState();
            case "getRawBrightness" -> sky;
            case "isClientSide" -> false;
            default -> method.isDefault() ? InvocationHandler.invokeDefault(self, method, args) : method.invoke(real, args);
        });
    }

    static BlockState random(RandomSource random, Block block) {
        var states = block.getStateDefinition().getPossibleStates();
        return states.get(random.nextInt(states.size()));
    }

    static void scene(RandomSource random, Block block) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            int roll = random.nextInt(20);
            BlockState state = roll < 8 ? random(random, block)
                : roll < 10 ? Blocks.AIR.defaultBlockState()
                : roll < 12 ? random(random, roll == 10 ? Blocks.WATER : Blocks.LAVA)
                : random(random, BuiltInRegistries.BLOCK.byId(random.nextInt(BuiltInRegistries.BLOCK.size())));
            BLOCKS.put(CENTER.offset(dx, dy, dz), state);
        }
    }

    static boolean always(Block block) {
        for (Class<?> c = block.getClass(); c != net.minecraft.world.level.block.state.BlockBehaviour.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) if (m.getName().equals("canSurvive") && !(block instanceof GrindstoneBlock)) return false;
        }
        return true;
    }

    static void run(WorldOracle.Server server, List<String> providers) {
        WorldGenLevel level = level(server.overworld());
        BLOCKS.clear();
        RandomSource random = new XoroshiroRandomSource(42);
        for (Block block : BuiltInRegistries.BLOCK) {
            long hash = 0;
            int count = always(block) ? 4 : 300;
            for (int i = 0; i < count; i++) {
                scene(random, block);
                sky = i % 2 == 0 ? 15 : 0;
                hash = FeaturesOracle.mix(hash, random(random, block).canSurvive(level, CENTER) ? 1 : 0);
            }
            Oracle.line("survives", hash);
        }
        sky = 0;
        BLOCKS.clear();
        for (String name : EVERYWHERE) {
            BlockState state = BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(name)).defaultBlockState();
            long hash = 0;
            for (int id = 0; id < Block.BLOCK_STATE_REGISTRY.size(); id++) {
                for (Direction d : Direction.values()) BLOCKS.put(CENTER.relative(d), Block.stateById(id));
                hash = FeaturesOracle.mix(hash, state.canSurvive(level, CENTER) ? 1 : 0);
                if (id % 256 == 255) Oracle.line("survives_beside", hash);
            }
        }
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        for (String text : providers) {
            BlockStateProvider provider = BlockStateProvider.CODEC.parse(ops, JsonParser.parseString(text)).getOrThrow().value();
            for (int n = 0; n < 12; n++) {
                long hash = 0;
                for (int i = 0; i < 40; i++) {
                    scene(random, BuiltInRegistries.BLOCK.byId(random.nextInt(200)));
                    BlockState found = provider.getOptionalState(level, random, CENTER);
                    hash = FeaturesOracle.mix(hash, found == null ? 99999 : Block.getId(found));
                    BlockPos far = CENTER.offset(random.nextInt(16), random.nextInt(40), random.nextInt(16));
                    hash = FeaturesOracle.mix(hash, Block.getId(provider.getState(level, random, far)));
                }
                Oracle.line("provided", hash);
            }
            Oracle.line("provider_random", random.nextLong());
        }
    }

    static void dump(Path file) throws Exception {
        org.apache.logging.log4j.core.config.Configurator.setAllLevels("", org.apache.logging.log4j.Level.ERROR);
        List<String> providers = Files.readAllLines(file);
        List<String> trees = Files.readAllLines(file.resolveSibling("trees.txt"));
        FeaturesOracle.serve(0, server -> {
            run(server, providers);
            NeighborsOracle.run(server);
            TreesOracle.run(server, trees, 24);
        });
    }
}
