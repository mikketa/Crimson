// The game's side of parity/shapes.blood. A falling item stands for the entity that shapes depend on.
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

public class ShapesOracle {
    static final String[] COMMON = {
        "stone", "stone", "ice", "blue_ice", "packed_ice", "slime_block", "honey_block", "soul_sand", "cobweb", "ladder", "ladder", "vine",
        "scaffolding", "scaffolding", "powder_snow", "powder_snow", "water", "water", "water", "water", "lava", "lava", "bubble_column", "bubble_column",
        "sweet_berry_bush", "oak_stairs", "oak_stairs", "oak_slab", "oak_slab", "oak_fence", "oak_fence_gate", "cobblestone_wall", "oak_trapdoor",
        "oak_door", "snow", "snow", "white_carpet", "farmland", "dirt_path", "mud", "red_bed", "chest", "anvil", "hopper", "cauldron",
        "lily_pad", "bamboo", "pointed_dripstone", "big_dripleaf", "flower_pot", "iron_bars", "lantern", "iron_chain", "end_rod", "candle", "sea_pickle",
        "turtle_egg", "azalea", "oak_leaves", "sand", "magma_block", "sticky_piston",
    };

    static long mix(long hash, long value) { return hash * 31 + value; }

    static long mix(long hash, double value) { return mix(hash, Double.doubleToRawLongBits(value == 0.0 ? 0.0 : value)); }

    static class Cells implements CollisionGetter {
        final LevelHeightAccessor bounds;
        final ProtoChunk[] chunks;
        final int x, z, size;
        final boolean repeats;
        RandomSource r;

        Cells(LevelHeightAccessor bounds, ProtoChunk[] chunks, int x, int z, int size, boolean repeats) {
            this.bounds = bounds;
            this.chunks = chunks;
            this.x = x;
            this.z = z;
            this.size = size;
            this.repeats = repeats;
        }

        Cells(PalettedContainerFactory factory, long seed, int boxes) {
            this(LevelHeightAccessor.create(0, 64), new ProtoChunk[4], 0, 0, 2, true);
            r = Oracle.source(false, seed);
            for (int i = 0; i < 4; i++) chunks[i] = new ProtoChunk(new ChunkPos(i & 1, i >> 1), UpgradeData.EMPTY, bounds, factory, null);
            for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) for (int y = 0; y < 4; y++) put(x, y, z, Blocks.STONE.defaultBlockState());
            for (int n = 0; n < boxes; n++) {
                int kind = r.nextInt(4), x0 = r.nextInt(32), y0 = r.nextInt(28), z0 = r.nextInt(32);
                int dx = 1 + r.nextInt(kind == 0 ? 12 : kind == 1 ? 2 : 5);
                int dy = 1 + r.nextInt(kind == 0 ? 2 : kind == 1 ? 12 : 4);
                int dz = 1 + r.nextInt(kind == 0 ? 12 : kind == 1 ? 2 : 5);
                BlockState s = pick();
                for (int y = y0; y < y0 + dy; y++) for (int z = z0; z < z0 + dz; z++) for (int x = x0; x < x0 + dx; x++) {
                    if (kind == 3) {
                        if (r.nextInt(3) != 0) continue;
                        s = pick();
                    }
                    put(x & 31, y, z & 31, kind == 2 ? Blocks.AIR.defaultBlockState() : s);
                }
            }
            for (int i = 0; i < boxes / 4; i++) scene((i & 1) == 0);
        }

