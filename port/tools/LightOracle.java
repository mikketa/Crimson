// The game's side of parity/light.blood. dump() joins the output of Oracle: faces of every state, then made-up chunks lit by the game's
// engine and changed block by block. main() makes a server without network light the terrain saved by `crimson world`.
// Arguments: the radius of the worlds in chunks, the output file, then the world folders, which are modified. Needs the flags of tools/light.sh.
import java.nio.file.*;
import java.util.*;
import net.minecraft.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.*;
import net.minecraft.server.packs.repository.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.lighting.*;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.shapes.*;

public class LightOracle {
    static final String[] SHAPED = {
        "piston", "piston_head", "oak_stairs", "oak_slab", "oak_shelf", "snow", "farmland", "dirt_path", "enchanting_table", "end_portal_frame",
        "daylight_detector", "lectern", "stonecutter", "sculk_shrieker", "stone", "air", "glass", "oak_leaves",
    };
    static final String[] COMMON = {
        "stone", "stone", "air", "oak_stairs", "stone_stairs", "oak_slab", "oak_leaves", "water", "torch", "tinted_glass", "glowstone", "lantern",
        "glass", "red_stained_glass", "snow", "ice", "lava", "sea_pickle", "piston", "piston_head", "farmland", "oak_fence", "redstone_lamp",
        "oak_shelf", "cave_air", "light", "soul_torch", "candle", "slime_block",
    };
    static final int[][] WORLDS = {{-64, 384}, {0, 128}, {-32, 64}, {0, 256}};

    static long mix(long hash, long value) { return hash * 31 + value; }

    static Block block(String name) { return BuiltInRegistries.BLOCK.getValue(Identifier.parse(name)); }

    static void faces() {
        List<BlockState> others = new ArrayList<>();
        for (String name : SHAPED) others.addAll(block(name).getStateDefinition().getPossibleStates());
        Map<VoxelShape, Map<VoxelShape, Boolean>> known = new IdentityHashMap<>();
        for (Block b : BuiltInRegistries.BLOCK) {
            long touching = 0, merged = 0, different = 0;
            for (BlockState s : b.getStateDefinition().getPossibleStates()) {
                for (BlockState o : others) {
                    long closed = 0, together = 0;
                    for (Direction d : Direction.values()) {
                        VoxelShape from = LightEngine.getOcclusionShape(s, d), to = LightEngine.getOcclusionShape(o, d.getOpposite());
                        boolean stops = known.computeIfAbsent(from, k -> new IdentityHashMap<>()).computeIfAbsent(to, k -> Shapes.faceShapeOccludes(from, to));
                        closed = closed * 2 + (stops ? 1 : 0);
                        if (s.canOcclude() && s.useShapeForLightOcclusion() || o.canOcclude() && o.useShapeForLightOcclusion()) {
                            together = together * 2 + (inTo(s, o, d) == 16 ? 1 : 0);
                        } else {
                            together *= 2;
                        }
                    }
                    touching = mix(touching, closed);
                    merged = mix(merged, together);
                    different = mix(different, LightEngine.hasDifferentLightProperties(s, o) ? 1 : 0);
                }
            }
            Oracle.line("light_faces", touching);
            Oracle.line("light_merged_faces", merged);
            Oracle.line("light_different", different);
        }
    }

    record Pair(VoxelShape from, VoxelShape to, Direction side) {
        @Override public boolean equals(Object o) { return o instanceof Pair p && p.from == from && p.to == to && p.side == side; }
        @Override public int hashCode() { return (System.identityHashCode(from) * 31 + System.identityHashCode(to)) * 31 + side.ordinal(); }
    }

    static final Map<Pair, Integer> MERGED = new HashMap<>();

    static VoxelShape whole(BlockState s) { return s.canOcclude() && s.useShapeForLightOcclusion() ? s.getOcclusionShape() : Shapes.empty(); }

    static int inTo(BlockState from, BlockState to, Direction side) {
        return MERGED.computeIfAbsent(new Pair(whole(from), whole(to), side), k -> LightEngine.getLightDampeningInto(from, to, side, 1));
    }

    static class Area implements LightChunkGetter, BlockGetter {
        final Map<ChunkPos, ProtoChunk> all = new HashMap<>(), loaded = new HashMap<>();
        final PalettedContainerFactory factory;
        final RandomSource r;
        final boolean sky;
        final int minY, height;
        final LevelLightEngine engine;
        final int[] heights;

