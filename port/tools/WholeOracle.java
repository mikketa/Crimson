// Checks the whole worlds saved by `crimson world`, with real servers without network. Arguments: pairs of a world folder and its radius in chunks.
// A first server makes the same world from nothing. It decorates one chunk at a time in the order of minecraft.decorated_save, because servers
// otherwise let threads choose, then lights and finishes the requested square, one chunk at a time too. Every chunk of the folder and every chunk
// of entities must equal, field by field, what this server would save, and the light must be equal too.
// A second server opens the folder. Both go on: they decorate the chunks around in the same order, then light and finish them, and each chunk
// must again be equal in both, with its light and its entities. So nothing is cut, missing or placed twice where Crimson stopped.
// A third server opens the untouched folder as a player would, finishes every chunk, keeps them loaded for a few hundred ticks and saves.
// A fourth one reads everything again. Neither may log a warning or an error, except that a server is late after the long work asked here.
// Light is asked for one chunk at a time: a server lights whatever is waiting together, and its result then changes from run to run.
// The worlds must not have two mineshafts that cross at the border: the game places them in the order of a hash set, which changes when it reads
// a chunk again, even its own. Rails and cobwebs then move, but nothing is cut.
// Left out: after a reload, the box of jigsaw pieces, which the game computes again when it reads them, and the order of references, which it keeps
// in a hash set. Everywhere, the time of the save, the status of chunks that aren't full, the order of block entities, and what StructureMobsOracle
// leaves out of entities.
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.*;
import net.minecraft.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.*;
import net.minecraft.server.level.*;
import net.minecraft.server.packs.repository.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.*;
import net.minecraft.world.level.entity.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.util.ProblemReporter;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.*;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

class WholeOracle {
    static final int AROUND = 2;
    static final int TICKS = 300;
    static final long PATIENCE = 120000;
    static final String[] LIGHT = {"BlockLight", "SkyLight"};
    static final List<String> DIFFERENCES = new ArrayList<>();
    static final List<String> COMPLAINTS = Collections.synchronizedList(new ArrayList<>());

    record Place(ResourceKey<net.minecraft.world.level.Level> level, ChunkPos pos) {}

    static void listen() {
        Appender ear = new AbstractAppender("complaints", null, null, true, Property.EMPTY_ARRAY) {
            @Override public void append(LogEvent e) {
                String text = e.getMessage().getFormattedMessage();
                if (e.getLevel().isMoreSpecificThan(org.apache.logging.log4j.Level.WARN) && !text.startsWith("Can't keep up!")) COMPLAINTS.add(e.getLevel() + " " + text);
            }
        };
        ear.start();
        ((org.apache.logging.log4j.core.Logger) LogManager.getRootLogger()).addAppender(ear);
    }

    static void quiet(String when) {
        WorldOracle.check(COMPLAINTS.isEmpty(), COMPLAINTS.size() + " complaints in the log " + when + ": " + COMPLAINTS.stream().distinct().limit(12).toList());
    }

    static CompoundTag known(CompoundTag tag) {
        CompoundTag out = tag.copy();
        for (String name : new String[]{"LastUpdate", "Status", "isLightOn"}) out.remove(name);
        for (Tag t : out.getListOrEmpty("sections")) for (String name : LIGHT) ((CompoundTag) t).remove(name);
        out.getListOrEmpty("sections").removeIf(t -> ((CompoundTag) t).size() == 1);
        ListTag blocks = new ListTag();
        out.getListOrEmpty("block_entities").stream().map(CompoundTag.class::cast)
            .sorted(Comparator.<CompoundTag>comparingInt(t -> t.getIntOr("y", 0)).thenComparingInt(t -> t.getIntOr("z", 0)).thenComparingInt(t -> t.getIntOr("x", 0)))
            .forEach(blocks::add);
        out.put("block_entities", blocks);
        for (String name : new String[]{"entities", "Entities"}) {
            if (!out.contains(name)) continue;
            ListTag mobs = new ListTag();
            for (Tag t : out.getListOrEmpty(name)) mobs.add(StructureMobsOracle.known((CompoundTag) t, true));
            out.put(name, mobs);
        }
        return out;
    }

