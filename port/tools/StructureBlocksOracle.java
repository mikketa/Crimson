// Prints the blocks of structures placed by Minecraft's own classes, in the same order as parity/structure_blocks.blood.
// Each chunk has a made-up mix of the biomes of its world. A swamp hut is given to the server's own chunks, where its cat looks for it, as in the game.
// No structure reaches the pool feature mega_jungle_tree_checked.
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.*;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pools.*;

class StructureBlocksOracle {
    static final List<ResourceKey<LevelStem>> WORLDS = List.of(LevelStem.OVERWORLD, LevelStem.NETHER, LevelStem.END);
    static final List<ResourceKey<Level>> LEVELS = List.of(Level.OVERWORLD, Level.NETHER, Level.END);
    static net.minecraft.core.RegistryAccess registries;
    static final Map<Long, ProtoChunk> CHUNKS = new LinkedHashMap<>();

    static long mix(long hash, long value) { return hash * 31 + value; }

    static void turns() {
        long[] hashes = new long[6];
        int count = Block.BLOCK_STATE_REGISTRY.size();
        Rotation[] rotations = {Rotation.NONE, Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180, Rotation.COUNTERCLOCKWISE_90};
        for (int id = 0; id < count; id++) {
            BlockState s = Block.stateById(id);
            for (int i = 0; i < 4; i++) hashes[i] = mix(hashes[i], Block.getId(s.rotate(rotations[i])));
            hashes[4] = mix(hashes[4], Block.getId(s.mirror(Mirror.LEFT_RIGHT)));
            hashes[5] = mix(hashes[5], Block.getId(s.mirror(Mirror.FRONT_BACK)));
            if (id + 1 < count && Block.stateById(id + 1).getBlock() == s.getBlock()) continue;
            for (int i = 0; i < 6; i++) {
                Oracle.line("turned", hashes[i]);
                hashes[i] = 0;
            }
        }
    }

    static class Held extends GenerationChunkHolder {
        Held(ChunkPos pos) { super(pos); }

        @Override protected void addSaveDependency(CompletableFuture<?> sync) {}
        @Override public int getTicketLevel() { return 0; }
        @Override public int getQueueLevel() { return 0; }
        @Override public ChunkAccess getChunkIfPresentUnchecked(ChunkStatus status) { return CHUNKS.get(pos.pack()); }
    }

    static int noise(int x, int y, int z) {
        int h = x * 73428767 ^ y * 912931 ^ z * 42317861;
        return (h ^ h >>> 15) * (int) 2654435761L >>> 16;
    }

