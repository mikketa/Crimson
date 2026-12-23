// Carver bits from Minecraft's own classes, in the same order as parity/carver.blood.
import com.google.gson.*;
import com.mojang.serialization.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.tags.*;
import net.minecraft.util.*;
import net.minecraft.util.valueproviders.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.*;

class CarverOracle {
    static final long[] SEEDS = {0, 42, -4172144997902289642L};
    static final double TURN_SCALE = 10430.378350470453;
    static final String[] BLOCKS = {
        "minecraft:air",
        "minecraft:stone",
        "minecraft:water",
        "minecraft:lava",
        "minecraft:grass_block",
        "minecraft:dirt",
        "minecraft:mycelium",
        "minecraft:bedrock",
        "minecraft:sand",
        "minecraft:podzol",
        "minecraft:gravel"
    };
    static final String[] FLOATS = {
        "0.7",
        "{\"type\":\"minecraft:constant\",\"value\":-1.25}",
        "{\"type\":\"uniform\",\"min_inclusive\":-0.125,\"max_exclusive\":0.125}",
        "{\"type\":\"minecraft:trapezoid\",\"min\":0.0,\"max\":6.0,\"plateau\":2.0}",
        "{\"type\":\"minecraft:clamped_normal\",\"mean\":0.3,\"deviation\":1.7,\"min\":-1.1,\"max\":2.9}"
    };
    static final String[] INTS = {
        "5",
        "{\"type\":\"minecraft:constant\",\"value\":9}",
        "{\"type\":\"minecraft:uniform\",\"min_inclusive\":-3,\"max_inclusive\":11}",
        "{\"type\":\"minecraft:biased_to_bottom\",\"min_inclusive\":2,\"max_inclusive\":17}",
        "{\"type\":\"minecraft:very_biased_to_bottom\",\"min_inclusive\":0,\"max_inclusive\":14}",
        "{\"type\":\"minecraft:trapezoid\",\"min\":-6,\"max\":6,\"plateau\":0}",
        "{\"type\":\"minecraft:trapezoid\",\"min\":-6,\"max\":9,\"plateau\":4}",
        "{\"type\":\"minecraft:trapezoid\",\"min\":-6,\"max\":9,\"plateau\":15}",
        "{\"type\":\"minecraft:clamped_normal\",\"mean\":3.5,\"deviation\":4.5,\"min_inclusive\":-2,\"max_inclusive\":9}"
    };
    static final String[] HEIGHTS = {
        "{\"absolute\":12}",
        "{\"type\":\"minecraft:constant\",\"value\":{\"below_top\":3}}",
        "{\"type\":\"minecraft:uniform\",\"min_inclusive\":{\"above_bottom\":8},\"max_inclusive\":{\"relative_to_sea_level\":-5}}",
        "{\"type\":\"minecraft:uniform\",\"min_inclusive\":{\"absolute\":7},\"max_inclusive\":{\"absolute\":7}}",
        "{\"type\":\"minecraft:uniform\",\"min_inclusive\":{\"absolute\":40},\"max_inclusive\":{\"absolute\":7}}",
        "{\"type\":\"minecraft:biased_to_bottom\",\"min_inclusive\":{\"above_bottom\":0},\"max_inclusive\":{\"below_top\":0},\"inner\":5}",
        "{\"type\":\"minecraft:biased_to_bottom\",\"min_inclusive\":{\"absolute\":0},\"max_inclusive\":{\"absolute\":3},\"inner\":9}",
        "{\"type\":\"minecraft:very_biased_to_bottom\",\"min_inclusive\":{\"above_bottom\":0},\"max_inclusive\":{\"below_top\":0},\"inner\":8}",
        "{\"type\":\"minecraft:very_biased_to_bottom\",\"min_inclusive\":{\"absolute\":-9},\"max_inclusive\":{\"absolute\":-6}}",
        "{\"type\":\"minecraft:trapezoid\",\"min_inclusive\":{\"above_bottom\":3},\"max_inclusive\":{\"absolute\":90},\"plateau\":20}",
        "{\"type\":\"minecraft:trapezoid\",\"min_inclusive\":{\"absolute\":-20},\"max_inclusive\":{\"absolute\":90}}",
        "{\"type\":\"minecraft:trapezoid\",\"min_inclusive\":{\"absolute\":5},\"max_inclusive\":{\"absolute\":15},\"plateau\":40}"
    };
    static final Map<Block, Long> IDS = new HashMap<>();
    static final BlockState[] STATES = new BlockState[BLOCKS.length];
    static long carvedAir, carvedWater, carvedLava, newUpdates, canyonChunks, replaced;

