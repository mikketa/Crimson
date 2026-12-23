// Prints the reference Nether and End biome maps of Minecraft's own classes, in the same order as parity/nether_end.blood.
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.*;

class NetherEndOracle {
    static void dimension(HolderLookup.Provider lookup, BiomeSource source, ThreadLocal<?> last, String name, Map<String, Long> seen) throws Exception {
        for (Holder<Biome> biome : source.possibleBiomes()) seen.put(BiomesOracle.name(biome), 0L);
        for (long seed : BiomesOracle.SEEDS) {
            LevelHeightAccessor heights = LevelHeightAccessor.create(0, 256);
            BiomesOracle.world(new BiomesOracle.World(lookup, source, last, name, heights, seed), seed, 600, 100, seen);
            BiomesOracle.world(new BiomesOracle.World(lookup, source, last, name, heights, seed), seed, 400000, 60000, seen);
            if (seed == 0) BiomesOracle.temperatures(source.possibleBiomes());
        }
    }

    static MultiNoiseBiomeSourceParameterList nether(HolderGetter<Biome> biomes) {
        return new MultiNoiseBiomeSourceParameterList(MultiNoiseBiomeSourceParameterList.Preset.NETHER, biomes);
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        HolderGetter<Biome> biomes = lookup.lookupOrThrow(Registries.BIOME);
        MultiNoiseBiomeSourceParameterList nether = nether(biomes);
        BiomesOracle.table(nether.parameters(), nether(biomes).parameters());
        Map<String, Long> seen = new LinkedHashMap<>();
        MultiNoiseBiomeSource source = MultiNoiseBiomeSource.createFromPreset(Holder.direct(nether));
        dimension(lookup, source, BiomesOracle.lastResult(nether.parameters()), "minecraft:nether", seen);
        dimension(lookup, TheEndBiomeSource.create(biomes), new ThreadLocal<>(), "minecraft:end", seen);
        seen.forEach((name, count) -> Oracle.line("seen_" + name, count));
    }
}
