// The game's side of parity/trees.blood: a level of nine chunks that has nothing but a scene, where one feature at a time is placed.
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.*;

class TreesOracle {
    static final String[] UNDER = {
        "grass_block", "mycelium", "podzol", "mud", "crimson_nylium", "crimson_nylium", "crimson_nylium",
        "warped_nylium"};
    static final String[] GROUND = {
        "grass_block", "dirt", "coarse_dirt", "podzol", "mud", "sand", "stone", "netherrack", "mycelium",
        "moss_block", "clay", "farmland", "gravel", "red_sand", "rooted_dirt", "oak_planks"};
    static final String[] CLUTTER = {
        "short_grass", "vine", "oak_leaves", "birch_leaves", "mangrove_leaves", "oak_log", "water", "snow", "poppy",
        "moss_carpet", "stone", "mangrove_roots", "mud", "fern", "hanging_roots", "oak_fence", "cobblestone_wall",
        "glass_pane", "tall_grass", "shelf_mushroom", "cobweb", "grass_block", "oak_stairs", "lava", "weeping_vines",
        "nether_wart_block", "sand", "cocoa", "farmland", "pale_hanging_moss", "mangrove_propagule",
        "twisting_vines_plant", "bee_nest", "leaf_litter", "cobblestone_wall", "cobblestone_wall",
        "cobblestone_wall", "cobblestone_wall", "oak_fence", "oak_fence"};
    static final int LOW = -64;
    static final int HIGH = 320;
    static final BlockState AIR = Blocks.AIR.defaultBlockState();
    static final BlockState[] CELLS = new BlockState[48 * 48 * (HIGH - LOW)];
    static final Set<List<Object>> TICKS = new HashSet<>();
    static final RandomSource SHARED = new XoroshiroRandomSource(7);