    static void trigonometry() {
        for (int group = 0; group < 1024; group++) {
            long hash = 0;
            for (int i = 0; i < 64; i++) hash = hash * 31 + (Float.floatToRawIntBits(Mth.sin((group * 64 + i + 0.5) / TURN_SCALE)) & 0xFFFFFFFFL);
            Oracle.line("sine_table", hash);
        }
        RandomSource r = new LegacyRandomSource(7);
        for (double scale : new double[]{8.0, 1000.0, 1000000000.0}) for (int i = 0; i < 500; i++) {
            double v = (r.nextDouble() - 0.5) * scale;
            Oracle.f("sin", Mth.sin(v));
            Oracle.f("cos", Mth.cos(v));
        }
    }

    static WorldGenerationContext world(int minY, int height, int sea) throws Exception {
        LevelHeightAccessor level = LevelHeightAccessor.create(minY, height);
        Constructor<WorldGenerationContext> c = WorldGenerationContext.class.getDeclaredConstructor(ChunkGenerator.class, LevelHeightAccessor.class);
        WorldGenerationContext context = c.newInstance(generators.get(minY), level);
        if (context.seaLevel() != sea || context.getGenDepth() != height) throw new IllegalStateException("unexpected world");
        return context;
    }

    static final Map<Integer, ChunkGenerator> generators = new HashMap<>();
    static WorldGenerationContext overworld, nether;

