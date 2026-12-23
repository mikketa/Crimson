// The game's side of parity/pages.blood: its own screens, driven by the same mouse, keys and time, called by GuiOracle.
// What our game does not have yet is made inactive on both sides, before the first focus is chosen.
// Languages written from right to left are left out: our game does not order their letters yet.
// The client stops with an error when an arrow leaves a title or a line of the key list that holds no focus: `stuck` skips that key on both sides.
import com.mojang.blaze3d.platform.*;
import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.components.events.*;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.*;
import net.minecraft.client.gui.screens.options.controls.*;
import net.minecraft.client.input.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.language.*;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.*;

public class PagesOracle {
    static final String[] LEADS = {"options.sounds", "options.video", "options.controls", "options.language", "options.mouse_settings", "controls.keybinds"};
    static final Set<String> NOWHERE = Set.of("options.online", "options.skinCustomisation", "options.chat", "options.resourcepack", "options.accessibility",
        "options.telemetry", "options.credits_and_attribution", "options.font");
    static final int[][] KEYS = {{43, 9}, {40, 13}, {44, 32}, {79, 1073741903}, {80, 1073741904}, {81, 1073741905}, {82, 1073741906}, {42, 8}, {76, 127}, {74, 1073741898},
        {77, 1073741901}, {75, 1073741899}, {78, 1073741902}, {4, 97}, {6, 99}, {25, 118}, {27, 120}, {26, 119}, {41, 27}};
    static final int[] CHARS = {101, 233, 201, 102, 114, 97, 110, 115, 112, 105, 108, 32, 0x4E2D};
    static Client client;
    static Face face;
    static Window window;
    static LanguageManager languages;
    static OptionInstance<?>[] order;
    static Set<OptionInstance<?>> usable;
    static Set<String> able;
    static boolean all;
    static long now, clicks;

    static class Client extends Minecraft {
        Client() { super(null); }

        @Override public boolean isRunning() { return true; }
        @Override public boolean allowsTelemetry() { return false; }
        @Override public void updateMaxMipLevel(int levels) {}
        @Override public CompletableFuture<Void> delayTextureReload() { return null; }
        @Override public CompletableFuture<Void> reloadResourcePacks() { return null; }
        @Override public void invalidateSurfaceConfiguration() {}
        @Override public void onTextInputFocusChange(GuiEventListener element, boolean focused) {}
        @Override public void resizeGui() {
            window.setGuiScale(window.calculateScale(options.guiScale().get(), false));
            if (face.now != null) face.now.resize(window.getGuiScaledWidth(), window.getGuiScaledHeight());
        }
    }

    static class Face extends Gui {
        Screen now;

        Face() { super(null, null, null); }