        Area(PalettedContainerFactory factory, long seed, int minY, int height, boolean sky, boolean edges) {
            this.factory = factory;
            this.minY = minY;
            this.height = height;
            this.sky = sky;
            r = Oracle.source(false, seed);
            engine = new LevelLightEngine(this, true, sky);
            for (int z = -1; z < 2; z++) for (int x = -1; x < 2; x++) {
                all.put(new ChunkPos(x, z), new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, this, factory, null));
            }
            heights = new int[6 + r.nextInt(16)];
            for (int i = 0; i < heights.length; i++) {
                if (edges) edge(i); else shape(i);
            }
        }

        @Override public LightChunk getChunkForLighting(int x, int z) { return loaded.get(new ChunkPos(x, z)); }
        @Override public BlockGetter getLevel() { return this; }
        @Override public int getMinY() { return minY; }
        @Override public int getHeight() { return height; }
        @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override public BlockState getBlockState(BlockPos p) { throw new IllegalStateException(); }
        @Override public FluidState getFluidState(BlockPos p) { throw new IllegalStateException(); }

        BlockState pick() {
            if (r.nextInt(4) == 0) return Block.stateById(r.nextInt(Block.BLOCK_STATE_REGISTRY.size()));
            List<BlockState> states = block(COMMON[r.nextInt(COMMON.length)]).getStateDefinition().getPossibleStates();
            return states.get(r.nextInt(states.size()));
        }

        void put(int x, int y, int z, BlockState s) {
            if (x < -16 || x > 31 || z < -16 || z > 31 || y < minY || y >= minY + height) return;
            all.get(new ChunkPos(x >> 4, z >> 4)).setBlockState(new BlockPos(x, y, z), s, 0);
        }

        void shape(int i) {
            int kind = r.nextInt(5);
            int x0 = r.nextInt(56) - 24;
            int y0 = r.nextInt(height) + minY;
            int z0 = r.nextInt(56) - 24;
            int dx = 1 + r.nextInt(kind == 0 ? 48 : kind == 3 ? 2 : 20);
            int dy = 1 + r.nextInt(kind == 0 ? 4 : kind == 3 ? 60 : 20);
            int dz = 1 + r.nextInt(kind == 0 || kind == 3 ? 48 : 20);
            heights[i] = y0;
            BlockState s = pick();
            for (int y = y0; y < y0 + dy; y++) for (int z = z0; z < z0 + dz; z++) for (int x = x0; x < x0 + dx; x++) {
                if (kind == 1) {
                    if (r.nextInt(3) == 0) put(x, y, z, pick());
                } else {
                    put(x, y, z, kind == 2 ? Blocks.AIR.defaultBlockState() : s);
                }
            }
        }

        void edge(int i) {
            int y = r.nextInt(height / 16) * 16 + minY + (r.nextInt(2) == 0 ? 0 : 15);
            heights[i] = y;
            for (int z = -16; z < 32; z++) for (int x = -16; x < 32; x++) if (r.nextInt(3) == 0) put(x, y, z, pick());
        }

        void load(int x, int z) {
            ChunkPos pos = new ChunkPos(x, z);
            ProtoChunk c = all.get(pos);
            c.initializeLightSources();
            c.setLightEngine(engine);
            c.setPersistedStatus(ChunkStatus.INITIALIZE_LIGHT);
            loaded.put(pos, c);
            for (int i = 0; i < c.getSectionsCount(); i++) {
                if (!c.getSection(i).hasOnlyAir()) engine.updateSectionStatus(SectionPos.of(pos, c.getSectionYFromSectionIndex(i)), false);
            }
        }

        void unload(int x, int z) {
            ChunkPos pos = new ChunkPos(x, z);
            loaded.remove(pos);
            engine.retainData(pos, false);
            engine.setLightEnabled(pos, false);
            for (int y = engine.getMinLightSection(); y < engine.getMaxLightSection(); y++) {
                engine.queueSectionData(LightLayer.BLOCK, SectionPos.of(pos, y), null);
                engine.queueSectionData(LightLayer.SKY, SectionPos.of(pos, y), null);
            }
            for (int y = getMinSectionY(); y <= getMaxSectionY(); y++) engine.updateSectionStatus(SectionPos.of(pos, y), true);
        }

        void change() {
            for (int count = 1 + r.nextInt(4); count > 0; count--) {
                int x = r.nextInt(48) - 16;
                int near = heights[r.nextInt(heights.length)] + r.nextInt(9) - 4;
                int y = r.nextInt(4) == 0 ? r.nextInt(height) + minY : near;
                int z = r.nextInt(48) - 16;
                put(x, y, z, r.nextInt(3) == 0 ? Blocks.AIR.defaultBlockState() : pick());
            }
            engine.runLightUpdates();
        }

