// Prints the reference biome results of Minecraft's own classes, in the same order as parity/biomes.blood.
import com.mojang.datafixers.util.Pair;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;

class BiomesOracle {
    static final long[] SEEDS = {0, 42, -4172144997902289642L, 9007199254740993L};
    static final int TARGETS = 60000;
    static final int[][] ZOOM_TIES = {
        {-7252816, 140, -6020828},
        {12829720, 28, -20967320},
        {11887528, 148, -19910720},
        {23776708, 260, -8310056},
        {-3601624, 20, 27104092},
        {6200956, 136, 683532},
        {1900276, 100, 1365124},
        {-191816, 308, -6819592},
    };

    static long code(Holder<Biome> biome) { return name(biome).hashCode(); }

    static String name(Holder<Biome> biome) { return biome.unwrapKey().orElseThrow().identifier().toString(); }

    static ThreadLocal<?> lastResult(Climate.ParameterList<?> list) throws Exception {
        Field index = Climate.ParameterList.class.getDeclaredField("index");
        index.setAccessible(true);
        Object tree = index.get(list);
        Field last = tree.getClass().getDeclaredField("lastResult");
        last.setAccessible(true);
        return (ThreadLocal<?>) last.get(tree);
    }

    static Climate.Parameter[] space(Climate.ParameterPoint p) {
        return new Climate.Parameter[]{
            p.temperature(), p.humidity(), p.continentalness(), p.erosion(), p.depth(), p.weirdness(), new Climate.Parameter(p.offset(), p.offset())};
    }

    static void table(Climate.ParameterList<Holder<Biome>> kept, Climate.ParameterList<Holder<Biome>> fresh) throws Exception {
        List<Pair<Climate.ParameterPoint, Holder<Biome>>> entries = kept.values();
        for (Pair<Climate.ParameterPoint, Holder<Biome>> e : entries) {
            long hash = code(e.getSecond());
            for (Climate.Parameter p : space(e.getFirst())) hash = (hash * 31 + p.min()) * 31 + p.max();
            Oracle.line("climate_entry", hash);
        }
        lastResult(kept).remove();
        ThreadLocal<?> last = lastResult(fresh);
        RandomSource r = Oracle.source(false, 1);
        long keptHash = 0;
        long freshHash = 0;
        for (int n = 0; n < TARGETS; n++) {
            long[] t = new long[6];
            int near = r.nextInt(entries.size());
            for (int i = 0; i < 6; i++) {
                int from = r.nextInt(3) == 0 ? r.nextInt(entries.size()) : near;
                Climate.Parameter p = space(entries.get(from).getFirst())[i];
                long edge = r.nextBoolean() ? p.min() : p.max();
                t[i] = edge + (r.nextInt(4) == 0 ? r.nextIntBetweenInclusive(-600, 600) : 0);
            }
            Climate.TargetPoint target = new Climate.TargetPoint(t[0], t[1], t[2], t[3], t[4], t[5]);
            keptHash = keptHash * 31 + code(kept.findValue(target));
            last.remove();
            freshHash = freshHash * 31 + code(fresh.findValue(target));
            if (n % 10 == 9) {
                Oracle.line("climate_kept", keptHash);
                Oracle.line("climate_fresh", freshHash);
                keptHash = 0;
                freshHash = 0;
            }
        }
    }

    static class World {
        final RandomState state;
        final BiomeSource source;
        final NoiseBasedChunkGenerator generator;
        final PalettedContainerFactory factory;
        final Method create;
        final LevelHeightAccessor heights;
        final ThreadLocal<?> last;
        final Map<ChunkPos, ProtoChunk> chunks = new HashMap<>();

        World(HolderLookup.Provider lookup, Holder<MultiNoiseBiomeSourceParameterList> preset, String name, long seed) throws Exception {
            this(lookup, MultiNoiseBiomeSource.createFromPreset(preset), lastResult(preset.value().parameters()), name, LevelHeightAccessor.create(-64, 384), seed);
        }

