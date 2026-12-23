// Prints the reference bits from Minecraft's own classes, in the same order as parity/parity.blood.
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import java.lang.reflect.Method;
import java.nio.file.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.*;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.*;
import net.minecraft.world.level.levelgen.synth.*;

public class Oracle {
    static final long[] SEEDS = {0, 1, -1, 42, -4172144997902289642L, 8675309, Long.MIN_VALUE, Long.MAX_VALUE};
    static final int[] BOUNDS = {1, 2, 3, 7, 16, 100, 1000003, 1073741824, 1073741825, 2147483647};
    static final String[] NAMES = {"", "octave_-7", "minecraft:temperature", "é€", "😀 blood"};
    static final double[] SCALES = {1.0, 300.0, 100000.0, 60000000.0, 5000000000.0, 1000000000000000000.0};
    static final StringBuilder OUT = new StringBuilder();

    static void line(String tag, long bits) {
        OUT.append(tag).append(' ').append(Long.toUnsignedString(bits)).append('\n');
    }
    static void f(String tag, float v) { line(tag, Float.floatToRawIntBits(v) & 0xFFFFFFFFL); }
    static void d(String tag, double v) { line(tag, Double.doubleToRawLongBits(v)); }

    static RandomSource source(boolean legacy, long seed) {
        return legacy ? new LegacyRandomSource(seed) : new XoroshiroRandomSource(seed);
    }

    static void random(boolean legacy, long seed) {
        RandomSource r = source(legacy, seed);
        for (int i = 0; i < 50; i++) line("int", r.nextInt());
        for (int bound : BOUNDS) for (int i = 0; i < 50; i++) line("bounded", r.nextInt(bound));
        for (int i = 0; i < 50; i++) {
            line("long", r.nextLong());
            line("bool", r.nextBoolean() ? 1 : 0);
            f("float", r.nextFloat());
            d("double", r.nextDouble());
            line("between", r.nextIntBetweenInclusive(-5, 12));
            d("triangle", r.triangle(3.0, 1.5));
        }
        for (int i = 0; i < 2001; i++) d("gaussian", r.nextGaussian());
        r.consumeCount(262);
        line("consumed", r.nextLong());
        line("fork", r.fork().nextLong());
        PositionalRandomFactory p = r.forkPositional();
        for (int i = 0; i < 50; i++) line("at", p.at(i * 7919 - 100000, i - 64, 30000000 - i * 1299709).nextLong());
        for (String name : NAMES) line("hash", p.fromHashOf(name).nextLong());
        line("from_seed", p.fromSeed(seed).nextLong());
        r.setSeed(seed);
        d("reseeded", r.nextGaussian());
    }

    static void gradient(boolean legacy, long seed) {
        RandomSource r = source(legacy, seed);
        PerlinNoise perlin = new PerlinNoise(r);
        SimplexNoise simplex = new SimplexNoise(source(legacy, seed));
        for (double scale : SCALES) {
            for (int i = 0; i < 200; i++) {
                double x = (r.nextDouble() - 0.5) * scale;
                double y = (r.nextDouble() - 0.5) * scale;
                double z = (r.nextDouble() - 0.5) * scale;
                f("perlin3", perlin.get(x, y, z));
                f("perlin2", perlin.get(x, z));
                float[] out = new float[3];
                f("derivative", perlin.noiseWithDerivative(x, y, z, out));
                f("dx", out[0]);
                f("dy", out[1]);
                f("dz", out[2]);
                f("simplex2", simplex.get(x, z));
                f("simplex3", simplex.get(x, y, z));
            }
        }
    }

    static void normal(NormalNoise n, boolean legacy, long seed) {
        f("range", n.range().max());
        RandomSource r = source(legacy, seed);
        Noise s = n.create(r);
        for (double scale : SCALES) {
            for (int i = 0; i < 100; i++) {
                double x = (r.nextDouble() - 0.5) * scale;
                double y = (r.nextDouble() - 0.5) * scale;
                double z = (r.nextDouble() - 0.5) * scale;
                f("normal3", s.get(x, y, z));
                f("normal2", s.get(x, z));
            }
        }
    }

