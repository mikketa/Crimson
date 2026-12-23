// Prints the block atlas, the models of every state and the vertices of sections from the client's own classes, in the same order as parity/mesh.blood.
// No window is opened: the few client objects that need one are made without their constructor. Arguments: client jar, output file, sections written by `crimson parity-mesh`.
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Transparency;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.SharedConstants;
import net.minecraft.client.ClientBootstrap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.BellRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.LegacyStuffWrapper;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.model.BlockStateModelLoader;
import net.minecraft.client.resources.model.ClientItemInfoLoader;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ResolvedModel;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.MaterialBaker;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.AtlasIds;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagLoader;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.DryFoliageColor;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.GrassColor;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import sun.misc.Unsafe;

public class MeshOracle {
    static final StringBuilder OUT = new StringBuilder();
    static final Executor HERE = Runnable::run;
    static final int LEVELS = 4;
    static Unsafe unsafe;

    static void line(String tag, long bits) { OUT.append(tag).append(' ').append(Long.toUnsignedString(bits)).append('\n'); }

    static long mix(long hash, long value) { return hash * 31 + value; }

    static long mix(long hash, float value) { return hash * 31 + (Float.floatToRawIntBits(value) & 0xFFFFFFFFL); }

    static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static void put(Object target, Class<?> type, String name, Object value) throws Exception {
        Field f = field(type, name);
        if (target == null) unsafe.putObject(unsafe.staticFieldBase(f), unsafe.staticFieldOffset(f), value);
        else unsafe.putObject(target, unsafe.objectFieldOffset(f), value);
    }

    static Object call(Class<?> type, String name, Object... args) throws Exception {
        for (Method m : type.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            m.setAccessible(true);
            return m.invoke(null, args);
        }
        throw new NoSuchMethodException(name);
    }

    static void option(Options options, String name, Object value) throws Exception {
        Object instance = unsafe.allocateInstance(OptionInstance.class);
        put(instance, OptionInstance.class, "value", value);
        put(options, Options.class, name, instance);
    }

    static void fakeClient() throws Exception {
        unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
        Minecraft client = (Minecraft) unsafe.allocateInstance(Minecraft.class);
        Options options = (Options) unsafe.allocateInstance(Options.class);
        option(options, "textureFiltering", TextureFilteringMethod.NONE);
        option(options, "maxAnisotropyBit", 1);
        option(options, "biomeBlendRadius", 2);
        put(client, Minecraft.class, "options", options);
        put(null, Minecraft.class, "instance", client);
    }

    static long animation(SpriteContents c) throws Exception {
        Map<Object, Integer> frames = new IdentityHashMap<>();
        Int2ObjectMap<GpuTextureView> views = new Int2ObjectOpenHashMap<>();
        for (int f : c.getUniqueFrames()) {
            GpuTextureView view = ViewOracle.stub(GpuTextureView.class, Map.of());
            views.put(f, view);
            frames.put(view, f);
        }
        long[] h = {0};
        RenderPass pass = ViewOracle.stub(RenderPass.class, Map.of(
            "setUniform", a -> a[1] instanceof GpuTextureView view ? h[0] = mix(h[0], (long) frames.get(view)) : null,
            "draw", a -> h[0] = mix(h[0], (long) ((Integer) a[2] >> 3))));
        put(null, RenderSystem.class, "fallbackPipelineCache", new ViewOracle.Pipelines());
        var constructor = SpriteContents.AnimationState.class.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        var state = (SpriteContents.AnimationState) constructor.newInstance(c, field(SpriteContents.class, "animatedTexture").get(c), views, null);
        for (int i = 0; i < 2000; i++) {
            state.tick();
            if (state.needsToDraw()) state.drawToAtlas(pass, null);
            h[0] = mix(h[0], 5L);
        }
        return h[0];
    }

