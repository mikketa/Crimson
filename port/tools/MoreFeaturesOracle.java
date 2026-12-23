// The game's side of parity/more_features.blood. The features of a "run" work on a region of bare terrain, made like the one of the
// "features" step. A "real" chunk goes through that step, where features that aren't ported do nothing.
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.util.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.feature.EndSpikeFeature;
import net.minecraft.world.level.levelgen.placement.*;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

class MoreFeaturesOracle {
    static final Map<String, ResourceKey<Level>> DIMENSIONS = Map.of("overworld", Level.OVERWORLD, "nether", Level.NETHER, "end", Level.END);

    static void states() throws Exception {
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            BlockEntity entity = state.hasBlockEntity() ? ((EntityBlock) block).newBlockEntity(BlockPos.ZERO, state) : null;
            Oracle.line("block_entity_kind", entity == null ? 0 : BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()).toString().hashCode());
        }
        long hash = 0;
        for (int id = 0; id < Block.BLOCK_STATE_REGISTRY.size(); id++) {
            for (Direction d : Direction.values()) {
                hash = FeaturesOracle.mix(hash, MultifaceBlock.canAttachTo(EmptyBlockGetter.INSTANCE, d.getOpposite(), BlockPos.ZERO, Block.stateById(id)) ? 1 : 0);
            }
            hash = FeaturesOracle.mix(hash, Block.stateById(id).getBlock() instanceof DoublePlantBlock ? 1 : 0);
            if (id % 32 == 31) Oracle.line("attaches", hash);
        }
        Class<?> type = Class.forName(EndSpikeFeature.class.getName() + "$SpikeCacheLoader");
        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        Method load = type.getDeclaredMethod("load", Long.class);
        load.setAccessible(true);
        Object loader = constructor.newInstance();
        Method decay = SculkBlock.class.getDeclaredMethod("getDecayPenalty", SculkSpreader.class, BlockPos.class, BlockPos.class, int.class);
        decay.setAccessible(true);
        RandomSource random = new LegacyRandomSource(26);
        for (int i = 0; i < 64; i++) {
            hash = 0;
            for (Object found : (List<?>) load.invoke(loader, new LegacyRandomSource(random.nextLong()).nextLong() & 65535L)) {
                EndSpikeFeature.EndSpike s = (EndSpikeFeature.EndSpike) found;
                for (long v : new long[]{s.getCenterX(), s.getCenterZ(), s.getRadius(), s.getHeight(), s.isGuarded() ? 1 : 0}) hash = FeaturesOracle.mix(hash, v);
            }
            Oracle.line("towers", hash);
            hash = 0;
            for (int amount = 1; amount <= 500; amount++) {
                int x = random.nextInt(31) - 15;
                int z = random.nextInt(31) - 15;
                BlockPos p = new BlockPos(x, random.nextInt(31) - 15, z);
                hash = FeaturesOracle.mix(hash, (int) decay.invoke(null, SculkSpreader.createWorldGenSpreader(), p, BlockPos.ZERO, amount));
            }
            Oracle.line("sculk_decay", hash);
        }
    }

    static void chests(ServerLevel real) {
        WorldGenLevel level = SurvivalOracle.level(real);
        SurvivalOracle.BLOCKS.clear();
        RandomSource random = new XoroshiroRandomSource(7);
        long hash = 0;
        for (int i = 0; i < 4000; i++) {
            SurvivalOracle.scene(random, i % 50 == 0 ? Blocks.CHEST : Blocks.STONE);
            BlockState chest = StructurePiece.reorient(level, SurvivalOracle.CENTER, Blocks.CHEST.defaultBlockState());
            hash = FeaturesOracle.mix(hash, Block.getId(chest));
            if (i % 100 == 99) Oracle.line("chest_facing", hash);
        }
    }

    static void orders() {
        RandomSource random = new XoroshiroRandomSource(263);
        for (int i = 0; i < 600; i++) {
            BlockPos origin = new BlockPos(random.nextIntBetweenInclusive(-30000, 30000), i % 90 - 45, random.nextIntBetweenInclusive(-30000, 30000));
            int radius = 2 + i % 9;
            Set<BlockPos> added = new HashSet<>();
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (random.nextInt(8) == 0) continue;
                int up = random.nextInt(1 + i % 7);
                added.add(i % 3 == 0 ? origin.offset(dz, up, dx - dz) : origin.offset(dx, up, dz));
            }
            long hash = 0;
            for (BlockPos p : added) hash = FeaturesOracle.mix(hash, p);
            Oracle.line("hash_order", hash);
        }
    }

    static void area(ServerLevel level, int x, int z) throws Exception {
        Method pack = net.minecraft.world.level.chunk.storage.SerializableChunkData.class.getDeclaredMethod(
            "packStructureData", StructurePieceSerializationContext.class, ChunkPos.class, Map.class, Map.class);
        pack.setAccessible(true);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            ChunkAccess c = level.getChunkSource().getChunk(x + dx, z + dz, ChunkStatus.TERRAIN, true);
            int start = Oracle.OUT.length();
            FeaturesOracle.print(c);
            String lines = Oracle.OUT.substring(start);
            Oracle.OUT.setLength(start);
            Oracle.line("area_blocks", lines.hashCode());
            List<BlockPos> places = new ArrayList<>(c.getBlockEntitiesPos());
            places.sort(Comparator.comparingInt(p -> (p.getX() & 15) | (p.getZ() & 15) << 4 | (p.getY() & 0xFFFF) << 8));
            long hash = places.size();
            for (BlockPos p : places) hash = FeaturesOracle.mix(hash, WorldOracle.hash(c.getBlockEntityNbtForSaving(p, level.registryAccess())));
            Oracle.line("area_block_entities", hash);
            List<CompoundTag> entities = ((ProtoChunk) c).getEntities();
            hash = entities.size();
            for (CompoundTag entity : entities) {
                CompoundTag known = entity.copy();
                known.remove("UUID");
                hash = FeaturesOracle.mix(hash, WorldOracle.hash(known));
            }
            Oracle.line("area_entities", hash);
            Oracle.line("area_structures", WorldOracle.hash((CompoundTag) pack.invoke(
                null, StructurePieceSerializationContext.fromLevel(level), c.getPos(), c.getAllStarts(), c.getAllReferences())));
        }
    }

    static WorldGenRegion region(ServerLevel level, int x, int z) throws Exception {
        Method holder = ChunkMap.class.getDeclaredMethod("getVisibleChunkIfPresent", long.class);
        holder.setAccessible(true);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            ChunkAccess c = level.getChunkSource().getChunk(x + dx, z + dz, ChunkStatus.TERRAIN, true);
            Heightmap.primeHeightmaps(c, EnumSet.copyOf(List.of(WorldOracle.FINAL)));
        }
        StaticCache2D<GenerationChunkHolder> chunks = StaticCache2D.create(x, z, 1, (cx, cz) -> {
            try {
                return (GenerationChunkHolder) holder.invoke(level.getChunkSource().chunkMap, ChunkPos.pack(cx, cz));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        return new WorldGenRegion(level, chunks, ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES), level.getChunk(x, z, ChunkStatus.TERRAIN));
    }

    static void place(ServerLevel level, Map<String, PlacedFeature> features, String[] request, int x, int z) throws Exception {
        WorldGenRegion region = region(level, x, z);
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        BlockPos origin = new BlockPos(x * 16, generator.getMinY(), z * 16);
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0));
        for (int i = 6; i < request.length; i++) {
            long hash = 0;
            int placed = 0;
            for (int time = 0; time < Integer.parseInt(request[5]); time++) {
                random.setFeatureSeed(level.getSeed() + origin.getX() * 31L + origin.getZ(), time, i);
                if (new FeaturePlacer(region, generator).place(features.get(request[i]), random, origin)) placed++;
                hash = FeaturesOracle.mix(hash, random.nextLong());
            }
            Oracle.line("placed_" + request[i], placed);
            Oracle.line("random_" + request[i], hash);
        }
    }

    static void run(WorldOracle.Server server, List<String> lines, long seed) {
        try {
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            Map<String, PlacedFeature> features = new HashMap<>();
            for (String line : lines) {
                int brace = line.indexOf(" {");
                if (brace > 0) features.put(line.substring(0, brace), PlacedFeature.DIRECT_CODEC.parse(ops, JsonParser.parseString(line.substring(brace))).getOrThrow());
            }
            FeaturesOracle.tracing = false;
            FeaturesOracle.custom = false;
            if (seed == Oracle.DENSITY_SEEDS[0]) {
                states();
                orders();
                chests(server.overworld());
            }
            for (String dimension : new String[]{"overworld", "nether", "end"}) {
                ServerLevel level = server.getLevel(DIMENSIONS.get(dimension));
                FeaturesOracle.watch(server.registryAccess(), level.getChunkSource().getGenerator());
                for (String line : lines) {
                    String[] request = line.split(" ");
                    if (request.length < 5 || !request[1].equals(dimension) || !request[2].equals(Long.toString(seed))) continue;
                    int x = Integer.parseInt(request[3]);
                    int z = Integer.parseInt(request[4]);
                    if (request[0].equals("run")) place(level, features, request, x, z);
                    else level.getChunkSource().getChunk(x, z, ChunkStatus.FEATURES, true);
                    area(level, x, z);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump(Path file) throws Exception {
        org.apache.logging.log4j.core.config.Configurator.setAllLevels("", org.apache.logging.log4j.Level.OFF);
        List<String> lines = Files.readAllLines(file);
        try {
            for (long seed : Oracle.DENSITY_SEEDS) FeaturesOracle.serve(seed, server -> run(server, lines, seed));
        } catch (Throwable e) {
            e.printStackTrace(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true));
            Runtime.getRuntime().halt(1);
        }
    }
}
