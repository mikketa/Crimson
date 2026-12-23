// The game's side of parity/mobs.blood: entities are read from the NBT that `crimson parity-mobs` wrote, then drawn by the game's own renderers.
// Everything they submit is noted: the texture, the kind of drawing, its order, the vertices, and the pieces of the shadow. No window is opened.
// The numbers that the game draws at random when an entity is made are set to zero: the tail of a guardian, the time of an end crystal. Every id is 1.
// Arguments: client jar, file of entities, output file.
import com.mojang.blaze3d.vertex.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.client.*;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ShadowFeatureRenderer;
import net.minecraft.client.renderer.item.*;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.*;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.*;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

public class MobsOracle {
    static final StringBuilder OUT = new StringBuilder();
    static final boolean TALK = System.getenv("MOBS_TALK") != null;
    static DimensionType dimension;
    static DimensionType[] dimensions;
    static int order;
    static long hash;
    static int count;
    static final ProblemReporter.Collector TOLD = new ProblemReporter.Collector();
    static int drawn;
    static Method shadow;

    static class Place extends ViewOracle.View {
        Ground ground;

        @Override public BlockState getBlockState(BlockPos p) { return rail != null && p.getY() == railY ? rail : Blocks.AIR.defaultBlockState(); }
        @Override public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean load) { return ground; }
        @Override public int getBrightness(LightLayer layer, BlockPos p) {
            return (layer == LightLayer.SKY ? p.getX() + p.getY() * 11 + p.getZ() * 13 : p.getX() * 7 + p.getY() * 3 + p.getZ() * 5) & 15;
        }
        @Override public int getRawBrightness(BlockPos p, int darkening) { return Math.max(getBrightness(LightLayer.BLOCK, p), getBrightness(LightLayer.SKY, p) - darkening); }
        @Override public DimensionType dimensionType() { return dimension; }
        @Override public net.minecraft.world.flag.FeatureFlagSet enabledFeatures() { 
            return net.minecraft.world.flag.FeatureFlags.REGISTRY.allFlags().subtract(net.minecraft.world.flag.FeatureFlagSet.of(net.minecraft.world.flag.FeatureFlags.MINECART_IMPROVEMENTS));
        }
        @Override public net.minecraft.world.Difficulty getDifficulty() { return net.minecraft.world.Difficulty.NORMAL; }
        @Override public long getGameTime() { return 1000; }
    }

    static class Ground extends LevelChunk {
        static final Block[] BLOCKS = {Blocks.STONE, Blocks.AIR, Blocks.GRASS_BLOCK, Blocks.OAK_SLAB, Blocks.BARRIER, Blocks.GLASS, Blocks.OAK_LEAVES, Blocks.OAK_FENCE};

        Ground() { super(null, null); }
        @Override public BlockState getBlockState(BlockPos p) { return BLOCKS[(p.getX() * 5 + p.getY() * 3 + p.getZ() * 7) & 7].defaultBlockState(); }
    }

    static final StringBuilder HELD = new StringBuilder();
    static BlockState rail;
    static int railY;

    static void held(PoseStack poses, String name, int light) {
        long sum = 0;
        for (float v : poses.last().pose().get(new float[16])) sum = ViewOracle.mix(sum, v + 0.0F);
        for (Direction side : new Direction[]{Direction.UP, Direction.SOUTH, Direction.EAST}) {
            var n = poses.last().transformNormal(side.getUnitVec3f(), new org.joml.Vector3f());
            sum = sum * 31 + packed(n.x, n.y, n.z);
        }
        HELD.append(" holds " + name + " " + light + " " + Long.toUnsignedString(sum) + "\n");
    }

    static class Teller implements net.minecraft.client.renderer.special.SpecialModelRenderer<String> {
        @Override public void submit(String name, PoseStack poses, SubmitNodeCollector to, int light, int overlay, boolean foil, int outline) { held(poses, name, light); }
        @Override public void getExtents(java.util.function.Consumer<org.joml.Vector3fc> output) {}
        @Override public String extractArgument(net.minecraft.world.item.ItemStack stack) { return null; }
    }

    record Named(String name) implements net.minecraft.client.renderer.block.dispatch.BlockStateModelPart {
        @Override public List<net.minecraft.client.resources.model.geometry.BakedQuad> getQuads(Direction side) { return List.of(); }
        @Override public boolean useAmbientOcclusion() { return false; }
        @Override public net.minecraft.client.resources.model.sprite.Material.Baked particleMaterial() { return null; }
        @Override public int materialFlags() { return 0; }
    }

    static class NoItems extends ItemModelResolver {
        NoItems() { super(null); }
        @Override public void appendItemLayers(ItemStackRenderState out, net.minecraft.world.item.ItemStack item, net.minecraft.world.item.ItemDisplayContext context,
            net.minecraft.world.level.Level level, ItemOwner owner, int seed) {
            out.newLayer().setupSpecialModel(new Teller(), BuiltInRegistries.ITEM.getKey(item.getItem()).getPath() + " " + context.getSerializedName());
        }
    }

    static int signed(float v) { return (int) (Math.clamp(v, -1.0F, 1.0F) * 127.0F) & 255; }

    static int packed(float x, float y, float z) { return signed(x) | signed(y) << 8 | signed(z) << 16; }

    static void vertex(Object[] a) {
        StringBuilder text = TALK ? new StringBuilder("  ") : null;
        for (int i = 0; i < 3; i++) hash = ViewOracle.mix(hash, (Float) a[i]);
        int normal = packed((Float) a[8], (Float) a[9], (Float) a[10]);
        hash = hash * 31 + normal;
        hash = ViewOracle.mix(ViewOracle.mix(hash, (Float) a[4]), (Float) a[5]);
        hash = (hash * 31 + (Integer) a[7]) * 31 + ((Integer) a[3] & 0xFFFFFFFFL);
        count++;
        if (TALK) OUT.append("  " + a[0] + " " + a[1] + " " + a[2] + " n" + Integer.toHexString(normal) + " " + a[4] + " " + a[5] + " l" + Integer.toHexString((Integer) a[7]) + " c" + Integer.toHexString((Integer) a[3]) + "\n");
    }

    static String texture(RenderType type) throws Exception {
        Object setup = field(RenderType.class, "state").get(type);
        Object bound = ((Map<?, ?>) field(setup.getClass(), "textures").get(setup)).get("Sampler0");
        Method location = bound.getClass().getDeclaredMethod("location");
        location.setAccessible(true);
        return ((Identifier) location.invoke(bound)).getPath();
    }

    static String bits(float v) { return (TALK ? v + "/" : "") + Float.floatToRawIntBits(v) + " "; }

    static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static final VertexConsumer POINTS = ViewOracle.stub(VertexConsumer.class, Map.of("addVertex", a -> { vertex(a); return null; }));

    static final SubmitNodeCollector DRAWS = (SubmitNodeCollector) Proxy.newProxyInstance(MobsOracle.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class}, (self, method, a) -> {
        switch (method.getName()) {
            case "order" -> {
                order = (Integer) a[0];
                return self;
            }
            case "submitModel" -> {
                if (method.isDefault()) return InvocationHandler.invokeDefault(self, method, a);
                RenderType type = (RenderType) a[3];
                int mark = OUT.length();
                hash = 0;
                count = 0;
                @SuppressWarnings("unchecked") Model<Object> model = (Model<Object>) a[0];
                model.setupAnim(a[1]);
                model.renderToBuffer((PoseStack) a[2], POINTS, (Integer) a[4], (Integer) a[5], (Integer) a[6]);
                String line = " " + order + " " + field(RenderType.class, "name").get(type) + " " + texture(type) + " " + count + " " + Long.toUnsignedString(hash) + "\n";
                OUT.insert(mark, line);
                order = 0;
                return null;
            }
            case "submitBlockModel" -> {
                @SuppressWarnings("unchecked") var parts = (List<Named>) a[2];
                held((PoseStack) a[0], parts.getFirst().name() + " none", (Integer) a[4]);
                return null;
            }
            case "submitShadow" -> {
                hash = 0;
                count = 0;
                int mark = OUT.length();
                Method prepare = ViewOracle.method(ShadowFeatureRenderer.class, "prepare", ShadowFeatureRenderer.Submit.class, VertexConsumer.class);
                @SuppressWarnings("unchecked") var pieces = (List<EntityRenderState.ShadowPiece>) a[2];
                prepare.invoke(ShapesOracle.blank(ShadowFeatureRenderer.class), new ShadowFeatureRenderer.Submit(((PoseStack) a[0]).last().pose(), (Float) a[1], pieces), POINTS);
                OUT.insert(mark, " shadow " + count + " " + Long.toUnsignedString(hash) + "\n");
                return null;
            }
            default -> {
                if (method.isDefault()) return InvocationHandler.invokeDefault(self, method, a);
                throw new IllegalStateException(method.getName());
            }
        }
    });

    static ResourceManager assets(Path jar) throws Exception {
        PackLocationInfo info = new PackLocationInfo("vanilla", Component.empty(), PackSource.BUILT_IN, Optional.empty());
        return new MultiPackResourceManager(PackType.CLIENT_RESOURCES, List.of(new PathPackResources(info, FileSystems.newFileSystem(jar).getPath("/"))));
    }

    static void seat(Entity vehicle) {
        for (Entity rider : vehicle.getPassengers()) {
            vehicle.positionRider(rider);
            seat(rider);
        }
    }

    static void draw(Map<EntityType<?>, EntityRenderer<?, ?>> renderers, Entity e, Vec3 from) throws Exception {
        if (e instanceof Guardian) for (String name : new String[]{"clientSideTailAnimation", "clientSideTailAnimationO"}) field(Guardian.class, name).setFloat(e, 0.0F);
        if (e instanceof EndCrystal crystal) crystal.time = 0;
        e.xo = e.xOld = e.getX();
        e.yo = e.yOld = e.getY();
        e.zo = e.zOld = e.getZ();
        e.yRotO = e.getYRot();
        e.xRotO = e.getXRot();
        if (e instanceof LivingEntity living) {
            living.yBodyRot = living instanceof net.minecraft.world.entity.monster.Shulker ? 0.0F : e.getYRot();
            living.yHeadRot = e.getYRot();
            living.yBodyRotO = living.yBodyRot;
            living.yHeadRotO = living.yHeadRot;
        }
        @SuppressWarnings("unchecked") EntityRenderer<Entity, EntityRenderState> renderer = (EntityRenderer<Entity, EntityRenderState>) renderers.get(e.getType());
        dimension = dimensions[drawn & 1];
        EntityRenderState state = renderer.createRenderState(e, 0.0F);
        state.distanceToCameraSq = drawn * 37 % 300;
        double away = drawn * 53 % 300;
        Entity.setViewScale(net.minecraft.util.Mth.clamp((2 + drawn % 23) / 8.0, 1.0, 2.5));
        net.minecraft.world.phys.AABB box = e.getBoundingBox();
        long edges = 0;
        for (double v : new double[]{box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ}) edges = edges * 31 + Double.doubleToRawLongBits(v);
        drawn++;
        shadow.invoke(renderer, state, Minecraft.getInstance(), e.level());
        OUT.append(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath() + " " + bits(e.getEyeHeight()) + bits(e.getBbWidth()) + bits(e.getBbHeight()) + bits(state.shadowRadius) + Long.toUnsignedString(edges) + " " + e.shouldRenderAtSqrDistance(away * away) + "\n");
        PoseStack poses = new PoseStack();
        Vec3 offset = renderer.getRenderOffset(state);
        poses.translate(state.x - from.x + offset.x(), state.y - from.y + offset.y(), state.z - from.z + offset.z());
        order = 0;
        HELD.setLength(0);
        renderer.submit(state, poses, DRAWS, new CameraRenderState());
        OUT.append(HELD);
        if (!state.shadowPieces.isEmpty()) DRAWS.submitShadow(poses, state.shadowRadius, state.shadowPieces);
        for (Entity rider : e.getPassengers()) draw(renderers, rider, from);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ClientBootstrap.bootstrap();
        ViewOracle.data(Path.of(args[0]));
        ViewOracle.prepare();
        ViewOracle.option("entityShadows", true);
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(new RegistryAccess.ImmutableRegistryAccess(java.util.stream.Stream.concat(
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY).registries(), ViewOracle.registries.registries()))).forEach(pending -> pending.apply());
        ResourceManager data = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(new PathPackResources(
            new PackLocationInfo("vanilla", Component.empty(), PackSource.BUILT_IN, Optional.empty()), FileSystems.newFileSystem(Path.of(args[0])).getPath("/"))));
        for (Registry.PendingTags<?> tags : net.minecraft.tags.TagLoader.loadTagsForExistingRegistries(data, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY))) tags.apply();
        var types = ViewOracle.registries.lookupOrThrow(Registries.DIMENSION_TYPE);
        dimensions = new DimensionType[]{types.getValueOrThrow(BuiltinDimensionTypes.OVERWORLD), types.getValueOrThrow(BuiltinDimensionTypes.NETHER)};
        ResourceManager resources = assets(Path.of(args[0]));
        EquipmentAssetManager equipment = new EquipmentAssetManager();
        equipment.reload(new PreparableReloadListener.SharedState(resources), Runnable::run, new PreparableReloadListener.PreparationBarrier() {
            @Override public <T> java.util.concurrent.CompletableFuture<T> wait(T value) { return java.util.concurrent.CompletableFuture.completedFuture(value); }
        }, Runnable::run).join();
        BlockModelResolver blocks = new BlockModelResolver(null) {
            @Override public void update(net.minecraft.client.renderer.block.BlockModelRenderState out, BlockState state, net.minecraft.client.renderer.block.model.BlockDisplayContext context) {
                out.setupModel(new org.joml.Matrix4f(), false).add(new Named(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath()));
                out.blockLightCoords = net.minecraft.util.LightCoordsUtil.pack(state.getLightEmission(), 0);
            }
            @Override public void updateForItemFrame(net.minecraft.client.renderer.block.BlockModelRenderState out, boolean glows, boolean map) {
                out.setupModel(new org.joml.Matrix4f(), false).add(new Named("item_frame"));
            }
        };
        var dispatcher = ShapesOracle.blank(EntityRenderDispatcher.class);
        var context = new EntityRendererProvider.Context(dispatcher, blocks, new NoItems(), null, resources, EntityModelSet.vanilla(), equipment, null, null, null, null);
        Map<EntityType<?>, EntityRenderer<?, ?>> renderers = new HashMap<>();
        Place level = ShapesOracle.blank(Place.class);
        PlayerOracle.set(level, "random", net.minecraft.util.RandomSource.create(0));
        PlayerOracle.set(level, "isClientSide", true);
        PlayerOracle.set(level, "minecraft", ViewOracle.client);
        level.attributes = net.minecraft.world.attribute.EnvironmentAttributeSystem.builder()
            .addConstantLayer(net.minecraft.world.attribute.EnvironmentAttributes.PIGLINS_ZOMBIFY, v -> false).build();
        level.ground = ShapesOracle.blank(Ground.class);
        shadow = ViewOracle.method(EntityRenderer.class, "extractShadow", EntityRenderState.class, Minecraft.class, net.minecraft.world.level.Level.class);
        CompoundTag root;
        try (var in = new DataInputStream(Files.newInputStream(Path.of(args[1])))) { root = NbtIo.read(in, NbtAccounter.unlimitedHeap()); }
        for (Tag t : root.getListOrEmpty("entities")) {
            String along = ((CompoundTag) t).getStringOr("rail", "");
            rail = along.isEmpty() ? null : Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, along.equals("east_west") ? net.minecraft.world.level.block.state.properties.RailShape.EAST_WEST
                : net.minecraft.world.level.block.state.properties.RailShape.NORTH_SOUTH);
            Entity e = EntityType.loadEntityRecursive(TagValueInput.create(TALK ? TOLD : ProblemReporter.DISCARDING, ViewOracle.registries, (CompoundTag) t), level, EntitySpawnReason.LOAD, EntityProcessor.NOP);
            for (Entity all : e.getSelfAndPassengers().toList()) if (!renderers.containsKey(all.getType())) {
                @SuppressWarnings("unchecked") var provider = (EntityRendererProvider<?>) ((Map<EntityType<?>, ?>) field(EntityRenderers.class, "PROVIDERS").get(null)).get(all.getType());
                renderers.put(all.getType(), provider.create(context));
            }
            railY = e.getBlockY();
            for (Entity all : e.getSelfAndPassengers().toList()) all.setId(1);
            seat(e);
            draw(renderers, e, new Vec3(BlockPos.containing(e.position())));
        }
        if (TALK) System.err.println("TOLD " + TOLD.getReport());
        try (PrintStream out = new PrintStream(Files.newOutputStream(Path.of(args[2])))) { out.print(OUT); }
        System.exit(0);
    }
}