        World(HolderLookup.Provider lookup, BiomeSource source, ThreadLocal<?> last, String name, LevelHeightAccessor heights, long seed) throws Exception {
            this.source = source;
            this.last = last;
            this.heights = heights;
            Holder<NoiseGeneratorSettings> settings = lookup.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS, Identifier.parse(name)));
            state = RandomState.create(lookup.lookupOrThrow(Registries.NOISE), seed, settings.value());
            generator = new NoiseBasedChunkGenerator(source, settings);
            IdMapper<Holder<Biome>> ids = new IdMapper<>();
            source.possibleBiomes().forEach(ids::add);
            Holder<Biome> plains = lookup.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
            factory = new PalettedContainerFactory(
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY), Blocks.AIR.defaultBlockState(), null, Strategy.createForBiomes(ids), plains, null);
            create = ChunkGenerator.class.getDeclaredMethod("doCreateBiomes", Blender.class, RandomState.class, ChunkAccess.class);
            create.setAccessible(true);
        }

        Holder<Biome> stored(int x, int y, int z) {
            ProtoChunk chunk = chunks.computeIfAbsent(new ChunkPos(x >> 2, z >> 2), pos -> {
                ProtoChunk c = new ProtoChunk(pos, UpgradeData.EMPTY, heights, factory, null);
                last.remove();
                try {
                    create.invoke(generator, Blender.empty(), state, c);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                c.setPersistedStatus(ChunkStatus.BIOMES);
                return c;
            });
            return chunk.getNoiseBiome(x, y, z);
        }
    }

    static void world(World w, long seed, Map<String, Long> seen) { world(w, seed, 400000, 60000, seen); }

    static void world(World w, long seed, int quarts, int chunks, Map<String, Long> seen) {
        long zoom = BiomeManager.obfuscateSeed(seed);
        Oracle.line("zoom_seed", zoom);
        RandomSource r = Oracle.source(false, seed);
        w.last.remove();
        BiomeResolver uncached = w.source.createUncachedResolver(w.state);
        BiomeManager sampled = new BiomeManager(uncached, zoom);
        long hash = 0;
        for (int n = 0; n < 20000; n++) {
            int x = r.nextIntBetweenInclusive(-quarts, quarts);
            int y = r.nextIntBetweenInclusive(-20, 84);
            int z = r.nextIntBetweenInclusive(-quarts, quarts);
            Holder<Biome> biome = n % 2 == 0 ? uncached.getNoiseBiome(x, y, z) : sampled.getBiome(new BlockPos(x, y * 4, z));
            seen.merge(name(biome), 1L, Long::sum);
            hash = hash * 31 + code(biome);
            if (n % 10 == 9) {
                Oracle.line("biome_sample", hash);
                hash = 0;
            }
        }
        BiomeManager manager = new BiomeManager(w::stored, zoom);
        for (int i = 0; i < 30; i++) {
            int chunkX = r.nextIntBetweenInclusive(-chunks, chunks);
            int chunkZ = r.nextIntBetweenInclusive(-chunks, chunks);
            for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
                hash = 0;
                for (int y = -19; y <= 83; y++) {
                    Holder<Biome> biome = w.stored(chunkX * 4 + x, y, chunkZ * 4 + z);
                    seen.merge(name(biome), 1L, Long::sum);
                    hash = hash * 31 + code(biome);
                }
                Oracle.line("biome_quart", hash);
            }
            hash = 0;
            for (int n = 0; n < 1000; n++) {
                int x = chunkX * 16 + r.nextIntBetweenInclusive(-3, 18);
                int y = r.nextIntBetweenInclusive(-70, 325);
                int z = chunkZ * 16 + r.nextIntBetweenInclusive(-3, 18);
                hash = hash * 31 + code(manager.getBiome(new BlockPos(x, y, z)));
                if (n % 10 == 9) {
                    Oracle.line("biome_block", hash);
                    hash = 0;
                }
            }
        }
    }

    static void zoom(long seed, Holder<Biome> any) {
        long[] hash = {0};
        BiomeManager manager = new BiomeManager((x, y, z) -> {
            hash[0] = ((hash[0] * 31 + x) * 31 + y) * 31 + z;
            return any;
        }, BiomeManager.obfuscateSeed(seed));
        RandomSource r = Oracle.source(false, seed);
        for (int n = 0; n < 1000000; n++) {
            int step = n % 4 == 0 ? 1 : 4;
            int x = r.nextIntBetweenInclusive(-7000000, 7000000) * step;
            int y = r.nextIntBetweenInclusive(-20, 84) * step;
            int z = r.nextIntBetweenInclusive(-7000000, 7000000) * step;
            manager.getBiome(x, y, z);
            if (n % 1000 == 999) {
                Oracle.line("zoom", hash[0]);
                hash[0] = 0;
            }
        }
    }

    static void temperatures(Collection<Holder<Biome>> biomes) throws Exception {
        Method temperature = Biome.class.getDeclaredMethod("getHeightAdjustedTemperature", BlockPos.class, int.class);
        temperature.setAccessible(true);
        RandomSource r = Oracle.source(false, 5);
        for (Holder<Biome> holder : biomes) {
            Biome biome = holder.value();
            Oracle.line("precipitation", biome.hasPrecipitation() ? 1 : 0);
            for (int n = 0; n < 400; n++) {
                int range = n % 2 == 0 ? 3000 : 29999999;
                int x = r.nextIntBetweenInclusive(-range, range);
                int y = r.nextIntBetweenInclusive(-64, 330);
                int z = r.nextIntBetweenInclusive(-range, range);
                int sea = r.nextIntBetweenInclusive(-64, 100);
                BlockPos pos = new BlockPos(x, y, z);
                Oracle.f("temperature", (float) temperature.invoke(biome, pos, sea));
                Oracle.line("weather", (biome.warmEnoughToRain(pos, 63) ? 1 : 0) + (biome.coldEnoughToSnow(pos, 63) ? 2 : 0)
                    + (biome.shouldMeltFrozenOceanIcebergSlightly(pos, 63) ? 4 : 0));
            }
            if (!name(holder).endsWith("frozen_ocean")) continue;
            long hash = 0;
            for (int n = 0; n < 100000; n++) {
                int x = r.nextIntBetweenInclusive(-100000, 100000);
                int z = r.nextIntBetweenInclusive(-100000, 100000);
                float value = (float) temperature.invoke(biome, new BlockPos(x, 63, z), 63);
                hash = hash * 31 + (Float.floatToRawIntBits(value) & 0xFFFFFFFFL);
                if (n % 100 == 99) {
                    Oracle.line("frozen", hash);
                    hash = 0;
                }
            }
        }
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        HolderGetter<Biome> biomes = lookup.lookupOrThrow(Registries.BIOME);
        MultiNoiseBiomeSourceParameterList overworld =
            new MultiNoiseBiomeSourceParameterList(MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD, biomes);
        table(overworld.parameters(),
            new MultiNoiseBiomeSourceParameterList(MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD, biomes).parameters());
        Holder<MultiNoiseBiomeSourceParameterList> preset = Holder.direct(overworld);
        LinkedHashSet<Holder<Biome>> used = new LinkedHashSet<>();
        for (Pair<Climate.ParameterPoint, Holder<Biome>> e : overworld.parameters().values()) used.add(e.getSecond());
        Holder<Biome> any = used.iterator().next();
        BiomeManager ties = new BiomeManager((x, y, z) -> {
            for (int v : new int[]{x, y, z}) Oracle.line("zoom_tie", v);
            return any;
        }, BiomeManager.obfuscateSeed(0));
        for (int[] p : ZOOM_TIES) ties.getBiome(p[0], p[1], p[2]);
        for (long seed : SEEDS) zoom(seed, any);
        Map<String, Long> seen = new LinkedHashMap<>();
        for (Holder<Biome> biome : used) seen.put(name(biome), 0L);
        for (String name : new String[]{"minecraft:overworld", "minecraft:large_biomes", "minecraft:amplified"}) {
            for (long seed : SEEDS) world(new World(lookup, preset, name, seed), seed, seen);
        }
        seen.forEach((name, count) -> Oracle.line("seen_" + name, count));
        temperatures(used);
    }
}
