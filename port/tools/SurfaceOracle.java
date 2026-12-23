// Reference for parity/surface.blood: runs the real MaterialSystem on real chunks with the same artificial biomes.
import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.tags.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;

class SurfaceOracle {
    static final String[] BIOMES = {
        "badlands", "bamboo_jungle", "basalt_deltas", "beach", "birch_forest", "cherry_grove", "cold_ocean", "crimson_forest",
        "dappled_forest", "dark_forest", "deep_cold_ocean", "deep_dark", "deep_frozen_ocean", "deep_lukewarm_ocean",
        "deep_ocean", "desert", "dripstone_caves", "eroded_badlands", "flower_forest", "forest", "frozen_ocean", "frozen_peaks",
        "frozen_river", "grove", "ice_spikes", "jagged_peaks", "jungle", "lukewarm_ocean", "lush_caves", "mangrove_swamp",
        "meadow", "mushroom_fields", "nether_wastes", "ocean", "old_growth_birch_forest", "old_growth_pine_taiga",
        "old_growth_spruce_taiga", "pale_garden", "plains", "river", "savanna", "savanna_plateau", "snowy_beach", "snowy_plains",
        "snowy_slopes", "snowy_taiga", "soul_sand_valley", "sparse_jungle", "stony_peaks", "stony_shore", "sulfur_caves",
        "sunflower_plains", "swamp", "taiga", "warm_ocean", "warped_forest", "windswept_forest", "windswept_gravelly_hills",
        "windswept_hills", "windswept_savanna", "wooded_badlands"
    };
    static final String CUSTOM = "{\"type\":\"sequence\",\"sequence\":[{\"type\":\"condition\",\"if_true\":{\"type\":\"not\",\"invert\":{\"type\":\"water\",\"offset\":-2,\"surface_depth_multiplier\":1,\"add_stone_depth\":true}},\"then_run\":{\"type\":\"block\",\"result_state\":\"clay\"}},{\"type\":\"condition\",\"if_true\":{\"type\":\"stone_depth\",\"offset\":1,\"add_surface_depth\":true,\"secondary_depth_range\":9,\"surface_type\":\"ceiling\"},\"then_run\":{\"type\":\"sequence\",\"sequence\":[{\"type\":\"condition\",\"if_true\":{\"type\":\"temperature\"},\"then_run\":{\"type\":\"block\",\"result_state\":\"snow_block\"}},{\"type\":\"condition\",\"if_true\":{\"type\":\"y_above\",\"anchor\":{\"relative_to_sea_level\":-9},\"surface_depth_multiplier\":-3,\"add_stone_depth\":true},\"then_run\":{\"type\":\"block\",\"result_state\":\"powder_snow\"}}]}},{\"type\":\"condition\",\"if_true\":{\"type\":\"temperature\"},\"then_run\":{\"type\":\"block\",\"result_state\":\"ice\"}},{\"type\":\"condition\",\"if_true\":{\"type\":\"vertical_gradient\",\"random_name\":\"crimson:test\",\"true_at_and_below\":{\"relative_to_sea_level\":-60},\"false_at_and_above\":{\"below_top\":190}},\"then_run\":{\"type\":\"block\",\"result_state\":\"lava\"}},{\"type\":\"condition\",\"if_true\":{\"type\":\"steep\"},\"then_run\":{\"type\":\"bandlands\"}}]}";

    static int biomeAt(int n, int x, int y, int z) {
        return n % 2 == 0 ? n / 2 % BIOMES.length : Math.floorMod((x >> 2) * 73428767 ^ (y >> 4) * 912931 ^ (z >> 2) * 42317861, BIOMES.length);
    }

    static void readTag(String name, Set<String> out) throws Exception {
        try (InputStreamReader in = new InputStreamReader(Block.class.getResourceAsStream("/data/minecraft/tags/block/" + name + ".json"))) {
            for (JsonElement e : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("values")) {
                String id = e.getAsString();
                if (id.startsWith("#")) readTag(id.substring(id.indexOf(':') + 1), out);
                else out.add(id);
            }
        }
    }

    static void bindHeightmapTag() throws Exception {
        Set<String> solid = new HashSet<>();
        readTag("blocks_motion_in_heightmap", solid);
        for (Block b : BuiltInRegistries.BLOCK) {
            boolean in = solid.contains(BuiltInRegistries.BLOCK.getKey(b).toString());
            Oracle.bindTag(b, in ? List.of(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP) : List.of());
        }
    }

