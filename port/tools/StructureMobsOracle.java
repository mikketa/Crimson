// Prints the entities of structures made by Minecraft's own classes, in the same order as parity/structure_mobs.blood: those of every structure file
// under each turn and mirror, with and without finalizeSpawn, then those that the code of a piece creates, all on one region whose random goes on.
// Left out, because the game draws them from sources that no seed controls: the UUID of every entity, the yaw of a shulker, the EggLayTime of a chicken, the scute_time of an armadillo,
// and for zombies that were finalized the base of spawn_reinforcements and the amount of the random_spawn_bonus of knockback_resistance.
// Attributes are sorted by name, because the game writes them in the order of identity hashes.
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.structures.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.storage.*;

class StructureMobsOracle {
    static final int X = 40, Z = -30;
    static final BoundingBox ALL = new BoundingBox(-10000, -64, -10000, 10000, 319, 10000);
    static final Rotation[] TURNS = {Rotation.NONE, Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180, Rotation.COUNTERCLOCKWISE_90};
    static final Mirror[] MIRRORS = {Mirror.NONE, Mirror.LEFT_RIGHT, Mirror.FRONT_BACK};

    static CompoundTag known(CompoundTag entity, boolean drawn) {
        CompoundTag out = entity.copy();
        String id = out.getStringOr("id", "");
        out.remove("UUID");
        if (id.equals("minecraft:shulker")) out.remove("Rotation");
        if (id.equals("minecraft:chicken")) out.remove("EggLayTime");
        if (id.equals("minecraft:armadillo")) out.remove("scute_time");
        ListTag attributes = out.getListOrEmpty("attributes"), sorted = new ListTag();
        attributes.stream().map(CompoundTag.class::cast).sorted(Comparator.comparing(a -> a.getStringOr("id", ""))).forEach(sorted::add);
        for (Tag t : sorted) {
            CompoundTag a = (CompoundTag) t;
            if (!drawn || !id.equals("minecraft:drowned") && !id.equals("minecraft:zombie_villager") && !id.equals("minecraft:zombified_piglin")) continue;
            if (a.getStringOr("id", "").equals("minecraft:spawn_reinforcements")) a.remove("base");
            if (!a.getStringOr("id", "").equals("minecraft:knockback_resistance")) continue;
            for (Tag m : a.getListOrEmpty("modifiers")) ((CompoundTag) m).remove("amount");
        }
        if (out.contains("attributes")) out.put("attributes", sorted);
        for (Tag t : out.getListOrEmpty("Passengers")) {
            CompoundTag rider = known((CompoundTag) t, drawn);
            for (String key : List.copyOf(((CompoundTag) t).keySet())) ((CompoundTag) t).remove(key);
            ((CompoundTag) t).merge(rider);
        }
        return out;
    }

    static long hash(ProtoChunk c, boolean drawn) {
        long hash = c.getEntities().size();
        for (CompoundTag entity : c.getEntities()) {
            hash = StructureBlocksOracle.mix(hash, WorldOracle.hash(known(entity, drawn)));
            hash = StructureBlocksOracle.mix(hash, WorldOracle.hash(known(loaded(WholeOracle.field(c, ChunkAccess.class, "levelHeightAccessor"), entity), drawn)));
        }
        return hash;
    }

    static CompoundTag loaded(ServerLevel level, CompoundTag entity) {
        ProblemReporter quiet = ProblemReporter.DISCARDING;
        Entity e = EntityType.loadEntityRecursive(TagValueInput.create(quiet, level.registryAccess(), entity), level, EntitySpawnReason.LOAD, EntityProcessor.NOP);
        TagValueOutput output = TagValueOutput.createWithContext(quiet, level.registryAccess());
        WorldOracle.check(e != null && e.save(output), "an entity isn't saved again");
        return output.buildResult();
    }

    static long flush(long hash, boolean drawn) {
        for (ProtoChunk c : StructureBlocksOracle.CHUNKS.values()) {
            if (c.getEntities().isEmpty()) continue;
            hash = StructureBlocksOracle.mix(hash, hash(c, drawn));
            c.getEntities().clear();
        }
        return hash;
    }

    static int spread(int n, int salt) { return StructureBlocksOracle.noise(n, salt, 5) & 15; }

    static BlockPos spot(int n) { return new BlockPos(X * 16 + spread(n, 1), 70 + spread(n, 2) * 6, Z * 16 + spread(n, 3)); }

    static ListTag near(ListTag at, ListTag block, boolean whole) {
        ListTag out = new ListTag();
        for (int i = 0; i < 3; i++) {
            int b = block.getIntOr(i, 0);
            out.add(whole ? IntTag.valueOf(b & 3) : DoubleTag.valueOf(at.getDoubleOr(i, 0.0) - (b & ~3)));
        }
        return out;
    }

