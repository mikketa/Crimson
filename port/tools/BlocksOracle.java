// The game's side of parity/blocks.blood: every block state, its codec, and every block tag as a server loads it.
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.*;
import java.util.stream.Collectors;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.*;

class BlocksOracle {
    static final long INVALID = 99999;
    static final String[] TEXTS = {
        "\"minecraft:nothing\"", "\"\"", "\":stone\"", "\"Stone\"", "\"other:stone\"", "3", "[]", "{}", "{\"id\":3}", "{\"properties\":{}}",
        "{\"Name\":\"minecraft:stone\"}", "{\"id\":\"nothing\"}", "{\"id\":\"stone\",\"properties\":{\"axis\":\"x\"}}",
        "{\"id\":\"oak_log\",\"properties\":{\"axis\":\"X\"}}", "{\"id\":\"wheat\",\"properties\":{\"age\":\"007\"}}",
        "{\"id\":\"wheat\",\"properties\":{\"age\":\"+7\"}}", "{\"id\":\"wheat\",\"properties\":{\"age\":\"-0\"}}",
        "{\"id\":\"wheat\",\"properties\":{\"age\":\"-1\"}}", "{\"id\":\"wheat\",\"properties\":{\"age\":\"8\"}}",
        "{\"id\":\"wheat\",\"properties\":{\"age\":\"4294967301\"}}", "{\"id\":\"wheat\",\"properties\":{\"age\":\"+\"}}",
        "{\"id\":\"wheat\",\"properties\":{\"age\":\"7 \"}}", "{\"id\":\"wheat\",\"properties\":{\"age\":\"\"}}",
        "{\"id\":\"oak_sign\",\"properties\":{\"rotation\":\"-0\"}}",
        "{\"id\":\"oak_sign\",\"properties\":{\"rotation\":3,\"waterlogged\":\"true\"}}",
    };
    static final Block[] COMMON = {
        Blocks.CAVE_AIR, Blocks.VOID_AIR, Blocks.OAK_LEAVES, Blocks.COBWEB, Blocks.POWDER_SNOW, Blocks.WATER, Blocks.OAK_SIGN, Blocks.SHORT_GRASS
    };
    static final List<Fluid> FLUIDS = List.of(Fluids.EMPTY, Fluids.WATER, Fluids.FLOWING_WATER, Fluids.LAVA, Fluids.FLOWING_LAVA);

    static long mix(long hash, long value) { return hash * 31 + value; }

    static String name(Block b) { return BuiltInRegistries.BLOCK.getKey(b).toString(); }

