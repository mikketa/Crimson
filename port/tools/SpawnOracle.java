// Prints the animals that Minecraft's own classes give to new chunks, in the same order as parity/spawn.blood, which describes the ground they stand on.
// The region of the chunk goes on from one round to the next, only its light is made up, and groups are six times as likely. StructureMobsOracle says which values are left out.
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.attribute.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.pathfinder.PathComputationType;

class SpawnOracle {
    static final int X = 5, Z = -9, ROUNDS = 1000;
    static final String[] TOPS = {
        "grass_block", "grass_block", "grass_block", "grass_block", "grass_block", "grass_block", "grass_block", "grass_block", "sand", "sand", "red_sand",
        "coarse_dirt", "podzol", "mycelium", "mycelium", "stone", "ice", "ice", "snow_block", "packed_ice", "gravel", "mud", "oak_slab", "powder_snow", "glass",
        "magma_block", "soul_sand", "oak_leaves", "jungle_log", "terracotta", "water", "water", "lava", "oak_fence", "cobblestone_wall", "farmland",
        "oak_stairs", "mangrove_roots", "chest", "repeater"};
    static final String[] PLANTS = {
        "air", "air", "air", "air", "air", "air", "air", "air", "air", "air", "air", "air", "short_grass", "short_grass", "snow", "sweet_berry_bush", "cactus", "rail",
        "stone_pressure_plate", "white_carpet", "oak_leaves", "oak_fence", "water", "redstone_torch"};
    static final String[] BOTTOMS = {"lava", "lava", "lava", "lava", "netherrack", "soul_sand", "magma_block", "netherrack"};

    static class Region extends WorldGenRegion {
        final EnvironmentAttributeSystem attributes;

        Region(ServerLevel level, StaticCache2D<GenerationChunkHolder> chunks, ChunkStep step, ChunkAccess center) {
            super(level, chunks, step, center);
            attributes = EnvironmentAttributeSystem.builder().addStaticLayers(this)
                .addPositionalLayer(EnvironmentAttributes.CREATURE_WORLD_GEN_SPAWN_PROBABILITY, (chance, at, weights) -> chance * 6.0F).build();
        }

        @Override public EnvironmentAttributeReader environmentAttributes() { return attributes; }
        @Override public int getRawBrightness(BlockPos p, int darker) { return noise(p.getX() >> 1, p.getY() >> 2, p.getZ() >> 1) % 11 + 5; }
    }

    static int noise(int x, int y, int z) { return StructureBlocksOracle.noise(x, y, z); }

