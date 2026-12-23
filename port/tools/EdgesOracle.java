// Prints what Minecraft's own classes do in cases that structures rarely meet, in the same order as parity/edges.blood, which describes them.
// The pieces are made without their constructors where these need a whole structure, and their private methods are called directly.
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.structures.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;

class EdgesOracle {
    static final int X = 5, Z = -9;
    static final String[] BELOW = {"stone", "lava", "lava", "water", "gravel", "oak_slab", "oak_leaves", "soul_sand", "oak_slab[type=top]", "dirt"};
    static final String[] ABOVE = {"stone", "gravel", "white_concrete_powder", "glass", "oak_slab", "oak_slab[type=top]", "lava", "oak_fence", "stone", "mud"};
    static final String[] FLOORS = {"stone", "stone", "air", "glass", "oak_planks", "cave_air", "oak_slab", "gravel"};
    static final String[] WALLS = {"mud", "soul_sand", "stone", "farmland", "oak_slab", "oak_stairs", "chest", "oak_leaves", "glass", "ice", "oak_fence", "vine[north=true]"};
    static final Map<String, BlockState> STATES = new HashMap<>();
    static final BoundingBox CENTER = new BoundingBox(X * 16, -64, Z * 16, X * 16 + 15, 319, Z * 16 + 15);
    static ServerLevel level;
    static WorldGenRegion region;

    interface Ground { String at(int x, int y, int z); }

    static int noise(int x, int y, int z) { return StructureBlocksOracle.noise(x, y, z); }