        long layers(LightLayer layer) {
            long h = 0;
            for (int z = -2; z < 3; z++) for (int x = -2; x < 3; x++) h = mix(h, LightOracle.layers(engine, new ChunkPos(x, z), layer));
            return h;
        }

        void print() {
            Oracle.line("light_block", layers(LightLayer.BLOCK));
            Oracle.line("light_sky", layers(LightLayer.SKY));
            long h = 0;
            for (int i = 0; i < 300; i++) {
                int x = r.nextInt(100) - 45, y = r.nextInt(height + 100) + minY - 50, z = r.nextInt(100) - 45;
                BlockPos p = new BlockPos(x, y, z);
                h = mix(h, engine.getLayerListener(LightLayer.BLOCK).getLightValue(p) * 256 + engine.getLayerListener(LightLayer.SKY).getLightValue(p) * 16 + engine.getRawBrightness(p, i % 16));
            }
            Oracle.line("light_values", h);
        }

        CompoundTag saved(int x, int z) {
            ProtoChunk c = all.get(new ChunkPos(x, z));
            List<SerializableChunkData.SectionData> sections = new ArrayList<>();
            for (int y = engine.getMinLightSection(); y < engine.getMaxLightSection(); y++) {
                int i = c.getSectionIndexFromSectionY(y);
                DataLayer block = engine.getLayerListener(LightLayer.BLOCK).getDataLayerData(SectionPos.of(c.getPos(), y));
                DataLayer light = engine.getLayerListener(LightLayer.SKY).getDataLayerData(SectionPos.of(c.getPos(), y));
                boolean inside = i >= 0 && i < c.getSectionsCount();
                block = block != null && !block.isEmpty() ? block.copy() : null;
                light = light != null && !light.isEmpty() ? light.copy() : null;
                if (inside || block != null || light != null) sections.add(new SerializableChunkData.SectionData(y, inside ? c.getSection(i) : null, block, light));
            }
            CompoundTag tag = new SerializableChunkData(
                factory, c.getPos(), c.getMinSectionY(), 0, 0, ChunkStatus.TERRAIN, null, null, UpgradeData.EMPTY, Map.of(),
                new ChunkAccess.PackedTicks(List.of(), List.of()), c.getPostProcessing(), true, sections, List.of(), List.of(), new CompoundTag()).write();
            Oracle.line("light_sections", WorldOracle.hash(tag.get("sections")));
            Oracle.line("light_on", WorldOracle.hash(tag.get("isLightOn")));
            return tag;
        }