    static void providers() {
        RandomSource r = new LegacyRandomSource(11);
        for (String text : FLOATS) {
            FloatProvider p = FloatProviders.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text)).getOrThrow();
            for (int i = 0; i < 200; i++) Oracle.f("float_provider", p.sample(r));
        }
        for (String text : INTS) {
            IntProvider p = IntProviders.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text)).getOrThrow();
            for (int i = 0; i < 200; i++) Oracle.line("int_provider", p.sample(r));
        }
        for (String text : HEIGHTS) {
            HeightProvider p = HeightProvider.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text)).getOrThrow();
            for (WorldGenerationContext w : new WorldGenerationContext[]{overworld, nether})
                for (int i = 0; i < 200; i++) Oracle.line("height_provider", p.sample(r, w));
        }
    }

    static CarvingMask newMask(WorldGenerationContext w) {
        return new CarvingMask(w.getMinGenY() + 1, w.getMinGenY() + w.getGenDepth() - 8);
    }

    static void start(WorldCarver carver, WorldGenerationContext w, long seed, int index, ChunkPos pos, ChunkPos source, CarvingMask mask) {
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
        random.setLargeFeatureSeed(seed + index, source.x(), source.z());
        if (carver.isStartChunk(random)) carver.carve(w, random, pos, source, mask);
    }

    static long dumpMask(String tag, CarvingMask mask) {
        int height = mask.maxY() - mask.minY() + 1;
        boolean[] carved = new boolean[256 * height];
        long[] count = {0};
        mask.visit((x, z, bottom, top) -> {
            for (int y = bottom; y <= top; y++) carved[(x * 16 + z) * height + y - mask.minY()] = true;
            count[0] += top - bottom + 1;
        });
        if (tag != null) for (int x = 0; x < 16; x++) {
            long hash = 0;
            for (int i = 0; i < 16 * height; i++) if (carved[x * 16 * height + i]) hash = hash * 31 + i;
            Oracle.line(tag, hash);
        }
        return count[0];
    }

    static void masks(List<WorldCarver> carvers, long seed) {
        RandomSource r = new LegacyRandomSource(seed);
        long[] cells = new long[carvers.size()];
        for (WorldGenerationContext w : new WorldGenerationContext[]{overworld, nether}) for (int n = 0; n < 24; n++) {
            int x = r.nextIntBetweenInclusive(-1800000, 1800000);
            int z = r.nextIntBetweenInclusive(-1800000, 1800000);
            ChunkPos pos = new ChunkPos(x, z);
            for (int i = 0; i < carvers.size(); i++) {
                CarvingMask mask = newMask(w);
                for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++)
                    start(carvers.get(i), w, seed, i, pos, new ChunkPos(x + dx, z + dz), mask);
                cells[i] += dumpMask("mask_" + i, mask);
            }
            CarvingMask all = newMask(w);
            for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++) for (int i = 0; i < 3; i++)
                start(carvers.get(i), w, seed, i, pos, new ChunkPos(x + dx, z + dz), all);
            dumpMask("mask_all", all);
        }
        for (long c : cells) if (c == 0) throw new IllegalStateException("a carver never carved: " + Arrays.toString(cells));
    }

    static class MixedBiomes extends BiomeSource {
        final List<Holder<Biome>> biomes;
        MixedBiomes(List<Holder<Biome>> biomes) { this.biomes = biomes; }
        @Override protected MapCodec<? extends BiomeSource> codec() { throw new UnsupportedOperationException(); }
        @Override protected Stream<Holder<Biome>> collectPossibleBiomes() { return biomes.stream(); }
        @Override public BiomeResolver createResolver(Climate.Sampler sampler) {
            return (x, y, z) -> biomes.get(Math.floorMod((x >> 2) * 3 + (z >> 2), 4));
        }
    }

    record FakeRule() implements MaterialRule {
        static ChunkAccess chunk;
        @Override public MapCodec<? extends MaterialRule> codec() { throw new UnsupportedOperationException(); }
        @Override public RuleEvaluator compile(MaterialRuleContext context) {
            return (x, y, z) -> {
                replaced++;
                if (context.waterHeight() != Integer.MIN_VALUE) return STATES[8];
                int height = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG).getFirstAvailable(x & 15, z & 15);
                for (int by = chunk.getMinY(); by <= chunk.getMaxY(); by++) if (!chunk.getBlockState(new BlockPos(x, by, z)).isAir()) height++;
                int mixed = (x * 7 ^ z * 3 ^ y) + height;
                return switch (Math.floorMod(mixed, 5)) {
                    case 0 -> null;
                    case 1 -> STATES[4];
                    case 2 -> STATES[2];
                    case 3 -> STATES[9];
                    default -> STATES[6];
                };
            };
        }
    }

    static long[] snapshot(Oracle.Terrain t, ChunkAccess chunk) {
        long[] cells = new long[256 * t.height];
        ChunkPos pos = chunk.getPos();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y < t.height; y++)
            cells[(x + z * 16) * t.height + y] = IDS.get(chunk.getBlockState(new BlockPos(pos.getBlockX(x), t.minY + y, pos.getBlockZ(z))).getBlock()) * 2;
        for (int s = 0; s < chunk.getPostProcessing().length; s++) {
            if (chunk.getPostProcessing()[s] == null) continue;
            for (short packed : chunk.getPostProcessing()[s]) {
                BlockPos p = ProtoChunk.unpackOffsetCoordinates(packed, chunk.getSectionYFromSectionIndex(s), pos);
                cells[((p.getX() & 15) + (p.getZ() & 15) * 16) * t.height + p.getY() - t.minY] |= 1;
            }
        }
        return cells;
    }

    static void repaint(Oracle.Terrain t, ChunkAccess chunk) {
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = t.minY; y < t.minY + t.height; y++) {
            BlockPos p = new BlockPos(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z));
            if (!chunk.getBlockState(p).is(Blocks.STONE)) continue;
            int block = switch (Math.floorMod(y + x * 3 + z * 5, 11)) {
                case 1 -> 4;
                case 5 -> 6;
                case 0, 4, 6, 8 -> 5;
                case 2, 10 -> 10;
                default -> Math.floorMod(x + y + z, 7) == 0 ? 7 : 1;
            };
            chunk.setBlockState(p, STATES[block]);
        }
    }

    static ChunkPos place(RandomSource r) {
        int x = r.nextIntBetweenInclusive(-1800000, 1800000);
        return new ChunkPos(x, r.nextIntBetweenInclusive(-1800000, 1800000));
    }

    static long canyonIn(WorldCarver canyon, long seed, ChunkPos pos) {
        CarvingMask mask = newMask(overworld);
        for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++)
            start(canyon, overworld, seed, 2, pos, new ChunkPos(pos.x() + dx, pos.z() + dz), mask);
        return dumpMask(null, mask);
    }

    static void chunk(Oracle.Terrain t, Holder<NoiseGeneratorSettings> settings, BiomeSource source, WorldCarver canyon, long seed, RandomSource r, boolean grass)
        throws Exception {
        NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(source, settings);
        Method carve = Stream.of(NoiseBasedChunkGenerator.class.getDeclaredMethods()).filter(m -> m.getName().equals("generateCarvers")).findFirst().orElseThrow();
        carve.setAccessible(true);
        ChunkPos pos = place(r);
        if (canyon != null) {
            while (canyonIn(canyon, seed, pos) == 0) pos = place(r);
            canyonChunks++;
        }
        ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(t.minY, t.height), t.factory, null);
        DensityVolume volume = new DensityVolume(16, t.height, 16, pos.getMinBlockX(), t.minY, pos.getMinBlockZ());
        long[] before;
        try (NoiseChunk noise = new NoiseChunk(t.state, null, t.settings, t.fluids, Blender.empty(), volume)) {
            t.fill.invoke(generator, noise, chunk);
            if (grass) repaint(t, chunk);
            FakeRule.chunk = chunk;
            before = snapshot(t, chunk);
            BiomeManager biomes = new BiomeManager((x, y, z) -> { throw new IllegalStateException(); }, seed);
            MaterialRule rule = grass ? new FakeRule() : t.settings.materialRule().value();
            carve.invoke(generator, chunk, Blender.empty(), noise, t.state, biomes, null, rule);
        }
        long[] after = snapshot(t, chunk);
        for (int i = 0; i < after.length; i++) {
            if (before[i] >> 1 == after[i] >> 1) continue;
            if (after[i] >> 1 == 0) carvedAir++;
            if (after[i] >> 1 == 2) carvedWater++;
            if (after[i] >> 1 == 3) carvedLava++;
            if ((after[i] & ~before[i] & 1) != 0) newUpdates++;
        }
        for (int column = 0; column < 256; column++) {
            long hash = 0;
            for (int y = 0; y < t.height; y++) hash = hash * 31 + after[column * t.height + y];
            hash = hash * 31 + chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG).getFirstAvailable(column & 15, column >> 4);
            hash = hash * 31 + chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG).getFirstAvailable(column & 15, column >> 4);
            Oracle.line(grass ? "grass" : "carved", hash);
        }
    }

    static void chunks(HolderLookup.Provider lookup, List<WorldCarver> carvers, String name, long seed) throws Exception {
        Oracle.Terrain t = new Oracle.Terrain(lookup, name, seed);
        Holder<NoiseGeneratorSettings> settings = settings(lookup, name);
        RandomSource r = new LegacyRandomSource(seed);
        List<Holder<Biome>> all = new ArrayList<>();
        for (ResourceKey<Biome> key : List.of(Biomes.PLAINS, Biomes.NETHER_WASTES, Biomes.THE_END, Biomes.DEEP_OCEAN)) {
            Holder<Biome> biome = lookup.lookupOrThrow(Registries.BIOME).getOrThrow(key);
            all.add(biome);
            boolean canyons = key == Biomes.PLAINS || key == Biomes.DEEP_OCEAN;
            for (int n = 0; n < 8; n++) chunk(t, settings, new FixedBiomeSource(biome), canyons && n % 2 == 0 ? carvers.get(2) : null, seed, r, false);
        }
        for (int n = 0; n < 12; n++) chunk(t, settings, new MixedBiomes(all), null, seed, r, true);
    }

    static Holder<NoiseGeneratorSettings> settings(HolderLookup.Provider lookup, String name) {
        return lookup.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS, Identifier.parse(name)));
    }

    static Set<String> tag(String name) throws IOException {
        Set<String> out = new HashSet<>();
        try (Reader in = new InputStreamReader(MappedRegistry.class.getResourceAsStream("/data/minecraft/tags/block/" + name + ".json"))) {
            for (JsonElement e : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("values")) {
                String id = e.getAsString();
                if (id.startsWith("#")) out.addAll(tag(Identifier.parse(id.substring(1)).getPath()));
                else out.add(id);
            }
        }
        return out;
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        Set<String> uncarvable = tag("uncarvable");
        for (int i = 0; i < BLOCKS.length; i++) {
            Block block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(BLOCKS[i]));
            STATES[i] = block.defaultBlockState();
            IDS.put(block, (long) i);
            List<TagKey<Block>> tags = new ArrayList<>();
            if (i == 1 || i > 3) tags.add(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP);
            if (uncarvable.contains(BLOCKS[i])) tags.add(BlockTags.UNCARVABLE);
            Oracle.bindTag(block, tags);
        }
        Holder<Biome> plains = lookup.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
        generators.put(-64, new NoiseBasedChunkGenerator(new FixedBiomeSource(plains), settings(lookup, "minecraft:overworld")));
        generators.put(0, new NoiseBasedChunkGenerator(new FixedBiomeSource(plains), settings(lookup, "minecraft:nether")));
        overworld = world(-64, 384, 63);
        nether = world(0, 128, 32);
        trigonometry();
        org.apache.logging.log4j.core.config.Configurator.setRootLevel(org.apache.logging.log4j.Level.OFF);
        providers();
        org.apache.logging.log4j.core.config.Configurator.setRootLevel(org.apache.logging.log4j.Level.INFO);
        List<WorldCarver> carvers = new ArrayList<>();
        for (String name : new String[]{"cave", "cave_extra_underground", "canyon", "nether_cave"})
            carvers.add(lookup.lookupOrThrow(Registries.CARVER).getOrThrow(ResourceKey.create(Registries.CARVER, Identifier.parse(name))).value());
        for (long seed : SEEDS) masks(carvers, seed);
        for (long seed : SEEDS) chunks(lookup, carvers, "minecraft:overworld", seed);
        chunks(lookup, carvers, "minecraft:amplified", 42);
        String seen = "air " + carvedAir + ", water " + carvedWater + ", lava " + carvedLava + ", updates " + newUpdates + ", canyon " + canyonChunks + ", replaced " + replaced;
        if (carvedAir == 0 || carvedWater == 0 || carvedLava == 0 || newUpdates == 0 || canyonChunks == 0 || replaced == 0)
            throw new IllegalStateException("the carver comparison misses a case: " + seen);
    }
}
