// The game's side of parity/world.blood. dump() joins the output of Oracle; main() checks a folder saved by `crimson world`:
// the world list, the level loader and the region and chunk readers must accept it, then a server without network opens it.
// Arguments: the world folder, its radius in chunks, the folder of the region with chunks of many sizes, the output file. The world folder is modified.
// With "far" first: worlds written with radius 0, each followed by its preset and a folder of `crimson parity-far`, to compare with real servers
// that don't place structures, so that no chunk is skipped.
import com.mojang.serialization.*;
import java.io.*;
import java.net.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.Inflater;
import net.minecraft.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.server.*;
import net.minecraft.server.level.*;
import net.minecraft.server.level.progress.*;
import net.minecraft.server.notifications.*;
import net.minecraft.server.packs.repository.*;
import net.minecraft.server.permissions.*;
import net.minecraft.server.players.*;
import net.minecraft.resources.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.*;
import net.minecraft.util.datafix.*;
import net.minecraft.util.debugchart.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.*;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.presets.*;
import net.minecraft.world.level.storage.*;

public class WorldOracle {
    static final String[] TEXTS = {
        "", "minecraft:stone", "a\0b", new String(new char[]{0x7F, 0x80, 0x7FF, 0x800, 0xFFFF}), "é€", "😀 blood", Character.toString(0x10FFFF)
    };
    static final int[] BLOCK_COUNTS = {1, 2, 3, 4, 5, 8, 9, 16, 17, 32, 33, 100, 128, 129, 256, 257, 1000, 4096};
    static final int[] BIOME_COUNTS = {1, 2, 3, 4, 5, 8, 9, 17, 64};
    static final Heightmap.Types[] FINAL = {
        Heightmap.Types.WORLD_SURFACE, Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES
    };

    static List<ResourceKey<Level>> levels() { return List.of(Level.OVERWORLD, Level.NETHER, Level.END); }

    static long mix(long hash, long value) { return hash * 31 + value; }

    static long hash(Tag t) {
        long h = t.getId();
        switch (t) {
            case FloatTag v -> h = mix(h, Float.floatToRawIntBits(v.floatValue()) & 0xFFFFFFFFL);
            case DoubleTag v -> h = mix(h, Double.doubleToRawLongBits(v.doubleValue()));
            case NumericTag v -> h = mix(h, v.longValue());
            case StringTag v -> h = mix(h, v.value().hashCode());
            case ByteArrayTag v -> { for (byte b : v.getAsByteArray()) h = mix(h, b & 255); }
            case IntArrayTag v -> { for (int i : v.getAsIntArray()) h = mix(h, i); }
            case LongArrayTag v -> { for (long l : v.getAsLongArray()) h = mix(h, l); }
            case ListTag v -> { for (Tag e : v) h = mix(h, hash(e)); }
            case CompoundTag v -> {
                long sum = 0;
                for (String key : v.keySet()) sum += mix(key.hashCode(), hash(v.get(key)));
                h = mix(h, sum);
            }
            default -> throw new IllegalStateException(t.toString());
        }
        return h;
    }

    static CompoundTag single(String name, Tag value) {
        CompoundTag c = new CompoundTag();
        c.put(name, value);
        return c;
    }

    static ListTag list(Tag... items) {
        ListTag l = new ListTag();
        l.addAll(Arrays.asList(items));
        return l;
    }