    static BlockState state(String name) { return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)).defaultBlockState(); }

    static void put(ProtoChunk c, int x, int y, int z, BlockState state) { c.getSection(c.getSectionIndex(y)).setBlockState(x, y & 15, z, state, false); }

    static void build(ServerLevel level, int x, int z, Holder<Biome> biome, boolean roofed, boolean dry) {
        ProtoChunk c = new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, level, PalettedContainerFactory.create(level.registryAccess()), null);
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int bz = 0; bz < 16; bz++) for (int bx = 0; bx < 16; bx++) {
            int wx = x * 16 + bx, wz = z * 16 + bz;
            int top = 58 + noise(wx >> 2, 1, wz >> 2) % 10 + noise(wx, 2, wz) % 9 / 8;
            if (roofed) {
                top = 30 + noise(wx >> 2, 1, wz >> 2) % 2;
                for (int y = 90 - noise(wx >> 2, 5, wz >> 2) % 9; y <= 100; y++) put(c, bx, y, bz, stone);
            }
            for (int y = top - 3; y < top; y++) put(c, bx, y, bz, stone);
            String ground = roofed ? BOTTOMS[noise(wx >> 1, 3, wz >> 1) % 8] : TOPS[noise(wx >> 1, 3, wz >> 1) % 40];
            if (dry && noise(wx >> 1, 6, wz >> 1) % 4 != 0) ground = "sand";
            put(c, bx, top, bz, state(ground));
            if (roofed && ground.equals("lava")) put(c, bx, top - 1, bz, state("lava"));
            put(c, bx, top + 1, bz, state(PLANTS[noise(wx, 4, wz) % 24]));
        }
        c.fillBiomesFromNoise((qx, qy, qz) -> biome);
        Heightmap.primeHeightmaps(c, EnumSet.allOf(Heightmap.Types.class));
        c.setPersistedStatus(ChunkStatus.LIGHT);
        StructureBlocksOracle.CHUNKS.put(c.getPos().pack(), c);
    }

    static int bit(boolean set, int bit) { return set ? 1 << bit : 0; }

    static void facts() {
        BlockGetter empty = EmptyBlockGetter.INSTANCE;
        BlockPos p = BlockPos.ZERO;
        for (Block block : BuiltInRegistries.BLOCK) {
            long hash = BuiltInRegistries.BLOCK.getKey(block).toString().hashCode();
            for (BlockState s : block.getStateDefinition().getPossibleStates()) {
                int f = bit(s.isValidSpawn(empty, p, EntityTypes.PIG), 0) | bit(s.isValidSpawn(empty, p, EntityTypes.PARROT), 1);
                f |= bit(s.isValidSpawn(empty, p, EntityTypes.POLAR_BEAR), 2) | bit(s.isPathfindable(PathComputationType.LAND), 3);
                f |= bit(NaturalSpawner.isValidEmptySpawnBlock(empty, p, s, s.getFluidState(), EntityTypes.PIG), 4);
                f |= bit(NaturalSpawner.isValidEmptySpawnBlock(empty, p, s, s.getFluidState(), EntityTypes.FOX), 5);
                f |= bit(NaturalSpawner.isValidEmptySpawnBlock(empty, p, s, s.getFluidState(), EntityTypes.POLAR_BEAR), 6);
                hash = StructureBlocksOracle.mix(hash, f);
            }
            Oracle.line("spawn_facts", hash);
        }
    }

    static void empty(HolderLookup.Provider lookup) {
        Set<String> skipped = Set.of("spawner", "structure_block", "jigsaw", "vault", "crafter", "test_block", "test_instance_block", "moving_piston");
        for (Block block : BuiltInRegistries.BLOCK) {
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            if (!(block instanceof EntityBlock e) || skipped.contains(name) || name.endsWith("_sign") || name.endsWith("_shelf") || name.endsWith("command_block")) continue;
            Oracle.line("empty_block_entity", WorldOracle.hash(e.newBlockEntity(new BlockPos(1, 2, 3), block.defaultBlockState()).saveWithFullMetadata(lookup)));
        }
    }

    static void worlds(WorldOracle.Server server) {
        facts();
        empty(server.registryAccess());
        for (int w = 0; w < 3; w++) {
            ServerLevel level = server.getLevel(StructureBlocksOracle.LEVELS.get(w));
            List<Holder<Biome>> biomes = new ArrayList<>(level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes());
            biomes.sort(Comparator.comparing(Holder::getRegisteredName));
            ChunkStep step = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.SPAWN);
            for (int n = 0; n < biomes.size(); n++) {
                StructureBlocksOracle.CHUNKS.clear();
                boolean dry = Set.of("minecraft:desert", "minecraft:beach").contains(biomes.get(n).getRegisteredName());
                for (int x = X - 1; x <= X + 1; x++) for (int z = Z - 1; z <= Z + 1; z++) build(level, x, z, biomes.get(n), w == 1, dry);
                ProtoChunk center = StructureBlocksOracle.CHUNKS.get(ChunkPos.pack(X, Z));
                Region region = new Region(level, StaticCache2D.create(X, Z, 1, (x, z) -> new StructureBlocksOracle.Held(new ChunkPos(x, z))), step, center);
                WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
                long hash = 0;
                for (int round = 0; round < ROUNDS; round++) {
                    random.setDecorationSeed(n * 7919L + round, X * 16, Z * 16);
                    NaturalSpawner.spawnMobsForChunkGeneration(region, center.getPos().getWorldPosition().atY(region.getMaxY()), center.getPos(), random);
                    hash = StructureBlocksOracle.mix(StructureBlocksOracle.mix(hash, random.nextInt()), StructureMobsOracle.hash(center, true));
                    center.getEntities().clear();
                }
                Oracle.line("spawned", StructureBlocksOracle.mix(biomes.get(n).getRegisteredName().hashCode(), hash));
                Oracle.line("spawned_random", region.getRandom().nextLong());
            }
        }
    }

    static void dump() throws Exception {
        org.apache.logging.log4j.core.config.Configurator.setAllLevels("", org.apache.logging.log4j.Level.ERROR);
        try {
            FeaturesOracle.serve(Oracle.DENSITY_SEEDS[0], server -> {
                worlds(server);
                EdgesOracle.dump(server);
            });
        } catch (Throwable e) {
            e.printStackTrace(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true));
            Runtime.getRuntime().halt(1);
        }
    }
}