    static String difference(Tag a, Tag b, String path) {
        if (Objects.equals(a, b)) return null;
        if (a instanceof CompoundTag x && b instanceof CompoundTag y) {
            Set<String> keys = new TreeSet<>(x.keySet());
            keys.addAll(y.keySet());
            for (String key : keys) {
                String found = difference(x.get(key), y.get(key), path + "/" + key);
                if (found != null) return found;
            }
        }
        if (a instanceof ListTag x && b instanceof ListTag y && x.size() == y.size()) {
            for (int i = 0; i < x.size(); i++) {
                String found = difference(x.get(i), y.get(i), path + "/" + i);
                if (found != null) return found;
            }
        }
        String first = String.valueOf(a), second = String.valueOf(b);
        int same = 0;
        while (same < Math.min(first.length(), second.length()) && first.charAt(same) == second.charAt(same)) same++;
        int from = Math.max(0, same - 40);
        return path + ": " + first.substring(from, Math.min(from + 120, first.length())) + " instead of " + second.substring(from, Math.min(from + 120, second.length()));
    }

    static void equal(CompoundTag expected, CompoundTag found, String what) { same(known(expected), known(found), what); }

    static void same(CompoundTag expected, CompoundTag found, String what) {
        String difference = difference(found, expected, "");
        if (difference != null) DIFFERENCES.add(what + difference);
    }

    static void agreed() {
        for (String d : DIFFERENCES.subList(0, Math.min(200, DIFFERENCES.size()))) System.out.println("different: " + d);
        WorldOracle.check(DIFFERENCES.isEmpty(), DIFFERENCES.size() + " chunks differ");
    }

    static CompoundTag reread(CompoundTag tag) {
        CompoundTag out = tag.copy();
        CompoundTag starts = out.getCompoundOrEmpty("structures").getCompoundOrEmpty("starts");
        for (String name : starts.keySet()) for (Tag t : starts.getCompoundOrEmpty(name).getListOrEmpty("Children")) {
            CompoundTag piece = (CompoundTag) t;
            if (piece.getStringOr("id", "").equals("minecraft:jigsaw")) piece.remove("BB");
        }
        CompoundTag references = out.getCompoundOrEmpty("structures").getCompoundOrEmpty("References");
        for (String name : references.keySet()) references.putLongArray(name, Arrays.stream(references.getLongArray(name).orElseThrow()).sorted().toArray());
        return out;
    }

    static void decorate(ServerLevel level, int radius) {
        for (int z = -radius - 1; z <= radius + 1; z++) for (int x = -radius - 1; x <= radius + 1; x++) level.getChunkSource().getChunk(x, z, ChunkStatus.FEATURES, true);
    }

    static CompoundTag light(CompoundTag chunk) {
        CompoundTag out = new CompoundTag();
        for (Tag t : chunk.getListOrEmpty("sections")) {
            for (String name : LIGHT) if (((CompoundTag) t).contains(name)) out.put(name + ((CompoundTag) t).getByteOr("Y", (byte) 0), ((CompoundTag) t).get(name));
        }
        return out;
    }

    static void settle(ServerLevel level) {
        ThreadedLevelLightEngine engine = level.getChunkSource().getLightEngine();
        java.util.concurrent.CompletableFuture<?> waiting = engine.waitForPendingTasks(0, 0);
        while (!waiting.isDone() || engine.hasLightWork()) engine.tryScheduleUpdate();
    }

