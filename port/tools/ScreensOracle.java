// The game's side of parity/screens.blood: drawing calls, widgets and screens, called by GuiOracle.
// What the interface asks to draw is recorded in the order it is asked for, before the game sorts it into layers.
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.*;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.Executor;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.AbstractContainerEventHandler;
import net.minecraft.client.gui.layouts.*;
import net.minecraft.client.gui.navigation.*;
import net.minecraft.client.gui.screens.inventory.tooltip.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.state.gui.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.metadata.gui.GuiMetadataSection;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.*;
import net.minecraft.resources.Identifier;
import net.minecraft.util.*;
import org.joml.Matrix3x2fc;

public class ScreensOracle {
    static final Map<Identifier, AbstractTexture> TEXTURES = new HashMap<>();
    static final Map<GpuTextureView, String> NAMES = new IdentityHashMap<>();
    static final List<CursorType> CURSORS = new ArrayList<>(List.of(CursorType.DEFAULT));
    static List<String> sprites;
    static Window window;

    static class Picture extends AbstractTexture {
        Picture(Identifier id) {
            textureView = GuiOracle.stub(GpuTextureView.class, Map.of());
            String path = id.getPath();
            NAMES.put(textureView, id.equals(Sheets.GUI_SHEET) ? "gui" : path.substring("textures/".length(), path.length() - ".png".length()));
        }
    }

    static AbstractTexture texture(Identifier id) { return TEXTURES.computeIfAbsent(id, Picture::new); }

    static class Recorder extends GuiRenderState {
        long h;

        @Override public void nextStratum() { h = GuiOracle.mix(h, 6L); }
        @Override public void blurBeforeThisStratum() { h = GuiOracle.mix(h, 7L); }

        void start(long kind, Matrix3x2fc pose, int x, int y, ScreenRectangle clip) {
            h = GuiOracle.mix(h, kind);
            for (float v : new float[]{pose.m00(), pose.m01(), pose.m10(), pose.m11(), pose.m20(), pose.m21()}) h = GuiOracle.mix(h, v);
            h = GuiOracle.mix(GuiOracle.mix(GuiOracle.mix(h, (long) x), (long) y), clip);
        }

        void look(int x1, int y1, RenderPipeline p, int color) {
            long paint = p == RenderPipelines.GUI ? 0 : p == RenderPipelines.GUI_TEXTURED ? 1 : p == RenderPipelines.GUI_INVERT ? 2 : p == RenderPipelines.GUI_TEXT_HIGHLIGHT ? 3
                : p == RenderPipelines.CROSSHAIR ? 4 : p == RenderPipelines.GUI_OPAQUE_TEXTURED_BACKGROUND ? 5 : 99;
            h = GuiOracle.color(GuiOracle.mix(GuiOracle.mix(GuiOracle.mix(h, (long) x1), (long) y1), paint), color);
        }

        void picture(GpuTextureView view, float u0, float u1, float v0, float v1, int w, int height) {
            h = GuiOracle.mix(h, NAMES.get(view));
            for (float v : new float[]{u0, u1, v0, v1}) h = GuiOracle.mix(h, v);
            h = GuiOracle.mix(GuiOracle.mix(h, (long) w), (long) height);
        }

        @Override public void addGuiElement(GuiElementRenderState e) {
            switch (e) {
                case ColoredRectangleRenderState r -> {
                    start(1, r.pose(), r.x0(), r.y0(), r.scissorArea());
                    look(r.x1(), r.y1(), r.pipeline(), r.col1());
                    h = GuiOracle.color(h, r.col2());
                }
                case BlitRenderState r -> {
                    start(2, r.pose(), r.x0(), r.y0(), r.scissorArea());
                    look(r.x1(), r.y1(), r.pipeline(), r.color());
                    picture(r.textureSetup().texure0(), r.u0(), r.u1(), r.v0(), r.v1(), 0, 0);
                }
                case TiledBlitRenderState r -> {
                    start(3, r.pose(), r.x0(), r.y0(), r.scissorArea());
                    look(r.x1(), r.y1(), r.pipeline(), r.color());
                    picture(r.textureSetup().texure0(), r.u0(), r.u1(), r.v0(), r.v1(), r.tileWidth(), r.tileHeight());
                }
                default -> throw new IllegalStateException(e.toString());
            }
        }