    static void files(WorldGenRegion region, Map<String, Resource> files) throws Exception {
        int n = 0;
        for (var e : files.entrySet()) {
            CompoundTag root;
            try (var in = e.getValue().open()) {
                root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            }
            ListTag guests = root.getListOrEmpty("entities");
            if (guests.isEmpty()) continue;
            for (Tag t : guests) {
                CompoundTag guest = (CompoundTag) t;
                ListTag block = guest.getListOrEmpty("blockPos");
                guest.put("pos", near(guest.getListOrEmpty("pos"), block, false));
                guest.put("blockPos", near(null, block, true));
            }
            root.put("palette", new ListTag());
            root.remove("palettes");
            root.put("blocks", new ListTag());
            StructureTemplate template = new StructureTemplate();
            template.load(StructureBlocksOracle.registries.lookupOrThrow(Registries.BLOCK), root);
            long hash = 0;
            boolean mobs = guests.stream().anyMatch(g -> !((CompoundTag) g).getCompoundOrEmpty("nbt").getStringOr("id", "").equals("minecraft:cushion"));
            for (int i = 0; i < (mobs ? 240 : 24); i++) {
                StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(TURNS[i % 4]).setMirror(MIRRORS[i / 4 % 3]).setBoundingBox(ALL);
                settings.setRotationPivot(new BlockPos(i % 3, 0, i % 5 % 4)).setKnownShape(true).setFinalizeEntities(i % 24 >= 12);
                BlockPos at = spot(n++);
                template.placeInWorld(region, at, at, settings, region.getRandom(), 2);
                hash = flush(hash, i % 24 >= 12);
            }
            Oracle.line("template_mobs", StructureBlocksOracle.mix(hash, e.getKey().hashCode()));
            Oracle.line("template_mobs_random", region.getRandom().nextLong());
        }
    }

    static Method open(Class<?> type, String name, Class<?>... parameters) throws ReflectiveOperationException {
        Method m = type.getDeclaredMethod(name, parameters);
        m.setAccessible(true);
        return m;
    }

    static void marker(WorldGenRegion region, Object piece, String marker, BlockPos at) throws ReflectiveOperationException {
        open(piece.getClass(), "handleDataMarker", String.class, BlockPos.class, ServerLevelAccessor.class, RandomSource.class, BoundingBox.class)
            .invoke(piece, marker, at, region, region.getRandom(), ALL);
    }

    static Object monument(BlockPos at) {
        return new OceanMonumentPieces.MonumentBuilding(RandomSource.create(1), at.getX(), at.getZ(), Direction.SOUTH);
    }

    static void witch(WorldGenRegion region, BlockPos at) {
        Mob witch = EntityTypes.WITCH.create(region.getLevel(), EntitySpawnReason.STRUCTURE);
        witch.setPersistenceRequired();
        witch.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        witch.finalizeSpawn(region, region.getCurrentDifficultyAt(at), EntitySpawnReason.STRUCTURE, null);
        region.addFreshEntityWithPassengers(witch);
    }

    static void minecart(WorldGenRegion region, BlockPos at) throws ReflectiveOperationException {
        region.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        region.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
        BoundingBox box = new BoundingBox(at.getX(), at.getY(), at.getZ(), at.getX() + 2, at.getY() + 2, at.getZ() + 9);
        var piece = new MineshaftPieces.MineShaftCorridor(0, RandomSource.create(1), box, Direction.SOUTH, MineshaftStructure.Type.NORMAL);
        open(piece.getClass(), "createChest", WorldGenLevel.class, BoundingBox.class, RandomSource.class, int.class, int.class, int.class, ResourceKey.class)
            .invoke(piece, region, ALL, region.getRandom(), 0, 0, 0, net.minecraft.world.level.storage.loot.BuiltInLootTables.ABANDONED_MINESHAFT);
    }

    static void made(WorldGenRegion region, StructureTemplateManager manager) throws ReflectiveOperationException {
        String[] kinds = {"drowned", "elder_guardian", "witch", "evoker", "vindicator", "allays", "shulker", "item_frame", "chest_minecart"};
        Method elder = open(Class.forName("net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces$OceanMonumentPiece"),
            "spawnElder", WorldGenLevel.class, BoundingBox.class, int.class, int.class, int.class);
        Identifier ruin = Identifier.withDefaultNamespace("underwater_ruin/brick_1");
        for (int k = 0; k < kinds.length; k++) {
            long hash = 0;
            for (int i = 0; i < (k == 0 ? 4000 : 40); i++) {
                BlockPos at = spot(k * 10000 + i);
                Rotation turn = TURNS[i % 4];
                switch (kinds[k]) {
                    case "drowned" -> marker(region, new OceanRuinPieces.OceanRuinPiece(manager, ruin, at, turn, 1.0F,
                        OceanRuinStructure.Type.COLD, false), "drowned", at);
                    case "elder_guardian" -> elder.invoke(monument(at),
                        region, ALL, 0, at.getY() - 39, 0);
                    case "witch" -> witch(region, at);
                    case "shulker", "item_frame" -> marker(region,
                        new EndCityPieces.EndCityPiece(manager, "ship", at, turn, true), k == 6 ? "Sentry" : "Elytra", at);
                    case "chest_minecart" -> minecart(region, at);
                    default -> marker(region, new WoodlandMansionPieces.WoodlandMansionPiece(manager, "entrance", at, turn),
                        k == 3 ? "Mage" : k == 4 ? "Warrior" : "Group of Allays", at);
                }
                hash = flush(hash, true);
            }
            Oracle.line("made_mobs_" + kinds[k], hash);
            Oracle.line("made_mobs_random", region.getRandom().nextLong());
        }
    }

    static void dump(ServerLevel level, Map<String, Resource> files) throws Exception {
        StructureBlocksOracle.CHUNKS.clear();
        for (int x = X - 2; x <= X + 2; x++) for (int z = Z - 2; z <= Z + 2; z++) StructureBlocksOracle.build(level, x, z, 60, false);
        WorldGenRegion region = StructureBlocksOracle.region(level, X, Z);
        files(region, files);
        made(region, level.getServer().getStructureTemplateManager());
    }
}
