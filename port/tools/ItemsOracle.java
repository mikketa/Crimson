// Draws every item at rest with the client's own models, in the same order as parity/items.blood, together with the atlas their pictures are in.
// Extruded faces come out of a hash set: from 24 faces on, their order isn't compared.
// Arguments: the client jar, then the file to write. ITEMS_TALK in the environment prints every vertex.
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import java.io.PrintStream;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.client.ClientBootstrap;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.LegacyStuffWrapper;
import net.minecraft.client.resources.model.*;
import net.minecraft.client.resources.model.geometry.*;
import net.minecraft.client.resources.model.sprite.MaterialBaker;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GrassColor;

public class ItemsOracle {
    static final boolean TALK = System.getenv("ITEMS_TALK") != null;
    static final ItemDisplayContext[] CONTEXTS = {
        ItemDisplayContext.NONE, ItemDisplayContext.THIRD_PERSON_LEFT_HAND, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, ItemDisplayContext.FIRST_PERSON_LEFT_HAND,
        ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, ItemDisplayContext.HEAD, ItemDisplayContext.GUI, ItemDisplayContext.GROUND, ItemDisplayContext.FIXED, ItemDisplayContext.ON_SHELF
    };
    static final long[] sums = new long[4];
    static final int[] counts = new int[4];
    static long ordered;

    static class Points implements VertexConsumer {
        long hash;