    static void nbt() throws IOException {
        org.apache.logging.log4j.core.config.Configurator.setLevel(Util.class.getName(), org.apache.logging.log4j.Level.OFF);
        List<Tag> samples = new ArrayList<>(List.of(
            ByteTag.valueOf((byte) -5), ShortTag.valueOf((short) -300), IntTag.valueOf(Integer.MIN_VALUE), LongTag.valueOf(Long.MIN_VALUE),
            FloatTag.valueOf(-1.5F), DoubleTag.valueOf(0.1), new ByteArrayTag(new byte[]{0, 127, -128, -1}), new IntArrayTag(new int[]{-1, 0, 65536}),
            new LongArrayTag(new long[]{0, 1, -1}), list(), list(IntTag.valueOf(7), IntTag.valueOf(-7)), list(list(), list(ShortTag.valueOf((short) 1))),
            list(IntTag.valueOf(7), StringTag.valueOf("x"), new CompoundTag(), single("", IntTag.valueOf(3)), single("a", IntTag.valueOf(4))),
            list(single("", IntTag.valueOf(3)), single("b", ByteTag.valueOf((byte) 1))), new CompoundTag(),
            StringTag.valueOf("€".repeat(21845)), StringTag.valueOf("€".repeat(21845) + "a")));
        for (String s : TEXTS) samples.add(StringTag.valueOf(s));
        for (Tag t : samples) {
            for (String name : TEXTS) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                NbtIo.write(single(name, t), new DataOutputStream(out));
                long h = 0;
                for (byte b : out.toByteArray()) h = mix(h, b & 255);
                Oracle.line("nbt_size", out.size());
                Oracle.line("nbt_bytes", h);
                Oracle.line("nbt_read", hash(NbtIo.read(new DataInputStream(new ByteArrayInputStream(out.toByteArray())))));
            }
        }
    }

    static void packed(int count, boolean biomes) {
        IdMapper<Integer> ids = new IdMapper<>();
        Integer[] all = new Integer[4096];
        for (int i = 0; i < all.length; i++) ids.add(all[i] = i);
        Strategy<Integer> strategy = biomes ? Strategy.createForBiomes(ids) : Strategy.createForBlockStates(ids);
        PalettedContainer<Integer> c = new PalettedContainer<>(all[0], strategy);
        RandomSource r = Oracle.source(false, count);
        int size = biomes ? 4 : 16;
        for (int y = 0; y < size; y++) for (int z = 0; z < size; z++) for (int x = 0; x < size; x++) c.set(x, y, z, all[r.nextInt(count)]);
        PalettedContainerRO.PackedData<Integer> p = c.pack(strategy);
        Oracle.line("palette_bits", p.bitsPerEntry());
        Oracle.line("palette_size", p.paletteEntries().size());
        for (int v : p.paletteEntries()) Oracle.line("palette_entry", v);
        p.storage().ifPresent(data -> data.forEach(v -> Oracle.line("palette_data", v)));
    }

    static PalettedContainerFactory writer(Oracle.Terrain t) {
        Codec<Holder<Biome>> biome = Codec.STRING.xmap(s -> t.factory.defaultBiome(), h -> h.unwrapKey().orElseThrow().identifier().toString());
        return new PalettedContainerFactory(
            t.factory.blockStatesStrategy(), t.factory.defaultBlockState(),
            PalettedContainer.codecRW(BlockState.CODEC, t.factory.blockStatesStrategy(), t.factory.defaultBlockState()),
            t.factory.biomeStrategy(), t.factory.defaultBiome(),
            PalettedContainer.codecRO(biome, t.factory.biomeStrategy(), t.factory.defaultBiome()));
    }

    static void chunks(HolderLookup.Provider lookup, long seed) throws Exception {
        Oracle.Terrain t = new Oracle.Terrain(lookup, "minecraft:overworld", seed);
        PalettedContainerFactory factory = writer(t);
        for (int n = 0; n < Oracle.CHUNK_X.length; n++) {
            t.fill(Oracle.CHUNK_X[n], Oracle.CHUNK_Z[n]);
            chunk(factory, t.chunk);
        }
    }

    static void chunk(PalettedContainerFactory factory, ProtoChunk chunk) throws Exception {
        Heightmap.primeHeightmaps(chunk, EnumSet.copyOf(Arrays.asList(FINAL)));
        Map<Heightmap.Types, long[]> heightmaps = new EnumMap<>(Heightmap.Types.class);
        chunk.getHeightmaps().forEach(e -> heightmaps.put(e.getKey(), e.getValue().getRawData()));
        List<SerializableChunkData.SectionData> sections = new ArrayList<>();
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            sections.add(new SerializableChunkData.SectionData(chunk.getSectionYFromSectionIndex(i), chunk.getSection(i), null, null));
        }
        CompoundTag structures = new CompoundTag();
        structures.put("starts", new CompoundTag());
        structures.put("References", new CompoundTag());
        CompoundTag tag = new SerializableChunkData(
            factory, chunk.getPos(), chunk.getMinSectionY(), 0, 0, ChunkStatus.TERRAIN, null, null, UpgradeData.EMPTY, heightmaps,
            new ChunkAccess.PackedTicks(List.of(), List.of()), chunk.getPostProcessing(), false, sections, List.of(), List.of(), structures).write();
        Oracle.line("chunk_fields", tag.size());
        for (String key : new TreeSet<>(tag.keySet())) Oracle.line("chunk_" + key, hash(tag.get(key)));
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        Oracle.bindTag(Blocks.STONE, List.of(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP, BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP_NO_LEAVES));
        nbt();
        for (int count : BLOCK_COUNTS) packed(count, false);
        for (int count : BIOME_COUNTS) packed(count, true);
        for (long seed : Oracle.DENSITY_SEEDS) chunks(lookup, seed);
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new IllegalStateException(what);
    }

    static void same(Object expected, Object found, String what) {
        check(expected.equals(found), what + ": expected " + expected + ", found " + found);
    }

    static RegionFileStorage regions(Path folder) {
        return new RegionFileStorage(new RegionStorageInfo("crimson", Level.OVERWORLD, "chunk"), folder, false);
    }

    static void streams(Path folder, int expected) throws Exception {
        int found = 0;
        for (Path file : Files.list(folder).filter(p -> p.toString().endsWith(".mca")).toList()) {
            ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(file));
            same(0, b.capacity() % 4096, "size of " + file);
            for (int i = 0; i < 1024; i++) {
                int offset = b.getInt(i * 4);
                same(offset == 0, b.getInt(4096 + i * 4) == 0, "timestamp " + i + " of " + file);
                if (offset == 0) continue;
                found++;
                int start = (offset >>> 8) * 4096;
                int length = b.getInt(start);
                same((length + 4 + 4095) / 4096, offset & 255, "sectors of chunk " + i + " of " + file);
                if (b.get(start + 4) != 2) continue;
                Inflater inflater = new Inflater();
                inflater.setInput(b.array(), start + 5, length - 1);
                byte[] buffer = new byte[65536];
                while (!inflater.finished() && !inflater.needsInput()) inflater.inflate(buffer);
                check(inflater.finished() && inflater.getRemaining() == 0, "stream length of chunk " + i + " of " + file);
                inflater.end();
            }
        }
        same(expected, found, "chunks in " + folder);
    }

    static void sizes(Path folder) throws Exception {
        streams(folder, 133);
        try (RegionFileStorage storage = regions(folder)) {
            RandomSource r = Oracle.source(false, 1);
            same(single("small", IntTag.valueOf(5)), storage.read(new ChunkPos(-1, 5)), "first small chunk");
            int[] longs = {150000, 130800, 130400};
            for (int n = 0; n < longs.length; n++) {
                long[] noise = new long[longs[n]];
                for (int i = 0; i < noise.length; i++) noise[i] = r.nextLong();
                ChunkPos pos = new ChunkPos(-32 + n, 31);
                check(single("noise", new LongArrayTag(noise)).equals(storage.read(pos)), "large chunk " + pos);
                same(n < 2, Files.exists(folder.resolve("c." + pos.x() + "." + pos.z() + ".mcc")), "own file of the large chunk " + pos);
            }
            same(single("small", IntTag.valueOf(6)), storage.read(new ChunkPos(-2, 0)), "second small chunk");
            for (int i = 0; i < 128; i++) {
                byte[] bytes = new byte[4000 + i];
                for (int k = 0; k < bytes.length; k++) bytes[k] = (byte) r.nextInt();
                check(single("bytes", new ByteArrayTag(bytes)).equals(storage.read(new ChunkPos(-32 + (i & 31), 10 + (i >> 5)))), "chunk of " + bytes.length + " bytes");
            }
        }
    }

    static void summary(LevelStorageSource source, String name) {
        List<LevelSummary> found = source.loadLevelSummaries(source.findLevelCandidates()).join().stream().filter(s -> s.getLevelId().equals(name)).toList();
        same(1, found.size(), "worlds in the list");
        LevelSummary s = found.getFirst();
        check(!(s instanceof LevelSummary.CorruptedLevelSummary) && !s.isDisabled() && !s.isLocked() && !s.requiresManualConversion() && !s.requiresFileFixing()
            && !s.isExperimental() && s.isCompatible() && !s.shouldBackup() && !s.isDowngrade(), "the world list doesn't accept the world");
        same(name, s.getLevelName(), "level name");
        same(GameType.SURVIVAL, s.getGameMode(), "game mode");
    }

    static WorldStem load(LevelStorageSource.LevelStorageAccess access, PackRepository packs) throws Exception {
        Dynamic<?> raw = access.getUnfixedDataTag(false);
        Dynamic<?> level = DataFixTypes.LEVEL.updateToCurrentVersion(DataFixers.getDataFixer(), raw, NbtUtils.getDataVersion(raw));
        WorldLoader.InitConfig config = new WorldLoader.InitConfig(
            LevelStorageSource.getPackConfig(level, packs, false), Commands.CommandSelection.INTEGRATED, LevelBasedPermissionSet.GAMEMASTER);
        return Util.<WorldStem>blockUntilDone(executor -> WorldLoader.load(config, context -> {
            LevelDataAndDimensions data = LevelStorageSource.getLevelDataAndDimensions(
                access, level, context.dataConfiguration(), context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM), context.datapackWorldRegistries());
            return new WorldLoader.DataLoadOutput<>(data.worldDataAndGenSettings(), data.dimensions().dimensionsRegistryAccess());
        }, WorldStem::new, Util.backgroundExecutor(), executor)).get();
    }

    static void levelData(LevelStorageSource.LevelStorageAccess access, WorldStem stem, String preset) throws IOException {
        CompoundTag saved = NbtIo.readCompressed(access.getLevelPath(LevelResource.LEVEL_DATA_FILE), NbtAccounter.uncompressedQuota()).getCompoundOrEmpty("Data");
        CompoundTag expected = stem.worldDataAndGenSettings().data().createTag(null);
        long played = saved.getLongOr("LastPlayed", 0);
        check(Math.abs(played - System.currentTimeMillis()) < 3600000, "LastPlayed: " + played);
        expected.putLong("LastPlayed", played);
        same(StringTag.valueOf("vanilla"), expected.getCompoundOrEmpty("DataPacks").getListOrEmpty("Enabled").getFirst(), "data pack");
        expected.remove("DataPacks");
        same(expected, saved, "level.dat");
        RegistryAccess registries = stem.registries().compositeAccess();
        WorldGenSettings settings = stem.worldDataAndGenSettings().genSettings();
        ResourceKey<WorldPreset> key = ResourceKey.create(Registries.WORLD_PRESET, Identifier.parse(preset));
        WorldDimensions dimensions = registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(key).value().createWorldDimensions();
        WorldGenSettings wanted = new WorldGenSettings(new WorldOptions(settings.options().seed(), true, false), dimensions);
        CompoundTag file = NbtIo.readCompressed(access.getLevelPath(LevelResource.DATA).resolve("minecraft/world_gen_settings.dat"), NbtAccounter.unlimitedHeap());
        same(WorldGenSettings.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), wanted).getOrThrow(), file.get("data"), "world_gen_settings.dat");
        same(SharedConstants.getCurrentVersion().dataVersion().version(), NbtUtils.getDataVersion(file), "world_gen_settings.dat version");
        Oracle.line("saved_seed", settings.options().seed());
    }

    static LevelHeightAccessor heights(RegistryAccess registries, ResourceKey<Level> level) {
        DimensionType type = registries.lookupOrThrow(Registries.LEVEL_STEM).getOrThrow(Registries.levelToLevelStem(level)).value().type().value();
        return LevelHeightAccessor.create(type.minY(), type.height());
    }

    static ProtoChunk chunk(RegistryAccess registries, LevelHeightAccessor heights, RegionFileStorage storage, ChunkPos pos) throws IOException {
        CompoundTag tag = storage.read(pos);
        check(tag != null, "missing chunk " + pos);
        same(SharedConstants.getCurrentVersion().dataVersion().version(), NbtUtils.getDataVersion(tag), "chunk version");
        PalettedContainerFactory factory = PalettedContainerFactory.create(registries);
        SerializableChunkData data = SerializableChunkData.parse(heights, factory, tag);
        same(pos, data.chunkPos(), "chunk position");
        same(ChunkStatus.TERRAIN, data.chunkStatus(), "chunk status");
        same(tag, data.write(), "chunk written again by the game");
        LevelChunkSection[] sections = data.sectionData().stream().map(SerializableChunkData.SectionData::chunkSection).toArray(LevelChunkSection[]::new);
        same(heights.getSectionsCount(), sections.length, "sections");
        ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, sections, null, null, heights, factory, null);
        Heightmap.primeHeightmaps(chunk, EnumSet.copyOf(Arrays.asList(FINAL)));
        for (Heightmap.Types type : FINAL) {
            check(Arrays.equals(chunk.getOrCreateHeightmapUnprimed(type).getRawData(), data.heightmaps().get(type)), "heightmap " + type + " of " + pos);
        }
        for (Map.Entry<Heightmap.Types, long[]> e : data.heightmaps().entrySet()) chunk.setHeightmap(e.getKey(), e.getValue());
        for (int i = 0; i < data.postProcessingSections().length; i++) {
            if (data.postProcessingSections()[i] != null) chunk.addPackedPostProcess(data.postProcessingSections()[i], i);
        }
        return chunk;
    }

    static void print(ProtoChunk c) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            long column = 0;
            for (int y = c.getMinY(); y <= c.getMaxY(); y++) {
                column = mix(column, BuiltInRegistries.BLOCK.getKey(c.getBlockState(p.set(x, y, z)).getBlock()).toString().hashCode());
            }
            Oracle.line("saved_blocks", column);
            Oracle.line("saved_ocean_floor_wg", c.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG).getFirstAvailable(x, z));
            Oracle.line("saved_world_surface_wg", c.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG).getFirstAvailable(x, z));
            Oracle.line("saved_ocean_floor", c.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR).getFirstAvailable(x, z));
            Oracle.line("saved_motion_blocking", c.getOrCreateHeightmapUnprimed(Heightmap.Types.MOTION_BLOCKING).getFirstAvailable(x, z));
        }
        for (var offsets : c.getPostProcessing()) {
            long h = 0;
            if (offsets != null) for (short s : offsets) h = mix(h, s);
            Oracle.line("saved_fluid_updates", h);
        }
        for (LevelChunkSection s : c.getSections()) {
            long h = 0;
            for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
                h = mix(h, s.getNoiseBiome(x, y, z).unwrapKey().orElseThrow().identifier().toString().hashCode());
            }
            Oracle.line("saved_biomes", h);
        }
    }

    static int differences(ChunkAccess a, ChunkAccess b) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(0, a.getMinY(), 0, 15, a.getMaxY(), 15)) if (a.getBlockState(p) != b.getBlockState(p)) n++;
        return n;
    }

    static void play(Server server, ResourceKey<Level> level, Map<ChunkPos, ProtoChunk> saved, int radius) {
        ServerChunkCache source = server.getLevel(level).getChunkSource();
        int untouched = 0;
        for (Map.Entry<ChunkPos, ProtoChunk> e : saved.entrySet()) {
            ChunkPos pos = e.getKey();
            ChunkAccess c = source.getChunk(pos.x(), pos.z(), ChunkStatus.TERRAIN, true);
            check(c != null, "the server didn't load " + pos);
            if (c.getPersistedStatus() == ChunkStatus.TERRAIN && differences(e.getValue(), c) == 0) untouched++;
        }
        check(untouched * 2 > saved.size(), "the server kept only " + untouched + " chunks as saved");
        ChunkPos corner = new ChunkPos(radius, radius);
        ChunkAccess full = source.getChunk(corner.x(), corner.z(), ChunkStatus.FULL, true);
        check(full instanceof LevelChunk && full.isLightCorrect(), "the server didn't finish " + corner);
        int changed = differences(saved.get(corner), full);
        check((changed > 0 || level == Level.END) && changed < 384 * 256 / 8, "features changed " + changed + " blocks in " + corner);
        System.out.println("server: " + level.identifier() + ", " + untouched + " chunks untouched, " + changed + " blocks changed by features in " + corner + ", " + server.getRespawnData());
    }

    static Path emptyCopy(Path world, boolean structures) throws IOException {
        Path copy = world.resolveSibling(world.getFileName() + "-generated");
        Files.createDirectories(copy.resolve("data/minecraft"));
        CompoundTag settings = NbtIo.readCompressed(world.resolve("data/minecraft/world_gen_settings.dat"), NbtAccounter.unlimitedHeap());
        settings.getCompoundOrEmpty("data").putBoolean("generate_structures", structures);
        NbtIo.writeCompressed(settings, copy.resolve("data/minecraft/world_gen_settings.dat"));
        CompoundTag level = NbtIo.readCompressed(world.resolve("level.dat"), NbtAccounter.unlimitedHeap());
        CompoundTag data = level.getCompoundOrEmpty("Data");
        data.putBoolean("initialized", true);
        data.getCompoundOrEmpty("spawn").putIntArray("pos", new int[]{1000000, 100, 1000000});
        NbtIo.writeCompressed(level, copy.resolve("level.dat"));
        return copy;
    }

    static boolean nearBuilding(ServerLevel level, ChunkAccess c) {
        return c.getAllReferences().entrySet().stream()
            .anyMatch(e -> !e.getValue().isEmpty() && e.getKey().terrainAdaptation() != net.minecraft.world.level.levelgen.structure.TerrainAdjustment.NONE);
    }

    static void generate(Server server, ResourceKey<Level> key, Map<ChunkPos, ProtoChunk> saved) {
        ServerLevel level = server.getLevel(key);
        int same = 0;
        int buildings = 0;
        int empty = 0;
        for (Map.Entry<ChunkPos, ProtoChunk> e : saved.entrySet()) {
            ChunkPos pos = e.getKey();
            ProtoChunk ours = e.getValue();
            ChunkAccess c = level.getChunkSource().getChunk(pos.x(), pos.z(), ChunkStatus.TERRAIN, true);
            check(c != null && c.getPersistedStatus() == ChunkStatus.TERRAIN, "the server went past the terrain of " + pos);
            if (nearBuilding(level, c)) {
                buildings++;
                continue;
            }
            same(c.getSectionsCount(), ours.getSectionsCount(), "sections of " + pos);
            int changed = differences(ours, c);
            check(changed == 0, changed + " blocks of " + pos + " differ from the terrain generated by the game");
            for (int s = 0; s < c.getSectionsCount(); s++) {
                check(Objects.equals(ours.getPostProcessing()[s], c.getPostProcessing()[s]), "fluid updates of section " + s + " in " + pos);
                for (int i = 0; i < 64; i++) {
                    String a = ours.getSection(s).getNoiseBiome(i & 3, i >> 4, i >> 2 & 3).unwrapKey().orElseThrow().toString();
                    String b = c.getSection(s).getNoiseBiome(i & 3, i >> 4, i >> 2 & 3).unwrapKey().orElseThrow().toString();
                    check(a.equals(b), "biome in section " + s + " of " + pos + ": " + a + " instead of " + b);
                }
            }
            for (Heightmap.Types type : new Heightmap.Types[]{Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG}) {
                check(Arrays.equals(ours.getOrCreateHeightmapUnprimed(type).getRawData(), c.getOrCreateHeightmapUnprimed(type).getRawData()), "heightmap " + type + " of " + pos);
            }
            if (c.getHighestFilledSectionIndex() < 0) empty++;
            same++;
        }
        check(same > 0, "every chunk is near a building");
        System.out.println("generated: " + key.identifier() + ", " + same + " chunks identical to those generated by a real server (" + empty + " empty), " + buildings + " skipped near buildings");
    }

    public static void main(String[] args) {
        try {
            if (args[0].equals("far")) far(args); else verify(args);
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    static void verify(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        sizes(Path.of(args[2]));
        Path world = Path.of(args[0]).toAbsolutePath();
        int radius = Integer.parseInt(args[1]);
        String name = world.getFileName().toString();
        LevelStorageSource source = LevelStorageSource.createDefault(world.getParent());
        summary(source, name);
        LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess(name);
        PackRepository packs = ServerPacksSource.createPackRepository(access);
        WorldStem stem = load(access, packs);
        levelData(access, stem, "minecraft:normal");
        RegistryAccess registries = stem.registries().compositeAccess();
        Map<ResourceKey<Level>, Map<ChunkPos, ProtoChunk>> saved = new LinkedHashMap<>();
        for (ResourceKey<Level> level : levels()) {
            Map<ChunkPos, ProtoChunk> chunks = new LinkedHashMap<>();
            Path folder = access.getDimensionPath(level).resolve("region");
            streams(folder, (radius * 2 + 1) * (radius * 2 + 1));
            try (RegionFileStorage storage = regions(folder)) {
                for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
                    ProtoChunk c = chunk(registries, heights(registries, level), storage, new ChunkPos(x, z));
                    print(c);
                    chunks.put(c.getPos(), c);
                }
                check(storage.read(new ChunkPos(radius + 1, 0)) == null && storage.read(new ChunkPos(0, -radius - 1)) == null, "chunks outside the radius");
            }
            saved.put(level, chunks);
        }
        Path empty = emptyCopy(world, true);
        LevelStorageSource.LevelStorageAccess emptyAccess = source.validateAndCreateAccess(empty.getFileName().toString());
        PackRepository emptyPacks = ServerPacksSource.createPackRepository(emptyAccess);
        serve(emptyAccess, emptyPacks, load(emptyAccess, emptyPacks), server -> saved.forEach((level, chunks) -> generate(server, level, chunks)));
        serve(access, packs, stem, server -> saved.forEach((level, chunks) -> play(server, level, chunks, radius)));
        for (ResourceKey<Level> level : levels()) {
            try (RegionFileStorage storage = regions(access.getDimensionPath(level).resolve("region"))) {
                CompoundTag tag = storage.read(new ChunkPos(radius, radius));
                same(ChunkStatus.FULL, SerializableChunkData.getChunkStatusFromTag(tag), "status saved by the server in " + level.identifier());
            }
        }
        Files.writeString(Path.of(args[3]), Oracle.OUT);
    }

    static Map<ChunkPos, ProtoChunk> scattered(RegistryAccess registries, ResourceKey<Level> level, Path folder) throws Exception {
        Map<ChunkPos, ProtoChunk> chunks = new LinkedHashMap<>();
        try (RegionFileStorage storage = regions(folder)) {
            for (Path file : Files.list(folder).filter(p -> p.toString().endsWith(".mca")).sorted().toList()) {
                String[] parts = file.getFileName().toString().split("\\.");
                for (int i = 0; i < 1024; i++) {
                    ChunkPos pos = new ChunkPos(Integer.parseInt(parts[1]) * 32 + (i & 31), Integer.parseInt(parts[2]) * 32 + (i >> 5));
                    if (storage.read(pos) != null) chunks.put(pos, chunk(registries, heights(registries, level), storage, pos));
                }
            }
        }
        streams(folder, chunks.size());
        check(!chunks.isEmpty(), "no chunk in " + folder);
        return chunks;
    }

    static void far(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (int i = 1; i < args.length; i += 3) {
            Path world = Path.of(args[i]).toAbsolutePath();
            LevelStorageSource source = LevelStorageSource.createDefault(world.getParent());
            LevelStorageSource.LevelStorageAccess written = source.validateAndCreateAccess(world.getFileName().toString());
            levelData(written, load(written, ServerPacksSource.createPackRepository(written)), args[i + 1]);
            LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess(emptyCopy(world, false).getFileName().toString());
            PackRepository packs = ServerPacksSource.createPackRepository(access);
            WorldStem stem = load(access, packs);
            Path folder = Path.of(args[i + 2]);
            Map<ResourceKey<Level>, Map<ChunkPos, ProtoChunk>> saved = new LinkedHashMap<>();
            for (ResourceKey<Level> level : levels()) {
                Path regions = folder.resolve("dimensions/minecraft").resolve(level.identifier().getPath()).resolve("region");
                saved.put(level, scattered(stem.registries().compositeAccess(), level, regions));
            }
            serve(access, packs, stem, server -> saved.forEach((level, chunks) -> generate(server, level, chunks)));
        }
    }

    static void serve(LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem, java.util.function.Consumer<Server> work) throws Exception {
        Server server = MinecraftServer.spin(thread -> new Server(thread, access, packs, stem));
        while (!server.isReady() && server.getRunningThread().isAlive()) Thread.sleep(20);
        check(server.isReady(), "the server didn't start");
        server.submit(() -> work.accept(server)).get(5, TimeUnit.MINUTES);
        server.halt(true);
        check(!server.crashed, "the server crashed");
    }

    static class Server extends MinecraftServer {
        volatile boolean crashed;

        Server(Thread thread, LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem) {
            super(thread, access, packs, stem, Optional.empty(), Proxy.NO_PROXY, DataFixers.getDataFixer(), new Services(null, null, null, null, null),
                LoggingLevelLoadListener.forDedicatedServer(), false, new NotificationManager());
        }

        @Override protected boolean initServer() {
            setPlayerList(new PlayerList(this, registries(), playerDataStorage, new EmptyNotificationService()) {});
            loadLevel();
            return true;
        }

        @Override protected void onServerCrash(CrashReport report) {
            crashed = true;
            System.err.println(report.getFriendlyReport(ReportType.CRASH));
        }

        @Override protected SampleLogger getTickTimeLogger() { return new LocalSampleLogger(4); }
        @Override public boolean isTickTimeLoggingEnabled() { return false; }
        @Override public SystemReport fillServerSystemReport(SystemReport report) { return report; }
        @Override public LevelBasedPermissionSet operatorUserPermissions() { return LevelBasedPermissionSet.ALL; }
        @Override public PermissionSet getFunctionCompilationPermissions() { return LevelBasedPermissionSet.OWNER; }
        @Override public boolean shouldRconBroadcast() { return false; }
        @Override public boolean isDedicatedServer() { return false; }
        @Override public int getRateLimitPacketsPerSecond() { return 0; }
        @Override public int getCommandSpamThresholdSeconds() { return 0; }
        @Override public int getChatSpamThresholdSeconds() { return 0; }
        @Override public boolean useNativeTransport() { return false; }
        @Override public int getMaxPlayers() { return 1; }
        @Override public boolean isPublished() { return false; }
        @Override public boolean shouldInformAdmins() { return false; }
        @Override public boolean isSingleplayerOwner(NameAndId name) { return false; }
    }
}
