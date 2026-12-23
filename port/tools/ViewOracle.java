// The game's side of parity/view.blood: its own Camera, MouseHandler, FogRenderer, SkyRenderer, lightmap extractor and SectionOcclusionGraph.
// No window is opened. A device that only remembers what it is given stands for the GPU, and the player of PlayerOracle walks with frames in between.
// Arguments: client jar, output file.
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Future;
import java.util.concurrent.locks.ReentrantLock;
import javax.imageio.ImageIO;
import net.minecraft.SharedConstants;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.fog.*;
import net.minecraft.client.renderer.state.*;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.*;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.*;
import net.minecraft.tags.TagLoader;
import net.minecraft.util.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.*;
import net.minecraft.world.attribute.*;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3fc;
import org.joml.Vector4f;

public class ViewOracle {
    static final String[] DIMENSIONS = {"overworld", "the_nether", "the_end"};
    static final List<GpuBuffer> DRAWN = new ArrayList<>();
    static final List<ByteBuffer> MAPPED = new ArrayList<>();
    static final List<float[]> TRANSFORMS = new ArrayList<>();
    static Minecraft client;
    static Options options;
    static RegistryAccess registries;
    static List<Holder.Reference<Biome>> biomes;
    static SkyRenderer sky;
    static GpuBuffer[] shapes;

