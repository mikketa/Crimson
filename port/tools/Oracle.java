// Prints the reference bits from Minecraft's own classes, in the same order as parity/parity.blood.
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import java.nio.file.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.*;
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

    public static void main(String[] args) throws Exception {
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
        SharedConstants.tryDetectVersion();
        java.io.PrintStream out = System.out;
        System.setOut(System.err);
        Bootstrap.bootStrap();
        HolderLookup.Provider lookup = VanillaRegistries.createWorldLookup();
        for (long seed : DENSITY_SEEDS) density(lookup, Files.readAllLines(Path.of(args[0])), seed);
        out.write(OUT.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.flush();
    }
}