        @Override public Screen screen() { return now; }
        @Override public ToastManager toastManager() { return toasts; }
        @Override public void setScreen(Screen next) {
            if (now != null) {
                now.clearFocus();
                now.removed();
            } else client.setLastInputType(InputType.NONE);
            now = next;
            if (next == null) return;
            next.added();
            try {
                begin(next);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    static class Toasts extends ToastManager {
        Toasts() { super(null, null); }

        @Override public void setMusicToastDisplayState(MusicToastDisplayState state) {}
    }

    static class Typing extends TextInputManager {
        Typing() { super(null); }

        @Override public void setTextInputArea(int x0, int y0, int x1, int y1) {}
    }

    static class Monitors extends MonitorManager {
        @Override public Monitor findBestMonitor(Window window) { return null; }
    }

    static class Sounds extends SoundManager {
        Sounds() { super(null); }

        @Override public List<String> getAvailableSoundDevices() { return List.of("OpenAL Soft on Casque", "Enceinte"); }
        @Override public SoundEngine.PlayResult play(SoundInstance s) {
            try {
                if (s.getIdentifier().getPath().equals("ui.button.click") && (Float) PlayerOracle.get(s, "volume") == 0.25F) clicks++;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return null;
        }
        @Override public void reload() {}
        @Override public void refreshCategoryVolume(SoundSource source) {}
        @Override public void stop(SoundInstance s) {}
        @Override public boolean isActive(SoundInstance s) { return false; }
    }

    static class Music extends MusicManager {
        Music() { super(null); }

        @Override public void setMinutesBetweenSongs(MusicManager.MusicFrequency frequency) {}
        @Override public void showNowPlayingToastIfNeeded() {}
    }

    static class Frames extends FramerateLimitTracker {
        Frames() { super(null, null); }

        @Override public void setFramerateLimit(int limit) {}
    }

    static class Clip extends KeyboardHandler {
        String held;

        Clip() { super(null); }

        @Override public String getClipboard() { return held; }
        @Override public void setClipboard(String text) { held = text; }
    }

    static class View extends Panorama {
        @Override public void extractRenderState(GuiGraphicsExtractor g, int width, int height) {
            try {
                ScreensOracle.Recorder state = (ScreensOracle.Recorder) PlayerOracle.get(g, "guiRenderState");
                state.h = GuiOracle.mix(state.h, 8L);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            g.blit(RenderPipelines.GUI_TEXTURED, PANORAMA_OVERLAY, 0, 0, 0.0F, 0.0F, width, height, 16, 128, 16, 128);
        }
    }

    static class Choices extends Options {
        Choices() { super(client, new File("none")); }

        @Override public void save() {}
    }

    static Toasts toasts;

    static void call(Screen s, String name) throws Exception {
        for (Class<?> c = s.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 0) continue;
                m.setAccessible(true);
                m.invoke(s);
                return;
            }
        }
    }

    static void begin(Screen s) throws Exception {
        s.width = window.getGuiScaledWidth();
        s.height = window.getGuiScaledHeight();
        if ((Boolean) PlayerOracle.get(s, "initialized")) {
            call(s, "repositionElements");
            return;
        }
        call(s, "init");
        lock(s.children());
        call(s, "setInitialFocus");
        PlayerOracle.set(s, "initialized", true);
    }

    static String key(Component t) { return t.getContents() instanceof TranslatableContents c ? c.getKey() : ""; }

    static void lock(List<? extends GuiEventListener> nodes) throws Exception {
        for (GuiEventListener n : nodes) {
            if (n instanceof OptionsList list) {
                List<? extends GuiEventListener> entries = list.children();
                for (GuiEventListener entry : entries) {
                    if (!entry.getClass().getSimpleName().equals("Entry")) continue;
                    for (Object pair : (List<?>) PlayerOracle.get(entry, "children")) {
                        AbstractWidget w = (AbstractWidget) PlayerOracle.get(pair, "widget");
                        OptionInstance<?> option = (OptionInstance<?>) PlayerOracle.get(pair, "optionInstance");
                        if (option == null) lock(List.of(w));
                        else if (!all && !usable.contains(option) && !(PlayerOracle.get(option, "caption").equals(VIDEO_MODE) && usable.contains(null))) w.active = false;
                    }
                }
            } else if (n instanceof AbstractOptionSliderButton slider) {
                if (!all && !usable.contains(PlayerOracle.get(slider, "instance"))) slider.active = false;
            } else if (n instanceof Button b) {
                String key = key(b.getMessage());
                if (NOWHERE.contains(key) || !all && Arrays.asList(LEADS).contains(key) && !able.contains(key)) b.active = false;
            }
        }
    }

    static boolean stuck(Screen screen, int code) throws Exception {
        if (code < 1073741903 || code > 1073741906 || screen instanceof KeyBindsScreen keys && keys.selectedKey != null) return false;
        return screen.getFocused() instanceof ContainerObjectSelectionList<?> list && list.getFocused() != null && list.getFocused().getFocused() == null
            && !list.getFocused().getClass().getSimpleName().equals("Entry");
    }

    static final Component VIDEO_MODE = Component.translatable("options.fullscreen.exclusive.mode");

    static OptionInstance<?>[] order(Options o) {
        List<OptionInstance<?>> all = new ArrayList<>(Arrays.asList(
            o.fov(), o.biomeBlendRadius(), o.renderDistance(), o.prioritizeChunkUpdates(), o.simulationDistance(), o.ambientOcclusion(), o.cloudStatus(), o.particles(), o.mipmapLevels(),
            o.entityShadows(), o.entityDistanceScaling(), o.menuBackgroundBlurriness(), o.cloudRange(), o.cutoutLeaves(), o.improvedTransparency(), o.textureFiltering(), o.maxAnisotropyBit(),
            o.weatherRadius(), o.framerateLimit(), o.enableVsync(), o.inactivityFpsLimit(), o.guiScale(), o.fullscreen(), o.exclusiveFullscreen(), o.gamma(), o.preferredGraphicsBackend(),
            o.showAutosaveIndicator(), o.vignette(), o.attackIndicator(), o.chunkSectionFadeInTime(), o.graphicsPreset(), null, o.showSubtitles(), o.directionalAudio(), o.soundDevice(),
            o.musicFrequency(), o.musicToast(), o.sensitivity(), o.mouseWheelSensitivity(), o.discreteMouseScroll(), o.invertMouseX(), o.invertMouseY(), o.allowCursorChanges(),
            o.toggleCrouch(), o.toggleSprint(), o.toggleAttack(), o.toggleUse(), o.autoJump(), o.sprintWindow(), o.quitShortcuts(), o.operatorItemsTab()));
        for (SoundSource s : SoundSource.values()) all.add(o.getSoundSourceOptionInstance(s));
        return all.toArray(OptionInstance[]::new);
    }

    static void prepare() throws Exception {
        client = ShapesOracle.blank(Client.class);
        for (Field f : Minecraft.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            PlayerOracle.set(client, f.getName(), PlayerOracle.get(GuiOracle.client, f.getName()));
        }
        GuiOracle.put(Minecraft.class, null, "instance", client);
        face = ShapesOracle.blank(Face.class);
        toasts = ShapesOracle.blank(Toasts.class);
        PlayerOracle.set(face, "hud", ShapesOracle.blank(Hud.class));
        window = PlayerOracle.set(ShapesOracle.blank(Window.class), "monitorManager", ShapesOracle.blank(Monitors.class));
        PlayerOracle.set(client, "window", window);
        PlayerOracle.set(client, "gui", face);
        PlayerOracle.set(client, "soundManager", ShapesOracle.blank(Sounds.class));
        PlayerOracle.set(client, "musicManager", ShapesOracle.blank(Music.class));
        PlayerOracle.set(client, "framerateLimitTracker", ShapesOracle.blank(Frames.class));
        PlayerOracle.set(client, "keyboardHandler", ShapesOracle.blank(Clip.class));
        PlayerOracle.set(client, "gpuWarnlistManager", new GpuWarnlistManager());
        PlayerOracle.set(client, "narrator", ShapesOracle.blank(GameNarrator.class));
        PlayerOracle.set(client, "textInputManager", ShapesOracle.blank(Typing.class));
        PlayerOracle.set(client, "gameRenderer", PlayerOracle.set(ShapesOracle.blank(GameRenderer.class), "panorama", new View()));
        Method extract = LanguageManager.class.getDeclaredMethod("extractLanguages", java.util.stream.Stream.class);
        extract.setAccessible(true);
        languages = new LanguageManager(client, "en_us", null);
        @SuppressWarnings("unchecked")
        Map<String, LanguageInfo> found = new HashMap<>((Map<String, LanguageInfo>) extract.invoke(null, GuiOracle.resources.listPacks()));
        found.values().removeIf(LanguageInfo::bidirectional);
        PlayerOracle.set(languages, "languages", found);
        PlayerOracle.set(client, "languageManager", languages);
        Util.setTimeSource(() -> now * 1000000L);
    }

    static Screen page(int kind, Options o) {
        return switch (kind) {
            case 0 -> new VideoSettingsScreen(null, client, o);
            case 1 -> new SoundOptionsScreen(null, o);
            case 2 -> new ControlsScreen(null, o);
            case 3 -> new MouseSettingsScreen(null, o);
            case 4 -> new KeyBindsScreen(null, o);
            case 5 -> new LanguageSelectScreen(null, o, languages);
            default -> new OptionsScreen(null, o);
        };
    }

    static void start(RandomSource r, String code) throws Exception {
        now = 1000 + r.nextInt(100000);
        clicks = 0;
        face.now = null;
        client.setLastInputType(InputType.NONE);
        ((Clip) client.keyboardHandler).held = "";
        languages.setSelected(code);
        PlayerOracle.set(client, "level", PlayerOracle.chance(r, 40) ? ShapesOracle.blank(ClientLevel.class) : null);
        Options o = new Choices();
        PlayerOracle.set(client, "options", o);
        order = order(o);
        all = PlayerOracle.chance(r, 60);
        able = new HashSet<>();
        usable = new HashSet<>();
        for (String s : LEADS) if (PlayerOracle.chance(r, 70)) able.add(s);
        for (OptionInstance<?> i : order) if (PlayerOracle.chance(r, 70)) usable.add(i);
        PlayerOracle.set(window, "framebufferWidth", 400 + r.nextInt(2200));
        PlayerOracle.set(window, "framebufferHeight", 300 + r.nextInt(1400));
        client.resizeGui();
    }

    static void walk(long seed, String code) throws Exception {
        RandomSource r = Oracle.source(false, seed);
        start(r, code);
        double x = 0, y = 0;
        int held = -1;
        long last = 0;
        for (int step = 0; step < 60; step++) {
            if (face.now == null) face.setScreen(page(r.nextInt(10), client.options));
            now += r.nextInt(150);
            PlayerOracle.set(window, "fullscreenRequested", false);
            int kind = r.nextInt(20);
            double ox = x, oy = y;
            if (kind < 8) {
                x = PlayerOracle.chance(r, 70) ? window.getGuiScaledWidth() / 2 - 160 + r.nextInt(1280) / 4.0 : r.nextInt(window.getGuiScaledWidth() * 4) / 4.0;
                y = r.nextInt(window.getGuiScaledHeight() * 4) / 4.0;
            }
            Screen screen = face.now;
            if (kind < 6) {
                int button = PlayerOracle.chance(r, 90) ? 0 : 1 + r.nextInt(3);
                MouseButtonEvent e = new MouseButtonEvent(x, y, new MouseButtonInfo(button, PlayerOracle.chance(r, 15) ? 1 : 0));
                client.setLastInputType(InputType.MOUSE);
                screen.mouseClicked(e, PlayerOracle.chance(r, 20));
                held = button;
                if (PlayerOracle.chance(r, 60) && face.now != null) {
                    face.now.mouseReleased(e);
                    held = -1;
                }
            } else if (kind == 6 || kind == 7) {
                if (held >= 0) screen.mouseDragged(new MouseButtonEvent(x, y, new MouseButtonInfo(held, 0)), x - ox, y - oy);
            } else if (kind == 8) {
                if (held >= 0) {
                    client.setLastInputType(InputType.MOUSE);
                    screen.mouseReleased(new MouseButtonEvent(x, y, new MouseButtonInfo(held, 0)));
                }
                held = -1;
            } else if (kind < 11) {
                boolean control = PlayerOracle.chance(r, 20);
                double by = (r.nextInt(9) - 4) / 2.0;
                org.lwjgl.sdl.SDLKeyboard.SDL_GetKeyboardState().put(224, (byte) (control ? 1 : 0));
                screen.mouseScrolled(x, y, 0.0, by);
                org.lwjgl.sdl.SDLKeyboard.SDL_GetKeyboardState().put(224, (byte) 0);
            } else if (kind < 16) {
                int at = r.nextInt(27);
                int[] key = KEYS[at < 19 ? at : (at - 19) % 7];
                int mods = PlayerOracle.chance(r, 75) ? 0 : PlayerOracle.chance(r, 60) ? 1 : 64;
                if (key[1] == 9) client.setLastInputType(InputType.KEYBOARD_TAB);
                else if (key[1] >= 1073741903 && key[1] <= 1073741906) client.setLastInputType(InputType.KEYBOARD_ARROW);
                if (!stuck(screen, key[1])) screen.keyPressed(new KeyEvent(key[0], key[1], mods));
            } else if (kind == 16) screen.charTyped(new CharacterEvent(CHARS[r.nextInt(CHARS.length)]));
            else if (kind == 17) screen.tick();
            else if (kind == 18) {
                if (PlayerOracle.chance(r, 40)) {
                    PlayerOracle.set(window, "framebufferWidth", 400 + r.nextInt(2200));
                    PlayerOracle.set(window, "framebufferHeight", 300 + r.nextInt(1400));
                    client.resizeGui();
                }
            } else now += 700;
            long h = GuiOracle.mix(GuiOracle.mix(0, clicks), languages.getSelected());
            if (face.now != null) {
                lock(face.now.children());
                ScreensOracle.Recorder state = new ScreensOracle.Recorder();
                GuiGraphicsExtractor g = new GuiGraphicsExtractor(client, state, (int) x, (int) y);
                state.h = h;
                face.now.extractRenderStateWithTooltipAndSubtitles(g, (int) x, (int) y, 0.0F);
                h = GuiOracle.mix(state.h, (long) ScreensOracle.CURSORS.indexOf(PlayerOracle.get(g, "pendingCursor")));
            }
            Oracle.line("page", h);
        }
    }

    static void dump(long seed, String code) throws Exception {
        if (client == null) prepare();
        for (long i = 0; i < COUNT; i++) walk(seed * 1000 + i, code);
    }

    static final long COUNT = 300;
}