    record Buffer(long size, int usage, float[] floats) implements GpuBuffer {
        @Override public boolean isClosed() { return false; }
        @Override public void close() {}
        @Override public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
            ByteBuffer data = ByteBuffer.allocateDirect((int) length).order(ByteOrder.nativeOrder());
            MAPPED.add(data);
            return new GpuBufferSlice.MappedView(slice(offset, length), data, () -> {});
        }
    }

    static class Transforms extends DynamicGpuData {
        @Override public GpuBufferSlice writeTransform(Matrix4f view, Vector4f color) {
            float[] all = new float[20];
            view.get(all);
            for (int i = 0; i < 4; i++) all[16 + i] = color.get(i);
            TRANSFORMS.add(all);
            return null;
        }
        @Override public GpuBufferSlice writeTransform(Matrix4f view) { return writeTransform(view, new Vector4f(1.0F)); }
    }

    static class Pipelines extends PipelineCache {
        Pipelines() { super(null, null); }

        @Override public CompiledRenderPipeline get(RenderPipeline pipeline) { return stub(CompiledRenderPipeline.class, Map.of()); }
    }

    static class View extends PlayerOracle.World {
        BiomeManager places;

        @Override public BiomeManager getBiomeManager() { return places; }
        @Override public RegistryAccess registryAccess() { return registries; }
        @Override public LevelLightEngine getLightEngine() { return LevelLightEngine.EMPTY; }
    }

    interface Answer { Object get(Object[] args) throws Exception; }

    static <T> T stub(Class<T> type, Map<String, Answer> answers) {
        return type.cast(Proxy.newProxyInstance(ViewOracle.class.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            Answer answer = answers.get(method.getName());
            if (answer != null) return answer.get(args);
            Class<?> r = method.getReturnType();
            return r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L : null;
        }));
    }

    static long mix(long h, float v) { return h * 31 + (Float.floatToRawIntBits(v + 0.0F) & 0xFFFFFFFFL); }

    static long wide(long h, double v) { return h * 31 + Double.doubleToRawLongBits(v + 0.0); }

    static long all(long h, float... values) {
        for (float v : values) h = mix(h, v);
        return h;
    }

    static long vector(long h, Vector3fc v) { return all(h, v.x(), v.y(), v.z()); }

    static float[] floats(Matrix4fc m) { return m.get(new float[16]); }

    static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method m = type.getDeclaredMethod(name, parameters);
        m.setAccessible(true);
        return m;
    }

    static void put(Class<?> type, Object object, String name, Object value) throws Exception { PlayerOracle.field(type, name).set(object, value); }

    static void option(String name, Object value) throws Exception {
        put(Options.class, options, name, PlayerOracle.set(ShapesOracle.blank(OptionInstance.class), "value", value));
    }

    static void shape(String tag, GpuBuffer buffer, int stride, int... parts) {
        float[] all = ((Buffer) buffer).floats;
        for (int i = 0; i < all.length; i += stride) {
            long h = 0;
            for (int part : parts) h = mix(h, all[i + part]);
            Oracle.line(tag, h);
        }
    }

    static void device() throws Exception {
        RenderPass pass = stub(RenderPass.class, Map.of("setVertexBuffer", a -> DRAWN.add(((GpuBufferSlice) a[1]).buffer())));
        CommandEncoder encoder = stub(CommandEncoder.class, Map.of("createRenderPass", a -> pass));
        DeviceInfo info = new DeviceInfo("", "", "", true, "", 1.0F, null, null, Set.of(), null, null);
        put(RenderSystem.class, null, "DEVICE", stub(GpuDevice.class, Map.of("getDeviceInfo", a -> info, "createCommandEncoder", a -> encoder, "createBuffer", a -> {
            if (!(a[2] instanceof ByteBuffer data)) return new Buffer((Long) a[2], (Integer) a[1], null);
            float[] floats = new float[data.remaining() / 4];
            for (int i = 0; i < floats.length; i++) floats[i] = Float.intBitsToFloat(data.duplicate().order(ByteOrder.nativeOrder()).getInt(data.position() + i * 4));
            return new Buffer(data.remaining(), (Integer) a[1], floats);
        })));
        RenderSystem.initRenderThread();
        put(RenderSystem.class, null, "fallbackPipelineCache", new Pipelines());
        put(RenderSystem.class, null, "dynamicGpuData", ShapesOracle.blank(Transforms.class));
    }

    static GpuBuffer disc(float y) throws Exception {
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(10 * DefaultVertexFormat.POSITION.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.TRIANGLE_FAN, DefaultVertexFormat.POSITION);
            method(SkyRenderer.class, "buildSkyDisc", VertexConsumer.class, float.class).invoke(sky, builder, y);
            try (MeshData mesh = builder.buildOrThrow()) { return RenderSystem.getDevice().createBuffer(null, 32, mesh.vertexBuffer()); }
        }
    }

    static void sky() throws Exception {
        sky = ShapesOracle.blank(SkyRenderer.class);
        GpuTextureView view = stub(GpuTextureView.class, Map.of());
        TextureAtlas atlas = ShapesOracle.blank(TextureAtlas.class);
        put(AbstractTexture.class, atlas, "textureView", view);
        put(SkyRenderer.class, sky, "celestialsAtlas", atlas);
        put(SkyRenderer.class, sky, "endSkyTexture", atlas);
        put(SkyRenderer.class, sky, "renderTarget", ShapesOracle.blank(TextureTarget.class));
        put(SkyRenderer.class, sky, "quadIndices", RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS));
        shapes = new GpuBuffer[]{
            disc(16.0F), (GpuBuffer) method(SkyRenderer.class, "buildSunriseFan").invoke(sky), new Buffer(1, 0, null), new Buffer(2, 0, null),
            (GpuBuffer) method(SkyRenderer.class, "buildStars").invoke(sky), disc(-16.0F), (GpuBuffer) method(SkyRenderer.class, "buildEndSky").invoke(null)};
        String[] names = {"topSkyBuffer", "sunriseBuffer", "sunBuffer", "moonBuffer", "starBuffer", "bottomSkyBuffer", "endSkyBuffer"};
        for (int i = 0; i < 7; i++) put(SkyRenderer.class, sky, names[i], shapes[i]);
        shape("view_disc", shapes[0], 3, 0, 1, 2);
        shape("view_disc", shapes[5], 3, 0, 1, 2);
        shape("view_sunrise", shapes[1], 4, 0, 1, 2);
        shape("view_end", shapes[6], 6, 0, 1, 2, 3, 4);
        shape("view_stars", shapes[4], 3, 0, 1, 2);
    }

    static void data(Path jar) throws Exception {
        PackLocationInfo info = new PackLocationInfo("vanilla", Component.empty(), PackSource.BUILT_IN, Optional.empty());
        ResourceManager resources = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(new PathPackResources(info, FileSystems.newFileSystem(jar).getPath("/"))));
        LayeredRegistryAccess<RegistryLayer> layers = RegistryLayer.createRegistryAccess();
        List<Registry.PendingTags<?>> tags = TagLoader.loadTagsForExistingRegistries(resources, layers.getLayer(RegistryLayer.STATIC));
        List<HolderLookup.RegistryLookup<?>> known = TagLoader.buildUpdatedLookups(layers.getAccessForLoading(RegistryLayer.WORLD), tags);
        registries = RegistryDataLoader.load(resources, known, RegistryDataLoader.WORLD_REGISTRIES, Util.backgroundExecutor()).join();
        for (Registry.PendingTags<?> tag : tags) tag.apply();
        biomes = registries.lookupOrThrow(Registries.BIOME).listElements().sorted(Comparator.comparing(b -> b.key().identifier().getPath())).toList();
    }

    static void prepare() throws Exception {
        PlayerOracle.prepare();
        client = PlayerOracle.client;
        options = client.options;
        put(Minecraft.class, null, "instance", client);
        put(Minecraft.class, client, "gameThread", Thread.currentThread());
        put(Minecraft.class, client, "smartCull", true);
        put(Options.class, options, "cameraType", CameraType.FIRST_PERSON);
        option("fovEffectScale", 1.0);
        option("gamma", 0.5);
        option("darknessEffectScale", 1.0);
        option("invertXMouse", false);
        option("invertYMouse", false);
        option("hideLightningFlash", false);
        Hud hud = PlayerOracle.set(ShapesOracle.blank(Hud.class), "bossOverlay", new BossHealthOverlay(client));
        put(Gui.class, client.gui, "hud", hud);
        put(Minecraft.class, client, "window", ShapesOracle.blank(Window.class));
    }

    static Holder<Biome> biome(int x, int y, int z) {
        return biomes.get(Math.floorMod(Math.floorDiv(x, 5) * 7 + Math.floorDiv(y, 4) * 3 + Math.floorDiv(z, 6) * 11, biomes.size()));
    }

    static long noteSky(long h) {
        for (int i = 0; i < DRAWN.size(); i++) {
            int which = 0;
            while (shapes[which] != DRAWN.get(i)) which++;
            h = all(h * 31 + which, TRANSFORMS.get(i));
        }
        return h;
    }

    static void walk(PalettedContainerFactory factory, int seed) throws Exception {
        RandomSource r = Oracle.source(false, seed);
        ShapesOracle.Cells cells = new ShapesOracle.Cells(factory, 500 + seed, 200);
        PlayerOracle.World plain = PlayerOracle.world(factory, cells, false);
        View level = ShapesOracle.blank(View.class);
        for (Class<?> c = PlayerOracle.World.class; c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                f.set(level, f.get(plain));
            }
        }
        level.places = new BiomeManager(ViewOracle::biome, 0);
        ResourceKey<DimensionType> key = ResourceKey.create(Registries.DIMENSION_TYPE, Identifier.withDefaultNamespace(DIMENSIONS[seed % 3]));
        PlayerOracle.set(level, "dimensionTypeRegistration", registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(key));
        PlayerOracle.set(level, "tickRateManager", new TickRateManager());
        ClientLevel.ClientLevelData data = new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false);
        put(ClientLevel.class, level, "clientLevelData", data);
        put(net.minecraft.world.level.Level.class, level, "levelData", data);
        ClientClockManager clocks = new ClientClockManager();
        put(ClientPacketListener.class, PlayerOracle.connection, "clockManager", clocks);
        put(ClientLevel.class, level, "connection", PlayerOracle.connection);
        level.attributes = EnvironmentAttributeSystem.builder().addDefaultLayers(level).build();
        PlayerOracle.Walker p = new PlayerOracle.Walker(level);
        PlayerOracle.set(client, "player", p);
        PlayerOracle.set(client, "level", level);
        Camera camera = new Camera();
        camera.setLevel(level);
        camera.setEntity(p);
        put(GameRenderer.class, client.gameRenderer, "mainCamera", camera);
        p.setPos(0.0, 1.0, 0.0);
        p.setYRot(0.0F);
        p.setXRot(0.0F);
        for (KeyMapping k : PlayerOracle.KEYS) k.setDown(false);
        PlayerOracle.set(p, "autoJumpEnabled", false);
        p.getAbilities().mayfly = seed % 4 == 3;
        option("fov", 30 + r.nextInt(81));
        int chunks = seed % 4 == 0 ? 3 + seed / 12 : 2 + r.nextInt(31);
        option("renderDistance", chunks);
        option("cloudRange", 2 + r.nextInt(127));
        option("sensitivity", r.nextDouble());
        put(Window.class, client.getWindow(), "framebufferWidth", 320 + r.nextInt(2000));
        put(Window.class, client.getWindow(), "framebufferHeight", 240 + r.nextInt(1200));
        LightmapRenderStateExtractor light = new LightmapRenderStateExtractor(client.gameRenderer, client);
        put(LightmapRenderStateExtractor.class, light, "randomSource", Oracle.source(false, seed + 1000));
        FogRenderer fogs = ShapesOracle.blank(FogRenderer.class);
        MouseHandler mouse = new MouseHandler(client);
        Method turn = method(MouseHandler.class, "turnPlayer", double.class), bob = method(GameRenderer.class, "bobView", CameraRenderState.class, PoseStack.class);
        DeltaTracker.Timer timer = new DeltaTracker.Timer(20.0F, 1000, v -> v);
        long now = 1000, clock = r.nextInt(400000);
        for (int i = 0; i < 480; i++) {
            if (i % 60 == 0) {
                double x = r.nextDouble() * 40.0 - 20.0;
                int y = r.nextInt(34) + 1;
                double z = r.nextDouble() * 40.0 - 20.0;
                if (PlayerOracle.chance(r, 30)) y += 40;
                p.setPos(x, y, z);
                clock += r.nextInt(6000);
                PlayerOracle.set(p, "waterVisionTime", r.nextInt(601));
            }
            if (PlayerOracle.chance(r, 12)) for (int k = 0; k < 7; k++) PlayerOracle.KEYS[k].setDown(PlayerOracle.chance(r, new int[]{75, 12, 20, 20, 40, 25, 40}[k]));
            light.tick();
            camera.tick();
            p.commonTick();
            p.tick();
            clock++;
            for (Holder<WorldClock> c : registries.lookupOrThrow(Registries.WORLD_CLOCK).listElements().toList()) PlayerOracle.set(clocks.getInstance(c), "totalTicks", clock);
            level.attributes.invalidateTickCache();
            int frames = r.nextInt(3);
            long sight = 0, colors = 0, above = 0;
            for (int n = 0; n < frames; n++) {
                now += r.nextInt(70);
                int ticks = timer.advanceGameTime(now);
                float partial = timer.getGameTimeDeltaPartialTick(true);
                put(MouseHandler.class, mouse, "accumulatedDX", (double) (r.nextInt(400) - 200) / 2.0);
                put(MouseHandler.class, mouse, "accumulatedDY", (double) (r.nextInt(300) - 150) / 2.0);
                turn.invoke(mouse, 0.0);
                camera.update(timer);
                CameraRenderState state = new CameraRenderState();
                camera.extractRenderState(state, timer);
                Vec3 at = camera.position();
                sight = mix(sight * 31 + ticks, partial);
                sight = wide(wide(wide(sight, at.x), at.y), at.z);
                Quaternionf q = camera.rotation();
                sight = all(sight, p.getYRot(), p.getXRot(), camera.yRot(), camera.xRot(), camera.getFov(), state.depthFar, q.x, q.y, q.z, q.w);
                sight = vector(vector(vector(sight, camera.forwardVector()), camera.upVector()), camera.leftVector());
                sight = sight * 31 + List.of(FogType.LAVA, FogType.WATER, FogType.POWDER_SNOW, FogType.NONE).indexOf(camera.getFluidInCamera());
                PoseStack stack = new PoseStack();
                bob.invoke(client.gameRenderer, state, stack);
                sight = all(all(sight, floats(state.viewRotationMatrix)), floats(state.projectionMatrix));
                sight = all(sight, floats(new Matrix4f(state.projectionMatrix).mul(stack.last().pose())));
                Projection hud = new Projection();
                hud.setupPerspective(0.05F, state.depthFar, state.hudFov, client.getWindow().getWidth(), client.getWindow().getHeight());
                sight = all(sight, floats(hud.getMatrix(new Matrix4f())));
                Vector4f[] planes = (Vector4f[]) PlayerOracle.get(PlayerOracle.get(state.cullFrustum, "intersection"), "planes");
                for (Vector4f plane : planes) sight = all(sight, plane.x, plane.y, plane.z, plane.w);
                Vector4f forward = (Vector4f) PlayerOracle.get(state.cullFrustum, "viewVector");
                sight = mix(all(sight, forward.x, forward.y, forward.z), p.getWaterVision());
                FogData f = fogs.setupFog(camera, chunks, timer, 0.0F, level);
                colors = all(colors, f.color.x, f.color.y, f.color.z, f.environmentalStart, f.environmentalEnd, f.renderDistanceStart, f.renderDistanceEnd, f.skyEnd, f.cloudEnd);
                LightmapRenderState lamp = new LightmapRenderState();
                put(LightmapRenderStateExtractor.class, light, "needsUpdate", true);
                light.extract(lamp, 1.0F);
                colors = mix(vector(vector(vector(mix(colors, lamp.blockFactor), lamp.blockLightTint), lamp.skyLightColor), lamp.ambientColor), lamp.skyFactor);
                Vector4f cloud = ARGB.vector4fFromARGB32(ARGB.colorFromVector4f(camera.attributeProbe().getValue(EnvironmentAttributes.CLOUD_COLOR, partial)));
                colors = all(colors, cloud.x, cloud.y, cloud.z, cloud.w, camera.attributeProbe().getValue(EnvironmentAttributes.CLOUD_HEIGHT, partial));
                level.updateSkyBrightness();
                colors = colors * 31 + level.getSkyDarken();
                SkyRenderState skies = new SkyRenderState();
                sky.extractRenderState(level, partial, camera, skies);
                RenderSystem.getModelViewStack().pushMatrix();
                RenderSystem.getModelViewStack().set(state.viewRotationMatrix);
                DRAWN.clear();
                TRANSFORMS.clear();
                if (skies.skybox != DimensionType.Skybox.NONE) sky.render(null, skies);
                RenderSystem.getModelViewStack().popMatrix();
                above = noteSky(above);
                if (skies.skybox == DimensionType.Skybox.OVERWORLD) above = mix(above, (float) skies.moonPhase.index());
            }
            if (frames > 0) {
                Oracle.line("view_camera", sight);
                Oracle.line("view_colors", colors);
                Oracle.line("view_sky", above);
            }
        }
    }

    static long note(long h, List<SectionRenderDispatcher.RenderSection> sections) {
        for (SectionRenderDispatcher.RenderSection s : sections) {
            long node = s.getSectionNode();
            h = h * 31 + (SectionPos.x(node) + 5000) * 100000 + (SectionPos.z(node) + 5000) * 10 + SectionPos.y(node) + 100000;
        }
        return h;
    }

    static void clouds(int seed) throws Exception {
        RandomSource r = Oracle.source(false, 7000 + seed);
        int width = 16 + r.nextInt(40), height = 3 + r.nextInt(width - 3), full = r.nextInt(101);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            image.setRGB(x, y, (PlayerOracle.chance(r, full) ? 6 + r.nextInt(250) : r.nextInt(14)) << 24);
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        ResourceManager resources = stub(ResourceManager.class, Map.of("open", a -> new ByteArrayInputStream(png.toByteArray())));
        CloudRenderer clouds = new CloudRenderer();
        put(CloudRenderer.class, clouds, "texture", ((Optional<?>) method(CloudRenderer.class, "prepare", ResourceManager.class, ProfilerFiller.class).invoke(clouds, resources, null)).orElseThrow());
        for (int step = 0; step < 8; step++) {
            float bottom = r.nextFloat() * 300.0F - 50.0F;
            int range = 2 + r.nextInt(step == 0 ? 127 : 20);
            double far = step % 2 == 0 ? 300.0 : 6.0e7;
            double x = (r.nextDouble() - 0.5) * far;
            double y = PlayerOracle.chance(r, 40) ? (double) bottom + r.nextDouble() * 5.0 : r.nextDouble() * 400.0 - 60.0;
            double z = (r.nextDouble() - 0.5) * far;
            long time = (long) r.nextInt(2000000000) * r.nextInt(6);
            clouds.markForRebuild();
            MAPPED.clear();
            clouds.prepare(-1, CloudStatus.FANCY, bottom, range, new Vec3(x, y, z), time, r.nextFloat());
            ByteBuffer faces = MAPPED.get(0);
            int count = (Integer) PlayerOracle.get(clouds, "quadCount");
            long h = 0;
            for (int i = 0; i < count * 3; i++) h = h * 31 + (faces.get(i) & 255);
            float[] corner = new float[3];
            if (count > 0) for (int i = 0; i < 3; i++) corner[i] = MAPPED.get(1).getFloat(16 + i * 4);
            Oracle.line("view_clouds", count == 0 ? 0 : all(h * 31 + count, corner));
        }
    }

    static class Canvas extends GuiGraphicsExtractor {
        long drawn;

        Canvas() { super(null, null, 0, 0); }

        @Override public int guiWidth() { return client.getWindow().getGuiScaledWidth(); }
        @Override public int guiHeight() { return client.getWindow().getGuiScaledHeight(); }
        @Override public void nextStratum() {}
        @Override public void blitSprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height) {
            drawn = drawn * 31 + List.of("hud/crosshair", "hud/hotbar", "hud/hotbar_selection").indexOf(sprite.getPath());
            for (int v : new int[]{x, y, width, height}) drawn = drawn * 31 + v + 1000;
        }
    }

    static void hud() throws Exception {
        RandomSource r = Oracle.source(false, 12000);
        option("attackIndicator", AttackIndicatorStatus.CROSSHAIR);
        option("discreteMouseScroll", false);
        option("mouseWheelSensitivity", 1.0);
        PlayerOracle.set(client.player, "attackStrengthTicker", 1000);
        put(Minecraft.class, client, "debugEntries", PlayerOracle.set(ShapesOracle.blank(DebugScreenEntryList.class), "currentlyEnabled", List.of()));
        put(Minecraft.class, client, "gameMode", PlayerOracle.set(ShapesOracle.blank(MultiPlayerGameMode.class), "localPlayerMode", GameType.SURVIVAL));
        put(Minecraft.class, client, "framerateLimitTracker", ShapesOracle.blank(FramerateLimitTracker.class));
        put(Hud.class, client.gui.hud, "minecraft", client);
        Window window = client.getWindow();
        put(Window.class, window, "handle", 1L);
        Method crosshair = method(Hud.class, "extractCrosshair", GuiGraphicsExtractor.class, DeltaTracker.class);
        Method bar = method(Hud.class, "extractItemHotbar", GuiGraphicsExtractor.class, DeltaTracker.class);
        MouseHandler mouse = new MouseHandler(client);
        for (int i = 0; i < 600; i++) {
            put(Window.class, window, "framebufferWidth", 1 + r.nextInt(i % 4 == 0 ? 700 : 4000));
            put(Window.class, window, "framebufferHeight", 1 + r.nextInt(i % 4 == 0 ? 500 : 2400));
            for (int n = 0; n < 4; n++) {
                double x = PlayerOracle.chance(r, 50) ? 0.0 : (double) (r.nextInt(41) - 20) / 8.0;
                double y = PlayerOracle.chance(r, 30) ? 0.0 : (double) (r.nextInt(41) - 20) / 8.0;
                mouse.onScroll(1L, x, y);
            }
            window.setGuiScale(window.calculateScale(0, false));
            Canvas canvas = ShapesOracle.blank(Canvas.class);
            canvas.drawn = window.getGuiScale();
            crosshair.invoke(client.gui.hud, canvas, DeltaTracker.ZERO);
            bar.invoke(client.gui.hud, canvas, DeltaTracker.ZERO);
            Oracle.line("view_hud", canvas.drawn);
        }
    }

    static void sections(int seed) throws Exception {
        RandomSource r = Oracle.source(false, 9000 + seed);
        int radius = 2 + r.nextInt(seed % 5 == 0 ? 11 : 6), low = r.nextInt(6) - 5, tall = 4 + r.nextInt(21);
        SectionRenderDispatcher dispatcher = ShapesOracle.blank(SectionRenderDispatcher.class);
        put(SectionRenderDispatcher.class, dispatcher, "copyLock", new ReentrantLock());
        put(SectionRenderDispatcher.class, dispatcher, "chunkUberBuffers", Map.of());
        SectionOcclusionGraph graph = new SectionOcclusionGraph();
        ViewArea area = new ViewArea(dispatcher, low * 16, (low + tall) * 16 - 1, low, low + tall - 1, radius, graph);
        Method section = method(ViewArea.class, "getRenderSection", long.class);
        int x = r.nextInt(60) - 30, z = r.nextInt(60) - 30, open = r.nextInt(101), empty = r.nextInt(60), missing = PlayerOracle.chance(r, 40) ? r.nextInt(12) : 0;
        for (int step = 0; step < 8; step++) {
            x += r.nextInt(3) - 1;
            z += r.nextInt(3) - 1;
            int y = low - 2 + r.nextInt(tall + 4);
            area.repositionCamera(SectionPos.of(x, y, z));
            graph.waitAndReset(null);
            graph.waitAndReset(area);
            ChunkLoadingRenderState loading = new ChunkLoadingRenderState();
            for (int sx = x - radius; sx <= x + radius; sx++) for (int sz = z - radius; sz <= z + radius; sz++) {
                if (!PlayerOracle.chance(r, missing)) loading.addedLoadedChunks.add(net.minecraft.world.level.ChunkPos.pack(sx, sz));
                for (int sy = low; sy < low + tall; sy++) {
                    long bits = PlayerOracle.chance(r, open) ? -1L : r.nextLong() & r.nextLong();
                    long node = SectionPos.asLong(sx, sy, sz);
                    var built = ((SectionRenderDispatcher.RenderSection) section.invoke(area, node));
                    if (PlayerOracle.chance(r, empty)) {
                        loading.addedEmptySections.add(node);
                        built.sectionMesh.set(CompiledSectionMesh.UNCOMPILED);
                    } else {
                        built.sectionMesh.set((from, to) -> (bits >>> (from.ordinal() * 6 + to.ordinal()) & 1) != 0);
                    }
                }
            }
            CameraRenderState camera = new CameraRenderState();
            double ax = x * 16 + r.nextDouble() * 16.0, ay = y * 16 + r.nextDouble() * 16.0, az = z * 16 + r.nextDouble() * 16.0;
            camera.pos = new Vec3(ax, ay, az);
            camera.blockPos = BlockPos.containing(camera.pos);
            camera.smartCull = !PlayerOracle.chance(r, 15);
            graph.update(camera, 70, loading);
            ((Future<?>) PlayerOracle.get(graph, "fullUpdateTask")).get();
            long order = 0, total = 0;
            for (int look = 0; look < 4; look++) {
                float yaw = r.nextFloat() * 6.0F, pitch = r.nextFloat() * 3.0F - 1.5F, fov = 0.5F + r.nextFloat() * 1.4F;
                Matrix4f view = new Matrix4f().rotation(new Quaternionf().rotationYXZ(yaw, pitch, 0.0F).conjugate());
                Frustum f = new Frustum(view, new Matrix4f().perspective(fov, 1.0F + r.nextFloat(), 0.05F, 2048.0F, true));
                f.prepare(ax, ay, az);
                List<SectionRenderDispatcher.RenderSection> shown = new ArrayList<>(), near = new ArrayList<>();
                graph.addSectionsInFrustum(f, shown, near);
                order = note(note(order, shown) * 31 + 7, near);
                total += shown.size();
            }
            Oracle.line("view_drawn", total);
            Oracle.line("view_order", order);
        }
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ClientBootstrap.bootstrap();
        data(Path.of(args[0]));
        prepare();
        device();
        sky();
        PalettedContainerFactory factory = PalettedContainerFactory.create(registries);
        ShapesOracle.warm(factory);
        for (int seed = 0; seed < 24; seed++) walk(factory, seed);
        for (int seed = 0; seed < 60; seed++) sections(seed);
        for (int seed = 0; seed < 40; seed++) clouds(seed);
        hud();
        try (PrintStream out = new PrintStream(Files.newOutputStream(Path.of(args[1])))) { out.print(Oracle.OUT); }
        System.exit(0);
    }
}