    static Block named(String name) { return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)); }

    static int cell(int x, int y, int z) {
        if (x < -16 || x >= 32 || z < -16 || z >= 32 || y < LOW || y >= HIGH) return -1;
        return ((x + 16) * 48 + z + 16) * (HIGH - LOW) + y - LOW;
    }

    static BlockState get(BlockPos p) {
        int i = cell(p.getX(), p.getY(), p.getZ());
        return i >= 0 ? CELLS[i] : p.getY() < LOW || p.getY() >= HIGH ? Blocks.VOID_AIR.defaultBlockState() : AIR;
    }

    static boolean set(BlockPos p, BlockState state) {
        int i = cell(p.getX(), p.getY(), p.getZ());
        if (i >= 0) CELLS[i] = state;
        return p.getX() >= -16 && p.getX() < 32 && p.getZ() >= -16 && p.getZ() < 32;
    }

    static int height(Heightmap.Types type, int x, int z) {
        for (int y = HIGH - 1; y >= LOW; y--) if (type.isOpaque().test(CELLS[cell(x, y, z)])) return y + 1;
        return LOW;
    }

    static <T> LevelTickAccess<T> ticks() {
        return (LevelTickAccess<T>) Proxy.newProxyInstance(TreesOracle.class.getClassLoader(), new Class<?>[] {LevelTickAccess.class}, (self, method, args) -> switch (method.getName()) {
            case "hasScheduledTick" -> TICKS.contains(List.of(((BlockPos) args[0]).immutable(), args[1]));
            default -> throw new IllegalStateException(method.getName());
        });
    }

    static BlockEntity entity(BlockPos p) {
        return get(p).getBlock() instanceof EntityBlock block ? block.newBlockEntity(p, get(p)) : null;
    }

    static WorldGenLevel level(WorldOracle.Server server) {
        return (WorldGenLevel) Proxy.newProxyInstance(TreesOracle.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, (self, method, args) -> switch (method.getName()) {
            case "getBlockState" -> get((BlockPos) args[0]);
            case "getFluidState" -> get((BlockPos) args[0]).getFluidState();
            case "isStateAtPosition" -> ((java.util.function.Predicate<BlockState>) args[1]).test(get((BlockPos) args[0]));
            case "isFluidAtPosition" -> ((java.util.function.Predicate<Object>) args[1]).test(get((BlockPos) args[0]).getFluidState());
            case "setBlock" -> set((BlockPos) args[0], (BlockState) args[1]);
            case "getHeight" -> args == null ? HIGH - LOW : height((Heightmap.Types) args[0], (int) args[1], (int) args[2]);
            case "scheduleTick" -> {
                TICKS.add(List.of(((BlockPos) args[0]).immutable(), args[1]));
                yield null;
            }
            case "getBlockTicks", "getFluidTicks" -> ticks();
            case "getBlockEntity" -> args.length == 1 ? entity((BlockPos) args[0]) : InvocationHandler.invokeDefault(self, method, args);
            case "getRandom" -> SHARED;
            case "getRawBrightness" -> 15;
            case "isClientSide" -> false;
            default -> method.isDefault() ? InvocationHandler.invokeDefault(self, method, args) : method.invoke(server.overworld(), args);
        });
    }

    static BlockState any(RandomSource random, String[] names) { return SurvivalOracle.random(random, named(names[random.nextInt(names.length)])); }

    static int scene(RandomSource random) {
        int roll = random.nextInt(10);
        int base = switch (roll) {
            case 0 -> 319 - random.nextInt(30);
            case 1 -> -64 + random.nextInt(4);
            case 2, 3 -> 112 + random.nextInt(12);
            default -> 60 + random.nextInt(8);
        };
        BlockState first = any(random, GROUND);
        BlockState second = any(random, GROUND);
        int depth = random.nextInt(4) == 0 ? 1 + random.nextInt(3) : 0;
        int gap = new int[] {0, 60, 12}[random.nextInt(3)];
        for (int x = -16; x < 32; x++) for (int z = -16; z < 32; z++) {
            int top = random.nextInt(8) == 0 ? base - 1 : base;
            for (int y = base - 3; y <= top; y++) set(new BlockPos(x, y, z), random.nextInt(4) == 0 ? second : first);
            for (int y = top + 1; y <= base + depth; y++) set(new BlockPos(x, y, z), depth > 0 ? Blocks.WATER.defaultBlockState() : AIR);
            if (gap > 0 && random.nextInt(gap) == 0) set(new BlockPos(x, top + 1, z), any(random, CLUTTER));
        }
        for (int i = 0; i < gap * 2; i++) {
            BlockPos p = new BlockPos(random.nextInt(24) - 4, base + 1 + random.nextInt(24), random.nextInt(24) - 4);
            set(p, any(random, CLUTTER));
        }
        set(new BlockPos(8, base, 8), named(UNDER[random.nextInt(UNDER.length)]).defaultBlockState());
        return base;
    }

    static long hash(int base) {
        long hash = 0;
        for (int x = -16; x < 32; x++) for (int z = -16; z < 32; z++) for (int y = Math.max(LOW, base - 8); y < Math.min(HIGH, base + 64); y++) {
            hash = FeaturesOracle.mix(hash, Block.getId(CELLS[cell(x, y, z)]));
        }
        for (List<Object> tick : TICKS) {
            Object what = tick.get(1);
            int kind = what instanceof Block block ? Block.getId(block.defaultBlockState()) : 1000000 + NeighborsOracle.FLUIDS.indexOf((Fluid) what);
            hash += FeaturesOracle.mix(FeaturesOracle.mix(7, (BlockPos) tick.get(0)), kind) * 0x9E3779B97F4A7C15L;
        }
        return hash;
    }

    static void order() {
        RandomSource random = new XoroshiroRandomSource(45);
        for (int i = 0; i < 240; i++) {
            Set<BlockPos> set = new HashSet<>();
            int width = 1 + random.nextInt(16);
            int height = 1 + random.nextInt(8);
            long hash = 0;
            for (int n = 0; n < 20 + i * 3; n++) {
                int at = random.nextInt(width);
                int x = i % 4 == 3 ? at * 2 : at - 5;
                int y = random.nextInt(height) - 2;
                set.add(new BlockPos(x, y, i % 2 == 0 ? random.nextInt(width) - 7 : random.nextInt(3) - x));
                if (random.nextInt(3) > 0 || set.isEmpty()) continue;
                Iterator<BlockPos> first = set.iterator();
                hash = FeaturesOracle.mix(hash, first.next());
                first.remove();
            }
            for (BlockPos p : set) hash = FeaturesOracle.mix(hash, p);
            Oracle.line("set_order", hash);
        }
    }

    static void run(WorldOracle.Server server, List<String> features, int scenes) {
        WorldGenLevel level = level(server);
        ChunkGenerator generator = new NoiseBasedChunkGenerator(server.overworld().getChunkSource().getGenerator().getBiomeSource(),
            server.registryAccess().lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.NETHER));
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        RandomSource random = new XoroshiroRandomSource(44);
        Arrays.fill(CELLS, AIR);
        for (String text : features) {
            Feature feature = Feature.CODEC.parse(ops, JsonParser.parseString(text)).getOrThrow().value();
            for (int i = 0; i < scenes; i++) {
                TICKS.clear();
                int base = scene(random);
                boolean placed = feature.place(level, generator, random, new BlockPos(8, base + 1, 8));
                Oracle.line("tree", FeaturesOracle.mix(hash(base), placed ? 1 : 0));
                Oracle.line("tree_random", random.nextLong());
                for (int x = -16; x < 32; x++) for (int z = -16; z < 32; z++) {
                    Arrays.fill(CELLS, cell(x, Math.max(LOW, base - 8), z), cell(x, Math.min(HIGH, base + 64) - 1, z) + 1, AIR);
                }
            }
        }
        order();
        Oracle.line("tree_shared_random", SHARED.nextLong());
    }
}
