// Checks that Crimson opens the worlds of a real server without network and writes them again without losing anything.
// Arguments: the program, the game's data, then an empty world folder with its settings, which is changed.
// A server first makes the world: it lives for some ticks in three dimensions, with chests and signs filled, entities moved and mounted, liquids
// flowing, ticks waiting at every priority and a player. It leaves chunks at every status around. Then fields that nobody knows are added everywhere,
// and chunks are compressed in every way the game reads, one too large for its region file.
// `crimson resave` must give back every field of every chunk, entity, player and level file, with its time, and every other file as it was.
// Worlds of another version, damaged or already open must be refused and stay as they were, and so must a world whose saving is killed at any moment.
// A real server then opens the world and must see the same as in the copy that Crimson never touched, without a warning.
import com.mojang.authlib.GameProfile;
import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.*;
import java.util.zip.GZIPOutputStream;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.jpountz.lz4.LZ4BlockOutputStream;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.*;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.ticks.*;

class SaveOracle {
    static final int LIVED = 60;
    static final int KILLS = 6;
    static final String[] OVERWORLD = {
        "setblock 3 100 3 chest[facing=east]{Items:[{Slot:0b,id:\"minecraft:diamond_sword\",count:1,components:{\"minecraft:enchantments\":{\"minecraft:sharpness\":5}}},{Slot:13b,id:\"minecraft:bread\",count:64}]}",
        "setblock 4 100 3 barrel{Items:[{Slot:5b,id:\"minecraft:shulker_box\",count:1,components:{\"minecraft:container\":[{slot:3,item:{id:\"minecraft:elytra\",count:1}}]}}]}",
        "setblock 5 100 3 furnace[lit=true]{Items:[{Slot:0b,id:\"minecraft:raw_iron\",count:12},{Slot:1b,id:\"minecraft:coal\",count:3}]}",
        "setblock 6 100 3 oak_sign[rotation=5]{front_text:{messages:[\"é ☃ 𝄞\",\"b\",\"\",\"\"]}}",
        "setblock 7 100 3 spawner{SpawnData:{entity:{id:\"minecraft:zombie\"}}}",
        "setblock 8 120 8 water", "setblock 2 120 12 lava", "fill 20 90 20 28 96 28 minecraft:tnt", "setblock 17 130 17 sand",
        "fill -14 110 -14 -3 110 -3 stone", "setblock -10 111 -10 redstone_block", "setblock -9 111 -10 repeater[facing=west,delay=4]",
        "setblock -8 111 -10 redstone_lamp", "setblock -5 111 -5 jukebox", "setblock -6 111 -5 oak_leaves[distance=7]",
        "fillbiome 0 90 0 15 110 15 minecraft:cherry_grove", "fillbiome 0 0 0 15 89 15 minecraft:jagged_peaks",
        "fillbiome 0 0 16 15 89 31 minecraft:warm_ocean", "summon minecraft:pig 9 101 9 {CustomName:\"Piggy\",PersistenceRequired:1b}",
        "summon minecraft:minecart -10 115 -8 {NoGravity:1b,Passengers:[{id:\"minecraft:villager\",VillagerData:{profession:\"minecraft:farmer\",level:3,type:\"minecraft:plains\"}}]}",
        "summon minecraft:item -6 113 -8 {Item:{id:\"minecraft:emerald\",count:7}}", "summon minecraft:armor_stand 12 101 12 {equipment:{head:{id:\"minecraft:diamond_helmet\",count:1}}}",
        "teleport @e[type=minecraft:pig] 40 130 9",
        "summon minecraft:armor_stand 20 20 5 {NoGravity:1b}", "summon minecraft:armor_stand -10 20 20 {NoGravity:1b}", "scoreboard objectives add seen dummy", "time set 13000", "weather rain", "gamerule random_tick_speed 30",
    };
    static final String[] NETHER = {"setblock 3 60 3 chest{LootTable:\"minecraft:chests/nether_bridge\",LootTableSeed:7L}", "setblock 5 100 5 lava", "fill 0 26 0 15 40 15 netherrack", "summon minecraft:strider 6 70 6"};
    static final String[] END = {"fill 0 60 0 8 60 8 end_stone", "setblock 4 61 4 ender_chest", "summon minecraft:shulker 5 61 5 {Color:3b}", "setblock 0 80 0 water"};

    static Path crimson, data;

    record Run(int code, String text) {}

    static Run run(Path world, String... more) throws Exception {
        List<String> command = new ArrayList<>(List.of(crimson.toString(), more.length == 0 ? "resave" : more[0], data.toString(), world.toString()));
        command.addAll(Arrays.asList(more).subList(Math.min(1, more.length), more.length));
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        String text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Run(p.waitFor(), text);
    }