    static NormalNoise modified() {
        double[] m = {1.0, 1.0, 2.0, 0.0, 0.3, 1.0, 0.0, 0.7, 1.0};
        NormalNoise.Builder b = NormalNoise.builder().setBaseOctave(-9).setOctaveCount(9).setBaseAmplitude(1.25);
        for (int i = 0; i < m.length; i++) b.setAmplitudeModifier(i, m[i]);
        return b.build();
    }

    static final long[] DENSITY_SEEDS = {0, 42, -4172144997902289642L};

    static void volume(String tag, DensitySampler s, SamplerContext c, DensityVolume v) {
        try (ScopedDensityBuffer b = c.acquireBuffer(v)) {
            s.sampleVolume(c, b, v);
            for (int i = 0; i < v.size(); i++) f(tag, b.get(i));
        }
    }

    static void density(HolderLookup.Provider lookup, java.util.List<String> functions, long seed) {
        DensityVolume[] volumes = {
            new DensityVolume(5, 9, 5, -16, -64, 32, 4, 8, 4),
            new DensityVolume(7, 13, 6, 13, 41, -29),
            new DensityVolume(3, 5, 4, -37, -20, 1000003, 2, 3, 5),
        };
        NoiseGeneratorSettings settings = lookup.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        RandomState state = RandomState.create(lookup.lookupOrThrow(Registries.NOISE), seed, settings);
        DynamicOps<com.google.gson.JsonElement> ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        int n = 0;
        for (String text : functions) {
            if (text.isEmpty()) continue;
            DensitySampler s = state.getSampler(DensityFunction.CODEC.parse(ops, JsonParser.parseString(text)).getOrThrow());
            RandomSource r = source(false, seed);
            for (int i = 0; i < 40; i++) {
                int x = r.nextIntBetweenInclusive(-3000, 3000);
                int y = r.nextIntBetweenInclusive(-64, 319);
                int z = r.nextIntBetweenInclusive(-3000, 3000);
                f("point_" + n, s.sampleValue(SamplerContext.EMPTY_UNCACHED, x, y, z));
            }
            for (DensityVolume v : volumes) {
                SamplerContext c = SamplerContext.builder().enableCaches().build();
                volume("volume_" + n, s, c, v);
                for (int i = 0; i < 8; i++) f("cached_" + n, s.sampleValue(c, v.minBlockX() + i, v.minBlockY() + i * 3, v.minBlockZ() + i));
            }
            n++;
        }
        DensitySampler s = state.getSampler(DensityFunction.CODEC.parse(ops, JsonParser.parseString("\"minecraft:overworld/final_density\"")).getOrThrow());
        volume("chunk", s, SamplerContext.builder().enableCaches().build(), new DensityVolume(16, 384, 16, -160, -64, 4096));
    }

    static final int[] CHUNK_X = {0, -7, 40, 1000, -1875000, 311};
    static final int[] CHUNK_Z = {0, 12, -90, 1000, 1874999, -2048};

    static long blockId(BlockState s) {
        if (s.is(Blocks.AIR)) return 0;
        if (s.is(Blocks.STONE)) return 1;
        if (s.is(Blocks.WATER)) return 2;
        if (s.is(Blocks.LAVA)) return 3;
        throw new IllegalStateException(s.toString());
    }

    static class Terrain {
        final NoiseGeneratorSettings settings;
        final RandomState state;
        final PalettedContainerFactory factory;
        final NoiseBasedChunkGenerator generator;
        final Aquifer.FluidPicker fluids;
        final Method fill;
        final int minY;
        final int height;
        ProtoChunk chunk;
        DensityVolume volume;
        boolean[] updates;

