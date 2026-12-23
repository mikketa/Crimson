// The game's side of parity/gui.blood: its own fonts, languages, drawing calls, widgets and screens.
// No window is opened. A device that only remembers what it is given stands for the GPU, and what the interface asks to draw is read back.
// Arguments: client jar, index of the launcher's assets, output file.
import com.google.gson.*;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.textures.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.SharedConstants;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.font.*;
import net.minecraft.client.gui.font.glyphs.*;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.*;
import net.minecraft.util.profiling.*;
import org.joml.Matrix4f;

public class GuiOracle {
    static final String[] LANGUAGES = {"en_us", "fr_fr", "ja_jp"};
    static final String CODES = "0123456789abcdeflmnorAFLRx";
    static final String[] FONTS = {"default", "uniform", "alt", "illageralt"};
    static Minecraft client;
    static ResourceManager resources;
    static FontManager fonts;
    static Font font;
    static int[] picture;

    interface Answer { Object get(Object[] args) throws Exception; }

    record Data(ByteBuffer bytes) implements GpuBuffer {
        @Override public long size() { return bytes.capacity(); }
        @Override public int usage() { return 0; }
        @Override public boolean isClosed() { return false; }
        @Override public void close() {}
        @Override public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) { return new GpuBufferSlice.MappedView(slice(offset, length), bytes, () -> {}); }
    }

    static class Textures extends TextureManager {
        Textures() { super(null); }

        @Override public void register(Identifier id, AbstractTexture texture) {}
        @Override public void release(Identifier id) {}
        @Override public AbstractTexture getTexture(Identifier id) { return ScreensOracle.texture(id); }
    }

    static <T> T stub(Class<T> type, Map<String, Answer> answers) {
        return type.cast(Proxy.newProxyInstance(GuiOracle.class.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            Answer answer = answers.get(method.getName());
            if (answer != null) return answer.get(args);
            if (method.getName().equals("equals")) return self == args[0];
            if (method.getName().equals("hashCode")) return System.identityHashCode(self);
            Class<?> r = method.getReturnType();
            return r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : r == long.class ? (Object) 0L : null;
        }));
    }

    static void put(Class<?> type, Object object, String name, Object value) throws Exception { PlayerOracle.field(type, name).set(object, value); }

    static void option(String name, Object value) throws Exception {
        put(Options.class, client.options, name, PlayerOracle.set(ShapesOracle.blank(OptionInstance.class), "value", value));
    }

    static long mix(long h, long v) { return h * 31 + v; }

    static long mix(long h, float v) { return h * 31 + (Float.floatToRawIntBits(v + 0.0F) & 0xFFFFFFFFL); }

    static long mix(long h, String s) {
        h = mix(h, (long) s.length());
        for (int i = 0; i < s.length(); i++) h = mix(h, (long) s.charAt(i));
        return h;
    }

    static long color(long h, int v) { return h * 31 + (v & 0xFFFFFFFFL); }

    static long flag(Object style, String name) throws Exception {
        Object v = PlayerOracle.get(style, name);
        return v == null ? 0 : (Boolean) v ? 1 : 2;
    }

    static int fontOf(Style s) { return Math.max(0, List.of(FONTS).indexOf(((FontDescription.Resource) s.getFont()).id().getPath())); }

    static long mix(long start, FormattedText t) {
        long[] h = {start};
        t.visit((style, text) -> {
            if (text.isEmpty()) return Optional.empty();
            h[0] = mix(mix(h[0], text), style.getColor() == null ? -1L : (long) style.getColor().getValue());
            try {
                for (String name : new String[]{"bold", "italic", "underlined", "strikethrough"}) h[0] = mix(h[0], flag(style, name));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            h[0] = mix(h[0], (long) fontOf(style));
            if (style.getShadowColor() != null) h[0] = color(h[0], style.getShadowColor());
            return Optional.empty();
        }, Style.EMPTY);
        return h[0];
    }

    static Boolean flag(RandomSource r) {
        int v = r.nextInt(5);
        return v == 0 ? Boolean.TRUE : v == 1 ? Boolean.FALSE : null;
    }

    static String string(RandomSource r, List<String> words) {
        StringBuilder u = new StringBuilder(words.get(r.nextInt(words.size())));
        int count = PlayerOracle.chance(r, 40) ? 1 + r.nextInt(4) : 0;
        for (int i = 0; i < count; i++) {
            int at = r.nextInt(u.length() + 1);
            switch (r.nextInt(6)) {
                case 0 -> u.insert(at, '\n');
                case 1 -> u.insert(at, Character.toChars(0x1F600));
                case 2 -> u.insert(at, (char) (0xD800 + r.nextInt(0x800)));
                default -> u.insert(at, new char[]{(char) 167, CODES.charAt(r.nextInt(CODES.length()))});
            }
        }
        return u.toString();
    }

    static Component text(RandomSource r, List<String> words) {
        MutableComponent out = Component.empty();
        int spans = 1 + r.nextInt(3);
        for (int i = 0; i < spans; i++) {
            Style s = Style.EMPTY;
            if (PlayerOracle.chance(r, 40)) s = s.withColor(r.nextInt(0x1000000));
            s = s.withBold(flag(r));
            s = s.withItalic(flag(r));
            s = s.withUnderlined(flag(r));
            s = s.withStrikethrough(flag(r));
            if (PlayerOracle.chance(r, 15)) s = s.withShadowColor(r.nextInt());
            if (PlayerOracle.chance(r, 15)) s = s.withFont(new FontDescription.Resource(Identifier.withDefaultNamespace(FONTS[1 + r.nextInt(3)])));
            out.append(Component.literal(string(r, words)).setStyle(s));
        }
        return out;
    }

    static class Corners implements VertexConsumer {
        long h;

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            h = mix(mix(h, x), y);
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(ARGB.color(a, r, g, b)); }
        @Override public VertexConsumer setColor(int argb) {
            h = color(h, argb);
            return this;
        }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }

    static long mix(long h, Font.PreparedText line) {
        Corners all = new Corners();
        all.h = h;
        line.visit(new Font.GlyphVisitor() {
            @Override public void acceptRenderable(TextRenderable r) { r.render(new Matrix4f(), all, 15728880, true); }
        });
        return mix(all.h, line.bounds());
    }

    static long mix(long h, ScreenRectangle r) { return r == null ? h : mix(mix(mix(mix(h, (long) r.left()), (long) r.top()), (long) r.width()), (long) r.height()); }

    static void upload(ByteBuffer bytes, int width, int parts, int x0, int y0, int w, int h) {
        picture = new int[2 + w * h];
        picture[0] = w;
        picture[1] = h;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int at = (x0 + x + (y0 + y) * width) * parts;
            picture[2 + x + y * w] = parts == 3 ? 255 : bytes.get(bytes.position() + at + parts - 1) & 255;
        }
    }

    static void device() throws Exception {
        CommandEncoder encoder = stub(CommandEncoder.class, Map.of("writeToTexture", a -> {
            if (a[1] instanceof ByteBuffer data) upload(data, (Integer) a[6], 4, 0, 0, (Integer) a[6], (Integer) a[7]);
            return null;
        }, "copyBufferToTexture", a -> {
            ByteBuffer data = ((Data) ((GpuBufferSlice) a[0]).buffer()).bytes;
            upload(data, (Integer) a[3], data.capacity() / ((Integer) a[3] * (Integer) a[4]), (Integer) a[1], (Integer) a[2], (Integer) a[8], (Integer) a[9]);
            return null;
        }));
        DeviceInfo info = new DeviceInfo("", "", "", true, "", 1.0F, null, null, Set.of(), new HintsAndWorkarounds(false, false, false, false), null);
        put(RenderSystem.class, null, "DEVICE", stub(GpuDevice.class, Map.of(
            "getDeviceInfo", a -> info, "createCommandEncoder", a -> encoder, "createTexture", a -> stub(GpuTexture.class, Map.of()),
            "createTextureView", a -> stub(GpuTextureView.class, Map.of()), "createSampler", a -> stub(GpuSampler.class, Map.of()),
            "createBuffer", a -> new Data(ByteBuffer.allocateDirect(((Long) a[2]).intValue()).order(ByteOrder.nativeOrder())))));
        RenderSystem.initRenderThread();
        RenderSystem.getSamplerCache().initialize();
    }

    static Path indexed(Path index) throws Exception {
        Path root = Files.createDirectories(Path.of("indexed").toAbsolutePath());
        JsonObject files = JsonParser.parseString(Files.readString(index)).getAsJsonObject().getAsJsonObject("objects");
        for (Map.Entry<String, JsonElement> e : files.entrySet()) {
            String name = e.getKey();
            if (!name.equals("pack.mcmeta") && !name.startsWith("minecraft/font/") && !name.startsWith("minecraft/lang/")) continue;
            String hash = e.getValue().getAsJsonObject().get("hash").getAsString();
            Path to = name.equals("pack.mcmeta") ? root.resolve(name) : root.resolve("assets").resolve(name);
            Files.createDirectories(to.getParent());
            Files.copy(index.toAbsolutePath().getParent().getParent().resolve("objects").resolve(hash.substring(0, 2)).resolve(hash), to);
        }
        return root;
    }

    static void options(boolean uniform, boolean japanese) throws Exception {
        option("forceUnicodeFont", uniform);
        option("japaneseGlyphVariants", japanese);
    }

    @SuppressWarnings("unchecked")
    static void loadFonts() throws Exception {
        AtlasManager atlases = PlayerOracle.set(ShapesOracle.blank(AtlasManager.class), "atlasById", new HashMap<>());
        fonts = new FontManager(ShapesOracle.blank(Textures.class), atlases, null);
        options(false, false);
        Method prepare = FontManager.class.getDeclaredMethod("prepare", ResourceManager.class, Executor.class);
        prepare.setAccessible(true);
        Object ready = ((CompletableFuture<Object>) prepare.invoke(fonts, resources, (Executor) Runnable::run)).join();
        Method apply = FontManager.class.getDeclaredMethod("apply", ready.getClass(), ProfilerFiller.class);
        apply.setAccessible(true);
        apply.invoke(fonts, ready, InactiveProfiler.INSTANCE);
        font = fonts.createFont();
    }

    static void glyphs() throws Exception {
        Font.Provider provider = (Font.Provider) PlayerOracle.get(font, "provider");
        for (int f = 0; f < 4; f++) {
            GlyphSource source = provider.glyphs(new FontDescription.Resource(Identifier.withDefaultNamespace(FONTS[f])));
            long h = 0, count = 0;
            for (int code = 0; code < 0x20000; code++) {
                if (code >= 0x3000 && code % 37 != 0) continue;
                BakedGlyph g = source.getGlyph(code);
                if (g.info() == SpecialGlyphs.MISSING) continue;
                h = mix(mix(mix(mix(h, (long) code), g.info().getAdvance()), g.info().getBoldOffset()), g.info().getShadowOffset());
                if (g instanceof BakedSheetGlyph && (f == 0 || code < 0x3000)) {
                    for (String name : new String[]{"right", "up", "down"}) h = mix(h, (float) (Float) PlayerOracle.get(g, name));
                    for (int v : picture) h = mix(h, (long) v);
                }
                if (++count % 64 == 0) Oracle.line("glyphs", h);
            }
            Oracle.line("glyphs", h);
        }
    }

    static List<String> language(String code) throws Exception {
        ClientLanguage language = ClientLanguage.loadFrom(resources, code.equals("en_us") ? List.of(code) : List.of("en_us", code), false);
        Language.inject(language);
        @SuppressWarnings("unchecked")
        TreeMap<String, String> all = new TreeMap<>((Map<String, String>) PlayerOracle.get(language, "storage"));
        long h = 0;
        int i = 0;
        for (Map.Entry<String, String> e : all.entrySet()) {
            h = mix(mix(h, e.getKey()), e.getValue());
            h = mix(h, Component.translatable(e.getKey(), Arrays.copyOf(new Object[]{"un", "deux", "trois"}, i % 4)).getString());
            if (i % 8 == 7) Oracle.line("language", h);
            i++;
        }
        Oracle.line("language", h);
        return new ArrayList<>(all.values());
    }

    static void text(List<String> words, long seed) {
        RandomSource r = Oracle.source(false, seed);
        StringSplitter splitter = font.getSplitter();
        for (int i = 0; i < 2500; i++) {
            Component t = text(r, words);
            int width = r.nextInt(400) - 2;
            long h = mix(mix(0, t), (long) font.width(t));
            for (FormattedText line : splitter.splitLines(t, width, Style.EMPTY)) h = mix(mix(h, line), 7L);
            h = mix(mix(h, 8L), font.substrByWidth(t, width));
            float x = i % 2 == 0 ? (float) r.nextInt(500) : r.nextFloat() * 300.0F;
            float y = i % 2 == 0 ? (float) r.nextInt(500) : r.nextFloat() * 300.0F;
            int color = r.nextInt();
            if (PlayerOracle.chance(r, 50)) color |= 0xFF000000;
            boolean shadow = PlayerOracle.chance(r, 50);
            int background = PlayerOracle.chance(r, 20) ? r.nextInt() : 0;
            Oracle.line("text_split", h);
            Oracle.line("text_drawn", mix(0, font.prepareText(t.getVisualOrderText(), x, y, color, shadow, false, background)));
            String u = string(r, words);
            h = mix(mix(mix(0, (long) font.width(u)), (long) font.plainSubstrByWidth(u, width).length()), (long) (u.length() - font.plainSubstrByWidth(u, width, true).length()));
            long[] cuts = {h};
            splitter.splitLines(u, width, Style.EMPTY, i % 2 == 0, (style, start, end) ->
                cuts[0] = mix(mix(mix(cuts[0], (long) start), (long) end), style.getColor() == null ? -1L : (long) style.getColor().getValue()));
            h = cuts[0];
            int from = r.nextInt(u.length() + 1);
            for (int dir : new int[]{-2, -1, 1, 2}) h = mix(h, (long) StringSplitter.getWordPosition(u, dir, from, Math.abs(dir) == 1));
            Oracle.line("text_plain", h);
        }
    }

    static void prepare(String[] args) throws Exception {
        PlayerOracle.prepare();
        client = PlayerOracle.client;
        put(Minecraft.class, null, "instance", client);
        put(Minecraft.class, client, "gameThread", Thread.currentThread());
        PackLocationInfo info = new PackLocationInfo("vanilla", Component.empty(), PackSource.BUILT_IN, Optional.empty());
        resources = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, List.of(
            new PathPackResources(info, FileSystems.newFileSystem(Path.of(args[0])).getPath("/")), new PathPackResources(info, indexed(Path.of(args[1])))));
        device();
        loadFonts();
        put(Minecraft.class, client, "font", font);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ClientBootstrap.bootstrap();
        prepare(args);
        glyphs();
        long seed = 0;
        for (String code : LANGUAGES) {
            List<String> words = language(code);
            for (int mode = 0; mode < 4; mode++) {
                if (mode > 0 && seed % 3 == 0) continue;
                options(mode == 1, mode == 2);
                fonts.updateOptions(client.options);
                text(words, seed * 10 + mode);
            }
            options(false, false);
            fonts.updateOptions(client.options);
            if (seed == 0) ScreensOracle.dump(words);
            if (seed < 2) PagesOracle.dump(seed, code);
            seed++;
        }
        try (PrintStream out = new PrintStream(Files.newOutputStream(Path.of(args[2])))) { out.print(Oracle.OUT); }
        System.exit(0);
    }
}