    static void dumpAnimations() throws Exception {
        RandomSource r = new LegacyRandomSource(263);
        for (int n = 0; n < 200; n++) {
            int across = 1 + r.nextInt(3), down = 1 + r.nextInt(6);
            String text = "{\"frametime\":" + (1 + r.nextInt(5)) + ",\"interpolate\":" + (r.nextInt(2) == 0);
            if (r.nextInt(3) != 0) text += ",\"width\":" + (4 + r.nextInt(2) * 4);
            if (r.nextInt(3) != 0) text += ",\"height\":" + (4 + r.nextInt(2) * 4);
            if (r.nextInt(4) != 0) {
                text += ",\"frames\":[";
                for (int i = 0, count = 1 + r.nextInt(8); i < count; i++) {
                    int frame = r.nextInt(across * down);
                    if (i > 0) text += ",";
                    text += r.nextInt(2) == 0 ? "" + frame : "{\"index\":" + frame + ",\"time\":" + (1 + r.nextInt(4)) + "}";
                }
                text += "]";
            }
            var section = AnimationMetadataSection.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text + "}")).getOrThrow();
            FrameSize size = section.calculateFrameSize(across * 8, down * 8);
            if (across * 8 % size.width() != 0 || down * 8 % size.height() != 0) {
                line("made_animation", (size.width() * 1000L + size.height()) * 31);
                continue;
            }
            NativeImage image = new NativeImage(across * 8, down * 8, true);
            SpriteContents c = new SpriteContents(
                Identifier.withDefaultNamespace("made"), size, image, Optional.of(section), List.of(), Optional.empty());
            line("made_animation", mix(c.width() * 1000L + c.height(), c.isAnimated() ? animation(c) : 0L));
            image.close();
        }
    }

    static void dumpAtlas(SpriteLoader.Preparations atlas) throws Exception {
        List<TextureAtlasSprite> sprites = new ArrayList<>(atlas.regions().values());
        sprites.sort(Comparator.comparing(s -> s.contents().name().getPath()));
        int padding = field(TextureAtlasSprite.class, "padding").getInt(atlas.missing());
        line("atlas", (long) atlas.width() << 40 | (long) atlas.height() << 16 | atlas.mipLevel() << 8 | padding);
        Field levels = field(SpriteContents.class, "byMipLevel");
        for (TextureAtlasSprite s : sprites) {
            SpriteContents c = s.contents();
            line("sprite", (long) s.getX() << 48 | (long) s.getY() << 32 | (long) c.width() << 16 | c.height());
            long h = 0;
            for (float v : new float[]{s.getU0(), s.getU1(), s.getV0(), s.getV1()}) h = mix(h, v);
            if (c.isAnimated()) for (int f : c.getUniqueFrames()) h = mix(h, (long) f);
            Transparency t = c.transparency();
            line(c.name().getPath(), mix(h, (t.hasTransparent() ? 1L : 0L) | (t.hasTranslucent() ? 2L : 0L)));
            for (NativeImage image : (NativeImage[]) levels.get(c)) {
                long p = 0;
                for (int y = 0; y < image.getHeight(); y++)
                    for (int x = 0; x < image.getWidth(); x++) p = mix(p, image.getPixel(x, y) & 0xFFFFFFFFL);
                line("pixels", p);
            }
            if (c.isAnimated()) line("animation", animation(c));
        }
    }

    static long hashQuad(long h, BakedQuad q) {
        for (int i = 0; i < 4; i++) {
            Vector3fc p = q.position(i);
            h = mix(mix(mix(h, p.x()), p.y()), p.z());
            h = mix(mix(h, UVPair.unpackU(q.packedUV(i))), UVPair.unpackV(q.packedUV(i)));
        }
        BakedQuad.MaterialInfo m = q.materialInfo();
        h = mix(mix(h, m.sprite().getU0()), m.sprite().getV0());
        h = mix(mix(h, (long) q.direction().get3DDataValue()), (long) m.layer().ordinal());
        h = mix(h, m.shadeDirectionOverride() == null ? 6L : m.shadeDirectionOverride().get3DDataValue());
        return mix(mix(h, (long) m.lightEmission()), m.tintIndex() & 0xFFFFFFFFL);
    }

    static long hashPart(BlockStateModelPart p) {
        long h = p.useAmbientOcclusion() ? 1L : 0L;
        for (int side = 0; side < 7; side++) {
            List<BakedQuad> quads = p.getQuads(side == 6 ? null : Direction.from3DDataValue(side));
            h = mix(h, (long) quads.size());
            for (BakedQuad q : quads) h = hashQuad(h, q);
        }
        return h;
    }

    static void dumpModels(BlockStateModelSet models) {
        Map<BlockStateModelPart, Long> hashes = new IdentityHashMap<>();
        RandomSource random = RandomSource.createThreadLocalInstance(0L);
        List<BlockStateModelPart> parts = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            long h = 0;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                BlockStateModel model = models.get(state);
                for (long seed = 0; seed < 12; seed++) {
                    random.setSeed(seed * 7919);
                    parts.clear();
                    model.collectParts(random, parts);
                    h = mix(h, (long) parts.size());
                    for (BlockStateModelPart part : parts) h = mix(h, (long) hashes.computeIfAbsent(part, MeshOracle::hashPart));
                }
            }
            line(BuiltInRegistries.BLOCK.getKey(block).toString(), h);
        }
    }

    static SpriteLoader.Preparations stitch(ResourceManager resources, Identifier atlas, Identifier texture) { return stitch(resources, atlas, texture, LEVELS); }

    static SpriteLoader.Preparations stitch(ResourceManager resources, Identifier atlas, Identifier texture, int levels) {
        SpriteLoader.Preparations made = new SpriteLoader(texture, 16384).loadAndStitch(resources, atlas, levels, HERE, Set.of()).join();
        made.readyForUpload().join();
        return made;
    }

    static ModelBakery.BakingResult bake(ResourceManager resources, MaterialBaker materials) throws Exception { return bake(resources, materials, EntityModelSet.EMPTY, Map.of()); }

    @SuppressWarnings("unchecked")
    static ModelBakery.BakingResult bake(ResourceManager resources, MaterialBaker materials, EntityModelSet shapes, Map<Identifier, ClientItem> items) throws Exception {
        Map<Identifier, UnbakedModel> loaded = ((CompletableFuture<Map<Identifier, UnbakedModel>>) call(ModelManager.class, "loadBlockModels", resources, HERE)).join();
        BlockStateModelLoader.LoadedModels states = BlockStateModelLoader.loadBlockStates(resources, HERE).join();
        Object resolved = call(ModelManager.class, "discoverModelDependencies", loaded, states, new ClientItemInfoLoader.LoadedClientInfos(items));
        Map<Identifier, ResolvedModel> models = (Map<Identifier, ResolvedModel>) field(resolved.getClass(), "models").get(resolved);
        ResolvedModel missing = (ResolvedModel) field(resolved.getClass(), "missing").get(resolved);
        return new ModelBakery(shapes, null, null, states.models(), items, models, missing).bakeModels(materials, HERE).join();
    }

    static final String[] SHAPED = {
        "stone", "glass", "oak_leaves", "oak_stairs", "oak_slab", "oak_fence", "oak_fence_gate", "cobblestone_wall", "iron_bars", "glass_pane", "copper_bars",
        "mangrove_roots", "snow", "powder_snow", "piston_head", "lectern", "sculk_shrieker", "composter", "end_portal_frame", "white_carpet", "chest",
        "anvil", "hopper", "ice", "slime_block", "water"
    };

    static void dumpLooks() {
        List<BlockState> others = new ArrayList<>();
        for (String name : SHAPED) {
            List<BlockState> states = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)).getStateDefinition().getPossibleStates();
            for (int i = 0; i < 3; i++) others.add(states.get(i * 7 % states.size()));
        }
        for (Block block : BuiltInRegistries.BLOCK) {
            long hidden = 0;
            long traits = 0;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                int id = Block.BLOCK_STATE_REGISTRY.getId(state);
                for (int i = id % 7; i < others.size(); i += 7) {
                    long bits = 0;
                    for (Direction side : Direction.values()) {
                        boolean shown = i % 2 == 0 ? Block.shouldRenderFace(state, others.get(i), side) : Block.shouldRenderFace(others.get(i), state, side);
                        bits = bits * 2 + (shown ? 1 : 0);
                    }
                    hidden = mix(hidden, bits);
                }
                long bits = 0;
                for (boolean b : new boolean[]{
                    state.getRenderShape() == RenderShape.MODEL, state.emissiveRendering(), state.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) != 1.0F,
                    state.isSolidRender(), state.isLightPermeable(), state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), state.isSolid()
                }) bits = bits * 2 + (b ? 1 : 0);
                traits = mix(traits, bits);
                BlockPos at = new BlockPos(id * 31 % 1009 - 500, id % 97, id * 17 % 911 - 400);
                Vec3 shift = state.getOffset(at);
                for (double v : new double[]{shift.x, shift.y, shift.z}) traits = mix(traits, Double.doubleToRawLongBits(v + 0.0));
                traits = mix(traits, state.getSeed(at));
            }
            line("hidden", hidden);
            line("traits", traits);
        }
    }

    static class Scene {
        final int x;
        final int y;
        final int z;
        final BiomeManager biomes;
        final int flags;
        final Vec3 camera;
        final char[] states = new char[110592];
        final byte[] light = new byte[110592];
        final char[] quarters = new char[1728];

        Scene(ByteBuffer in, List<Holder<Biome>> names) {
            x = in.getInt();
            y = in.getInt();
            z = in.getInt();
            biomes = new BiomeManager((qx, qy, qz) -> names.get(quarters[(qx - (x >> 2) + 4) + ((qz - (z >> 2) + 4) + (qy - (y >> 2) + 4) * 12) * 12]), in.getLong());
            flags = in.getInt();
            camera = new Vec3(in.getFloat(), in.getFloat(), in.getFloat());
            for (int i = 0; i < states.length; i++) states[i] = in.getChar();
            in.get(light);
            for (int i = 0; i < quarters.length; i++) quarters[i] = in.getChar();
        }

        int cell(BlockPos p) { return (p.getX() - x + 16) + ((p.getZ() - z + 16) + (p.getY() - y + 16) * 48) * 48; }
    }

    static Scene scene;

    static class FakeLevel extends ClientLevel {
        FakeLevel() { super(null, null, null, null, 0, 0, null, false, 0L, 0); }

        @Override
        public CardinalLighting cardinalLighting() { return (scene.flags & 1) != 0 ? CardinalLighting.NETHER : CardinalLighting.DEFAULT; }

        @Override
        public LevelLightEngine getLightEngine() { return light; }

        @Override
        public BiomeManager getBiomeManager() { return scene.biomes; }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) { return calculateBlockTint(pos, resolver); }

        @Override
        public BlockState getBlockState(BlockPos pos) { return Block.stateById(scene.states[scene.cell(pos)]); }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            BlockState state = getBlockState(pos);
            BlockEntity made = ((EntityBlock) state.getBlock()).newBlockEntity(pos, state);
            made.setLevel(this);
            return made;
        }

        LevelLightEngine light;
    }

    static final Map<Class<?>, BlockEntityRenderer<?, ?>> PROPS = new HashMap<>();

    static void prepareProps() throws Exception {
        var context = new BlockEntityRendererProvider.Context(null, null, null, null, EntityModelSet.vanilla(), null, null, null);
        ChestRenderer<?> chests = new ChestRenderer<>(context);
        for (Class<?> type : List.of(ChestBlockEntity.class, TrappedChestBlockEntity.class, EnderChestBlockEntity.class)) PROPS.put(type, chests);
        PROPS.put(BellBlockEntity.class, new BellRenderer(context));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void dumpProps(FakeLevel level) throws Exception {
        for (int z = 0; z < 16; z++) for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            BlockPos pos = new BlockPos(scene.x + x, scene.y + y, scene.z + z);
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof ChestBlock || state.is(Blocks.ENDER_CHEST) || state.is(Blocks.BELL))) continue;
            BlockEntity entity = level.getBlockEntity(pos);
            BlockEntityRenderer renderer = PROPS.get(entity.getClass());
            if (renderer instanceof ChestRenderer) field(ChestRenderer.class, "xmasTextures").setBoolean(renderer, (scene.x >> 4 & 1) == 1);
            BlockEntityRenderState made = renderer.createRenderState();
            renderer.extractRenderState(entity, made, 0.5F, Vec3.ZERO, null);
            PoseStack poses = new PoseStack();
            poses.translate((float) x, (float) y, (float) z);
            PoseStack.Pose place = poses.last().copy();
            long[] h = {mix(mix((long) x, (long) y), (long) z)};
            VertexConsumer out = ViewOracle.stub(VertexConsumer.class, Map.of("addVertex", a -> {
                for (int i = 0; i < 3; i++) h[0] = mix(h[0], (Float) a[i] + 0.0F);
                long normal = 0;
                for (int i = 0; i < 3; i++) normal |= ((int) (Math.clamp((Float) a[8 + i], -1.0F, 1.0F) * 127.0F) & 255L) << i * 8;
                h[0] = mix(mix(mix(mix(h[0], normal), (Float) a[4]), (Float) a[5]), (long) (Integer) a[7]);
                return null;
            }));
            renderer.submit(made, poses, ViewOracle.stub(SubmitNodeCollector.class, Map.of("submitModel", a -> {
                for (char letter : ((SpriteId) a[6]).texture().getPath().toCharArray()) h[0] = mix(h[0], (long) letter);
                ((Model) a[0]).setupAnim(a[1]);
                ((Model) a[0]).renderToBuffer((PoseStack) a[2], out, (Integer) a[3], (Integer) a[4], (Integer) a[5]);
                MarksOracle.hash = 0;
                ((Model) a[0]).renderToBuffer((PoseStack) a[2], new SheetedDecalTextureGenerator(MarksOracle.POINTS, place, 1.0F), (Integer) a[3], (Integer) a[4], (Integer) a[5]);
                return null;
            })), null);
            line("prop", h[0]);
            line("cracked", MarksOracle.hash);
        }
    }

    static class FakeLight extends LevelLightEngine {
        FakeLight() { super(null, false, false); }

        @Override
        public LayerLightEventListener getLayerListener(LightLayer layer) {
            int shift = layer == LightLayer.SKY ? 4 : 0;
            return new LayerLightEventListener() {
                @Override
                public DataLayer getDataLayerData(SectionPos pos) { return null; }

                @Override
                public int getLightValue(BlockPos pos) { return scene.light[scene.cell(pos)] >> shift & 15; }

                @Override
                public void checkBlock(BlockPos pos) {}

                @Override
                public boolean hasLightWork() { return false; }

                @Override
                public int runLightUpdates() { return 0; }

                @Override
                public void updateSectionStatus(SectionPos pos, boolean empty) {}

                @Override
                public void setLightEnabled(net.minecraft.world.level.ChunkPos pos, boolean enabled) {}

                @Override
                public void propagateLightSources(net.minecraft.world.level.ChunkPos pos) {}
            };
        }
    }

    static class FakeSection extends SectionCopy {
        FakeSection() { super(null, 0); }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }

        @Override
        public BlockState getBlockState(BlockPos pos) { return Block.stateById(scene.states[scene.cell(pos)]); }
    }

    static void dumpVertices(MeshData mesh) {
        if (mesh == null) {
            line("vertices", 0);
            return;
        }
        ByteBuffer bytes = mesh.vertexBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int count = bytes.remaining() / 4;
        line("vertices", count / 7);
        long h = 0;
        for (int i = 0; i < count; i++) {
            h = mix(h, bytes.getInt() & 0xFFFFFFFFL);
            if (i % 448 == 447 || i + 1 == count) line("quads", h);
        }
    }

    static void dumpOrder(MeshData mesh) {
        if (mesh == null) {
            line("order", 0);
            return;
        }
        int quads = mesh.drawState().vertexCount() / 4;
        long h = quads;
        ByteBuffer bytes = mesh.indexBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        boolean wide = bytes.remaining() == quads * 24;
        for (int i = 0; i < quads; i++) {
            int[] corners = new int[6];
            for (int j = 0; j < 6; j++) corners[j] = wide ? bytes.getInt() : bytes.getShort() & 0xFFFF;
            int first = corners[0];
            if (corners[1] != first + 1 || corners[2] != first + 2 || corners[3] != first + 2 || corners[4] != first + 3 || corners[5] != first) throw new IllegalStateException("odd indices");
            h = mix(h, (long) (first / 4));
        }
        line("order", h);
    }

    static void dumpScenes(Path file, ResourceManager resources, BlockStateModelSet models, FluidStateModelSet fluids) throws Exception {
        GrassColor.init(LegacyStuffWrapper.getPixels(resources, Identifier.withDefaultNamespace("textures/colormap/grass.png")));
        FoliageColor.init(LegacyStuffWrapper.getPixels(resources, Identifier.withDefaultNamespace("textures/colormap/foliage.png")));
        DryFoliageColor.init(LegacyStuffWrapper.getPixels(resources, Identifier.withDefaultNamespace("textures/colormap/dry_foliage.png")));
        HolderLookup.RegistryLookup<Biome> biomes = VanillaRegistries.createWorldLookup().lookupOrThrow(Registries.BIOME);
        ByteBuffer in = ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN);
        List<Holder<Biome>> names = new ArrayList<>();
        for (int i = in.getInt(); i > 0; i--) {
            byte[] name = new byte[in.getInt()];
            in.get(name);
            names.add(biomes.getOrThrow(ResourceKey.create(Registries.BIOME, Identifier.parse(new String(name, StandardCharsets.UTF_8)))));
        }
        FakeLevel level = (FakeLevel) unsafe.allocateInstance(FakeLevel.class);
        level.light = (LevelLightEngine) unsafe.allocateInstance(FakeLight.class);
        SectionCopy[] sections = new SectionCopy[27];
        java.util.Arrays.fill(sections, unsafe.allocateInstance(FakeSection.class));
        BlockColors colors = BlockColors.createDefault();
        SectionBufferBuilderPack buffers = new SectionBufferBuilderPack();
        while (in.hasRemaining()) {
            scene = new Scene(in, names);
            SectionPos section = SectionPos.of(new BlockPos(scene.x, scene.y, scene.z));
            RenderSectionRegion region = new RenderSectionRegion(level, section.x() - 1, section.y() - 1, section.z() - 1, sections);
            long flow = 0;
            for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 15, 15, 15)) {
                BlockPos at = new BlockPos(scene.x + pos.getX(), scene.y + pos.getZ(), scene.z + pos.getY());
                FluidState fluid = region.getFluidState(at);
                if (fluid.isEmpty()) continue;
                Vec3 v = fluid.getFlow(region, at);
                for (double part : new double[]{v.x, v.y, v.z}) flow = mix(flow, Double.doubleToRawLongBits(part + 0.0));
            }
            line("flow", flow);
            VertexSorting sorting = VertexSorting.byDistance((float) scene.camera.x, (float) scene.camera.y, (float) scene.camera.z);
            SectionCompiler.Results made = new SectionCompiler((scene.flags & 2) != 0, (scene.flags & 4) != 0, models, fluids, colors).compile(section, region, sorting, buffers);
            for (ChunkSectionLayer layer : ChunkSectionLayer.values()) dumpVertices(made.renderedLayers.get(layer));
            dumpOrder(made.renderedLayers.get(ChunkSectionLayer.TRANSLUCENT));
            long[] visible = ((java.util.BitSet) field(VisibilitySet.class, "data").get(made.visibilitySet)).toLongArray();
            line("visible", visible.length == 0 ? 0 : visible[0]);
            dumpProps(level);
            made.release();
            buffers.clearAll();
        }
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ClientBootstrap.bootstrap();
        fakeClient();
        Path root = FileSystems.newFileSystem(Path.of(args[0])).getPath("/");
        PackLocationInfo info = new PackLocationInfo("vanilla", Component.empty(), PackSource.BUILT_IN, Optional.empty());
        ResourceManager resources = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, List.of(new PathPackResources(info, root)));
        SpriteLoader.Preparations blocks = stitch(resources, AtlasIds.BLOCKS, TextureAtlas.LOCATION_BLOCKS);
        SpriteLoader.Preparations items = stitch(resources, AtlasIds.ITEMS, TextureAtlas.LOCATION_ITEMS);
        dumpAtlas(blocks);
        dumpAnimations();
        MaterialBaker materials = new MaterialBaker(blocks, items);
        ModelBakery.BakingResult baked = bake(resources, materials);
        BlockStateModelSet models = new BlockStateModelSet(baked.blockStateModels(), baked.missingModels().block());
        dumpModels(models);
        ResourceManager data = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(new PathPackResources(info, root)));
        for (Registry.PendingTags<?> tags : TagLoader.loadTagsForExistingRegistries(data, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY))) tags.apply();
        dumpLooks();
        MarksOracle.dump(models);
        MarksOracle.dumpWear();
        prepareProps();
        dumpScenes(Path.of(args[2]), resources, models, new FluidStateModelSet(FluidStateModelSet.bake(materials), baked.missingModels().fluid()));
        try (PrintStream out = new PrintStream(Files.newOutputStream(Path.of(args[1])))) { out.print(OUT); }
        System.exit(0);
    }
}
