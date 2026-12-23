// Prints the reference structure results of Minecraft's own classes, in the same order as parity/structures.blood.
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import net.minecraft.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.*;
import net.minecraft.server.packs.repository.*;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.*;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.densityfunction.*;
import net.minecraft.world.level.levelgen.presets.*;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.placement.*;
import net.minecraft.world.level.levelgen.structure.pools.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;

class StructuresOracle {
    static final int GRID = 130;
    static final int REGION = 70;
    static final int[] RINGS = {128, 12, 12};
    static final int HEIGHTS = 150;
    static final int[] FAR = {0, 3000, -20011};
    static final int[][] SPOTS = {
    {94, -187}, {120, -240}, {-389, 248}, {160, -59}, {128, 74}, {-182, -274}, {-9, -263}, {-4, -251},
    {-400, -315}, {-400, -52}, {-194, -218}, {-51, -393}, {226, -215}, {-400, 138}, {-188, 160}, {-34, -78},
    {197, 179}, {-400, 214}, {-399, -377}, {-224, 287}, {11, 138}, {211, 361}, {-399, -65}, {-187, 210},
    {8, -111}, {215, -200}, {-394, 14}, {-213, 196}, {241, -336}, {306, 149}, {-181, 98}, {-80, 60},
    {128, 284}, {-382, -284}, {8, 69}, {76, -336}, {83, 72}, {-380, -113}, {-199, -277}, {-44, -87},
    {202, 244}, {-378, -277}, {-260, -303}, {-30, -147}, {0, 48}, {-354, 393}, {-181, -335}, {157, -240},
    {250, -79}, {-350, -320}, {-308, -275}, {-105, 50}, {-68, -159}, {-336, -171}, {-150, -172}, {-122, -181},
    {-105, 49}, {-314, -380}, {22, -75}, {60, -80}, {86, -178}, {6, -244}, {25, -271}, {36, -104},
    {0, -188}, {77, -213}, {81, -254}
    };
    static final int[][] NETHER = {{0, 40}, {-20011, 40}, {5000, 40}};
    static final int[][] END = {{100, 60}, {-3000, 60}, {20000, 60}};

    record Game(RegistryAccess registries, ResourceManager resources) {}

