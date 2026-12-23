// The game's side of parity/features.blood. A server without network or structures decorates real chunks.
// Every placed feature of the Overworld is wrapped: ported ones run as usual, others do nothing but keep their place and their seed.
// When tracing, no feature runs, and the positions given by the placement modifiers are recorded instead.
import com.google.gson.JsonParser;
import com.mojang.serialization.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.*;
import net.minecraft.server.level.*;
import net.minecraft.server.packs.repository.*;
import net.minecraft.server.permissions.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.*;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.shapes.*;
import net.minecraft.world.ticks.SavedTick;

class FeaturesOracle {
    static final Set<String> PORTED = Set.of(
        "birch_tall", "blue_ice", "dark_forest_vegetation", "disk_clay", "disk_grass", "disk_gravel", "disk_sand",
        "forest_rock", "freeze_top_layer", "ice_patch", "ice_spike", "iceberg_blue", "iceberg_packed",
        "lake_lava_surface", "lake_lava_underground", "large_dripstone", "mushroom_island_vegetation",
        "ore_andesite_lower", "ore_andesite_upper", "ore_clay", "ore_coal_lower", "ore_coal_upper", "ore_copper",
        "ore_copper_large", "ore_diamond", "ore_diamond_buried", "ore_diamond_large", "ore_diamond_medium",
        "ore_diorite_lower", "ore_diorite_upper", "ore_dirt", "ore_emerald", "ore_gold", "ore_gold_extra",
        "ore_gold_lower", "ore_granite_lower", "ore_granite_upper", "ore_gravel", "ore_infested", "ore_iron_middle",
        "ore_iron_small", "ore_iron_upper", "ore_lapis", "ore_lapis_buried", "ore_redstone", "ore_redstone_lower",
        "ore_tuff", "spring_lava", "spring_lava_frozen", "spring_water", "trees_badlands", "trees_birch",
        "trees_birch_and_oak_leaf_litter", "trees_cherry", "trees_dappled_forest", "trees_flower_forest",
        "trees_grove", "trees_jungle", "trees_mangrove", "trees_meadow", "trees_old_growth_pine_taiga",
        "trees_old_growth_spruce_taiga", "trees_plains", "trees_savanna", "trees_snowy", "trees_sparse_jungle",
        "trees_swamp", "trees_taiga", "trees_water", "trees_windswept_forest", "trees_windswept_hills",
        "trees_windswept_savanna", "underwater_magma");
    static final Map<String, Long> TRACE = new HashMap<>();
    static final Map<Object, String> NAMES = new IdentityHashMap<>();
    static List<PlacedFeature> customs = List.of();
    static boolean tracing;
    static boolean custom;

    static long mix(long hash, long value) { return hash * 31 + value; }

    static long mix(long hash, BlockPos p) { return mix(mix(mix(hash, p.getX()), p.getY()), p.getZ()); }

    record Watched(Feature original, String name, boolean ported) implements Feature {
        @Override public MapCodec<? extends Feature> codec() { return original.codec(); }
        @Override public boolean equals(Object o) { return this == o; }
        @Override public int hashCode() { return name.hashCode(); }