    static void light(ServerLevel level, int radius) {
        for (int z = -radius - 1; z <= radius + 1; z++) for (int x = -radius - 1; x <= radius + 1; x++) level.getChunkSource().getChunk(x, z, ChunkStatus.INITIALIZE_LIGHT, true);
        settle(level);
        for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            level.getChunk(x, z);
            settle(level);
        }
    }

    static void finish(ServerLevel level, int radius, BiConsumer<Place, CompoundTag> work) {
        light(level, radius);
        for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            CompoundTag all = new CompoundTag(), chunk = saved(level, x, z);
            all.put("light", light(chunk));
            all.put("chunk", reread(known(chunk)));
            all.put("mobs", known(mobs(level, x, z)));
            work.accept(new Place(level.dimension(), new ChunkPos(x, z)), all);
        }
    }

    static <T> T field(Object owner, Class<?> type, String name) {
        try {
            java.lang.reflect.Field f = type.getDeclaredField(name);
            f.setAccessible(true);
            @SuppressWarnings("unchecked") T value = (T) f.get(owner);
            return value;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static CompoundTag mobs(ServerLevel level, int x, int z) {
        PersistentEntitySectionManager<Entity> manager = field(level, ServerLevel.class, "entityManager");
        EntitySectionStorage<Entity> storage = field(manager, PersistentEntitySectionManager.class, "sectionStorage");
        ChunkPos pos = new ChunkPos(x, z);
        long limit = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PATIENCE);
        level.getServer().managedBlock(() -> {
            manager.processPendingLoads();
            return manager.areEntitiesLoaded(pos.pack()) || System.nanoTime() > limit;
        });
        WorldOracle.check(manager.areEntitiesLoaded(pos.pack()), "the entities of " + pos + " are never loaded");
        ListTag entities = new ListTag();
        storage.getExistingSectionsInChunk(pos.pack()).flatMap(s -> s.getEntities().filter(EntityAccess::shouldBeSaved)).forEach(e -> {
            TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, e.registryAccess());
            if (e.save(output)) entities.add(output.buildResult());
        });
        CompoundTag out = new CompoundTag();
        if (entities.isEmpty()) return out;
        NbtUtils.addCurrentDataVersion(out);
        out.put("Entities", entities);
        out.store("Position", ChunkPos.CODEC, pos);
        return out;
    }

    static CompoundTag saved(ServerLevel level, int x, int z) {
        ChunkAccess chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.EMPTY, true);
        return SerializableChunkData.copyOf(level, chunk instanceof ImposterProtoChunk full ? full.getWrapped() : chunk).write();
    }

    static Map<ChunkPos, CompoundTag> read(Path folder) throws Exception {
        Map<ChunkPos, CompoundTag> chunks = new LinkedHashMap<>();
        try (RegionFileStorage storage = WorldOracle.regions(folder)) {
            for (Path file : Files.list(folder).filter(p -> p.toString().endsWith(".mca")).sorted().toList()) {
                String[] parts = file.getFileName().toString().split("\\.");
                for (int i = 0; i < 1024; i++) {
                    ChunkPos pos = new ChunkPos(Integer.parseInt(parts[1]) * 32 + (i & 31), Integer.parseInt(parts[2]) * 32 + (i >> 5));
                    CompoundTag tag = storage.read(pos);
                    if (tag != null) chunks.put(pos, tag);
                }
            }
        }
        WorldOracle.streams(folder, chunks.size());
        return chunks;
    }

    static void compare(ServerLevel level, Map<ChunkPos, CompoundTag> chunks, Map<ChunkPos, CompoundTag> mobs, int radius) {
        Map<String, Integer> statuses = new TreeMap<>();
        Map<String, Integer> kept = new TreeMap<>();
        Map<String, Integer> kinds = new TreeMap<>();
        int whole = 0;
        for (Map.Entry<ChunkPos, CompoundTag> e : chunks.entrySet()) {
            ChunkPos pos = e.getKey();
            CompoundTag tag = e.getValue();
            statuses.merge(tag.getStringOr("Status", "").substring(10), 1, Integer::sum);
            CompoundTag ours = saved(level, pos.x(), pos.z());
            String what = "chunk " + pos + " of " + level.dimension().identifier() + " ";
            if (Math.max(Math.abs(pos.x()), Math.abs(pos.z())) > radius + 2) {
                same(ours.getCompoundOrEmpty("structures").getCompoundOrEmpty("starts"), tag.getCompoundOrEmpty("structures").getCompoundOrEmpty("starts"), what);
                continue;
            }
            equal(ours, tag, what);
            same(light(ours), light(tag), "light of " + what);
            int far = Math.max(Math.abs(pos.x()), Math.abs(pos.z())) - radius;
            if (far <= 0) {
                WorldOracle.same("minecraft:full", ours.getStringOr("Status", ""), what + "status of the server");
                same(known(mobs(level, pos.x(), pos.z())), known(mobs.getOrDefault(pos, new CompoundTag())), "entities of " + what);
                for (Tag t : mobs.getOrDefault(pos, new CompoundTag()).getListOrEmpty("Entities")) kinds.merge(((CompoundTag) t).getStringOr("id", "").substring(10), 1, Integer::sum);
            } else WorldOracle.check(!mobs.containsKey(pos), what + "has entities apart");
            WorldOracle.same(far <= 0 ? "minecraft:full" : far == 1 ? "minecraft:initialize_light" : "minecraft:terrain", tag.getStringOr("Status", ""), what + "status");
            WorldOracle.same(far <= 0, tag.getBooleanOr("isLightOn", false), what + "light");
            whole++;
            for (String list : new String[]{"block_entities", "entities", "block_ticks", "fluid_ticks"}) kept.merge(list, tag.getListOrEmpty(list).size(), Integer::sum);
        }
        WorldOracle.same((radius * 2 + 5) * (radius * 2 + 5), whole, "chunks saved whole");
        for (int z = -radius - 9; z <= radius + 9; z++) for (int x = -radius - 9; x <= radius + 9; x++) {
            ChunkPos pos = new ChunkPos(x, z);
            if (chunks.containsKey(pos)) continue;
            for (var start : level.getChunkSource().getChunk(x, z, ChunkStatus.STRUCTURE_STARTS, true).getAllStarts().values()) {
                var box = start.getBoundingBox();
                int low = (-radius - 1) * 16, high = (radius + 1) * 16 + 15;
                WorldOracle.check(!start.isValid() || !box.intersects(low, low, high, high), "the structure that starts in " + pos + " was placed in part, but not saved");
            }
        }
        System.out.println("whole: " + level.dimension().identifier() + ", " + whole + " chunks saved like a real server does " + statuses + " " + kept + ", with " + kinds);
    }

    static Path apart(Path world, String suffix) throws Exception {
        Path copy = world.resolveSibling(world.getFileName() + suffix);
        try (var files = Files.walk(world)) {
            for (Path p : files.toList()) Files.copy(p, copy.resolve(world.relativize(p)));
        }
        CompoundTag level = NbtIo.readCompressed(copy.resolve("level.dat"), NbtAccounter.unlimitedHeap());
        CompoundTag data = level.getCompoundOrEmpty("Data");
        data.putBoolean("initialized", true);
        data.getCompoundOrEmpty("spawn").putIntArray("pos", new int[]{1000000, 100, 1000000});
        NbtIo.writeCompressed(level, copy.resolve("level.dat"));
        return copy;
    }

    static WorldOracle.Server start(Path world) throws Exception {
        LevelStorageSource source = LevelStorageSource.createDefault(world.getParent());
        LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess(world.getFileName().toString());
        PackRepository packs = ServerPacksSource.createPackRepository(access);
        WorldStem stem = WorldOracle.load(access, packs);
        WorldOracle.Server server = MinecraftServer.spin(thread -> new WorldOracle.Server(thread, access, packs, stem));
        while (!server.isReady() && server.getRunningThread().isAlive()) Thread.sleep(20);
        WorldOracle.check(server.isReady(), "the server didn't start");
        return server;
    }

    static void stop(WorldOracle.Server server) throws Exception {
        server.halt(false);
        server.getRunningThread().join(PATIENCE);
        WorldOracle.check(!server.crashed, "the server crashed");
        WorldOracle.check(!server.getRunningThread().isAlive(), "the server doesn't stop");
    }

    static void open(Path world, Consumer<WorldOracle.Server> work) throws Exception {
        WorldOracle.Server server = start(world);
        server.submit(() -> work.accept(server)).get(5, TimeUnit.MINUTES);
        stop(server);
    }

    static void live(Path world, int radius) throws Exception {
        WorldOracle.Server server = start(world);
        int start = server.submit(() -> {
            for (ServerLevel level : server.getAllLevels()) {
                for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) level.setChunkForced(x, z, true);
                for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) level.getChunk(x, z);
            }
            server.tickRateManager().requestGameToSprint(TICKS * 4);
            return server.getTickCount();
        }).get(5, TimeUnit.MINUTES);
        long limit = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        while (server.getTickCount() < start + TICKS && server.getRunningThread().isAlive() && System.nanoTime() < limit) Thread.sleep(10);
        WorldOracle.check(server.getTickCount() >= start + TICKS && !server.crashed, "the server stopped after " + (server.getTickCount() - start) + " ticks");
        server.submit(() -> {
            for (ServerLevel level : server.getAllLevels()) {
                int mobs = 0;
                for (Entity e : level.getAllEntities()) mobs++;
                System.out.println("whole: " + level.dimension().identifier() + ", " + mobs + " entities after " + TICKS + " ticks");
            }
        }).get(5, TimeUnit.MINUTES);
        stop(server);
    }

    static void again(Path world, int radius) throws Exception {
        WorldOracle.Server server = start(world);
        server.submit(() -> reread(server, radius)).get(5, TimeUnit.MINUTES);
        stop(server);
    }

    static void reread(WorldOracle.Server server, int radius) {
        for (ServerLevel level : server.getAllLevels()) {
            for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
                ChunkAccess c = level.getChunkSource().getChunk(x, z, ChunkStatus.EMPTY, true);
                WorldOracle.check(c.getPersistedStatus() == ChunkStatus.FULL && c.isLightCorrect(), "chunk " + x + " " + z + " was read again as " + c.getPersistedStatus());
                level.getChunk(x, z);
            }
        }
    }

    static void verify(Path world, int radius) throws Exception {
        Map<ResourceKey<net.minecraft.world.level.Level>, Map<ChunkPos, CompoundTag>> ours = new LinkedHashMap<>(), mobs = new LinkedHashMap<>();
        for (ResourceKey<net.minecraft.world.level.Level> level : WorldOracle.levels()) {
            Path folder = world.resolve("dimensions/minecraft").resolve(level.identifier().getPath());
            ours.put(level, read(folder.resolve("region")));
            mobs.put(level, read(folder.resolve("entities")));
        }
        Path empty = WorldOracle.emptyCopy(world);
        Path continued = apart(world, "-continued");
        Map<Place, CompoundTag> made = new LinkedHashMap<>();
        Map<Place, CompoundTag> lit = new LinkedHashMap<>();
        int wide = radius + AROUND;
        open(empty, server -> ours.forEach((key, chunks) -> {
            ServerLevel level = server.getLevel(key);
            decorate(level, radius);
            light(level, radius);
            compare(level, chunks, mobs.get(key), radius);
            decorate(level, wide);
            for (int z = -wide - 2; z <= wide + 2; z++) for (int x = -wide - 2; x <= wide + 2; x++) made.put(new Place(key, new ChunkPos(x, z)), saved(level, x, z));
            finish(level, wide, lit::put);
        }));
        agreed();
        open(continued, server -> {
            for (ResourceKey<net.minecraft.world.level.Level> key : ours.keySet()) {
                light(server.getLevel(key), radius);
                decorate(server.getLevel(key), wide);
            }
            made.forEach((place, tag) -> equal(reread(tag), reread(saved(server.getLevel(place.level()), place.pos().x(), place.pos().z())),
                "chunk " + place.pos() + " of " + place.level().identifier() + ", in the world that a server went on with, "));
            for (ResourceKey<net.minecraft.world.level.Level> key : ours.keySet()) {
                finish(server.getLevel(key), wide, (place, all) -> same(lit.get(place), all, "finished chunk " + place.pos() + " of " + key.identifier() + ", in the world that a server went on with, "));
            }
        });
        agreed();
        System.out.println("whole: " + made.size() + " chunks equal when a server goes on around the saved ones");
        COMPLAINTS.clear();
        live(world, radius);
        quiet("of the server that opened the world");
        again(world, radius);
        quiet("of the server that read the world again");
    }

    public static void main(String[] args) {
        try {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            listen();
            for (int i = 0; i < args.length; i += 2) verify(Path.of(args[i]).toAbsolutePath(), Integer.parseInt(args[i + 1]));
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}
