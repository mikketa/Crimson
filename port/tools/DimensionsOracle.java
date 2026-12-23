// Reference for parity/dimensions.blood: the terrain settings with legacy_random_source, from Minecraft's own classes.
import com.google.gson.*;
import com.mojang.serialization.*;
import java.util.List;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.densityfunction.*;
import net.minecraft.world.level.levelgen.synth.*;

class DimensionsOracle {
    static final String[] SETTINGS = {"minecraft:nether", "minecraft:end", "minecraft:caves", "minecraft:floating_islands"};
    static final int[] REACH = {300, 6000, 29999000};
    static final int[] CHUNK_REACH = {14, 3000, 1874990};
    static final float[] SPECIAL = {
        Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN, 0.0F, -0.0F, 1.0F, -1.0F, 2.0F, -2.0F, 3.0F, -3.0F, 0.5F, -0.5F,
        0.99999994F, -1.5F, 16777215.0F, 16777216.0F, -16777215.0F, 1.0e30F, 1.0e-40F, -7.0F
    };

    static long bits(float v) { return Float.floatToIntBits(v) & 0xFFFFFFFFL; }

    static long pow(float x, float y) { return bits((float) Math.pow((double) x, (double) y)); }

    static void math(long seed) {
        for (float x : SPECIAL) {
            Oracle.line("round", Math.round(x));
            for (float y : SPECIAL) Oracle.line("pow_special", pow(x, y));
        }
        RandomSource r = Oracle.source(false, seed);
        for (int n = 0; n < 200; n++) {
            long hash = 0;
            for (int i = 0; i < 500; i++) {
                float any = Float.intBitsToFloat(r.nextInt());
                float power = Float.intBitsToFloat(r.nextInt());
                float x = r.nextFloat() * 8.0F;
                float y = (r.nextFloat() - 0.5F) * 40.0F;
                float whole = r.nextIntBetweenInclusive(-12, 12);
                hash = hash * 31 + pow(any, power);
                hash = hash * 31 + pow(any, y);
                hash = hash * 31 + pow(x, y);
                hash = hash * 31 + pow(-x, whole);
                hash = hash * 31 + pow((float) Math.floor(x * 32.0F), whole);
                hash = hash * 31 + Math.round(any);
                hash = hash * 31 + Math.round(whole * 0.5F);
            }
            Oracle.line("math", hash);
        }
    }

    static DensityFunction parse(DynamicOps<JsonElement> ops, String text) {
        return DensityFunction.CODEC.parse(ops, JsonParser.parseString(text)).getOrThrow();
    }

    static void extremes(DynamicOps<JsonElement> ops, RandomState state, long seed) {
        DensitySampler islands = state.getSampler(parse(ops, "{\"type\":\"minecraft:end_outer_islands\"}"));
        DensitySampler far = state.getSampler(
            parse(ops, "{\"type\":\"minecraft:distance_to_point\",\"metric\":\"manhattan\",\"point\":[2000000000,-2000000000,7]}"));
        RandomSource r = Oracle.source(false, seed);
        for (int n = 0; n < 1500; n++) {
            int x = r.nextInt();
            int y = r.nextInt();
            int z = r.nextInt();
            Oracle.line("islands_far", bits(islands.sampleValue(SamplerContext.EMPTY_UNCACHED, x, y, z)));
            Oracle.line("distance_far", bits(far.sampleValue(SamplerContext.EMPTY_UNCACHED, x, y, z)));
            Oracle.line("islands_near", bits(islands.sampleValue(SamplerContext.EMPTY_UNCACHED, x % 3000, y, z % 3000)));
        }
    }

    static void ring(HolderLookup.Provider lookup, DynamicOps<JsonElement> ops, NoiseGeneratorSettings nether) {
        DensityFunction function = parse(ops, "{\"type\":\"minecraft:end_outer_islands\"}");
        for (long seed = 0; seed < 300; seed++) {
            DensitySampler islands = RandomState.create(lookup.lookupOrThrow(Registries.NOISE), seed, nether).getSampler(function);
            long hash = 0;
            for (int near : new int[]{0, 8, -9, 17}) {
                for (int far : new int[]{1024, -1024, 1032, -1033}) {
                    hash = hash * 31 + bits(islands.sampleValue(SamplerContext.EMPTY_UNCACHED, far, 0, near));
                    hash = hash * 31 + bits(islands.sampleValue(SamplerContext.EMPTY_UNCACHED, near, 0, far));
                }
            }
            Oracle.line("islands_ring", hash);
        }
    }

    static NormalNoise noise(int baseOctave, int count, double baseAmplitude, double... modifiers) {
        NormalNoise.Builder b = NormalNoise.builder().setBaseOctave(baseOctave).setOctaveCount(count).setBaseAmplitude(baseAmplitude);
        for (int i = 0; i < modifiers.length; i++) b.setAmplitudeModifier(i, modifiers[i]);
        return b.build();
    }

    static void legacyNoise(NormalNoise n, long seed) {
        Noise s = n.createForLegacyNetherBiome(new LegacyRandomSource(seed));
        RandomSource r = Oracle.source(false, seed);
        for (int i = 0; i < 200; i++) {
            double x = (r.nextDouble() - 0.5) * 100000.0;
            double y = (r.nextDouble() - 0.5) * 100000.0;
            double z = (r.nextDouble() - 0.5) * 100000.0;
            Oracle.line("legacy_noise", bits(s.get(x, y, z)));
        }
    }