        void scene(boolean wet) {
            Direction[] facings = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
            int x = r.nextInt(32), y = 4 + r.nextInt(20), z = r.nextInt(32), side = r.nextInt(4);
            if (wet) {
                Block wall = new Block[]{Blocks.ICE, Blocks.STONE, Blocks.GLASS, Blocks.BLUE_ICE}[r.nextInt(4)];
                for (int h = 0; h < 3; h++) {
                    put(x, y + h, z, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8));
                    put(x + facings[side].getStepX() & 31, y + h, z + facings[side].getStepZ() & 31, wall.defaultBlockState());
                }
                return;
            }
            int other = r.nextInt(4) == 0 ? 3 - side : side;
            for (int h = 0; h < 3; h++) put(x, y + h, z, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, facings[side]));
            put(x, y + 3, z, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true).setValue(TrapDoorBlock.FACING, facings[other]));
            put(x, y + 4, z, Blocks.AIR.defaultBlockState());
            put(x, y + 5, z, Blocks.AIR.defaultBlockState());
        }

        boolean loaded(int x, int z) { return repeats ? (x & 7) != 5 || (z & 3) != 1 : x >= 0 && x < size && z >= 0 && z < size; }

        BlockState pick() {
            if (r.nextInt(8) == 0) return Block.stateById(r.nextInt(Block.BLOCK_STATE_REGISTRY.size()));
            List<BlockState> states = BuiltInRegistries.BLOCK.getValue(Identifier.parse(COMMON[r.nextInt(COMMON.length)])).getStateDefinition().getPossibleStates();
            return states.get(r.nextInt(states.size()));
        }

        void put(int x, int y, int z, BlockState s) { chunks[(x >> 4) + (z >> 4) * 2].setBlockState(new BlockPos(x, y, z), s, 0); }

        ProtoChunk chunk(int x, int z) { return loaded(x - this.x, z - this.z) ? chunks[Math.floorMod(x - this.x, size) + Math.floorMod(z - this.z, size) * size] : null; }

        @Override public BlockState getBlockState(BlockPos p) {
            ProtoChunk c = chunk(p.getX() >> 4, p.getZ() >> 4);
            return c == null ? Blocks.VOID_AIR.defaultBlockState() : c.getBlockState(p);
        }
        @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override public WorldBorder getWorldBorder() { return new WorldBorder(); }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return chunk(x, z); }
        @Override public List<VoxelShape> getEntityCollisions(Entity e, AABB box) { return List.of(); }
        @Override public int getMinY() { return bounds.getMinY(); }
        @Override public int getHeight() { return bounds.getHeight(); }
    }

    static long boxes(long hash, VoxelShape s) {
        for (AABB b : s.toAabbs()) for (double v : new double[]{b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ}) hash = mix(hash, v);
        if (!s.isEmpty()) for (Direction.Axis a : Direction.Axis.values()) for (double v : s.getCoords(a)) hash = mix(hash, v);
        return mix(hash, 7);
    }

    static long hit(long h, BlockHitResult hit) {
        h = mix(mix(mix(h, hit.getLocation().x), hit.getLocation().y), hit.getLocation().z);
        h = mix(h, hit.getDirection().ordinal() * 4 + (hit.isInside() ? 2 : 0) + (hit.getType() == HitResult.Type.MISS ? 1 : 0));
        return mix(mix(mix(h, hit.getBlockPos().getX() & 0xFFFFFFFFL), hit.getBlockPos().getY() & 0xFFFFFFFFL), hit.getBlockPos().getZ() & 0xFFFFFFFFL);
    }

    static double near(RandomSource r, int reach) {
        double v = r.nextInt(2) == 0 ? (double) (r.nextInt(reach * 32) - reach * 8) / 16.0 : r.nextDouble() * (double) (reach * 2) - (double) (reach / 2);
        return v + (double) (r.nextInt(5) - 2) * 0.00000004;
    }

    static Vec3 point(RandomSource r, BlockPos pos, int reach) {
        double x = near(r, reach), y = near(r, reach), z = near(r, reach);
        return new Vec3((double) pos.getX() + x, (double) pos.getY() + y, (double) pos.getZ() + z);
    }

    static AABB body(RandomSource r, Vec3 corner) {
        int kind = r.nextInt(4);
        double width = kind == 0 ? r.nextDouble() * 2.0 : 0.6F;
        double tall = kind == 0 ? r.nextDouble() * 2.0 : kind == 1 ? 0.000001 : kind == 2 ? 0.6F : 1.8F;
        return new AABB(corner.x, corner.y, corner.z, corner.x + width, corner.y + tall, corner.z + width);
    }

    static BlockPos somewhere(RandomSource r, int reach) {
        int x = r.nextInt(reach * 2) - reach, y = r.nextInt(32), z = r.nextInt(reach * 2) - reach;
        return new BlockPos(x, y, z);
    }

    static CollisionContext watcher(RandomSource r, BlockPos pos) throws Exception {
        double y = near(r, 2);
        boolean descending = r.nextInt(2) == 0;
        double fall = r.nextInt(2) == 0 ? 2.5 : 3.0;
        return context((double) pos.getY() + y, descending, fall);
    }

    static ItemEntity faller;

    static <T> T blank(Class<T> type) throws Exception {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    static <T> void bind(Holder.Reference<T> holder, List<TagKey<T>> tags) throws Exception {
        var bind = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
        bind.setAccessible(true);
        bind.invoke(holder, tags);
    }

    static CollisionContext context(double y, boolean descending, double fall) throws Exception {
        if (faller == null) {
            bind(EntityTypes.ITEM.builtInRegistryHolder(), List.of());
            faller = blank(ItemEntity.class);
            var type = Entity.class.getDeclaredField("type");
            type.setAccessible(true);
            type.set(faller, EntityTypes.ITEM);
        }
        faller.fallDistance = fall;
        return new EntityCollisionContext(descending, false, y, ItemStack.EMPTY, false, faller) {};
    }

    static void states(Cells c) throws Exception {
        RandomSource r = Oracle.source(false, 11);
        for (Block block : BuiltInRegistries.BLOCK) {
            long h = 0;
            for (BlockState s : block.getStateDefinition().getPossibleStates()) {
                BlockPos pos = somewhere(r, 3000000);
                h = boxes(h, s.getShape(c, pos).move(pos));
                h = boxes(h, s.getCollisionShape(c, pos).move(pos));
                h = boxes(h, s.getInteractionShape(c, pos).move(pos));
                h = boxes(h, s.getCollisionShape(c, pos, watcher(r, pos)).move(pos));
                h = mix(h, (s.hasLargeCollisionShape() ? 2 : 0) + (s.isCollisionShapeFullBlock(c, pos) ? 1 : 0));
            }
            Oracle.line("shapes", h);
        }
    }

    static void single(Cells c) {
        RandomSource r = Oracle.source(false, 12);
        for (int n = 0; n < 400; n++) {
            long h = 0;
            for (int i = 0; i < 200; i++) {
                BlockState s = Block.stateById(r.nextInt(Block.BLOCK_STATE_REGISTRY.size()));
                BlockPos pos = somewhere(r, 40);
                VoxelShape shape = s.getCollisionShape(c, pos).move(pos);
                AABB box = body(r, point(r, pos, 2));
                h = mix(h, Shapes.joinIsNotEmpty(shape, Shapes.create(box), BooleanOp.AND) ? 1 : 0);
                double distance = near(r, 2);
                for (Direction.Axis a : Direction.Axis.values()) h = mix(h, shape.collide(a, box, distance));
                Vec3 from = point(r, pos, 2), to = point(r, pos, 2);
                BlockHitResult hit = s.getShape(c, pos).clip(from, to, pos);
                if (hit != null) h = hit(h, hit);
            }
            Oracle.line("shape_contacts", h);
        }
    }

    static void world(PalettedContainerFactory factory, long seed) throws Exception {
        Cells c = new Cells(factory, seed, 160);
        RandomSource r = Oracle.source(false, seed);
        var collide = Entity.class.getDeclaredMethod("collideWithShapes", Vec3.class, AABB.class, List.class);
        collide.setAccessible(true);
        for (int n = 0; n < 100; n++) {
            long clips = 0, boxes = 0;
            long[] paths = {0};
            for (int i = 0; i < 40; i++) {
                BlockPos pos = somewhere(r, 70);
                Vec3 from = point(r, pos, 2), to = point(r, pos, 8);
                CollisionContext context = watcher(r, pos);
                ClipContext.Block surface = r.nextInt(2) == 0 ? ClipContext.Block.OUTLINE : ClipContext.Block.COLLIDER;
                ClipContext.Fluid fluids = new ClipContext.Fluid[]{ClipContext.Fluid.NONE, ClipContext.Fluid.SOURCE_ONLY, ClipContext.Fluid.WATER, ClipContext.Fluid.ANY}[r.nextInt(4)];
                clips = hit(clips, c.clip(new ClipContext(from, to, surface, fluids, context)));
                AABB box = body(r, to);
                BlockGetter.forEachBlockIntersectedBetween(from, to, box, (p, step) -> {
                    for (int v : new int[]{p.getX(), p.getY(), p.getZ(), step}) paths[0] = mix(paths[0], v & 0xFFFFFFFFL);
                    return true;
                });
                List<BlockPos> touched = new ArrayList<>();
                BlockCollisions<VoxelShape> near = new BlockCollisions<>(c, context, box, false, (p, shape) -> { touched.add(p.immutable()); return shape; });
                while (near.hasNext()) boxes = boxes(boxes, near.next());
                BlockPos best = null;
                for (BlockPos p : touched) {
                    double d = p.distToCenterSqr(from);
                    if (best == null || d < best.distToCenterSqr(from) || d == best.distToCenterSqr(from) && best.compareTo(p) < 0) best = p;
                }
                if (best != null) for (int v : new int[]{best.getX(), best.getY(), best.getZ()}) boxes = mix(boxes, v & 0xFFFFFFFFL);
                AABB start = body(r, from);
                Vec3 d = to.subtract(from);
                if (i % 4 == 0) d = new Vec3(d.x, d.y, -d.x);
                List<VoxelShape> shapes = new ArrayList<>();
                c.getBlockCollisionsFromContext(context, start.expandTowards(d)).forEach(shapes::add);
                Vec3 moved = (Vec3) collide.invoke(null, d, start, shapes);
                boxes = mix(mix(mix(boxes, moved.x), moved.y), moved.z);
            }
            Oracle.line("clips", clips);
            Oracle.line("swept_blocks", paths[0]);
            Oracle.line("collisions", boxes);
        }
    }

    static void warm(PalettedContainerFactory factory) {
        Cells c = new Cells(factory, 0, 0);
        for (BlockState s : Block.BLOCK_STATE_REGISTRY) s.getFluidState().getShape(c, new BlockPos(0, 40, 0));
    }

    static void bindFluids() throws Exception {
        for (Fluid f : List.of(Fluids.WATER, Fluids.FLOWING_WATER)) bind(f.builtInRegistryHolder(), List.of(FluidTags.WATER));
        for (Fluid f : List.of(Fluids.LAVA, Fluids.FLOWING_LAVA)) bind(f.builtInRegistryHolder(), List.of(FluidTags.LAVA));
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        bindFluids();
        PalettedContainerFactory factory = WorldOracle.writer(new Oracle.Terrain(lookup, "minecraft:overworld", 0));
        warm(factory);
        Cells c = new Cells(factory, 0, 0);
        states(c);
        single(c);
        for (int seed = 0; seed < 6; seed++) world(factory, seed);
    }
}