        @Override public void addText(GuiTextRenderState t) {
            try {
                start(4, t.pose, (Integer) PlayerOracle.get(t, "x"), (Integer) PlayerOracle.get(t, "y"), t.scissor);
                h = GuiOracle.color(h, (Integer) PlayerOracle.get(t, "color"));
                h = GuiOracle.mix(h, (Boolean) PlayerOracle.get(t, "dropShadow") ? 1L : 0L);
                ((FormattedCharSequence) PlayerOracle.get(t, "text")).accept((at, style, code) -> {
                    h = GuiOracle.mix(GuiOracle.mix(h, (long) at), (long) code);
                    h = GuiOracle.mix(h, style.getColor() == null ? -1L : (long) style.getColor().getValue());
                    long flags = 0;
                    for (boolean f : new boolean[]{style.isBold(), style.isItalic(), style.isUnderlined(), style.isStrikethrough()}) flags = flags * 2 + (f ? 1 : 0);
                    h = GuiOracle.mix(h, flags);
                    return true;
                });
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    static void size(int w, int h) throws Exception {
        PlayerOracle.set(window, "guiScaledWidth", w);
        PlayerOracle.set(window, "guiScaledHeight", h);
    }

    static void prepare() throws Exception {
        cursors();
        window = ShapesOracle.blank(Window.class);
        PlayerOracle.set(GuiOracle.client, "window", window);
        PlayerOracle.set(GuiOracle.client, "textureManager", ShapesOracle.blank(GuiOracle.Textures.class));
        GuiOracle.option("textureFiltering", TextureFilteringMethod.NONE);
        SpriteLoader.Preparations made = new SpriteLoader(Sheets.GUI_SHEET, 16384)
            .loadAndStitch(GuiOracle.resources, AtlasIds.GUI, 0, (Executor) Runnable::run, Set.of(GuiMetadataSection.TYPE)).join();
        made.readyForUpload().join();
        TextureAtlas atlas = ShapesOracle.blank(TextureAtlas.class);
        PlayerOracle.set(atlas, "texturesByName", made.regions());
        PlayerOracle.set(atlas, "missingSprite", made.missing());
        Class<?> entry = Class.forName(AtlasManager.class.getName() + "$AtlasEntry");
        Constructor<?> maker = entry.getDeclaredConstructors()[0];
        maker.setAccessible(true);
        AtlasManager atlases = PlayerOracle.set(ShapesOracle.blank(AtlasManager.class), "atlasById", Map.of(AtlasIds.GUI, maker.newInstance(atlas, null)));
        PlayerOracle.set(GuiOracle.client, "atlasManager", atlases);
        sprites = new ArrayList<>();
        for (Identifier id : made.regions().keySet()) sprites.add(id.getPath());
        Collections.sort(sprites);
    }

    static void replace(Class<?> type, String name, Object value) throws Exception {
        Field unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        Object u = unsafe.get(null);
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        f.get(null);
        Object base = u.getClass().getMethod("staticFieldBase", Field.class).invoke(u, f);
        long at = (Long) u.getClass().getMethod("staticFieldOffset", Field.class).invoke(u, f);
        u.getClass().getMethod("putObject", Object.class, long.class, Object.class).invoke(u, base, at, value);
    }

    static void cursors() throws Exception {
        Constructor<CursorType> maker = CursorType.class.getDeclaredConstructor(String.class, long.class);
        maker.setAccessible(true);
        for (String name : new String[]{"IBEAM", "POINTING_HAND", "NOT_ALLOWED", "RESIZE_NS", "RESIZE_EW"}) {
            CursorType made = maker.newInstance(name, 1L);
            CURSORS.add(made);
            replace(CursorTypes.class, name, made);
        }
    }

    static ScreenRectangle rect(int x, int y, int w, int h) { return new ScreenRectangle(x, y, w, h); }

    static void draw(GuiGraphicsExtractor g, RandomSource r, List<String> words, int[] depth, Method tooltip) throws Exception {
        Font font = GuiOracle.font;
        int kind = r.nextInt(16);
        int x = r.nextInt(500) - 50, y = r.nextInt(400) - 50, w = r.nextInt(260), h = r.nextInt(kind % 2 == 0 ? 40 : 300);
        int color = r.nextInt();
        Identifier name = Identifier.withDefaultNamespace(sprites.get(r.nextInt(sprites.size())));
        Component t = GuiOracle.text(r, words);
        int more = r.nextInt(60) - 20;
        switch (kind) {
            case 0, 1, 2, 3 -> g.blitSprite(RenderPipelines.GUI_TEXTURED, name, x, y, w, h, color);
            case 4 -> g.blitSprite(RenderPipelines.GUI_TEXTURED, name, w + 1, h + 1, more, y / 8, x, y, w / 2, h / 2);
            case 5 -> g.blit(RenderPipelines.GUI_TEXTURED, Identifier.withDefaultNamespace("textures/gui/footer_separator.png"), x, y, r.nextFloat() * 50.0F, more, w, h, w / 2, h, 32, 2, color);
            case 6 -> {
                g.fill(x, y, x + more, y + h, color);
                g.fillGradient(x, y, x + w, y + more, color, color >>> 1);
                g.outline(x, y, w, h, color);
                g.textHighlight(x, y, x + more, y + h, true);
            }
            case 7 -> {
                long now = (color & 0xFFFFFFFFL) % 40000000L * 1000000L;
                Util.setTimeSource(() -> now);
                g.textRenderer(GuiGraphicsExtractor.HoveredTextEffects.NONE).acceptScrolling(t, x + w / 2 + more, x, x + w, y, y + h);
            }
            case 8 -> {
                g.text(font, t, x, y, color, more % 2 == 0);
                g.centeredText(font, t, x, y, color);
            }
            case 9 -> g.textWithWordWrap(font, t, x, y, w, color, more % 2 == 0);
            case 10, 11 -> {
                g.enableScissor(x, y, x + w, y + h);
                depth[0]++;
            }
            case 12 -> {
                if (depth[0] > 0) {
                    g.disableScissor();
                    depth[0]--;
                }
            }
            case 13 -> {
                g.pose().pushMatrix();
                g.pose().translate(x / 7.0F, y);
                if (more % 2 == 0) g.pose().scale(w / 100.0F, 1.5F);
                else g.pose().rotate(more / 9.0F);
                depth[1]++;
            }
            case 14 -> {
                if (depth[1] > 0) {
                    g.pose().popMatrix();
                    depth[1]--;
                }
            }
            default -> {
                List<ClientTooltipComponent> lines = new ArrayList<>();
                for (FormattedCharSequence line : font.split(t, w + 20)) lines.add(ClientTooltipComponent.create(line));
                ScreenRectangle widget = rect(x, y, w + 1, h / 8 + 1);
                int place = Math.abs(more) % 3;
                ClientTooltipPositioner where = place == 0 ? DefaultTooltipPositioner.INSTANCE : place == 1 ? new MenuTooltipPositioner(widget) : new BelowOrAboveWidgetTooltipPositioner(widget);
                boolean gap = place == 0 && more % 2 == 0;
                tooltip.invoke(g, font, lines, x + more, y + more, where, null, !gap && color % 2 == 0, gap);
            }
        }
    }

    static void drawing(List<String> words) throws Exception {
        Method tooltip = null;
        for (Method m : GuiGraphicsExtractor.class.getDeclaredMethods()) if (m.getName().equals("setTooltipForNextFrameInternal") && m.getParameterCount() == 8) tooltip = m;
        tooltip.setAccessible(true);
        TextureAtlas atlas = GuiOracle.client.getAtlasManager().getAtlasOrThrow(AtlasIds.GUI);
        for (String name : sprites) {
            TextureAtlasSprite s = atlas.getSprite(Identifier.withDefaultNamespace(name));
            long all = GuiOracle.mix(0, name);
            for (float v : new float[]{s.getU0(), s.getU1(), s.getV0(), s.getV1()}) all = GuiOracle.mix(all, v);
            Oracle.line("gui_sprite", all);
        }
        RandomSource r = Oracle.source(false, 77);
        for (int i = 0; i < 4000; i++) {
            int w = 320 + r.nextInt(400), h = 240 + r.nextInt(300);
            size(w, h);
            Recorder state = new Recorder();
            GuiGraphicsExtractor g = new GuiGraphicsExtractor(GuiOracle.client, state, 0, 0);
            state.h = 0;
            int[] depth = {0, 0};
            for (int k = 0; k < 8; k++) draw(g, r, words, depth, tooltip);
            g.extractDeferredElements(0, 0, 0.0F);
            Oracle.line("drawn", GuiOracle.mix(GuiOracle.mix(state.h, (long) CURSORS.indexOf(PlayerOracle.get(g, "pendingCursor"))), g.containsPointInScissor(100, 100) ? 1L : 0L));
        }
    }

    static void scales() throws Exception {
        RandomSource r = Oracle.source(false, 78);
        for (int i = 0; i < 2000; i++) {
            int w = 1 + r.nextInt(5000), h = 1 + r.nextInt(3000);
            PlayerOracle.set(window, "framebufferWidth", w);
            PlayerOracle.set(window, "framebufferHeight", h);
            int scale = window.calculateScale(r.nextInt(9), PlayerOracle.chance(r, 30));
            window.setGuiScale(scale);
            Oracle.line("scale", GuiOracle.mix(GuiOracle.mix(GuiOracle.mix(0, (long) scale), (long) window.getGuiScaledWidth()), (long) window.getGuiScaledHeight()));
        }
    }

    static void layouts() {
        RandomSource r = Oracle.source(false, 79);
        for (int i = 0; i < 2000; i++) {
            GridLayout grid = new GridLayout().columnSpacing(r.nextInt(6)).rowSpacing(r.nextInt(6));
            List<SpacerElement> parts = new ArrayList<>();
            int count = 1 + r.nextInt(7);
            for (int k = 0; k < count; k++) {
                int row = r.nextInt(3), column = r.nextInt(4), wide = 1 + r.nextInt(4 - column);
                SpacerElement part = new SpacerElement(r.nextInt(90), r.nextInt(30));
                LayoutSettings set = grid.newCellSettings().paddingLeft(r.nextInt(8)).paddingTop(r.nextInt(8)).paddingRight(r.nextInt(8)).paddingBottom(r.nextInt(8));
                grid.addChild(part, row, column, 1, wide, set.align(r.nextInt(5) / 4.0F, r.nextInt(5) / 4.0F));
                parts.add(part);
            }
            grid.arrangeElements();
            FrameLayout.alignInRectangle(grid, r.nextInt(50), r.nextInt(50), r.nextInt(500), r.nextInt(300), r.nextInt(5) / 4.0F, r.nextInt(5) / 4.0F);
            long h = GuiOracle.mix(GuiOracle.mix(0, (long) grid.getWidth()), (long) grid.getHeight());
            for (SpacerElement p : parts) h = GuiOracle.mix(GuiOracle.mix(h, (long) p.getX()), (long) p.getY());
            Oracle.line("laid", h);
        }
    }

    static class Board extends AbstractContainerEventHandler {
        final List<Button> buttons = new ArrayList<>();

        @Override public List<Button> children() { return buttons; }
        @Override public ScreenRectangle getRectangle() { return rect(0, 0, 80, 60); }
    }

    static void arrows() {
        RandomSource r = Oracle.source(false, 80);
        ScreenDirection[] ways = {ScreenDirection.RIGHT, ScreenDirection.LEFT, ScreenDirection.DOWN, ScreenDirection.UP};
        for (int i = 0; i < 2000; i++) {
            Board board = new Board();
            int count = 2 + r.nextInt(9);
            for (int k = 0; k < count; k++) {
                Button b = Button.builder(Component.empty(), x -> {}).bounds(r.nextInt(60), r.nextInt(50), 1 + r.nextInt(14), 1 + r.nextInt(8)).build();
                b.active = !PlayerOracle.chance(r, 15);
                board.buttons.add(b);
            }
            long h = 0;
            for (int k = 0; k < 12; k++) {
                ComponentPath next = board.nextFocusPath(new FocusNavigationEvent.ArrowNavigation(ways[r.nextInt(4)]));
                if (next != null) {
                    if (board.getCurrentFocusPath() != null) board.getCurrentFocusPath().applyFocus(false);
                    next.applyFocus(true);
                }
                h = GuiOracle.mix(h, (long) board.buttons.indexOf(board.getFocused()));
            }
            Oracle.line("arrows", h);
        }
    }

    static void dump(List<String> words) throws Exception {
        prepare();
        scales();
        layouts();
        arrows();
        drawing(words);
    }
}