    static void command(WorldOracle.Server server, ServerLevel level, String text) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), text);
    }

    static void live(Path world) throws Exception {
        WorldOracle.Server server = WholeOracle.start(world);
        int start = server.submit(() -> {
            for (ServerLevel level : server.getAllLevels()) {
                int radius = level.dimension() == net.minecraft.world.level.Level.OVERWORLD ? 1 : 0;
                for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
                    level.setChunkForced(x, z, true);
                    level.getChunk(x, z);
                }
            }
            Map<ResourceKey<net.minecraft.world.level.Level>, String[]> all = Map.of(
                net.minecraft.world.level.Level.OVERWORLD, OVERWORLD, net.minecraft.world.level.Level.NETHER, NETHER, net.minecraft.world.level.Level.END, END);
            for (ServerLevel level : server.getAllLevels()) for (String text : all.get(level.dimension())) command(server, level, text);
            return server.getTickCount();
        }).get(5, TimeUnit.MINUTES);
        long limit = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        while (server.getTickCount() < start + LIVED && !server.crashed && System.nanoTime() < limit) Thread.sleep(10);
        WorldOracle.check(server.getTickCount() >= start + LIVED && !server.crashed, "the server didn't live");
        server.submit(() -> {
            ServerLevel level = server.overworld();
            int at = 0;
            for (TickPriority priority : TickPriority.values()) {
                level.scheduleTick(new BlockPos(at++, 100, 9), Blocks.STONE, 500 - at, priority);
                level.scheduleTick(new BlockPos(at++, 100, 9), Fluids.FLOWING_WATER, 300 + at, priority);
            }
            level.setBlock(new BlockPos(1, 140, 1), Blocks.WATER.defaultBlockState(), 3);
            level.setBlock(new BlockPos(14, 140, 1), Blocks.GRAVEL.defaultBlockState(), 3);
            ServerPlayer player = new ServerPlayer(server, level, new GameProfile(new UUID(7, 11), "Someone"), ClientInformation.createDefault());
            player.setPos(8.5, 101, 8.5);
            player.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, 3));
            PlayerDataStorage storage = WholeOracle.field(server.getPlayerList(), PlayerList.class, "playerIo");
            storage.save(player);
            storage.save(player);
            for (ServerLevel own : server.getAllLevels()) for (long chunk : own.getForceLoadedChunks().toLongArray()) own.setChunkForced(ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false);
        }).get(1, TimeUnit.MINUTES);
        WholeOracle.stop(server);
    }

    static List<Path> files(Path world, String end) throws IOException {
        try (var all = Files.walk(world)) {
            return all.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(end)).sorted().toList();
        }
    }

    static CompoundTag strange(int n) {
        CompoundTag out = new CompoundTag();
        out.putString("text", "é\0☃𝄞" + n);
        out.putFloat("nan", Float.intBitsToFloat(0x7FC12345));
        ListTag list = new ListTag();
        list.add(IntTag.valueOf(n));
        list.add(StringTag.valueOf("mixed"));
        list.add(new CompoundTag());
        out.put("list", list);
        out.putByteArray("bytes", new byte[]{1, -1});
        return out;
    }

    static byte[] packed(CompoundTag tag, int kind) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        OutputStream wrapped = kind == 1 ? new GZIPOutputStream(bytes) : kind == 3 ? bytes : new LZ4BlockOutputStream(bytes);
        try (DataOutputStream out = new DataOutputStream(wrapped)) { NbtIo.write(tag, out); }
        return bytes.toByteArray();
    }

    static void repack(Path file, int index, byte[] stream, int kind) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "rw")) {
            int first = (int) (f.length() / 4096), count = (stream.length + 5 + 4095) / 4096;
            if (count > 255) return;
            f.setLength((first + count) * 4096L);
            f.seek(first * 4096L);
            f.writeInt(stream.length + 1);
            f.writeByte(kind);
            f.write(stream);
            f.seek(index * 4L);
            f.writeInt(first << 8 | count);
        }
    }

    static void mark(Path world) throws Exception {
        for (String kind : new String[]{"region", "entities"}) for (String dimension : new String[]{"overworld", "the_nether", "the_end"}) {
            Path folder = world.resolve("dimensions/minecraft").resolve(dimension).resolve(kind);
            if (!Files.exists(folder)) continue;
            int n = 0;
            Map<ChunkPos, CompoundTag> chunks = WholeOracle.read(folder);
            try (RegionFileStorage storage = WorldOracle.regions(folder)) {
                for (var e : chunks.entrySet()) {
                    CompoundTag tag = e.getValue();
                    tag.put("someone:strange", strange(n++));
                    for (String list : new String[]{"sections", "block_entities", "block_ticks", "fluid_ticks", "Entities", "entities"}) {
                        for (Tag t : tag.getListOrEmpty(list)) ((CompoundTag) t).put("someone:own", strange(n));
                    }
                    for (Tag t : tag.getListOrEmpty("sections")) ((CompoundTag) t).getCompound("block_states").ifPresent(c -> c.putInt("someone:more", 3));
                    tag.getCompound("Heightmaps").ifPresent(c -> c.putLongArray("SOMEONE", new long[]{1, 2}));
                    if (e.getKey().equals(new ChunkPos(1, 1)) && kind.equals("region")) {
                        byte[] noise = new byte[3000000];
                        new Random(1).nextBytes(noise);
                        tag.putByteArray("someone:large", noise);
                    }
                    storage.write(e.getKey(), tag);
                }
            }
            for (var e : chunks.entrySet()) {
                int kindOf = Math.floorMod(e.getKey().x() * 3 + e.getKey().z(), 4) + 1;
                if (kindOf == 2 || e.getValue().contains("someone:large")) continue;
                Path file = folder.resolve("r." + (e.getKey().x() >> 5) + "." + (e.getKey().z() >> 5) + ".mca");
                repack(file, (e.getKey().x() & 31) + (e.getKey().z() & 31) * 32, packed(e.getValue(), kindOf), kindOf);
            }
        }
        for (Path file : files(world, ".dat")) {
            if (!file.endsWith("level.dat") && !file.endsWith("world_gen_settings.dat") && !file.toString().contains("players")) continue;
            CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            (file.endsWith("level.dat") ? tag.getCompoundOrEmpty("Data") : tag).put("someone:strange", strange(9));
            NbtIo.writeCompressed(tag, file);
        }
    }

    static Path copy(Path world, String suffix) throws Exception {
        Path copy = world.resolveSibling(world.getFileName() + suffix);
        remove(copy);
        try (var all = Files.walk(world)) {
            for (Path p : all.toList()) Files.copy(p, copy.resolve(world.relativize(p)));
        }
        return copy;
    }

    static void remove(Path folder) throws IOException {
        if (!Files.exists(folder)) return;
        try (var all = Files.walk(folder)) {
            for (Path p : all.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    static Map<String, String> content(Path world) throws Exception {
        Map<String, String> out = new TreeMap<>();
        for (Path file : files(world, "")) {
            if (file.endsWith("session.lock")) continue;
            out.put(world.relativize(file).toString(), HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));
        }
        return out;
    }

    static int[] times(Path file) throws IOException {
        java.nio.IntBuffer all = java.nio.ByteBuffer.wrap(Files.readAllBytes(file)).asIntBuffer();
        int[] out = new int[1024];
        for (int i = 0; i < 1024; i++) out[i] = all.get(i) == 0 ? 0 : all.get(1024 + i);
        return out;
    }

    static int same(Path before, Path after, boolean whole) throws Exception { return same(before, after, whole, false); }

    static int same(Path before, Path after, boolean whole, boolean again) throws Exception {
        Set<String> names = new TreeSet<>(content(before).keySet()), found = new TreeSet<>(content(after).keySet());
        int fields = 0;
        for (String name : names) {
            WorldOracle.check(found.contains(name), name + " was lost");
            Path a = before.resolve(name), b = after.resolve(name);
            if (name.endsWith(".mca") && !name.contains("poi")) {
                WorldOracle.check(Arrays.equals(times(a), times(b)), "the times of " + name + " changed");
            } else if (name.endsWith("level.dat") || name.endsWith("world_gen_settings.dat") || name.startsWith("players/data/") && name.endsWith(".dat")) {
                CompoundTag tag = NbtIo.readCompressed(b, NbtAccounter.unlimitedHeap());
                WholeOracle.same(NbtIo.readCompressed(a, NbtAccounter.unlimitedHeap()), tag, name);
                fields += count(tag);
                Path old = b.resolveSibling(b.getFileName() + "_old");
                if (whole && !again) WorldOracle.check(Files.mismatch(a, old) == -1, name + "_old isn't the file before");
                if (again) WholeOracle.same(NbtIo.readCompressed(a, NbtAccounter.unlimitedHeap()), NbtIo.readCompressed(old, NbtAccounter.unlimitedHeap()), name + "_old ");
            } else if (!name.endsWith("_old") && !name.endsWith(".mcc")) WorldOracle.check(Files.mismatch(a, b) == -1, name + " changed");
        }
        for (String name : found) WorldOracle.check(names.contains(name) || name.endsWith("_old") || !whole && name.endsWith(".crimson-new"), name + " wasn't there");
        for (String kind : new String[]{"region", "entities"}) for (String dimension : new String[]{"overworld", "the_nether", "the_end"}) {
            Path folder = Path.of("dimensions/minecraft", dimension, kind);
            if (!Files.exists(before.resolve(folder))) continue;
            Map<ChunkPos, CompoundTag> a = WholeOracle.read(before.resolve(folder)), b = WholeOracle.read(after.resolve(folder));
            WorldOracle.same(a.keySet(), b.keySet(), "chunks of " + folder);
            for (ChunkPos pos : a.keySet()) {
                WholeOracle.same(a.get(pos), b.get(pos), folder + " " + pos + " ");
                fields += count(b.get(pos));
            }
        }
        WholeOracle.agreed();
        return fields;
    }

    static int count(Tag tag) {
        if (tag instanceof CompoundTag c) return c.values().stream().mapToInt(SaveOracle::count).sum();
        if (tag instanceof ListTag l) return l.stream().mapToInt(SaveOracle::count).sum();
        return tag instanceof LongArrayTag a ? a.getAsLongArray().length : 1;
    }

    static void refused(Path world, String why, String said) throws Exception {
        Map<String, String> before = content(world);
        Run r = run(world);
        WorldOracle.check(r.code() == 1 && r.text().startsWith("crimson: ") && r.text().contains(said), why + " wasn't refused as it should: " + r);
        WorldOracle.check(before.equals(content(world)), why + " was changed");
    }

    static void edit(Path file, Consumer<CompoundTag> work) throws IOException {
        CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        work.accept(tag);
        NbtIo.writeCompressed(tag, file);
    }

    static void editChunk(Path world, String kind, Consumer<CompoundTag> work) throws Exception {
        try (RegionFileStorage storage = WorldOracle.regions(world.resolve("dimensions/minecraft/overworld").resolve(kind))) {
            CompoundTag tag = storage.read(new ChunkPos(0, 0));
            work.accept(tag);
            storage.write(new ChunkPos(0, 0), tag);
        }
    }

    interface Damage { void to(Path world) throws Exception; }

    static void refusals(Path world) throws Exception {
        Map<String, Damage> all = new LinkedHashMap<>();
        Consumer<CompoundTag> older = tag -> tag.putInt("DataVersion", 4903);
        all.put("an older level.dat|4903", w -> edit(w.resolve("level.dat"), tag -> older.accept(tag.getCompoundOrEmpty("Data"))));
        all.put("newer settings|5024", w -> edit(w.resolve("data/minecraft/world_gen_settings.dat"), tag -> tag.putInt("DataVersion", 5024)));
        all.put("an older player|4903", w -> edit(files(w.resolve("players/data"), ".dat").getFirst(), older));
        all.put("an older chunk|4903", w -> editChunk(w, "region", older));
        all.put("older entities|4903", w -> editChunk(w, "entities", older));
        all.put("a chunk without version|no data version", w -> editChunk(w, "region", tag -> tag.remove("DataVersion")));
        all.put("an unknown block|doesn't know", w -> editChunk(w, "region", tag -> ((ListTag) ((CompoundTag) tag.getListOrEmpty("sections").get(3)).getCompoundOrEmpty("block_states").get("palette")).set(0, StringTag.valueOf("someone:block"))));
        all.put("an unknown property|doesn't know", w -> editChunk(w, "region", tag -> {
            CompoundTag state = new CompoundTag(), properties = new CompoundTag();
            properties.putString("axis", "w");
            state.putString("id", "minecraft:oak_log");
            state.put("properties", properties);
            ((ListTag) ((CompoundTag) tag.getListOrEmpty("sections").get(3)).getCompoundOrEmpty("block_states").get("palette")).set(0, state);
        }));
        all.put("a cut region|is cut", w -> {
            Path file = w.resolve("dimensions/minecraft/overworld/region/r.0.0.mca");
            try (FileChannel c = FileChannel.open(file, StandardOpenOption.WRITE)) { c.truncate(c.size() - 9000); }
        });
        all.put("a damaged stream|be decompressed", w -> {
            Path file = w.resolve("dimensions/minecraft/overworld/region/r.0.0.mca");
            byte[] bytes = Files.readAllBytes(file);
            int first = java.nio.ByteBuffer.wrap(bytes).getInt(0) >>> 8;
            for (int i = 500; i < 540; i++) bytes[first * 4096 + i] ^= 0x55;
            Files.write(file, bytes);
        });
        all.put("a lost large chunk|lost its own file", w -> Files.delete(w.resolve("dimensions/minecraft/overworld/region/c.1.1.mcc")));
        for (var e : all.entrySet()) {
            String[] names = e.getKey().split("\\|");
            Path damaged = copy(world, "-damaged");
            e.getValue().to(damaged);
            refused(damaged, names[0], names[1]);
        }
        try (var held = net.minecraft.util.DirectoryLock.create(world)) {
            refused(world, "a world open in the game", "already open");
        }
        Path held = copy(world, "-damaged");
        Process holder = new ProcessBuilder(crimson.toString(), "parity-hold", held.toString()).start();
        WorldOracle.same('h', (char) holder.getInputStream().read(), "holding a world");
        refused(held, "a world open in Crimson", "already open");
        try (var lock = net.minecraft.util.DirectoryLock.create(held)) {
            throw new IllegalStateException("the game opened a world that Crimson holds");
        } catch (net.minecraft.util.DirectoryLock.LockException expected) {
            WorldOracle.check(net.minecraft.util.DirectoryLock.isLocked(held), "the game doesn't see the lock");
        }
        holder.destroyForcibly().waitFor();
        WorldOracle.same(0, run(held).code(), "opening a world that a killed Crimson held");
        remove(held);
        System.out.println("save: " + all.size() + " other or damaged worlds refused and left as they were, and worlds already open");
    }

    static void kills(Path world) throws Exception {
        long whole = System.nanoTime();
        Path target = copy(world, "-killed");
        WorldOracle.same(0, run(target).code(), "resaving");
        whole = System.nanoTime() - whole;
        int early = 0, left = 0;
        for (int i = 0; i < KILLS; i++) {
            target = copy(world, "-killed");
            Process p = new ProcessBuilder(crimson.toString(), "resave", data.toString(), target.toString()).redirectErrorStream(true).start();
            if (i < KILLS / 2) Thread.sleep(TimeUnit.NANOSECONDS.toMillis(whole * i / (KILLS / 2)));
            else {
                Path sign = target.resolve(i % 2 == 0 ? "level.dat.crimson-new" : "level.dat_old");
                while (p.isAlive() && !Files.exists(sign)) Thread.onSpinWait();
            }
            if (p.isAlive()) early++;
            p.destroyForcibly().waitFor();
            if (!files(target, ".crimson-new").isEmpty()) left++;
            same(world, target, false);
            WorldOracle.same(0, run(target).code(), "resaving after a crash");
            same(world, target, true, true);
        }
        remove(target);
        WorldOracle.check(early > KILLS / 3 && left > 0, "only " + early + " savings were killed in time");
        System.out.println("save: " + early + " savings killed on the way, " + left + " with files left, and no file was damaged");
    }

    static Map<String, CompoundTag> seen(Path world) throws Exception {
        Map<String, CompoundTag> out = new TreeMap<>();
        WholeOracle.open(world, server -> {
            for (ServerLevel level : server.getAllLevels()) for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                String what = level.dimension().identifier() + " " + x + " " + z;
                level.getChunk(x, z);
                out.put(what, WholeOracle.saved(level, x, z));
                out.put(what + " mobs", WholeOracle.known(WholeOracle.mobs(level, x, z)));
            }
        });
        return out;
    }

    static Path crowd(Path world) throws Exception {
        Path out = copy(world, "-crowd");
        WholeOracle.open(out, server -> {
            for (ServerLevel level : server.getAllLevels()) for (int i = 0; i < 3; i++) {
                level.getChunk(0, 0);
                command(server, level, "fill 0 " + (100 + i * 11) + " 0 15 " + (102 + i * 11) + " 11 minecraft:barrel");
            }
        });
        WholeOracle.open(out, server -> {
            server.overworld().getChunk(0, 0);
            for (String text : new String[]{"0 -48 0 15 -41 11 minecraft:oak_fence", "0 -40 0 15 -36 11 minecraft:redstone_wire", "0 -32 0 15 -25 11 minecraft:water", "0 -16 0 15 -9 11 minecraft:torch"})
                command(server, server.overworld(), "fill " + text + " strict");
        });
        RandomSource random = RandomSource.create(5);
        String[] blocks = {"minecraft:stone", "minecraft:water", "minecraft:repeater"}, fluids = {"minecraft:water", "minecraft:flowing_lava"};
        for (String name : new String[]{"overworld", "the_nether", "the_end"}) try (RegionFileStorage storage = WorldOracle.regions(out.resolve("dimensions/minecraft").resolve(name).resolve("region"))) {
            CompoundTag tag = storage.read(ChunkPos.ZERO);
            ListTag entities = tag.getListOrEmpty("block_entities"), mixed = new ListTag();
            for (Tag t : entities) mixed.add(random.nextInt(mixed.size() + 1), t);
            for (Tag t : mixed) ((CompoundTag) t).putBoolean("keepPacked", random.nextInt(3) > 0);
            for (int i = 0; i < 9; i++) {
                CompoundTag twice = (CompoundTag) mixed.get(i * 5).copy();
                twice.putBoolean("keepPacked", i % 2 == 0);
                twice.putInt("x", twice.getIntOr("x", 0) + (i % 3 - 1) * 16);
                mixed.add(twice);
            }
            tag.put("block_entities", mixed);
            ListTag updates = new ListTag();
            for (int section = 0; section < 8; section++) {
                ListTag own = new ListTag();
                for (int i = random.nextInt(9) - 2; i > 0; i--) own.add(ShortTag.valueOf((short) random.nextInt(i % 3 == 0 ? 65536 : 4096)));
                updates.add(own);
            }
            ListTag soaked = new ListTag();
            if (name.equals("overworld")) for (int section = 1; section < 4; section++) for (int i = 0; i < 60; i++) {
                int at = random.nextInt(12) << 8 | random.nextInt(12) << 4 | random.nextInt(16);
                updates.getListOrEmpty(section).add(ShortTag.valueOf((short) at));
                if (section == 2 && i % 2 == 0) soaked.add(StringTag.valueOf((at & 15) + " " + (-32 + (at >> 4 & 15)) + " " + (at >> 8)));
            }
            tag.put("PostProcessing", updates);
            for (String kind : new String[]{"block_ticks", "fluid_ticks"}) {
                ListTag ticks = new ListTag();
                Set<String> asked = new HashSet<>();
                if (kind.equals("fluid_ticks")) for (Tag t : soaked) {
                    String[] at = t.asString().orElseThrow().split(" ");
                    if (!asked.add(String.join(",", at))) continue;
                    CompoundTag tick = new CompoundTag();
                    tick.putString("i", "minecraft:water");
                    for (int i = 0; i < 3; i++) tick.putInt("xyz".substring(i, i + 1), Integer.parseInt(at[i]));
                    tick.putInt("t", 40);
                    tick.putInt("p", 1);
                    ticks.add(tick);
                }
                for (int i = 0; i < 150; i++) {
                    CompoundTag tick = new CompoundTag();
                    tick.putString("i", kind.equals("block_ticks") ? blocks[random.nextInt(3)] : fluids[random.nextInt(2)]);
                    tick.putInt("x", random.nextInt(18) - 1);
                    tick.putInt("y", random.nextInt(4) * 9);
                    tick.putInt("z", random.nextInt(18) - 1);
                    tick.putInt("t", i % 50 == 0 ? Integer.MIN_VALUE + i : random.nextInt(9) - 4);
                    tick.putInt("p", random.nextInt(7) - 3);
                    if (asked.add(tick.getStringOr("i", "") + tick.get("x") + "," + tick.get("y") + "," + tick.get("z")) || !name.equals("overworld")) ticks.add(tick);
                }
                tag.put(kind, ticks);
            }
            storage.write(ChunkPos.ZERO, tag);
        }
        return out;
    }

    static String spot(BlockPos p) { return p.getX() + " " + p.getY() + " " + p.getZ(); }

    static <T> void ticks(StringBuilder out, String name, LevelChunkTicks<T> ticks, Function<T, Object> key, long now) {
        List<SavedTick<T>> again = ticks.pack(now + 7);
        for (ScheduledTick<T> t = ticks.poll(); t != null; t = ticks.poll())
            out.append(name + " " + key.apply(t.type()) + " " + spot(t.pos()) + " " + t.triggerTick() + " " + t.priority().getValue() + " " + t.subTickOrder() + "\n");
        for (SavedTick<T> t : again) out.append(name + " again " + key.apply(t.type()) + " " + spot(t.pos()) + " " + t.delay() + " " + t.priority().getValue() + "\n");
    }

    static void wakes(Path world) throws Exception {
        Path crowd = crowd(world), living = copy(crowd, "-living");
        arrives(living);
        remove(living);
        int[] lines = {0};
        long now = 123456789012L;
        for (String name : new String[]{"overworld", "the_nether", "the_end"}) {
            String ours = run(crowd, "parity-wake", "minecraft:" + name, String.valueOf(now)).text();
            Set<ChunkPos> full = new TreeSet<>(Comparator.comparingInt(ChunkPos::x).thenComparingInt(ChunkPos::z));
            WholeOracle.read(crowd.resolve("dimensions/minecraft").resolve(name).resolve("region")).forEach((pos, tag) -> {
                if (tag.getStringOr("Status", "").equals("minecraft:full")) full.add(pos);
            });
            StringBuilder theirs = new StringBuilder();
            WholeOracle.open(crowd, server -> {
                ServerLevel level = WorldOracle.levels().stream().filter(k -> k.identifier().getPath().equals(name)).map(server::getLevel).findFirst().orElseThrow();
                for (ChunkPos pos : full) {
                    LevelChunk chunk = level.getChunk(pos.x(), pos.z());
                    theirs.append("chunk " + pos.x() + " " + pos.z() + "\n");
                    ShortList[] updates = chunk.getPostProcessing();
                    for (int i = 0; i < updates.length; i++) if (updates[i] != null) {
                        for (short v : updates[i]) theirs.append("update " + spot(ProtoChunk.unpackOffsetCoordinates(v, chunk.getSectionYFromSectionIndex(i), pos)) + "\n");
                        updates[i] = null;
                    }
                    for (BlockPos p : chunk.getBlockEntities().keySet()) theirs.append("loaded " + spot(p) + "\n");
                    chunk.unpackTicks(now);
                    ticks(theirs, "block", WholeOracle.<LevelChunkTicks<Block>>field(chunk, LevelChunk.class, "blockTicks"), BuiltInRegistries.BLOCK::getKey, now);
                    ticks(theirs, "fluid", WholeOracle.<LevelChunkTicks<Fluid>>field(chunk, LevelChunk.class, "fluidTicks"), BuiltInRegistries.FLUID::getKey, now);
                    Map<BlockPos, BlockEntity> present = new HashMap<>(chunk.getBlockEntities()) {
                        @Override public BlockEntity put(BlockPos p, BlockEntity e) {
                            theirs.append("pending " + spot(p) + "\n");
                            return super.put(p, e);
                        }
                    };
                    try {
                        java.lang.reflect.Field f = ChunkAccess.class.getDeclaredField("blockEntities");
                        f.setAccessible(true);
                        f.set(chunk, present);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                    chunk.postProcessGeneration(level);
                }
            });
            String[] a = theirs.toString().split("\n"), b = ours.split("\n");
            for (int i = 0; i < Math.min(a.length, b.length); i++) WorldOracle.same(a[i], b[i], "waking up in " + name + ", line " + i);
            WorldOracle.same(a.length, b.length, "waking up in " + name);
            lines[0] += a.length;
        }
        remove(crowd);
        WholeOracle.COMPLAINTS.clear();
        System.out.println("save: chunks wake up in the order of the game, " + lines[0] + " updates, block entities and ticks");
    }

    static <T> void waiting(StringBuilder out, String name, Collection<LevelChunk> chunks, Function<LevelChunk, LevelChunkTicks<T>> own, Function<T, Object> key, long now) {
        for (LevelChunk chunk : chunks) own.apply(chunk).getAll().sorted(ScheduledTick.DRAIN_ORDER).forEach(t ->
            out.append(name + " " + key.apply(t.type()) + " " + spot(t.pos()) + " " + (t.triggerTick() - now) + " " + t.priority().getValue() + "\n"));
    }

    static void arrives(Path world) throws Exception {
        String[] ours = run(world, "parity-arrive").text().split("\n");
        Set<ChunkPos> full = new TreeSet<>(Comparator.comparingInt(ChunkPos::x).thenComparingInt(ChunkPos::z));
        WholeOracle.read(world.resolve("dimensions/minecraft/overworld/region")).forEach((pos, tag) -> {
            if (tag.getStringOr("Status", "").equals("minecraft:full")) full.add(pos);
        });
        StringBuilder theirs = new StringBuilder();
        WholeOracle.open(world, server -> {
            ServerLevel level = server.overworld();
            long now = level.getGameTime();
            Map<ChunkPos, LevelChunk> chunks = new LinkedHashMap<>();
            for (ChunkPos pos : full) chunks.put(pos, level.getChunk(pos.x(), pos.z()));
            Map<ChunkPos, int[]> before = new HashMap<>();
            chunks.forEach((pos, chunk) -> before.put(pos, blocks(chunk)));
            chunks.forEach((pos, chunk) -> {
                if (!ChunkPos.rangeClosed(pos, 1).allMatch(full::contains)) return;
                theirs.append("awake " + pos.x() + " " + pos.z() + "\n");
                chunk.postProcessGeneration(level);
                chunk.unpackTicks(now);
            });
            chunks.forEach((pos, chunk) -> {
                int[] was = before.get(pos), is = blocks(chunk);
                int height = is.length / 256;
                for (int i = 0; i < is.length; i++) if (was[i] != is[i]) {
                    theirs.append("changed " + spot(pos.getBlockAt(i / height % 16, level.getMinY() + i % height, i / height / 16)) + " " + is[i] + "\n");
                }
            });
            waiting(theirs, "block", chunks.values(), c -> WholeOracle.<LevelChunkTicks<Block>>field(c, LevelChunk.class, "blockTicks"), BuiltInRegistries.BLOCK::getKey, now);
            waiting(theirs, "fluid", chunks.values(), c -> WholeOracle.<LevelChunkTicks<Fluid>>field(c, LevelChunk.class, "fluidTicks"), BuiltInRegistries.FLUID::getKey, now);
        });
        String[] all = theirs.toString().split("\n");
        for (int i = 0; i < Math.min(all.length, ours.length); i++) WorldOracle.same(all[i], ours[i], "living after waking up, line " + i);
        WorldOracle.same(all.length, ours.length, "living after waking up");
        WorldOracle.check(all.length > 200, "hardly anything woke up");
        System.out.println("save: chunks that wake up in the living world do the same, " + all.length + " changes and ticks");
    }

    static int[] blocks(LevelChunk chunk) {
        int height = chunk.getHeight();
        int[] out = new int[height * 256];
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < out.length; i++) out[i] = Block.getId(chunk.getBlockState(p.set(i / height % 16, chunk.getMinY() + i % height, i / height / 16)));
        return out;
    }

    static void around(int radius, Consumer<ChunkPos> work) {
        for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) work.accept(new ChunkPos(WholeOracle.at.x() + x, WholeOracle.at.z() + z));
    }

    static void goOn(ServerLevel level, Map<ChunkPos, CompoundTag> saved, int radius) {
        ServerChunkCache source = level.getChunkSource();
        around(radius + 1, pos -> {
            if (!SerializableChunkData.getChunkStatusFromTag(saved.get(pos)).isOrAfter(ChunkStatus.INITIALIZE_LIGHT)) return;
            source.getChunk(pos.x(), pos.z(), ChunkStatus.INITIALIZE_LIGHT, true);
            WholeOracle.settle(level);
        });
        BiomeTies.fresh(level, radius + 2);
        around(radius + 1, pos -> source.getChunk(pos.x(), pos.z(), ChunkStatus.FEATURES, true));
        WholeOracle.settle(level);
        for (ChunkStatus status : new ChunkStatus[]{ChunkStatus.INITIALIZE_LIGHT, ChunkStatus.FULL}) around(status == ChunkStatus.FULL ? radius : radius + 1, pos -> {
            source.getChunk(pos.x(), pos.z(), status, true);
            WholeOracle.settle(level);
        });
    }

    static CompoundTag status(CompoundTag chunk) {
        CompoundTag out = new CompoundTag();
        out.putString("Status", chunk.getStringOr("Status", ""));
        return out;
    }

    static CompoundTag references(CompoundTag chunk) { return chunk.getCompoundOrEmpty("structures").getCompoundOrEmpty("References"); }

    static void pierce(Path folder) throws Exception {
        Set<ChunkPos> chunks = WholeOracle.read(folder).keySet();
        for (ChunkPos pos : chunks) {
            if (Math.floorMod(pos.x() * 5 + pos.z() * 3, 7) != 5) continue;
            try (RandomAccessFile f = new RandomAccessFile(folder.resolve("r." + (pos.x() >> 5) + "." + (pos.z() >> 5) + ".mca").toFile(), "rw")) {
                for (int table = 0; table < 8192; table += 4096) {
                    f.seek(table + ((pos.x() & 31) + (pos.z() & 31) * 32) * 4L);
                    f.writeInt(0);
                }
            }
        }
        Set<ChunkPos> homes = WholeOracle.read(folder.resolveSibling("entities")).keySet();
        try (RegionFileStorage storage = WorldOracle.regions(folder)) {
            for (ChunkPos pos : chunks) {
                int kind = Math.floorMod(pos.x() * 5 + pos.z() * 3, 7);
                CompoundTag tag = kind == 1 || kind == 3 ? storage.read(pos) : null;
                if (tag == null || homes.contains(pos) || !tag.getStringOr("Status", "").equals("minecraft:full")) continue;
                tag.putString("Status", kind == 1 ? "minecraft:spawn" : "minecraft:initialize_light");
                tag.put("entities", new ListTag());
                CompoundTag tick = new CompoundTag();
                tick.putString("i", "minecraft:stone");
                tick.putInt("x", pos.getMinBlockX());
                tick.putInt("y", 100);
                tick.putInt("z", pos.getMinBlockZ());
                tick.putInt("t", 17);
                tick.putInt("p", -3);
                tag.getListOrEmpty("block_ticks").add(tick);
                CompoundTag maps = tag.getCompoundOrEmpty("Heightmaps");
                for (String map : new String[]{"WORLD_SURFACE", "OCEAN_FLOOR"}) maps.put(map + "_WG", maps.get(map).copy());
                storage.write(pos, tag);
            }
        }
    }

    static void continues(Path world, String name, int x, int z, int radius, boolean holes) throws Exception {
        WholeOracle.at = new ChunkPos(x, z);
        if (holes) {
            world = copy(world, "-holes");
            pierce(world.resolve("dimensions/minecraft").resolve(name).resolve("region"));
        }
        Path ours = copy(world, "-ours"), theirs = copy(world, "-theirs");
        Run r = run(ours, "continue", String.valueOf(radius), "--at", x + "," + z, "--dimension", name);
        WorldOracle.same(0, r.code(), "going on: " + r.text());
        Path folder = Path.of("dimensions/minecraft", name);
        Map<ChunkPos, CompoundTag> before = WholeOracle.read(world.resolve(folder).resolve("region"));
        Map<ChunkPos, CompoundTag> chunks = WholeOracle.read(ours.resolve(folder).resolve("region")), mobs = WholeOracle.read(ours.resolve(folder).resolve("entities"));
        Path halfway = copy(world, "-halfway");
        remove(halfway.resolve(folder).resolve("entities"));
        Files.createDirectories(halfway.resolve(folder).resolve("entities"));
        for (Path file : files(ours.resolve(folder).resolve("entities"), ".mca")) Files.copy(file, halfway.resolve(folder).resolve("entities").resolve(file.getFileName()));
        WorldOracle.same(0, run(halfway, "continue", String.valueOf(radius), "--at", x + "," + z, "--dimension", name).code(), "going on after a crash");
        WorldOracle.check(mobs.equals(WholeOracle.read(halfway.resolve(folder).resolve("entities"))), "a crash between entities and chunks changed the animals of " + name);
        remove(halfway);
        Map<String, Integer> started = new TreeMap<>();
        WholeOracle.open(theirs, server -> {
            ServerLevel level = WorldOracle.levels().stream().filter(k -> k.identifier().getPath().equals(name)).map(server::getLevel).findFirst().orElseThrow();
            goOn(level, before, radius);
            around(radius + 2, pos -> {
                String what = "going on in " + name + ", chunk " + pos + " ";
                CompoundTag made = WholeOracle.saved(level, pos.x(), pos.z()), own = chunks.get(pos);
                if (own == null && !before.containsKey(pos) && ChunkPos.rangeClosed(pos, 1).noneMatch(near -> WholeOracle.at.getChessboardDistance(near) <= radius + 1
                    && !SerializableChunkData.getChunkStatusFromTag(before.get(near)).isOrAfter(ChunkStatus.FEATURES))) return;
                WorldOracle.check(own != null, what + "is missing");
                boolean asleep = WholeOracle.at.getChessboardDistance(pos) > radius && before.containsKey(pos) && status(before.get(pos)).equals(status(made));
                if (asleep && status(made).getStringOr("Status", "").endsWith("full")) made.put("block_entities", before.get(pos).get("block_entities"));
                started.merge(before.containsKey(pos) ? before.get(pos).getStringOr("Status", "").substring(10) : "missing", 1, Integer::sum);
                WholeOracle.same(WholeOracle.reread(WholeOracle.known(made)), WholeOracle.reread(WholeOracle.known(own)), what);
                WholeOracle.same(status(made), status(own), what);
                if (WholeOracle.at.getChessboardDistance(pos) > radius + 1) return;
                if (before.containsKey(pos)) WholeOracle.same(references(made), references(own), what + "order of ");
                WholeOracle.same(WholeOracle.light(made), WholeOracle.light(own), what + "light ");
                WorldOracle.same(made.getBooleanOr("isLightOn", false), own.getBooleanOr("isLightOn", false), what + "light is on");
                if (WholeOracle.at.getChessboardDistance(pos) > radius) return;
                WholeOracle.same(WholeOracle.known(WholeOracle.mobs(level, pos.x(), pos.z())), WholeOracle.known(mobs.getOrDefault(pos, new CompoundTag())), what + "entities ");
            });
        });
        before.forEach((pos, tag) -> {
            if (WholeOracle.at.getChessboardDistance(pos) > radius + 2 && !tag.equals(chunks.get(pos))) WholeOracle.same(
                WholeOracle.reread(tag), chunks.containsKey(pos) ? WholeOracle.reread(chunks.get(pos)) : new CompoundTag(), "going on in " + name + ", far chunk " + pos + " ");
        });
        WholeOracle.agreed();
        remove(ours);
        remove(theirs);
        if (holes) remove(world);
        System.out.println("save: " + name + " goes on like a real server from " + started);
    }

    public static void main(String[] args) {
        try {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            WholeOracle.listen();
            crimson = Path.of(args[0]).toAbsolutePath();
            data = Path.of(args[1]).toAbsolutePath();
            Path world = WorldOracle.emptyCopy(Path.of(args[2]).toAbsolutePath(), "-lived");
            live(world);
            WholeOracle.quiet("while the world was made");
            Path plain = copy(world, "-plain");
            for (int i = 3; i < args.length; i++) {
                String[] more = args[i].split("[:@,]");
                continues(plain, more[0], Integer.parseInt(more[2]), Integer.parseInt(more[3]), Integer.parseInt(more[1]), more.length > 4);
            }
            WholeOracle.quiet("while the worlds went on");
            wakes(plain);
            remove(plain);
            mark(world);
            refusals(world);
            kills(world);
            Path saved = copy(world, "-saved");
            Run r = run(saved);
            WorldOracle.same(0, r.code(), "resaving: " + r.text());
            int fields = same(world, saved, true);
            System.out.println("save: " + r.text().strip().replaceAll(" in /.*", "") + ", " + fields + " values equal to those of the game");
            WholeOracle.COMPLAINTS.clear();
            Map<String, CompoundTag> ours = seen(saved);
            WholeOracle.quiet("of the server that opened the world");
            seen(world).forEach((what, tag) -> WholeOracle.same(tag, ours.get(what), what + " "));
            WholeOracle.agreed();
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}