        @Override public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
            if (tracing) {
                TRACE.merge(name, mix(7, origin), (a, b) -> mix(a, origin));
                return true;
            }
            boolean placed = ported && original.place(level, generator, random, origin);
            if (custom && name.equals("minecraft:freeze_top_layer")) {
                for (int i = 0; i < customs.size(); i++) {
                    WorldgenRandom own = new WorldgenRandom(new XoroshiroRandomSource(0));
                    own.setFeatureSeed(level.getSeed() + origin.getX() * 31L + origin.getZ(), i, 3);
                    Oracle.line("custom_placed", new FeaturePlacer(level, generator).place(customs.get(i), own, origin) ? 1 : 0);
                    Oracle.line("custom_random", own.nextLong());
                }
            }
            return placed;
        }
    }

    static void watch(RegistryAccess registries, ChunkGenerator generator) throws Exception {
        Field value = Holder.Reference.class.getDeclaredField("value");
        value.setAccessible(true);
        NAMES.clear();
        for (Holder<Biome> biome : generator.getBiomeSource().possibleBiomes()) {
            for (HolderSet<PlacedFeature> step : biome.value().getGenerationSettings().features()) {
                for (Holder<PlacedFeature> h : step) {
                    PlacedFeature placed = h.value();
                    if (NAMES.containsKey(placed)) continue;
                    String name = h.unwrapKey().orElseThrow().identifier().toString();
                    PlacedFeature watched = new PlacedFeature(
                        Holder.direct(new Watched(placed.feature().value(), name, PORTED.contains(name.substring(10)))), placed.placement());
                    value.set(h, watched);
                    NAMES.put(watched, name);
                }
            }
        }
    }

    static void order(ChunkGenerator generator) throws Exception {
        Field field = ChunkGenerator.class.getDeclaredField("featuresPerStep");
        field.setAccessible(true);
        for (FeatureSorter.StepFeatureData step : ((java.util.function.Supplier<List<FeatureSorter.StepFeatureData>>) field.get(generator)).get()) {
            Oracle.line("step_size", step.features().size());
            for (PlacedFeature f : step.features()) {
                Oracle.line("step_feature", mix(NAMES.get(f).hashCode(), step.indexMapping().applyAsInt(f)));
                Oracle.line("ported", PORTED.contains(NAMES.get(f).substring(10)) ? 1 : 0);
            }
        }
        for (Holder<Biome> biome : generator.getBiomeSource().possibleBiomes()) {
            long hash = biome.unwrapKey().orElseThrow().identifier().toString().hashCode();
            for (HolderSet<PlacedFeature> step : biome.value().getGenerationSettings().features()) {
                hash = mix(hash, 1);
                for (Holder<PlacedFeature> h : step) hash = mix(hash, NAMES.get(h.value()).hashCode());
            }
            Oracle.line("biome_features", hash);
        }
    }

    static void shapes() {
        BlockGetter world = EmptyBlockGetter.INSTANCE;
        SnowLayerBlock snow = (SnowLayerBlock) Blocks.SNOW;
        long hash = 0;
        for (int id = 0; id < Block.BLOCK_STATE_REGISTRY.size(); id++) {
            BlockState s = Block.stateById(id);
            boolean holds = !s.is(BlockTags.CANNOT_SUPPORT_SNOW_LAYER) && (s.is(BlockTags.SUPPORT_OVERRIDE_SNOW_LAYER)
                || Block.isFaceFull(s.getCollisionShape(world, BlockPos.ZERO), Direction.UP) || s.is(snow) && s.getValue(SnowLayerBlock.LAYERS) == 8);
            long bits = holds ? 1 : 0;
            for (Direction d : new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
                VoxelShape face = s.getFaceOcclusionShape(d);
                bits = bits * 2 + (face != Shapes.empty() && Block.isShapeFullBlock(face) ? 1 : 0);
            }
            BlockPos later = s.getPostProcessPos(world, BlockPos.ZERO);
            hash = mix(mix(hash, bits), later == null ? -1 : later.getY());
            if (id % 32 == 31) Oracle.line("state_shapes", hash);
        }
    }

    static long ticks(List<? extends SavedTick<?>> ticks, boolean fluid) {
        long hash = fluid ? 1 : 0;
        for (SavedTick<?> t : ticks) {
            Object type = t.type();
            String name = type instanceof Block b ? BuiltInRegistries.BLOCK.getKey(b).toString()
                : BuiltInRegistries.FLUID.getKey((net.minecraft.world.level.material.Fluid) type).toString();
            hash = mix(mix(mix(hash, t.pos()), name.hashCode()), t.delay());
        }
        return hash;
    }

    static void print(ChunkAccess c) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int z = 0; z < 16; z++) {
            long hash = 0;
            for (int x = 0; x < 16; x++) for (int y = c.getMinY(); y <= c.getMaxY(); y++) {
                hash = mix(hash, Block.getId(c.getBlockState(p.set(x, y, z))));
            }
            Oracle.line("decorated_blocks", hash);
            for (Heightmap.Types type : WorldOracle.FINAL) {
                long heights = 0;
                for (int x = 0; x < 16; x++) heights = mix(heights, c.getHeight(type, x, z) + 1);
                Oracle.line("decorated_heights", heights);
            }
        }
        later(c);
    }

    static void later(ChunkAccess c) {
        long later = 0;
        for (int s = 0; s < c.getPostProcessing().length; s++) {
            if (c.getPostProcessing()[s] == null) continue;
            for (short packed : c.getPostProcessing()[s]) later = mix(later, ProtoChunk.unpackOffsetCoordinates(packed, c.getSectionYFromSectionIndex(s), c.getPos()));
        }
        Oracle.line("decorated_updates", later);
        ChunkAccess.PackedTicks ticks = c.getTicksForSerialization(0);
        Oracle.line("decorated_ticks", mix(ticks(ticks.blocks(), false), ticks(ticks.fluids(), true)));
    }

    static WorldStem stem(LevelStorageSource.LevelStorageAccess access, PackRepository packs, long seed) throws Exception {
        WorldLoader.InitConfig config = new WorldLoader.InitConfig(
            new WorldLoader.PackConfig(packs, WorldDataConfiguration.DEFAULT, false, false), Commands.CommandSelection.INTEGRATED, LevelBasedPermissionSet.GAMEMASTER);
        return Util.<WorldStem>blockUntilDone(executor -> WorldLoader.load(config, context -> {
            WorldDimensions dimensions = WorldPresets.createNormalWorldDimensions(context.datapackWorldRegistries());
            WorldDimensions.Complete complete = dimensions.bake(context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM));
            LevelSettings settings = new LevelSettings(
                "features", GameType.SURVIVAL, new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false), false, context.dataConfiguration());
            PrimaryLevelData data = new PrimaryLevelData(settings, complete.specialWorldProperty(), Lifecycle.stable());
            data.setInitialized(true);
            data.setSpawn(LevelData.RespawnData.of(Level.OVERWORLD, new BlockPos(20000000, 100, 20000000), 0.0F, 0.0F));
            return new WorldLoader.DataLoadOutput<>(
                new LevelDataAndDimensions.WorldDataAndGenSettings(data, new WorldGenSettings(new WorldOptions(seed, false, false), dimensions)),
                complete.dimensionsRegistryAccess());
        }, WorldStem::new, Util.backgroundExecutor(), executor)).get();
    }

    static void serve(long seed, java.util.function.Consumer<WorldOracle.Server> work) throws Exception {
        Path folder = Files.createTempDirectory("crimson-features");
        try {
            LevelStorageSource.LevelStorageAccess access = LevelStorageSource.createDefault(folder).createAccess("world");
            PackRepository packs = ServerPacksSource.createPackRepository(access);
            WorldOracle.serve(access, packs, stem(access, packs, seed), work);
        } finally {
            try (var files = Files.walk(folder)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }

    static void decorate(WorldOracle.Server server, String[] request) {
        ServerChunkCache source = server.overworld().getChunkSource();
        int x = Integer.parseInt(request[2]);
        int z = Integer.parseInt(request[3]);
        tracing = request[0].equals("trace");
        custom = request[0].equals("custom");
        TRACE.clear();
        int around = request[0].equals("area") ? 1 : 0;
        for (int dx = -around; dx <= around; dx++) for (int dz = -around; dz <= around; dz++) source.getChunk(x + dx, z + dz, ChunkStatus.FEATURES, true);
        if (tracing) {
            for (String name : new TreeSet<>(NAMES.values())) Oracle.line("positions", mix(TRACE.getOrDefault(name, 0L), name.hashCode()));
            return;
        }
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) print(source.getChunk(x + dx, z + dz, ChunkStatus.TERRAIN, true));
    }

    static void run(WorldOracle.Server server, List<String> lines, long seed) {
        try {
            ServerLevel level = server.overworld();
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            watch(server.registryAccess(), generator);
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            customs = new ArrayList<>();
            for (String line : lines) {
                if (line.startsWith("{")) customs.add(PlacedFeature.DIRECT_CODEC.parse(ops, JsonParser.parseString(line)).getOrThrow());
            }
            if (seed == Oracle.DENSITY_SEEDS[0]) {
                shapes();
                order(generator);
            }
            for (String line : lines) {
                String[] request = line.split(" ");
                if (request.length == 4 && request[1].equals(Long.toString(seed))) decorate(server, request);
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump(Path file) throws Exception {
        org.apache.logging.log4j.core.config.Configurator.setAllLevels("", org.apache.logging.log4j.Level.ERROR);
        List<String> lines = Files.readAllLines(file);
        try {
            for (long seed : Oracle.DENSITY_SEEDS) serve(seed, server -> run(server, lines, seed));
        } catch (Throwable e) {
            e.printStackTrace(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true));
            Runtime.getRuntime().halt(1);
        }
    }
}