        void restore(int x, int z, CompoundTag tag) {
            ChunkPos pos = new ChunkPos(x, z);
            engine.retainData(pos, true);
            for (Tag t : tag.getListOrEmpty("sections")) {
                CompoundTag section = (CompoundTag) t;
                SectionPos at = SectionPos.of(pos, section.getByteOr("Y", (byte) 0));
                section.getByteArray("BlockLight").ifPresent(b -> engine.queueSectionData(LightLayer.BLOCK, at, new DataLayer(b)));
                if (sky) section.getByteArray("SkyLight").ifPresent(b -> engine.queueSectionData(LightLayer.SKY, at, new DataLayer(b)));
            }
        }
    }

    static long layers(LevelLightEngine engine, ChunkPos pos, LightLayer layer) {
        long h = 0;
        for (int y = engine.getMinLightSection(); y < engine.getMaxLightSection(); y++) {
            DataLayer data = engine.getLayerListener(layer).getDataLayerData(SectionPos.of(pos, y));
            if (data == null || data.isEmpty()) {
                h = mix(h, 7);
                continue;
            }
            for (byte b : data.copy().getData()) h = mix(h, b & 255);
        }
        return h;
    }

    static void area(PalettedContainerFactory factory, long seed, int minY, int height, boolean sky) {
        Area a = new Area(factory, seed, minY, height, sky, false);
        for (int i = 0; i < 8; i++) a.load(i % 3 - 1, i / 3 - 1);
        for (int i = 0; i < 8; i++) a.engine.propagateLightSources(new ChunkPos(i % 3 - 1, i / 3 - 1));
        a.engine.runLightUpdates();
        a.print();
        a.load(1, 1);
        a.engine.propagateLightSources(new ChunkPos(1, 1));
        a.engine.runLightUpdates();
        a.print();
        for (int i = 0; i < 60; i++) {
            a.change();
            if (i % 5 == 4) a.print();
        }
        CompoundTag tag = a.saved(0, 0);
        a.unload(0, 0);
        a.engine.runLightUpdates();
        a.print();
        a.restore(0, 0, tag);
        a.engine.runLightUpdates();
        a.print();
        a.load(0, 0);
        a.engine.runLightUpdates();
        a.engine.setLightEnabled(new ChunkPos(0, 0), true);
        a.engine.retainData(new ChunkPos(0, 0), false);
        a.engine.runLightUpdates();
        a.print();
        for (int i = 0; i < 20; i++) a.change();
        a.print();
        a.unload(-1, 0);
        a.load(-1, 0);
        a.engine.propagateLightSources(new ChunkPos(-1, 0));
        a.engine.runLightUpdates();
        a.print();
        a.saved(-1, 0);
        for (ChunkPos pos : List.copyOf(a.loaded.keySet())) a.unload(pos.x(), pos.z());
        a.engine.runLightUpdates();
        a.print();
        for (int i = 0; i < 9; i++) a.load(i % 3 - 1, i / 3 - 1);
        for (int i = 0; i < 9; i++) a.engine.propagateLightSources(new ChunkPos(i % 3 - 1, i / 3 - 1));
        a.engine.runLightUpdates();
        a.print();
    }

    static void edges(PalettedContainerFactory factory, long seed) {
        Area a = new Area(factory, seed, -64, 384, true, true);
        for (int i = 0; i < 9; i++) a.load(i % 3 - 1, i / 3 - 1);
        for (int i = 0; i < 9; i += 2) a.engine.propagateLightSources(new ChunkPos(i % 3 - 1, i / 3 - 1));
        a.engine.runLightUpdates();
        a.print();
        for (int i = 0; i < 40; i++) a.change();
        a.print();
        for (int i = 1; i < 9; i += 2) a.engine.propagateLightSources(new ChunkPos(i % 3 - 1, i / 3 - 1));
        a.engine.runLightUpdates();
        a.print();
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        faces();
        PalettedContainerFactory factory = WorldOracle.writer(new Oracle.Terrain(lookup, "minecraft:overworld", 0));
        for (int seed = 0; seed < 16; seed++) area(factory, seed, WORLDS[seed % 4][0], WORLDS[seed % 4][1], seed % 7 != 6);
        for (int seed = 0; seed < 8; seed++) edges(factory, seed);
    }

    static void light(WorldOracle.Server server, int radius) {
        var source = server.overworld().getChunkSource();
        for (int z = -radius + 2; z <= radius - 2; z++) for (int x = -radius + 2; x <= radius - 2; x++) {
            ChunkAccess c = source.getChunk(x, z, ChunkStatus.FULL, true);
            WorldOracle.check(c != null && c.getPersistedStatus() == ChunkStatus.FULL && c.isLightCorrect(), "the server didn't light " + x + ", " + z);
        }
        for (int z = -radius + 3; z <= radius - 3; z++) for (int x = -radius + 3; x <= radius - 3; x++) {
            ChunkPos pos = new ChunkPos(x, z);
            Oracle.line("server_block_light", layers(source.getLightEngine(), pos, LightLayer.BLOCK));
            Oracle.line("server_sky_light", layers(source.getLightEngine(), pos, LightLayer.SKY));
            CompoundTag tag = SerializableChunkData.copyOf(server.overworld(), source.getChunk(x, z, ChunkStatus.FULL, true)).write();
            Oracle.line("server_sections", WorldOracle.hash(tag.get("sections")));
            Oracle.line("server_on", WorldOracle.hash(tag.get("isLightOn")));
        }
    }

    public static void main(String[] args) {
        try {
            SharedConstants.tryDetectVersion();
            WorldOracle.check(SharedConstants.DEBUG_DISABLE_FEATURES, "features must be disabled");
            Bootstrap.bootStrap();
            for (int i = 2; i < args.length; i++) {
                Path world = Path.of(args[i]).toAbsolutePath();
                CompoundTag level = NbtIo.readCompressed(world.resolve("level.dat"), NbtAccounter.unlimitedHeap());
                CompoundTag data = level.getCompoundOrEmpty("Data");
                data.putBoolean("initialized", true);
                data.getCompoundOrEmpty("spawn").putIntArray("pos", new int[]{1000000, 100, 1000000});
                NbtIo.writeCompressed(level, world.resolve("level.dat"));
                LevelStorageSource source = LevelStorageSource.createDefault(world.getParent());
                LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess(world.getFileName().toString());
                PackRepository packs = ServerPacksSource.createPackRepository(access);
                WorldOracle.serve(access, packs, WorldOracle.load(access, packs), server -> light(server, Integer.parseInt(args[0])));
            }
            Files.writeString(Path.of(args[1]), Oracle.OUT);
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}