    static Game load() throws Exception {
        WorldLoader.InitConfig config = new WorldLoader.InitConfig(
            new WorldLoader.PackConfig(ServerPacksSource.createVanillaTrustedRepository(), WorldDataConfiguration.DEFAULT, false, false),
            Commands.CommandSelection.INTEGRATED, LevelBasedPermissionSet.GAMEMASTER);
        return Util.<Game>blockUntilDone(executor -> WorldLoader.load(config, context -> new WorldLoader.DataLoadOutput<>(
                0, WorldPresets.createNormalWorldDimensions(context.datapackWorldRegistries()).bake(context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM)).dimensionsRegistryAccess()),
            (resources, managers, registries, cookie) -> new Game(registries.compositeAccess(), resources), Util.backgroundExecutor(), executor)).get();
    }

    static long mixed(long... values) {
        long hash = 0;
        for (long v : values) hash = hash * 31 + v;
        return hash;
    }

    static long box(BoundingBox b) { return mixed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()); }

    static String name(StructurePoolElement e) {
        return switch (e) {
            case SinglePoolElement s -> s.getTemplateLocation().toString();
            case ListPoolElement l -> name(l.getElements().getFirst());
            case FeaturePoolElement f -> "feature";
            default -> throw new IllegalStateException(e.toString());
        };
    }

    static class World extends StructureManager {
        final Game game;
        final StructureTemplateManager templates;
        final NoiseBasedChunkGenerator generator;
        final RandomState random;
        final ChunkGeneratorStructureState state;
        final PalettedContainerFactory factory;
        final List<Holder.Reference<StructureSet>> sets;
        final Map<ChunkPos, ProtoChunk> chunks = new HashMap<>();

        final LevelHeightAccessor level;

        World(Game game, StructureTemplateManager templates, long seed, ResourceKey<LevelStem> dimension) {
            super(null, new WorldOptions(seed, true, false), null);
            this.game = game;
            this.templates = templates;
            generator = (NoiseBasedChunkGenerator) WorldPresets.createNormalWorldDimensions(game.registries).get(dimension).orElseThrow().generator();
            level = dimension == LevelStem.OVERWORLD ? LevelHeightAccessor.create(-64, 384) : LevelHeightAccessor.create(0, 256);
            HolderLookup<StructureSet> lookup = game.registries.lookupOrThrow(Registries.STRUCTURE_SET);
            random = RandomState.create(game.registries.lookupOrThrow(Registries.NOISE), seed, generator.generatorSettings().value());
            state = generator.createState(lookup, random, seed);
            state.ensureStructuresGenerated();
            factory = PalettedContainerFactory.create(game.registries);
            sets = lookup.listElements().sorted(Comparator.comparing(s -> s.key().identifier().getPath())).toList();
        }

        static boolean adapts(StructureSet set) {
            return set.structures().stream().anyMatch(e -> e.structure().value().terrainAdaptation() != TerrainAdjustment.NONE);
        }

        boolean possible(Holder.Reference<StructureSet> set) {
            return state.possibleStructureSets().stream().anyMatch(s -> s.value() == set.value());
        }

        ProtoChunk chunk(int x, int z) {
            return chunks.computeIfAbsent(new ChunkPos(x, z), pos -> {
                ProtoChunk c = new ProtoChunk(pos, UpgradeData.EMPTY, level, factory, null);
                for (Holder.Reference<StructureSet> set : sets) {
                    if (possible(set) && set.value().placement().isStructureChunk(state, x, z)) {
                        generator.createStructures(game.registries, state, this, c, templates, Level.OVERWORLD);
                        break;
                    }
                }
                return c;
            });
        }

        StructureStart start(Holder.Reference<StructureSet> set, int x, int z) {
            for (StructureSet.StructureSelectionEntry e : set.value().structures()) {
                StructureStart s = chunk(x, z).getStartForStructure(e.structure().value());
                if (s != null && s.isValid()) return s;
            }
            return null;
        }

        @Override public List<StructureStart> startsForStructure(int x, int z, java.util.function.Predicate<Structure> matcher) {
            Map<Structure, LongOpenHashSet> references = new HashMap<>();
            BoundingBox area = new BoundingBox(x * 16, -100000, z * 16, x * 16 + 15, 100000, z * 16 + 15);
            for (int fromX = x - 8; fromX <= x + 8; fromX++) for (int fromZ = z - 8; fromZ <= z + 8; fromZ++) {
                for (StructureStart s : chunk(fromX, fromZ).getAllStarts().values()) {
                    if (s.isValid() && s.getBoundingBox().intersects(area)) {
                        references.computeIfAbsent(s.getStructure(), k -> new LongOpenHashSet()).add(ChunkPos.pack(fromX, fromZ));
                    }
                }
            }
            List<StructureStart> out = new ArrayList<>();
            for (Holder.Reference<StructureSet> set : sets) for (StructureSet.StructureSelectionEntry e : set.value().structures()) {
                Structure structure = e.structure().value();
                if (!matcher.test(structure) || !references.containsKey(structure)) continue;
                for (long key : references.get(structure)) out.add(chunk(ChunkPos.getX(key), ChunkPos.getZ(key)).getStartForStructure(structure));
            }
            return out;
        }

        void grid(int center) {
            for (Holder.Reference<StructureSet> set : sets) {
                StructurePlacement placement = set.value().placement();
                if (placement instanceof ConcentricRingsStructurePlacement) continue;
                for (int x = center - GRID; x <= center + GRID; x++) {
                    long hash = 0;
                    for (int z = center - GRID; z <= center + GRID; z++) if (placement.isStructureChunk(state, x, z)) hash = hash * 31 + z;
                    Oracle.line("structure_grid", hash);
                }
            }
        }

        void rings(int count) {
            for (Holder.Reference<StructureSet> set : sets) {
                if (!(set.value().placement() instanceof ConcentricRingsStructurePlacement placement)) continue;
                List<ChunkPos> found = state.getRingPositionsFor(placement);
                for (int i = 0; i < Math.min(count, found.size()); i++) {
                    Oracle.line("ring_x", found.get(i).x());
                    Oracle.line("ring_z", found.get(i).z());
                    if (i < 12) start(start(set, found.get(i).x(), found.get(i).z()));
                }
            }
        }

        void heights(long seed) {
            RandomSource r = Oracle.source(false, seed);
            for (int i = 0; i < HEIGHTS; i++) {
                int x = r.nextIntBetweenInclusive(-300000, 300000);
                int z = r.nextIntBetweenInclusive(-300000, 300000);
                Oracle.line("free_surface", generator.getFirstFreeHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random));
                Oracle.line("free_floor", generator.getFirstFreeHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random));
            }
        }

        static String template(StructurePiece p) {
            if (!(p instanceof TemplateStructurePiece)) return "";
            try {
                Field name = TemplateStructurePiece.class.getDeclaredField("templateName");
                name.setAccessible(true);
                return (String) name.get(p);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        void start(StructureStart s) {
            if (s == null) return;
            Oracle.line("start_name", game.registries.lookupOrThrow(Registries.STRUCTURE).getKey(s.getStructure()).toString().hashCode());
            Oracle.line("start_chunk", mixed(s.getChunkPos().x(), s.getChunkPos().z()));
            BoundingBox whole = s.getPieces().getFirst().getBoundingBox();
            for (StructurePiece p : s.getPieces()) whole = BoundingBox.encapsulating(whole, p.getBoundingBox());
            Oracle.line("start_box", box(whole));
            for (StructurePiece p : s.getPieces()) {
                if (!(p instanceof PoolElementStructurePiece piece)) {
                    boolean stronghold = s.getStructure() instanceof net.minecraft.world.level.levelgen.structure.structures.StrongholdStructure;
                    Oracle.line(stronghold ? "stronghold_piece" : "small_piece", box(p.getBoundingBox()) * 31 + (stronghold ? p.getGenDepth() : template(p).hashCode()));
                    continue;
                }
                Oracle.line("piece_element", name(piece.getElement()).hashCode());
                Oracle.line("piece_box", box(piece.getBoundingBox()));
                BlockPos at = piece.getPosition();
                boolean rigid = piece.getElement().getProjection() == StructureTemplatePool.Projection.RIGID;
                Oracle.line("piece_place", mixed(piece.getRotation().ordinal(), at.getX(), at.getY(), at.getZ(), piece.getGroundLevelDelta(), rigid ? 1 : 0));
                long hash = 0;
                for (JigsawJunction j : piece.getJunctions()) {
                    boolean end = j.getDestProjection() == StructureTemplatePool.Projection.RIGID;
                    hash = hash * 31 + mixed(j.getSourceX(), j.getSourceGroundY(), j.getSourceZ(), j.getDeltaY(), end ? 1 : 0);
                }
                Oracle.line("piece_junctions", hash);
            }
        }

        void beard(int x, int z) {
            Beardifier beard = Beardifier.forStructuresInChunk(this, new ChunkPos(x, z));
            DensityVolume v = new DensityVolume(16, level.getHeight(), 16, x * 16, level.getMinY(), z * 16);
            float[] all = new float[v.sizeX() * v.sizeY() * v.sizeZ()];
            try (ScopedDensityBuffer out = beard.bind(SamplerContext.EMPTY_UNCACHED).sampleVolume(v)) {
                for (int i = 0; i < all.length; i++) all[i] = out.get(i);
            }
            int at = 0;
            for (int row = 0; row < 16; row++) {
                long hash = 0;
                for (int i = 0; i < 16 * level.getHeight(); i++) hash = hash * 31 + (Float.floatToRawIntBits(all[at++]) & 0xFFFFFFFFL);
                Oracle.line("beard", hash);
            }
            if (startsForStructure(x, z, s -> s.terrainAdaptation() != TerrainAdjustment.NONE).isEmpty()) return;
            long hash = 0;
            for (int y = level.getMinY(); y <= level.getMaxY(); y++) {
                hash = hash * 31 + (Float.floatToRawIntBits(beard.sampleValue(SamplerContext.EMPTY_UNCACHED, x * 16 + 5, y, z * 16 + 9)) & 0xFFFFFFFFL);
            }
            Oracle.line("beard_points", hash);
        }

        void spots() {
            for (int[] spot : SPOTS) for (Holder.Reference<StructureSet> set : sets) {
                if (small(set)) start(start(set, spot[0], spot[1]));
            }
        }

        boolean small(Holder.Reference<StructureSet> set) {
            return possible(set) && !adapts(set.value()) && !set.key().identifier().getPath().equals("woodland_mansions");
        }

        void region(int center, int reach) {
            List<int[]> near = new ArrayList<>();
            for (int x = center - reach; x <= center + reach; x++) for (int z = center - reach; z <= center + reach; z++) {
                for (Holder.Reference<StructureSet> set : sets) {
                    if (!small(set) && (!possible(set) || !adapts(set.value()))) continue;
                    if (set.value().placement() instanceof ConcentricRingsStructurePlacement) continue;
                    StructureStart s = start(set, x, z);
                    if (s == null) continue;
                    start(s);
                    if (!adapts(set.value())) continue;
                    BoundingBox b = s.getPieces().getFirst().getBoundingBox();
                    for (StructurePiece p : s.getPieces()) b = BoundingBox.encapsulating(b, p.getBoundingBox());
                    near.add(new int[]{(b.minX() + b.maxX()) >> 5, (b.minZ() + b.maxZ()) >> 5});
                    near.add(new int[]{b.minX() >> 4, (b.maxZ() >> 4) + 1});
                }
            }
            for (int i = 0; i < near.size(); i++) if (i % 6 < 2) beard(near.get(i)[0], near.get(i)[1]);
        }
    }

    static final int[][] ZONES = {
        {40, -19, 3}, {51, -47, 4}, {88, -47, 3}, {18, 5, 3}, {105, 47, 3}, {3, -35, 2}, {-101, -112, 3}, {53, -57, 3}, {14, 139, 3}
    };
    static final Set<String> WANTED = Set.of(
        "village_plains", "village_desert", "village_taiga", "village_savanna", "ancient_city", "pillager_outpost", "trial_chambers", "stronghold",
        "trail_ruins", "abandoned_camp_taiga", "nether_fossil");
    static final int[][] NETHER_ZONES = {{30, 0, 3}};

    static void zones(MinecraftServer server) {
        Set<String> met = new TreeSet<>();
        zones(server, Level.OVERWORLD, ZONES, met);
        zones(server, Level.NETHER, NETHER_ZONES, met);
        WorldOracle.check(met.containsAll(WANTED), "structures met: " + met);
    }

    static void zones(MinecraftServer server, ResourceKey<Level> level, int[][] zones, Set<String> all) {
        Registry<Structure> structures = server.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Set<String> met = new TreeSet<>();
        int total = 0;
        int near = 0;
        for (int[] zone : zones) for (int z = zone[1] - zone[2]; z <= zone[1] + zone[2]; z++) for (int x = zone[0] - zone[2]; x <= zone[0] + zone[2]; x++) {
            ChunkAccess c = server.getLevel(level).getChunkSource().getChunk(x, z, ChunkStatus.TERRAIN, true);
            WorldOracle.check(c != null && c.getPersistedStatus() == ChunkStatus.TERRAIN, "the server went past the terrain of " + x + " " + z);
            List<String> around = c.getAllReferences().entrySet().stream()
                .filter(e -> !e.getValue().isEmpty() && e.getKey().terrainAdaptation() != TerrainAdjustment.NONE)
                .map(e -> structures.getKey(e.getKey()).getPath()).toList();
            met.addAll(around);
            total++;
            if (!around.isEmpty()) near++;
            chunk(c);
        }
        all.addAll(met);
        System.out.println("generated: " + level.identifier() + ", " + total + " more chunks sent for comparison, " + near + " of them near " + met);
    }

    static void chunk(ChunkAccess c) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        long floors = 0;
        long surfaces = 0;
        for (int z = 0; z < 16; z++) {
            long row = 0;
            for (int x = 0; x < 16; x++) {
                for (int y = c.getMinY(); y <= c.getMaxY(); y++) {
                    row = row * 31 + BuiltInRegistries.BLOCK.getKey(c.getBlockState(p.set(x, y, z)).getBlock()).toString().hashCode();
                }
                floors = floors * 31 + c.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG).getFirstAvailable(x, z);
                surfaces = surfaces * 31 + c.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG).getFirstAvailable(x, z);
            }
            Oracle.line("zone_blocks", row);
        }
        Oracle.line("zone_ocean_floor", floors);
        Oracle.line("zone_world_surface", surfaces);
        long fluids = 0;
        for (var offsets : c.getPostProcessing()) {
            long h = 0;
            if (offsets != null) for (short s : offsets) h = h * 31 + s;
            fluids = fluids * 31 + h;
        }
        Oracle.line("zone_fluid_updates", fluids);
        long biomes = 0;
        for (LevelChunkSection s : c.getSections()) for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
            biomes = biomes * 31 + s.getNoiseBiome(x, y, z).unwrapKey().orElseThrow().identifier().toString().hashCode();
        }
        Oracle.line("zone_biomes", biomes);
    }

    static void order() {
        RandomSource r = Oracle.source(false, 7);
        for (int count = 1; count <= 110; count++) {
            LongOpenHashSet keys = new LongOpenHashSet();
            for (int i = 0; i < count; i++) {
                int x = count % 3 == 0 && i == 5 ? 0 : i * 3 - 7;
                keys.add(ChunkPos.pack(x, x == 0 ? 0 : r.nextIntBetweenInclusive(-2000, 2000)));
            }
            long hash = 0;
            for (long key : keys) hash = hash * 31 + mixed(ChunkPos.getX(key), ChunkPos.getZ(key));
            Oracle.line("reference_order", hash);
        }
    }

    static void dump() throws Exception {
        org.apache.logging.log4j.core.config.Configurator.setRootLevel(org.apache.logging.log4j.Level.OFF);
        Field kernel = Beardifier.class.getDeclaredField("BEARD_KERNEL");
        kernel.setAccessible(true);
        for (float k : (float[]) kernel.get(null)) Oracle.f("beard_kernel", k);
        order();
        Game game = load();
        Path folder = Files.createTempDirectory("structures");
        try (LevelStorageSource.LevelStorageAccess access = LevelStorageSource.createDefault(folder).createAccess("empty")) {
            StructureTemplateManager templates = new StructureTemplateManager(
                game.resources, access, DataFixers.getDataFixer(), game.registries.lookupOrThrow(Registries.BLOCK));
            for (int i = 0; i < 3; i++) {
                World w = new World(game, templates, Oracle.DENSITY_SEEDS[i], LevelStem.OVERWORLD);
                w.grid(FAR[i]);
                w.rings(RINGS[i]);
                w.heights(Oracle.DENSITY_SEEDS[i]);
                w.region(FAR[i], REGION);
                if (i == 0) w.spots();
            }
            for (int i = 0; i < 3; i++) {
                new World(game, templates, Oracle.DENSITY_SEEDS[i], LevelStem.NETHER).region(NETHER[i][0], NETHER[i][1]);
                new World(game, templates, Oracle.DENSITY_SEEDS[i], LevelStem.END).region(END[i][0], END[i][1]);
            }
            access.deleteLevel();
        }
        Files.deleteIfExists(folder);
        org.apache.logging.log4j.core.config.Configurator.setRootLevel(org.apache.logging.log4j.Level.INFO);
    }
}
