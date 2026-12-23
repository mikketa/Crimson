// Checks a world that somebody played in the window, with real servers without network. Arguments: the world folder, which stays as it is.
// A first server reads every finished chunk and must see what the file says, field by field: nothing is dropped or repaired. Heightmaps are computed
// again from the blocks, every block that needs a block entity must have one, and the player must be read and saved again with the same fields.
// A second one gets the world without any light, lights what is around the player again, and must find the light that Crimson saved.
// With "make" first, a server makes a world to play in instead: chests with things inside, one buried below the player, and a player who wears armor
// and carries things with components, which the window must keep.
// A third one lets the chunks around the player live for some hundred ticks and saves. None may log a warning.
import com.mojang.authlib.GameProfile;
import java.nio.file.*;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.*;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.*;

class LivedOracle {
    static final int RADIUS = 2;
    static final String[] PLAYER = {"Pos", "Motion", "Rotation", "Inventory", "SelectedItemSlot", "abilities", "equipment", "playerGameType", "OnGround", "fall_distance", "UUID", "Dimension"};
    static int entities, heights, lights;

    static void read(ServerLevel level, Map<ChunkPos, CompoundTag> chunks) {
        for (var e : chunks.entrySet()) {
            CompoundTag tag = e.getValue();
            if (!tag.getStringOr("Status", "").equals("minecraft:full")) continue;
            int x = e.getKey().x(), z = e.getKey().z();
            level.getChunk(x, z);
            WholeOracle.settle(level);
            CompoundTag seen = WholeOracle.saved(level, x, z);
            WholeOracle.same(WholeOracle.reread(WholeOracle.known(seen)), WholeOracle.reread(WholeOracle.known(tag)), "chunk " + e.getKey() + " ");
            WholeOracle.same(WholeOracle.light(seen), WholeOracle.light(tag), "light of " + e.getKey() + " ");
            ChunkAccess c = level.getChunkSource().getChunk(x, z, ChunkStatus.EMPTY, true);
            for (Heightmap.Types type : ChunkStatus.FULL.heightmapsAfter()) {
                Heightmap fresh = new Heightmap(c, type);
                for (int i = 0; i < 256; i++) {
                    int y = level.getMaxY();
                    while (y >= level.getMinY() && !type.isOpaque().test(c.getBlockState(new net.minecraft.core.BlockPos(x * 16 + (i & 15), y, z * 16 + (i >> 4))))) y--;
                    WorldOracle.same(y, c.getHeight(type, i & 15, i >> 4), e.getKey() + " " + type + " at column " + i);
                    heights++;
                }
            }
            Set<net.minecraft.core.BlockPos> known = new HashSet<>();
            for (Tag t : tag.getListOrEmpty("block_entities")) known.add(BlockEntityPos.of((CompoundTag) t));
            c.findBlocks(s -> s.hasBlockEntity(), (p, s) -> {
                WorldOracle.check(known.contains(p.immutable()), s + " at " + p + " has no block entity");
                entities++;
            });
        }
    }

    static class BlockEntityPos {
        static net.minecraft.core.BlockPos of(CompoundTag c) { return new net.minecraft.core.BlockPos(c.getIntOr("x", 0), c.getIntOr("y", 0), c.getIntOr("z", 0)); }
    }

    static void player(WorldOracle.Server server, CompoundTag tag) {
        ServerLevel level = server.overworld();
        ServerPlayer player = new ServerPlayer(server, level, new GameProfile(tag.read("UUID", UUIDUtil.CODEC).orElseThrow(), "Player"), ClientInformation.createDefault());
        ProblemReporter.Collector problems = new ProblemReporter.Collector();
        ValueInput input = TagValueInput.create(problems, level.registryAccess(), tag);
        player.load(input);
        TagValueOutput output = TagValueOutput.createWithContext(problems, level.registryAccess());
        player.saveWithoutId(output);
        WorldOracle.check(problems.isEmpty(), "the player has problems: " + problems.getReport());
        CompoundTag again = output.buildResult();
        for (String name : PLAYER) WholeOracle.same(wrap(again.get(name)), wrap(tag.get(name)), "player " + name + " ");
        long rich = tag.getListOrEmpty("Inventory").stream().filter(t -> ((CompoundTag) t).getCompoundOrEmpty("components").keySet().stream().anyMatch(k -> !k.equals("minecraft:damage"))).count();
        System.out.println("lived: the player is read whole, with " + tag.getListOrEmpty("Inventory").size() + " stacks, " + rich + " with components");
    }

    static CompoundTag wrap(Tag t) {
        CompoundTag c = new CompoundTag();
        if (t != null) c.put("own", t);
        return c;
    }

    static void darken(Path world, Map<ChunkPos, CompoundTag> chunks) throws Exception {
        try (RegionFileStorage storage = WorldOracle.regions(WholeOracle.folder(world, Level.OVERWORLD).resolve("region"))) {
            for (var e : chunks.entrySet()) {
                CompoundTag tag = e.getValue().copy();
                tag.remove("isLightOn");
                for (Tag t : tag.getListOrEmpty("sections")) for (String name : WholeOracle.LIGHT) ((CompoundTag) t).remove(name);
                storage.write(e.getKey(), tag);
            }
        }
    }