    static void build(ServerLevel level, int x, int z, int middle, boolean dry) {
        ProtoChunk c = new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, level, PalettedContainerFactory.create(level.registryAccess()), null);
        BlockState air = Blocks.AIR.defaultBlockState(), water = Blocks.WATER.defaultBlockState(), lava = Blocks.LAVA.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState[] kinds = {air, water, lava, Blocks.GRAVEL.defaultBlockState(), Blocks.DIRT.defaultBlockState(), Blocks.DEEPSLATE.defaultBlockState(), stone, stone};
        boolean drained = dry && noise(x, 78, z) % 4 != 0;
        int pool = drained ? 2 : noise(x, 77, z) % 4;
        for (int bz = 0; bz < 16; bz++) for (int bx = 0; bx < 16; bx++) {
            int wx = x * 16 + bx >> 2, wz = z * 16 + bz >> 2;
            int top = middle - 2 + noise(wx, 1000, wz) % 5;
            for (int y = Math.max(level.getMinY(), middle - 20); y <= middle + 3; y++) {
                BlockState state = kinds[noise(wx, y >> 2, wz) % 8];
                if (drained && !state.getFluidState().isEmpty()) state = air;
                if (y == top) state = Blocks.GRASS_BLOCK.defaultBlockState();
                if (y > top) state = pool == 0 ? water : pool == 1 && y <= middle ? lava : air;
                c.getSection(c.getSectionIndex(y)).setBlockState(bx, y & 15, bz, state, false);
            }
        }
        List<Holder<net.minecraft.world.level.biome.Biome>> biomes = new ArrayList<>(level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes());
        biomes.sort(Comparator.comparing(Holder::getRegisteredName));
        c.fillBiomesFromNoise((qx, qy, qz) -> biomes.get(noise(qx, qy, qz) % biomes.size()));
        Heightmap.primeHeightmaps(c, EnumSet.allOf(Heightmap.Types.class));
        c.setPersistedStatus(ChunkStatus.TERRAIN);
        CHUNKS.put(c.getPos().pack(), c);
    }

    static void print(ProtoChunk c) {
        long hash = 0;
        LevelChunkSection[] sections = c.getSections();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (LevelChunkSection section : sections) {
            for (int y = 0; y < 16; y++) hash = mix(hash, Block.getId(section.getBlockState(x, y, z)));
        }
        Oracle.line("structure_blocks", hash);
        hash = 0;
        for (Heightmap.Types type : WorldOracle.FINAL) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) hash = mix(hash, c.getHeight(type, x, z) + 1);
        Oracle.line("structure_heights", hash);
        FeaturesOracle.later(c);
        kept(c);
    }

    static void kept(ProtoChunk c) {
        List<BlockPos> places = new ArrayList<>(c.getBlockEntitiesPos());
        places.sort(Comparator.comparingInt(p -> (p.getX() & 15) | (p.getZ() & 15) << 4 | (p.getY() & 0xFFFF) << 8));
        long hash = places.size();
        for (BlockPos p : places) hash = mix(hash, WorldOracle.hash(c.getBlockEntityNbtForSaving(p, registries)));
        Oracle.line("structure_block_entities", hash);
        Oracle.line("structure_entities", StructureMobsOracle.hash(c, true));
    }

    static void templates(ServerLevel level, net.minecraft.server.packs.resources.ResourceManager resources) throws Exception {
        Map<String, net.minecraft.server.packs.resources.Resource> files = new TreeMap<>();
        resources.listResources("structure", id -> id.getPath().endsWith(".nbt")).forEach((id, file) -> files.put(id.getPath().substring(10), file));
        for (var e : files.entrySet()) {
            CompoundTag root;
            try (var in = e.getValue().open()) {
                root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            }
            ListTag palette = root.getList("palette").orElseGet(() -> (ListTag) root.getListOrEmpty("palettes").get(0));
            long hash = 0;
            for (Tag t : root.getListOrEmpty("blocks")) {
                CompoundTag block = (CompoundTag) t;
                if (block.getCompound("nbt").isEmpty()) continue;
                BlockState state = BlockState.CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), palette.get(block.getIntOr("state", 0))).getOrThrow();
                if (state.is(Blocks.JIGSAW) || state.is(Blocks.STRUCTURE_BLOCK) || !(state.getBlock() instanceof EntityBlock kind)) continue;
                ListTag at = block.getListOrEmpty("pos");
                BlockPos p = new BlockPos(at.getIntOr(0, 0), at.getIntOr(1, 0), at.getIntOr(2, 0));
                var entity = kind.newBlockEntity(p, state);
                CompoundTag data = block.getCompound("nbt").get().copy();
                if (entity instanceof net.minecraft.world.RandomizableContainer) data.putLong("LootTableSeed", p.getX() * 7L + p.getZ());
                entity.loadWithComponents(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, registries, data));
                hash += WorldOracle.hash(entity.saveWithFullMetadata(registries));
            }
            Oracle.line("template_data", mix(hash, e.getKey().hashCode()));
        }
        StructureMobsOracle.dump(level, files);
    }

    static WorldGenRegion region(ServerLevel level, int x, int z) {
        ChunkStep step = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES);
        return new WorldGenRegion(level, StaticCache2D.create(x, z, 2, (cx, cz) -> new Held(new ChunkPos(cx, cz))), step, CHUNKS.get(ChunkPos.pack(x, z)));
    }

    static void saved(CompoundTag start) {
        for (String key : List.of("id", "ChunkX", "ChunkZ", "references")) Oracle.line("saved_start", WorldOracle.hash(start.get(key)));
        for (Tag piece : (ListTag) start.get("Children")) Oracle.line("saved_piece", WorldOracle.hash(piece));
    }

    static void share(ServerLevel level, StructureStart s, BoundingBox box) {
        ChunkPos home = s.getChunkPos();
        level.getChunk(home.x(), home.z(), ChunkStatus.STRUCTURE_STARTS).setStartForStructure(s.getStructure(), s);
        for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) {
            level.getChunk(x, z, ChunkStatus.STRUCTURE_REFERENCES).addReferenceForStructure(s.getStructure(), home.pack());
        }
    }

    static void start(ServerLevel level, StructuresOracle.World world, StructureStart s, int most, boolean dry) {
        var structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        BoundingBox box = s.getPieces().getFirst().getBoundingBox();
        for (StructurePiece p : s.getPieces()) box = BoundingBox.encapsulating(box, p.getBoundingBox());
        Oracle.line("placed_start", structures.getKey(s.getStructure()).toString().hashCode());
        if (structures.wrapAsHolder(s.getStructure()).is(net.minecraft.tags.StructureTags.CATS_SPAWN_AS_BLACK)) share(level, s, box);
        CHUNKS.clear();
        for (int x = (box.minX() >> 4) - 2; x <= (box.maxX() >> 4) + 2; x++) for (int z = (box.minZ() >> 4) - 2; z <= (box.maxZ() >> 4) + 2; z++) {
            build(level, x, z, box.minY() + (box.maxY() - box.minY()) * (dry ? 3 : 1) / 4, dry);
        }
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0));
        int done = 0;
        for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) {
            if (done++ >= most) continue;
            ChunkPos pos = new ChunkPos(x, z);
            WorldGenRegion region = region(level, x, z);
            random.setFeatureSeed(x * 341873128712L + z * 132897987541L, 3, 4);
            BoundingBox area = new BoundingBox(x * 16, level.getMinY() + 1, z * 16, x * 16 + 15, level.getMaxY(), z * 16 + 15);
            s.placeInChunk(region, world, world.generator, random, area, pos);
            Oracle.line("structure_random", random.nextLong());
            Oracle.line("structure_region_random", region.getRandom().nextLong());
        }
        for (ProtoChunk c : CHUNKS.values()) print(c);
    }

    static void features(net.minecraft.server.MinecraftServer server) throws ReflectiveOperationException {
        java.lang.reflect.Field field = FeaturePoolElement.class.getDeclaredField("feature");
        field.setAccessible(true);
        Set<String> names = new TreeSet<>();
        for (StructureTemplatePool pool : server.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL)) {
            for (var e : pool.getTemplates()) {
                if (!(e.getFirst() instanceof FeaturePoolElement element)) continue;
                var name = ((Holder<PlacedFeature>) field.get(element)).unwrapKey();
                if (name.isEmpty() || name.get().identifier().getPath().equals("mega_jungle_tree_checked")) continue;
                names.add(name.get().identifier().toString());
            }
        }
        for (String name : names) Oracle.line("pool_feature", mix(name.hashCode(), 1));
    }

    static void starts(WorldOracle.Server server, List<String> spots) {
        try {
            registries = server.registryAccess();
            templates(server.getLevel(Level.OVERWORLD), server.getResourceManager());
            features(server);
            StructuresOracle.Game game = new StructuresOracle.Game(server.registryAccess(), server.getResourceManager());
            for (int w = 0; w < 3; w++) {
                StructuresOracle.World world = new StructuresOracle.World(game, server.getStructureTemplateManager(), Oracle.DENSITY_SEEDS[0], WORLDS.get(w));
                for (String spot : spots) {
                    String[] words = spot.trim().split(" ");
                    if (words.length < 4 || !words[0].equals(Integer.toString(w))) continue;
                    for (var set : world.sets) {
                        if (!world.possible(set)) continue;
                        StructureStart s = world.start(set, Integer.parseInt(words[1]), Integer.parseInt(words[2]));
                        if (s == null) continue;
                        start(server.getLevel(LEVELS.get(w)), world, s, Integer.parseInt(words[3]), words.length > 4);
                        saved(s.createTag(StructurePieceSerializationContext.fromLevel(server.getLevel(LEVELS.get(w))), s.getChunkPos()));
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump(Path file) throws Exception {
        turns();
        List<String> spots = Files.readAllLines(file);
        FeaturesOracle.serve(Oracle.DENSITY_SEEDS[0], server -> starts(server, spots));
    }
}