        Terrain(HolderLookup.Provider lookup, String name, long seed) throws Exception {
            Holder<NoiseGeneratorSettings> holder = lookup.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS, Identifier.parse(name)));
            settings = holder.value();
            state = RandomState.create(lookup.lookupOrThrow(Registries.NOISE), seed, settings);
            Holder<Biome> plains = lookup.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
            IdMapper<Holder<Biome>> biomes = new IdMapper<>();
            biomes.add(plains);
            factory = new PalettedContainerFactory(
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY), Blocks.AIR.defaultBlockState(), null, Strategy.createForBiomes(biomes), plains, null);
            generator = new NoiseBasedChunkGenerator(new FixedBiomeSource(plains), holder);
            Method picker = NoiseBasedChunkGenerator.class.getDeclaredMethod("createFluidPicker", NoiseGeneratorSettings.class);
            picker.setAccessible(true);
            fluids = (Aquifer.FluidPicker) picker.invoke(null, settings);
            fill = NoiseBasedChunkGenerator.class.getDeclaredMethod("doFill", NoiseChunk.class, ChunkAccess.class);
            fill.setAccessible(true);
            minY = settings.noiseSettings().minY();
            height = settings.noiseSettings().height();
        }

        void fill(int x, int z) throws Exception {
            ChunkPos pos = new ChunkPos(x, z);
            chunk = new ProtoChunk(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(minY, height), factory, null);
            volume = new DensityVolume(16, height, 16, pos.getMinBlockX(), minY, pos.getMinBlockZ());
            try (NoiseChunk noise = new NoiseChunk(state, null, settings, fluids, Blender.empty(), volume)) {
                fill.invoke(generator, noise, chunk);
            }
            updates = new boolean[volume.size()];
            for (int s = 0; s < chunk.getPostProcessing().length; s++) {
                if (chunk.getPostProcessing()[s] == null) continue;
                for (short packed : chunk.getPostProcessing()[s]) {
                    BlockPos p = ProtoChunk.unpackOffsetCoordinates(packed, chunk.getSectionYFromSectionIndex(s), pos);
                    updates[volume.indexOfBlock(p.getX(), p.getY(), p.getZ())] = true;
                }
            }
        }

        long block(int x, int y, int z) {
            return blockId(chunk.getBlockState(new BlockPos(volume.blockX(x), volume.blockY(y), volume.blockZ(z))));
        }
    }

    static void terrain(HolderLookup.Provider lookup, String name, long seed) throws Exception {
        Terrain t = new Terrain(lookup, name, seed);
        for (int n = 0; n < CHUNK_X.length; n++) {
            t.fill(CHUNK_X[n], CHUNK_Z[n]);
            long bits = 0;
            int i = 0;
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y < t.height; y++) {
                bits = bits << 3 | t.block(x, y, z) * 2 | (t.updates[i] ? 1 : 0);
                if (i++ % 16 == 15) {
                    line("blocks", bits);
                    bits = 0;
                }
            }
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                line("ocean_floor", t.chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG).getFirstAvailable(x, z));
                line("world_surface", t.chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG).getFirstAvailable(x, z));
            }
        }
    }

    static void columns(HolderLookup.Provider lookup, long seed) throws Exception {
        Terrain t = new Terrain(lookup, "minecraft:overworld", seed);
        RandomSource r = source(false, seed);
        for (int n = 0; n < 400; n++) {
            int chunkX = r.nextIntBetweenInclusive(-20000, 20000);
            int chunkZ = r.nextIntBetweenInclusive(-20000, 20000);
            t.fill(chunkX, chunkZ);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                long hash = 0;
                for (int y = 0; y < 384; y++) hash = hash * 31 + t.block(x, y, z);
                for (int y = 383; y >= 0; y--) if (t.updates[t.volume.indexUnchecked(x, y, z)]) hash = hash * 31 + y;
                line("column", hash);
            }
        }
    }

    static void bindTag(Block block, java.util.List<TagKey<Block>> tags) throws Exception {
        Method bind = Holder.Reference.class.getDeclaredMethod("bindTags", java.util.Collection.class);
        bind.setAccessible(true);
        bind.invoke(block.builtInRegistryHolder(), tags);
    }

    static void numbers(HolderLookup.Provider lookup, java.util.List<String> functions) throws Exception {
        for (long seed : SEEDS) {
            for (boolean legacy : new boolean[]{true, false}) {
                random(legacy, seed);
                gradient(legacy, seed);
                normal(NormalNoise.builder().setBaseOctave(-7).setOctaveCount(4).build(), legacy, seed);
                normal(modified(), legacy, seed);
                normal(NormalNoise.createParity(-10, 1.5, 0.0, 1.0, 0.0, 0.0, 0.0), legacy, seed);
                normal(NormalNoise.createParity(-3, 0.0), legacy, seed);
            }
        }
        for (long seed : DENSITY_SEEDS) density(lookup, functions, seed);
        bindTags();
        for (String name : new String[]{"minecraft:overworld", "minecraft:large_biomes", "minecraft:amplified"}) {
            for (long seed : DENSITY_SEEDS) terrain(lookup, name, seed);
        }
        for (long seed : DENSITY_SEEDS) columns(lookup, seed);
        DimensionsOracle.run(lookup, functions);
    }

    static void bindTags() throws Exception {
        bindTag(Blocks.STONE, java.util.List.of(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP));
        bindTag(Blocks.WATER, java.util.List.of());
        bindTag(Blocks.LAVA, java.util.List.of());
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        java.io.PrintStream out = System.out;
        System.setOut(System.err);
        Bootstrap.bootStrap();
        HolderLookup.Provider lookup = VanillaRegistries.createWorldLookup();
        Path folder = Path.of(args[0]);
        java.util.List<String> named = java.util.List.of(args).subList(1, args.length);
        java.util.Set<String> parts = java.util.Set.copyOf(named.isEmpty() ? java.util.List.of("numbers", "ground", "features", "more_features", "structures", "spawn", "play", "alive", "tools", "pistons", "bodies", "menus", "creatures", "crates") : named);
        if (parts.contains("numbers")) numbers(lookup, Files.readAllLines(folder.resolve("functions.txt")));
        if (parts.contains("ground")) {
            bindTags();
            CarverOracle.dump(lookup);
            BiomesOracle.dump(lookup);
            WorldOracle.dump(lookup);
            for (long seed : DENSITY_SEEDS) SurfaceOracle.dump(lookup, seed);
            BlocksOracle.dump(lookup);
            NetherEndOracle.dump(lookup);
            LightOracle.dump(lookup);
            ShapesOracle.dump(lookup);
            PlayerOracle.dump(lookup);
            LibmOracle.dump();
        }
        if (parts.contains("features")) FeaturesOracle.dump(folder.resolve("features.txt"));
        if (parts.contains("more_features")) MoreFeaturesOracle.dump(folder.resolve("more_features.txt"));
        if (parts.contains("structures")) {
            StructuresOracle.dump();
            SurvivalOracle.dump(folder.resolve("providers.txt"));
            StructureBlocksOracle.dump(folder.resolve("structure_blocks.txt"));
        }
        if (parts.contains("spawn")) SpawnOracle.dump();
        if (parts.contains("play")) PlayOracle.dump();
        if (parts.contains("menus")) MenusOracle.dump();
        if (parts.contains("alive")) AliveOracle.dump();
        if (parts.contains("tools")) ToolsOracle.dump();
        if (parts.contains("pistons")) PistonsOracle.dump();
        if (parts.contains("bodies")) BodiesOracle.dump();
        if (parts.contains("creatures")) CreaturesOracle.dump();
        if (parts.contains("crates")) CratesOracle.dump();
        out.write(OUT.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.flush();
        System.exit(0);
    }
}