    static void relight(ServerLevel level, Map<ChunkPos, CompoundTag> chunks) {
        WholeOracle.light(level, RADIUS + 1);
        for (int z = WholeOracle.at.z() - RADIUS; z <= WholeOracle.at.z() + RADIUS; z++) for (int x = WholeOracle.at.x() - RADIUS; x <= WholeOracle.at.x() + RADIUS; x++) {
            ChunkPos pos = new ChunkPos(x, z);
            WholeOracle.same(WholeOracle.light(WholeOracle.saved(level, x, z)), WholeOracle.light(chunks.get(pos)), "light made again in " + pos + " ");
            lights++;
        }
    }

    static void make(Path world) throws Exception {
        UUID id = new UUID(7, 11);
        WholeOracle.open(world, server -> {
            ServerLevel level = server.overworld();
            WholeOracle.light(level, RADIUS + 1);
            for (String text : new String[]{
                "fill 0 150 0 15 150 15 stone",
                "setblock 8 151 10 chest{Items:[{Slot:0b,id:\"minecraft:diamond_sword\",count:1,components:{\"minecraft:enchantments\":{\"minecraft:sharpness\":5}}},{Slot:13b,id:\"minecraft:stone\",count:33}]}",
                "setblock 5 151 10 chest{Items:[{Slot:3b,id:\"minecraft:bread\",count:7}]}", "setblock 11 151 10 oak_sign[rotation=5]{front_text:{messages:[\"é ☃\",\"b\",\"\",\"\"]}}",
            }) SaveOracle.command(server, level, text);
            WholeOracle.settle(level);
            ServerPlayer player = new ServerPlayer(server, level, new GameProfile(id, "Someone"), ClientInformation.createDefault());
            player.setPos(8.5, 151, 8.5);
            player.setHealth(13);
            CompoundTag own = new CompoundTag();
            TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            player.saveWithoutId(output);
            own = output.buildResult();
            try {
                own.put("Inventory", TagParser.parseCompoundFully("{a:[{Slot:0b,id:\"minecraft:iron_pickaxe\",count:1,components:{\"minecraft:damage\":7,\"minecraft:custom_name\":\"Old\"}},"
                    + "{Slot:2b,id:\"minecraft:golden_apple\",count:3},{Slot:20b,id:\"minecraft:shulker_box\",count:1,components:{\"minecraft:container\":[{slot:3,item:{id:\"minecraft:elytra\"}}]}}]}").get("a"));
                own.put("equipment", TagParser.parseCompoundFully("{head:{id:\"minecraft:diamond_helmet\",count:1},offhand:{id:\"minecraft:shield\",count:1,components:{\"minecraft:damage\":4}}}"));
                NbtUtils.addCurrentDataVersion(own);
                Path home = world.resolve("players/data");
                Files.createDirectories(home);
                NbtIo.writeCompressed(own, home.resolve(id + ".dat"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        CompoundTag level = NbtIo.readCompressed(world.resolve("level.dat"), NbtAccounter.unlimitedHeap());
        level.getCompoundOrEmpty("Data").store("singleplayer_uuid", UUIDUtil.CODEC, id);
        NbtIo.writeCompressed(level, world.resolve("level.dat"));
        System.exit(0);
    }

    public static void main(String[] args) throws Exception {
        try {
            compare(args);
        } catch (Exception | AssertionError e) {
            e.printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    static void compare(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        WholeOracle.listen();
        if (args[0].equals("make")) make(Path.of(args[1]).toAbsolutePath());
        Path world = Path.of(args[0]).toAbsolutePath();
        Path home = world.resolve("players/data");
        CompoundTag tag = null;
        try (var files = Files.list(home)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".dat")).toList()) tag = NbtIo.readCompressed(p, NbtAccounter.unlimitedHeap());
        }
        CompoundTag someone = tag;
        ListTag pos = tag.getListOrEmpty("Pos");
        WholeOracle.at = new ChunkPos((int) Math.floor(pos.getDoubleOr(0, 0)) >> 4, (int) Math.floor(pos.getDoubleOr(2, 0)) >> 4);
        Map<ChunkPos, CompoundTag> chunks = WholeOracle.read(WholeOracle.folder(world, Level.OVERWORLD).resolve("region"));
        WholeOracle.open(WholeOracle.apart(world, "-seen"), server -> {
            read(server.overworld(), chunks);
            player(server, someone);
        });
        WholeOracle.agreed();
        WholeOracle.quiet("while reading");
        Path dark = WholeOracle.apart(world, "-dark");
        darken(dark, chunks);
        WholeOracle.open(dark, server -> relight(server.overworld(), chunks));
        WholeOracle.agreed();
        WholeOracle.live(WholeOracle.apart(world, "-lives"), List.of(Level.OVERWORLD), RADIUS);
        WholeOracle.quiet("while living");
        System.out.println("lived: " + chunks.size() + " chunks, " + heights + " heights, " + entities + " block entities and the light of " + lights + " chunks are what a real server finds");
    }
}