    static long parsed(String text) {
        return BlockState.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text)).result().map(s -> (long) Block.getId(s)).orElse(INVALID);
    }

    static long answers(BlockState s) {
        FluidState f = s.getFluidState();
        boolean[] all = {
            s.isAir(), s.propagatesSkylightDown(), s.isSolidRender(), s.canOcclude(), s.useShapeForLightOcclusion(),
            s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), s.isSolid(), s.canBeReplaced(), s.isRandomlyTicking(),
            !f.isEmpty(), !s.isAir() && f.isEmpty(), Heightmap.Types.WORLD_SURFACE_WG.isOpaque().test(s),
            Heightmap.Types.OCEAN_FLOOR_WG.isOpaque().test(s), Heightmap.Types.MOTION_BLOCKING.isOpaque().test(s),
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES.isOpaque().test(s), f.hasProperty(FlowingFluid.FALLING) && f.getValue(FlowingFluid.FALLING),
        };
        long bits = 0;
        for (boolean yes : all) bits = bits * 2 + (yes ? 1 : 0);
        return ((bits * 8 + FLUIDS.indexOf(f.getType())) * 16 + f.getAmount()) * 256 + s.getLightEmission() * 16 + s.getLightDampening();
    }

    static long sides(BlockState s) {
        long bits = 0;
        for (Direction side : Direction.values()) {
            for (SupportType support : new SupportType[]{SupportType.FULL, SupportType.CENTER, SupportType.RIGID}) {
                bits = bits * 2 + (s.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, side, support) ? 1 : 0);
            }
        }
        return bits;
    }

    static <T extends Comparable<T>> String value(BlockState s, Property<T> p) { return p.getName(s.getValue(p)); }

    static <T extends Comparable<T>> long changed(long hash, BlockState s, Property<T> p) {
        for (T v : p.getPossibleValues()) hash = mix(hash, Block.getId(s.setValue(p, v)));
        return hash;
    }

    static void block(Block b) {
        String name = name(b);
        Oracle.line("block", name.hashCode());
        Oracle.line("block_default", Block.getId(b.defaultBlockState()));
        long names = 0, saved = 0, read = 0, changed = 0;
        for (BlockState s : b.getStateDefinition().getPossibleStates()) {
            Oracle.line("state", answers(s));
            Oracle.line("state_sides", sides(s));
            StringJoiner all = new StringJoiner(",");
            for (Property<?> p : b.getStateDefinition().getProperties()) {
                String value = value(s, p);
                names = mix(mix(names, p.getName().hashCode()), value.hashCode());
                all.add("\"" + p.getName() + "\":\"" + value + "\"");
                read = mix(read, parsed("{\"id\":\"" + name + "\",\"properties\":{\"" + p.getName() + "\":\"" + value + "\",\"other\":\"1\"}}"));
                changed = changed(changed, s, p);
            }
            read = mix(read, parsed("{\"id\":\"" + name + "\",\"properties\":{" + all + "}}"));
            saved = mix(saved, WorldOracle.hash(BlockState.CODEC.encodeStart(NbtOps.INSTANCE, s).getOrThrow()));
        }
        Oracle.line("block_states", b.getStateDefinition().getPossibleStates().size());
        Oracle.line("block_properties", names);
        Oracle.line("block_saved", saved);
        Oracle.line("block_changed", changed);
        String path = name.substring(10);
        for (String text : new String[]{"\"" + name + "\"", "\"" + path + "\"", "{\"id\":\"" + path + "\"}", "{\"id\":\"" + path + "\",\"properties\":3}"}) {
            read = mix(read, parsed(text));
        }
        for (Property<?> p : b.getStateDefinition().getProperties()) {
            for (String bad : new String[]{"\"nope\"", "1", "true", "null"}) {
                read = mix(read, parsed("{\"id\":\"" + path + "\",\"properties\":{\"" + p.getName() + "\":" + bad + "}}"));
            }
        }
        Oracle.line("block_read", read);
    }

    static Map<TagKey<Block>, List<Holder<Block>>> bindTags() throws Exception {
        Map<TagKey<Block>, List<Holder<Block>>> tags;
        try (var resources = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(ServerPacksSource.createVanillaPackSource().fullResources()))) {
            tags = TagLoader.loadTagsForRegistry(resources, Registries.BLOCK, (id, required) -> BuiltInRegistries.BLOCK.get(id));
        }
        for (Block b : BuiltInRegistries.BLOCK) {
            Oracle.bindTag(b, tags.entrySet().stream().filter(e -> e.getValue().contains(b.builtInRegistryHolder())).map(Map.Entry::getKey).collect(Collectors.toList()));
        }
        return tags;
    }

    static void scattered(HolderLookup.Provider lookup) throws Exception {
        Oracle.Terrain t = new Oracle.Terrain(lookup, "minecraft:overworld", 0);
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY, LevelHeightAccessor.create(-64, 384), t.factory, null);
        chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        RandomSource r = Oracle.source(false, 7);
        for (int i = 0; i < 60000; i++) {
            int x = r.nextInt(16), y = r.nextInt(384) - 64, z = r.nextInt(16);
            BlockState state = switch (r.nextInt(4)) {
                case 0 -> Blocks.AIR.defaultBlockState();
                case 1 -> COMMON[r.nextInt(COMMON.length)].defaultBlockState();
                default -> Block.stateById(r.nextInt(Block.BLOCK_STATE_REGISTRY.size()));
            };
            chunk.setBlockState(new BlockPos(x, y, z), state, 0);
        }
        WorldOracle.chunk(WorldOracle.writer(t), chunk);
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        Map<TagKey<Block>, List<Holder<Block>>> tags = bindTags();
        Oracle.line("blocks", BuiltInRegistries.BLOCK.size());
        Oracle.line("states", Block.BLOCK_STATE_REGISTRY.size());
        for (Block b : BuiltInRegistries.BLOCK) block(b);
        for (String text : TEXTS) Oracle.line("state_read", parsed(text));
        scattered(lookup);
        List<TagKey<Block>> keys = new ArrayList<>(tags.keySet());
        keys.sort(Comparator.comparing(k -> k.location().getPath()));
        for (TagKey<Block> key : keys) {
            Oracle.line("tag", key.location().getPath().hashCode());
            Oracle.line("tag_size", tags.get(key).size());
            long hash = 0;
            for (Holder<Block> h : tags.get(key)) hash = mix(hash, name(h.value()).hashCode());
            Oracle.line("tag_blocks", hash);
            hash = 0;
            for (BlockState s : Block.BLOCK_STATE_REGISTRY) if (s.is(key)) hash = mix(hash, Block.getId(s));
            Oracle.line("tag_states", hash);
        }
    }
}