    static BlockState state(String name) {
        return STATES.computeIfAbsent(name, n -> {
            try {
                return net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(net.minecraft.core.registries.BuiltInRegistries.BLOCK, n, false).blockState();
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    static ProtoChunk center() { return StructureBlocksOracle.CHUNKS.get(ChunkPos.pack(X, Z)); }

    static void scene(Ground ground) {
        StructureBlocksOracle.CHUNKS.clear();
        for (int x = X - 2; x <= X + 2; x++) for (int z = Z - 2; z <= Z + 2; z++) {
            ProtoChunk c = new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, level, PalettedContainerFactory.create(level.registryAccess()), null);
            for (int bz = 0; bz < 16; bz++) for (int bx = 0; bx < 16; bx++) for (int y = -60; y < 130; y++) {
                String name = ground.at(x * 16 + bx, y, z * 16 + bz);
                if (!name.equals("air")) c.getSection(c.getSectionIndex(y)).setBlockState(bx, y & 15, bz, state(name), false);
            }
            Heightmap.primeHeightmaps(c, EnumSet.allOf(Heightmap.Types.class));
            c.setPersistedStatus(ChunkStatus.TERRAIN);
            StructureBlocksOracle.CHUNKS.put(c.getPos().pack(), c);
        }
        region = StructureBlocksOracle.region(level, X, Z);
    }

    static void show() {
        StructureBlocksOracle.print(center());
        Oracle.line("edges_random", region.getRandom().nextLong());
    }

    static <T> T bare(Class<T> type) throws Exception {
        sun.misc.Unsafe unsafe = WholeOracle.field(null, sun.misc.Unsafe.class, "theUnsafe");
        return type.cast(unsafe.allocateInstance(type));
    }

    static void set(Object piece, Class<?> owner, String name, Object value) throws Exception {
        java.lang.reflect.Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(piece, value);
    }

    static java.lang.reflect.Method method(Class<?> owner, String name) {
        java.lang.reflect.Method m = Arrays.stream(owner.getDeclaredMethods()).filter(each -> each.getName().equals(name)).findFirst().orElseThrow();
        m.setAccessible(true);
        return m;
    }

    static MineshaftPieces.MineShaftCorridor corridor(BoundingBox box, int facing, boolean spider) {
        CompoundTag tag = new CompoundTag();
        tag.store("BB", BoundingBox.CODEC, box);
        tag.putInt("O", facing);
        tag.putBoolean("hr", true);
        tag.putBoolean("sc", spider);
        tag.putInt("Num", 3);
        return new MineshaftPieces.MineShaftCorridor(tag);
    }

    static void pillars() throws Exception {
        var hold = method(MineshaftPieces.MineShaftCorridor.class, "fillPillarDownOrChainUp");
        for (int round = 0; round < 6; round++) {
            int r = round;
            scene((x, y, z) -> {
                int low = 69 - noise(x, r, z) % 24, high = 71 + noise(x, r + 100, z) % 54;
                return y < low ? "stone" : y == low ? BELOW[noise(x, r + 200, z) % 10] : y == high ? ABOVE[noise(x, r + 300, z) % 10] : "air";
            });
            var piece = corridor(new BoundingBox(X * 16, 0, Z * 16, X * 16 + 15, 100, Z * 16 + 15), 0, false);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) hold.invoke(piece, region, state("oak_log"), x, 70, z, CENTER);
            show();
        }
    }

    static void corridors() {
        for (int round = 0; round < 24; round++) {
            int r = round;
            scene((x, y, z) -> {
                boolean open = noise(x, r, z) % 4 == 0;
                if (y <= 40) return "stone";
                if (y <= 48) return noise(x, r + 100, z) % 3 == 0 ? "stone" : "air";
                if (y == 49) return FLOORS[noise(x, r + 200, z) % 8];
                if (open || y > 60) return "air";
                return y <= 52 && noise(x, r + 300 + y, z) % 2 == 0 ? "cave_air" : "stone";
            });
            boolean longX = r % 2 == 1;
            int x = X * 16 + (longX ? 0 : 6), z = Z * 16 + (longX ? 6 : 0);
            var piece = corridor(new BoundingBox(x, 50, z, x + (longX ? 14 : 2), 52, z + (longX ? 2 : 14)), r % 4, r % 3 == 2);
            RandomSource random = new LegacyRandomSource(r);
            piece.postProcess(region, null, null, random, CENTER, new ChunkPos(X, Z), BlockPos.ZERO);
            show();
            Oracle.line("edges_random", random.nextLong());
        }
    }

    static void vines() throws Exception {
        var grow = method(RuinedPortalPiece.class, "maybeAddVines");
        var piece = bare(RuinedPortalPiece.class);
        for (int round = 0; round < 4; round++) {
            int r = round;
            scene((x, y, z) -> y == 60 && (x + z & 1) == 0 ? WALLS[noise(x, r, z) % 12] : "air");
            RandomSource random = new LegacyRandomSource(r);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) grow.invoke(piece, random, region, new BlockPos(X * 16 + x, 60, Z * 16 + z));
            show();
            Oracle.line("edges_random", random.nextLong());
        }
    }

    static BoundingBox box(int r, int spans) {
        int x = X * 16 - 4 + noise(r, 1, 0) % 16, z = Z * 16 - 4 + noise(r, 2, 0) % 16, y = 20 + noise(r, 3, 0) % 60;
        return new BoundingBox(x, y, z, x + noise(r, 4, 0) % spans, y + 5, z + noise(r, 5, 0) % spans);
    }

    static void ghasts() throws Exception {
        scene((x, y, z) -> "air");
        var place = method(NetherFossilPieces.NetherFossilPiece.class, "placeDriedGhast");
        var piece = bare(NetherFossilPieces.NetherFossilPiece.class);
        for (int r = 0; r < 100; r++) {
            BoundingBox own = box(r, 9);
            place.invoke(piece, region, null, own, BoundingBox.encapsulating(CENTER, own));
        }
        show();
    }

    static void means() throws Exception {
        var average = method(ScatteredFeaturePiece.class, "updateAverageGroundHeight");
        for (int low : new int[]{-50, -6, 20}) {
            scene((x, y, z) -> y < low + noise(x, low, z) % 9 ? "stone" : "air");
            long hash = 0;
            for (int r = 0; r < 40; r++) {
                BoundingBox own = box(r, 12);
                CompoundTag tag = new CompoundTag();
                tag.store("BB", BoundingBox.CODEC, own);
                tag.putInt("HPos", -1);
                var hut = new SwampHutPiece(tag);
                boolean found = (boolean) average.invoke(hut, region, CENTER, 0);
                hash = StructureBlocksOracle.mix(hash, found ? WholeOracle.<Integer>field(hut, ScatteredFeaturePiece.class, "heightPosition") : 1000);
                var wreck = bare(ShipwreckPieces.ShipwreckPiece.class);
                StructureTemplate template = new StructureTemplate();
                set(template, StructureTemplate.class, "size", new Vec3i(own.getXSpan(), 6, own.getZSpan()));
                set(wreck, TemplateStructurePiece.class, "template", template);
                set(wreck, TemplateStructurePiece.class, "templatePosition", new BlockPos(own.minX(), 90, own.minZ()));
                set(wreck, TemplateStructurePiece.class, "placeSettings", new StructurePlaceSettings());
                wreck.postProcess(region, null, null, new LegacyRandomSource(0), CENTER, new ChunkPos(X, Z), BlockPos.ZERO);
                hash = StructureBlocksOracle.mix(hash, wreck.templatePosition().getY());
            }
            Oracle.line("mean_heights", hash);
        }
    }

    static void flows() {
        scene((x, y, z) -> "air");
        for (int n = 0; n < 64; n++) {
            BlockPos p = new BlockPos(X * 16 + n % 16, 60, Z * 16 + (n >> 4) % 2);
            region.setBlock(p, state(((n & 1) == 0 ? "water" : "lava") + "[level=" + (n >> 1) % 16 + "]"), 2);
            region.scheduleTick(p, region.getFluidState(p).getType(), 5);
        }
        Oracle.line("flowing_ticks", WorldOracle.hash(SerializableChunkData.copyOf(level, center()).write().get("fluid_ticks")));
    }

    static void dump(WorldOracle.Server server) {
        level = server.overworld();
        StructureBlocksOracle.registries = level.registryAccess();
        try {
            pillars();
            corridors();
            vines();
            ghasts();
            means();
            flows();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