    static long hash(BlockState s) {
        return s == null ? 0 : BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString().hashCode();
    }

    static void chunk(Oracle.Terrain t, MaterialRule rule, List<Holder<Biome>> biomes, int n, RandomSource r) throws Exception {
        ChunkPos pos = new ChunkPos(r.nextIntBetweenInclusive(-20000, 20000), r.nextIntBetweenInclusive(-20000, 20000));
        ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, LevelHeightAccessor.create(t.minY, t.height), t.factory, null);
        DensityVolume volume = new DensityVolume(16, t.height, 16, pos.getMinBlockX(), t.minY, pos.getMinBlockZ());
        BiomeManager manager = new BiomeManager((x, y, z) -> { throw new IllegalStateException(); }, 0) {
            @Override public Holder<Biome> getBiome(BlockPos p) { return biomes.get(biomeAt(n, p.getX(), p.getY(), p.getZ())); }
        };
        Set<Holder<Biome>> possible = n % 2 == 0 ? Set.of(biomes.get(biomeAt(n, 0, 0, 0))) : new HashSet<>(biomes);
        WorldGenerationContext context = new WorldGenerationContext(t.generator, chunk);
        try (NoiseChunk noise = new NoiseChunk(t.state, null, t.settings, t.fluids, Blender.empty(), volume)) {
            t.fill.invoke(t.generator, noise, chunk);
            t.state.surfaceSystem().buildSurface(t.state, manager, context, chunk, noise, rule, possible);
            boolean[] updates = new boolean[volume.size()];
            for (int s = 0; s < chunk.getPostProcessing().length; s++) {
                if (chunk.getPostProcessing()[s] == null) continue;
                for (short packed : chunk.getPostProcessing()[s]) {
                    BlockPos p = ProtoChunk.unpackOffsetCoordinates(packed, chunk.getSectionYFromSectionIndex(s), pos);
                    updates[volume.indexOfBlock(p.getX(), p.getY(), p.getZ())] = true;
                }
            }
            Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
            Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                long hash = 0;
                for (int y = t.minY + t.height - 1; y >= t.minY; y--) {
                    BlockPos p = pos.getBlockAt(x, y, z);
                    hash = hash * 31 + hash(chunk.getBlockState(p));
                    if (updates[volume.indexOfBlock(p.getX(), y, p.getZ())]) hash = hash * 31 + 1;
                }
                hash = hash * 31 + surface.getFirstAvailable(x, z);
                hash = hash * 31 + floor.getFirstAvailable(x, z);
                Oracle.line("surface", hash);
            }
            for (int i = 0; i < 64; i++) {
                int x = r.nextInt(16);
                int z = r.nextInt(16);
                int y = i % 4 == 0 ? r.nextIntBetweenInclusive(t.minY, t.minY + t.height - 1) : surface.getFirstAvailable(x, z) - r.nextInt(8);
                BlockPos p = pos.getBlockAt(x, y, z);
                Oracle.line("top_material", hash(t.state.surfaceSystem()
                    .topMaterial(rule, t.state, context, manager::getBiome, chunk, noise.cachingSamplers(), p, r.nextBoolean()).orElse(null)));
                Oracle.line("carved", hash(noise.aquifer().computeSubstance(p.getX(), y, p.getZ(), 0.0)));
                Oracle.line("carved_update", noise.aquifer().shouldScheduleFluidUpdate() ? 1 : 0);
            }
        }
    }

    static void dump(HolderLookup.Provider lookup, long seed) throws Exception {
        bindHeightmapTag();
        List<Holder<Biome>> biomes = new ArrayList<>();
        for (String name : BIOMES) {
            biomes.add(lookup.lookupOrThrow(Registries.BIOME).getOrThrow(ResourceKey.create(Registries.BIOME, Identifier.parse(name))));
        }
        RandomSource r = Oracle.source(false, seed);
        String[] settings = {"overworld", "amplified", "overworld", "caves", "floating_islands", "nether", "end"};
        int[] counts = {130, 30, 24, 14, 14, 30, 4};
        int n = 0;
        for (int k = 0; k < settings.length; k++) {
            Oracle.Terrain t = new Oracle.Terrain(lookup, settings[k], seed);
            MaterialRule rule = k == 2
                ? MaterialRule.CODEC.parse(lookup.createSerializationContext(JsonOps.INSTANCE), JsonParser.parseString(CUSTOM)).getOrThrow()
                : t.settings.materialRule().value();
            for (int i = 0; i < counts[k]; i++) chunk(t, rule, biomes, n++, r);
        }
    }
}