        @Override public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            int normal = MobsOracle.packed(nx, ny, nz);
            hash = MeshOracle.mix(MeshOracle.mix(MeshOracle.mix(hash, x), y), z) * 31 + normal;
            hash = (MeshOracle.mix(MeshOracle.mix(hash, u), v) * 31 + light) * 31 + (color & 0xFFFFFFFFL);
            if (TALK) MeshOracle.OUT.append("  " + x + "  " + y + "  " + z + "  #" + (normal & 0xFFFFFFFFL) + "  " + u + "  " + v + "  #" + (light & 0xFFFFFFFFL) + "  #" + (color & 0xFFFFFFFFL) + "\n");
        }
        @Override public VertexConsumer addVertex(float x, float y, float z) { throw new IllegalStateException(); }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { throw new IllegalStateException(); }
        @Override public VertexConsumer setColor(int color) { throw new IllegalStateException(); }
        @Override public VertexConsumer setUv(float u, float v) { throw new IllegalStateException(); }
        @Override public VertexConsumer setUv1(int u, int v) { throw new IllegalStateException(); }
        @Override public VertexConsumer setUv2(int u, int v) { throw new IllegalStateException(); }
        @Override public VertexConsumer setUv3(float u, float v) { throw new IllegalStateException(); }
        @Override public VertexConsumer setNormal(float x, float y, float z) { throw new IllegalStateException(); }
        @Override public VertexConsumer setLineWidth(float width) { throw new IllegalStateException(); }
    }

    static final Points POINTS = new Points();

    static void put(PoseStack.Pose pose, List<BakedQuad> quads, int extra, int[] tints, int light) {
        QuadInstance instance = new QuadInstance();
        instance.setLightCoords(light);
        for (BakedQuad q : quads) {
            int tint = q.materialInfo().tintIndex();
            instance.setColor(tint >= 0 && tint < tints.length ? tints[tint] : -1);
            POINTS.hash = 0;
            POINTS.putBakedQuad(pose, q, instance);
            int group = extra + (q.materialInfo().sprite().atlasLocation().equals(TextureAtlas.LOCATION_ITEMS) ? 1 : 0);
            sums[group] += POINTS.hash;
            counts[group]++;
            if (quads.size() < 24) ordered = ordered * 31 + POINTS.hash;
        }
    }

    static final SubmitNodeCollector DRAWS = (SubmitNodeCollector) Proxy.newProxyInstance(ItemsOracle.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class}, (self, method, a) -> {
        if (!method.getName().equals("submitItem")) throw new IllegalStateException(method.getName());
        PoseStack.Pose pose = ((PoseStack) a[0]).last();
        ItemQuads quads = (ItemQuads) a[6];
        put(pose, quads.solid(), 0, (int[]) a[5], (Integer) a[2]);
        put(pose, quads.translucent(), 2, (int[]) a[5], (Integer) a[2]);
        return null;
    });

    static PoseStack place(int i) {
        PoseStack out = new PoseStack();
        out.translate(i % 5 - 2.0F, i % 7 * 0.25F, i % 3 * 0.5F);
        out.rotateDegrees(Axis.YP, i % 11 * 33.0F);
        if (i % 2 == 0) out.rotateDegrees(Axis.XP, i % 13 * 27.0F);
        if (i % 3 == 0) out.scale(0.5F, 0.5F, 0.5F);
        if (i % 3 == 1) out.scale(16.0F, -16.0F, 16.0F);
        if (i % 3 == 2) out.scale(1.0F, 0.5F, 2.0F);
        return out;
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ClientBootstrap.bootstrap();
        ViewOracle.data(Path.of(args[0]));
        MeshOracle.fakeClient();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(new RegistryAccess.ImmutableRegistryAccess(java.util.stream.Stream.concat(
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY).registries(), ViewOracle.registries.registries()))).forEach(pending -> pending.apply());
        ResourceManager resources = MobsOracle.assets(Path.of(args[0]));
        GrassColor.init(LegacyStuffWrapper.getPixels(resources, Identifier.withDefaultNamespace("textures/colormap/grass.png")));
        var pictures = MeshOracle.stitch(resources, AtlasIds.ITEMS, TextureAtlas.LOCATION_ITEMS, 0);
        MeshOracle.dumpAtlas(pictures);
        var materials = new MaterialBaker(MeshOracle.stitch(resources, AtlasIds.BLOCKS, TextureAtlas.LOCATION_BLOCKS), pictures);
        Map<Identifier, ClientItem> infos = ClientItemInfoLoader.scheduleLoad(resources, Runnable::run).join().contents();
        var baked = MeshOracle.bake(resources, materials, EntityModelSet.vanilla(), infos).itemStackModels();
        Field layers = MobsOracle.field(ItemStackRenderState.class, "layers");
        Field count = MobsOracle.field(ItemStackRenderState.class, "activeLayerCount");
        Field special = MobsOracle.field(ItemStackRenderState.LayerRenderState.class, "specialRenderer");
        Field context = MobsOracle.field(ItemStackRenderState.class, "displayContext");
        Method submit = ViewOracle.method(ItemStackRenderState.LayerRenderState.class, "submit", PoseStack.class, SubmitNodeCollector.class, int.class, int.class, int.class);
        Method apply = ViewOracle.method(ItemStackRenderState.LayerRenderState.class, "applyTransform", PoseStack.Pose.class);
        ItemModelResolver resolver = new ItemModelResolver(null);
        List<Item> items = new ArrayList<>(BuiltInRegistries.ITEM.stream().toList());
        items.sort(Comparator.comparing(i -> BuiltInRegistries.ITEM.getKey(i).getPath()));
        ItemStackRenderState state = new ItemStackRenderState();
        int n = 0;
        for (Item item : items) {
            ItemStack stack = new ItemStack(item);
            Identifier model = stack.get(DataComponents.ITEM_MODEL);
            if (model == null) continue;
            for (int c = 0; c < CONTEXTS.length; c++) {
                if (c != 4 && c < 6 && c != n % 10) continue;
                n++;
                state.clear();
                context.set(state, CONTEXTS[c]);
                baked.get(model).update(state, stack, resolver, CONTEXTS[c], null, null, 0);
                Arrays.fill(sums, 0);
                Arrays.fill(counts, 0);
                ordered = 0;
                int mark = MeshOracle.OUT.length();
                int active = count.getInt(state);
                int light = (n & 15) << 4 | (n * 7 & 15) << 20;
                for (int i = 0; i < active; i++) {
                    Object layer = Array.get(layers.get(state), i);
                    PoseStack at = place(n);
                    if (special.get(layer) == null) submit.invoke(layer, at, DRAWS, light, 0, 0);
                    else {
                        apply.invoke(layer, at.last());
                        for (int p = 0; p < 4; p++) {
                            var v = at.last().pose().transformPosition(p == 1 ? 1.0F : 0.0F, p == 2 ? 1.0F : 0.0F, p == 3 ? 1.0F : 0.0F, new org.joml.Vector3f());
                            for (float f : new float[]{v.x, v.y, v.z}) ordered = MeshOracle.mix(ordered, f);
                        }
                    }
                }
                StringBuilder text = new StringBuilder(BuiltInRegistries.ITEM.getKey(item).getPath()).append(' ').append(CONTEXTS[c].getSerializedName()).append(' ').append(active);
                text.append(active == 0 || state.usesBlockLight() ? " block" : " flat");
                for (int i = 0; i < 4; i++) text.append(' ').append(counts[i]).append(' ').append(Long.toUnsignedString(sums[i]));
                MeshOracle.OUT.insert(mark, text.append(' ').append(Long.toUnsignedString(ordered)).append('\n'));
            }
        }
        var first = new org.joml.Vector3f(0.2F, 1.0F, -0.7F).normalize();
        var second = new org.joml.Vector3f(-0.2F, 1.0F, 0.7F).normalize();
        var flat = new org.joml.Matrix4f().rotationY((float) (-Math.PI / 8)).rotateX((float) (Math.PI * 3.0 / 4.0));
        var deep = new org.joml.Matrix4f().scaling(1.0F, -1.0F, 1.0F).rotateYXZ(1.0821041F, 3.2375858F, 0.0F).rotateYXZ((float) (-Math.PI / 8), (float) (Math.PI * 3.0 / 4.0), 0.0F);
        for (var at : List.of(flat, deep)) {
            MeshOracle.OUT.append("lamps");
            for (var lamp : List.of(first, second)) {
                var v = at.transformDirection(lamp, new org.joml.Vector3f());
                for (float f : new float[]{v.x, v.y, v.z}) MeshOracle.OUT.append(' ').append(Integer.toUnsignedLong(Float.floatToRawIntBits(f)));
            }
            MeshOracle.OUT.append('\n');
        }
        HandsOracle.dump(baked, infos, items.stream().filter(i -> new ItemStack(i).get(DataComponents.ITEM_MODEL) != null).toList());
        try (PrintStream out = new PrintStream(Files.newOutputStream(Path.of(args[1])))) { out.print(MeshOracle.OUT); }
        System.exit(0);
    }
}