    static void function(String tag, DensitySampler s, long seed) {
        RandomSource r = Oracle.source(false, seed);
        for (int reach : REACH) {
            long hash = 0;
            for (int i = 0; i < 20; i++) {
                int x = r.nextIntBetweenInclusive(-reach, reach);
                int y = r.nextIntBetweenInclusive(-64, 319);
                int z = r.nextIntBetweenInclusive(-reach, reach);
                hash = hash * 31 + bits(s.sampleValue(SamplerContext.EMPTY_UNCACHED, x, y, z));
            }
            Oracle.line(tag + "_point", hash);
            int x = r.nextIntBetweenInclusive(-reach, reach);
            int z = r.nextIntBetweenInclusive(-reach, reach);
            DensityVolume[] volumes = {
                new DensityVolume(3, 9, 3, (x >> 3) * 8, 0, (z >> 3) * 8, 8, 4, 8),
                new DensityVolume(6, 11, 7, x, -5, z),
                new DensityVolume(3, 5, 4, x, 40, z, 2, 3, 5),
            };
            for (DensityVolume v : volumes) {
                for (boolean caching : new boolean[]{true, false}) {
                    SamplerContext c = caching ? SamplerContext.builder().enableCaches().build() : SamplerContext.builder().build();
                    long sum = 0;
                    try (ScopedDensityBuffer b = c.acquireBuffer(v)) {
                        s.sampleVolume(c, b, v);
                        for (int i = 0; i < v.size(); i++) sum = sum * 31 + bits(b.get(i));
                    }
                    for (int i = 0; i < 8; i++) {
                        sum = sum * 31 + bits(s.sampleValue(c, v.minBlockX() + i, v.minBlockY() + i * 3, v.minBlockZ() + i));
                    }
                    Oracle.line(tag + (caching ? "_cached" : "_volume"), sum);
                }
            }
        }
    }

    static void router(RandomState state, NoiseRouter r, String name, long seed) {
        String[] names = {"temperature", "vegetation", "continents", "erosion", "depth", "ridges", "chunk_surface_level", "final_density"};
        DensityFunction[] functions = {
            r.temperature(), r.vegetation(), r.continents(), r.erosion(), r.depth(), r.ridges(), r.chunkSurfaceLevel(), r.finalDensity()
        };
        for (int i = 0; i < names.length; i++) function(name + "_" + names[i], state.getSampler(functions[i]), seed);
    }

    static void chunks(HolderLookup.Provider lookup, String name, long seed) throws Exception {
        Oracle.Terrain t = new Oracle.Terrain(lookup, name, seed);
        RandomSource r = Oracle.source(false, seed);
        for (int n = 0; n < 120; n++) {
            int reach = n == 0 ? 0 : CHUNK_REACH[n % 3];
            int chunkX = r.nextIntBetweenInclusive(-reach, reach);
            int chunkZ = r.nextIntBetweenInclusive(-reach, reach);
            t.fill(chunkX, chunkZ);
            for (int z = 0; z < 16; z++) {
                long hash = 0;
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < t.height; y++) {
                        BlockState s = t.chunk.getBlockState(new BlockPos(t.volume.blockX(x), t.volume.blockY(y), t.volume.blockZ(z)));
                        if (s != s.getBlock().defaultBlockState()) throw new IllegalStateException(s.toString());
                        hash = hash * 31 + BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString().hashCode();
                        if (t.updates[t.volume.indexUnchecked(x, y, z)]) hash = hash * 31 + 1;
                    }
                    hash = hash * 31 + t.chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG).getFirstAvailable(x, z);
                    hash = hash * 31 + t.chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG).getFirstAvailable(x, z);
                }
                Oracle.line(name + "_blocks", hash);
            }
        }
    }

    static void run(HolderLookup.Provider lookup, List<String> functions) throws Exception {
        Oracle.bindTag(Blocks.NETHERRACK, List.of(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP));
        Oracle.bindTag(Blocks.END_STONE, List.of(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP));
        DynamicOps<JsonElement> ops = lookup.createSerializationContext(JsonOps.INSTANCE);
        NoiseGeneratorSettings nether = lookup.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.NETHER).value();
        ring(lookup, ops, nether);
        for (long seed : Oracle.DENSITY_SEEDS) {
            legacyNoise(noise(-7, 2, 0.9494731054427981), seed);
            legacyNoise(noise(-9, 9, 1.25, 1.0, 1.0, 2.0, 0.0, 0.3, 1.0, 0.0, 0.7, 1.0), seed);
            legacyNoise(noise(-4, 5, 0.37, 0.9, 0.0, 1.3, 0.1, 0.6), seed);
            legacyNoise(noise(-3, 4, 2.1, 0.7, 1.1, 0.9, 0.0), seed);
            legacyNoise(noise(0, 1, 1.7), seed);
            math(seed);
            extremes(ops, RandomState.create(lookup.lookupOrThrow(Registries.NOISE), seed, nether), seed);
            RandomState state = RandomState.create(lookup.lookupOrThrow(Registries.NOISE), seed, nether);
            int n = 0;
            for (String text : functions) {
                if (!text.isEmpty()) function("legacy_" + n++, state.getSampler(parse(ops, text)), seed);
            }
            for (String name : SETTINGS) {
                NoiseGeneratorSettings settings = lookup.lookupOrThrow(Registries.NOISE_SETTINGS)
                    .getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS, Identifier.parse(name))).value();
                router(RandomState.create(lookup.lookupOrThrow(Registries.NOISE), seed, settings), settings.noiseRouter(), name, seed);
                chunks(lookup, name, seed);
            }
        }
    }
}
