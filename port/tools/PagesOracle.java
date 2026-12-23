// The game's side of parity/pages.blood: its own screens, driven by the same mouse, keys and time, called by GuiOracle.
// What our game does not have yet is made inactive on both sides, before the first focus is chosen.
// Languages written from right to left are left out: our game does not order their letters yet.
// Our game waits for its host between two pages of the client: the saving message stays until the world is closed, and the list of worlds until it is read.
// With no world at all, the client opens the creation right after the frame that draws the list: both sides open it before that frame.
// The data of a world is not loaded here: the button and the key that create a world only tell what was chosen.
// The client stops with an error when an arrow leaves a title or a line of the key list that holds no focus: `stuck` skips that key on both sides.
import com.mojang.blaze3d.platform.*;
import com.mojang.realmsclient.gui.screens.RealmsNotificationsScreen;
import com.mojang.serialization.Lifecycle;
import java.io.File;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.SharedConstants;
import net.minecraft.client.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.components.events.*;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.options.*;
import net.minecraft.client.gui.screens.options.controls.*;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
import net.minecraft.client.gui.screens.worldselection.*;
import net.minecraft.client.input.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.SplashManager;
import net.minecraft.client.resources.language.*;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.*;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.progress.ChunkLoadStatusView;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.WorldPresetTags;
import net.minecraft.util.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.gamerules.GameRuleMap;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.presets.*;
import net.minecraft.world.level.storage.*;

public class PagesOracle {
    static final String[] LEADS = {"options.sounds", "options.video", "options.controls", "options.language", "options.mouse_settings", "controls.keybinds",
        "menu.singleplayer", "menu.options", "selectWorld.create"};
    static final String[] NAMES = {"Nouveau monde", "Été à la ferme", "", "New World", "Une très longue partie commencée il y a des années avec toute la famille", "test (2)", "中文世界",
        "AUX"};
    static final String[] VERSIONS = {"26.3", "", "1.21.4", "27.1 Snapshot 3"};
    static final String[] FOLDERS = {"Nouveau monde", "Nouveau monde (1)", "New World", "test", "test (2)", "_AUX_", "World", "é",
        "Un dossier au nom bien trop long pour tenir sur la ligne"};
    static final List<ResourceKey<WorldPreset>> KINDS = List.of(WorldPresets.NORMAL, WorldPresets.FLAT, WorldPresets.LARGE_BIOMES, WorldPresets.AMPLIFIED, WorldPresets.SINGLE_BIOME_SURFACE);
    static final Set<String> NOWHERE = Set.of("options.online", "options.skinCustomisation", "options.chat", "options.resourcepack", "options.accessibility",
        "options.telemetry", "options.credits_and_attribution", "options.font", "menu.multiplayer", "menu.online", "gui.friends.open", "title.credits", "gui.advancements", "gui.stats",
        "menu.reportBugs", "menu.sendFeedback", "menu.playerReporting", "options.worldOptions.button", "selectWorld.edit", "selectWorld.recreate", "selectWorld.customizeType",
        "selectWorld.gameRules", "selectWorld.experiments", "selectWorld.dataPacks");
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
    static long now, clicks, said;
    static List<Component> splashes;
    static SplashRenderer splash;
    static Saves saves;
    static Land land;
    static Hero hero;
    static Path folder;
    static boolean leaving, loose;
    static Load load;
    static CompletableFuture<List<LevelSummary>> pending;
    static WorldCreationContext context;
    static Constructor<CreateWorldScreen> creation;

    static class Made extends RuntimeException {}

    static void say(String word) { said = GuiOracle.mix(said, word); }

    static class Land extends ClientLevel {
        Land() { super(null, null, null, null, 0, 0, null, false, 0L, 0); }

        @Override public void disconnect(Component message) {}
    }

    static class Hero extends LocalPlayer {
        int score;

        Hero() { super(null, null, null, null, null, null, false, null, null); }

        @Override public int getScore() { return score; }
        @Override public void respawn() { say("respawn"); }
    }

    static class Alone extends PlayerSocialManager {
        Alone() { super(null, null, null, null); }

        @Override public boolean isFriendListEnabled() { return false; }
        @Override public void removeFriendListUpdateListener(Runnable listener) {}
    }

    static class Debug extends net.minecraft.client.gui.components.debug.DebugScreenEntryList {
        Debug() { super(null, null); }

        @Override public boolean isCurrentlyEnabled(Identifier id) { return false; }
    }

    static class Quiet extends GameNarrator {
        Quiet() { super(null); }

        @Override public boolean isActive() { return false; }
        @Override public void saySystemNow(Component message) {}
    }

    static class News extends RealmsNotificationsScreen {
        @Override public void added() {}
        @Override public void removed() {}
        @Override public void tick() {}
        @Override protected void repositionElements() {}
        @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float a) {}
        @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) { return false; }
    }

    static class Saves extends LevelStorageSource {
        Saves() { super(null, null, null, null); }

        @Override public Path getBaseDir() { return folder; }
        @Override public LevelCandidates findLevelCandidates() { return null; }
        @Override public CompletableFuture<List<LevelSummary>> loadLevelSummaries(LevelCandidates candidates) {
            loose = false;
            return pending = new CompletableFuture<>();
        }
        @Override public LevelStorageAccess createAccess(String id) throws java.io.IOException {
            say("delete " + id);
            throw new java.io.IOException();
        }
    }

    static class Flows extends WorldOpenFlows {
        Flows() { super(null, null); }

        @Override public void openWorld(String id, Runnable failed) { say("play " + id); }
    }

    static class Load extends LevelLoadTracker {
        boolean started, ready;
        float progress;
        ChunkLoadStatusView cells;

        @Override public float serverProgress() { return progress; }
        @Override public boolean hasProgress() { return started; }
        @Override public ChunkLoadStatusView statusView() { return cells; }
        @Override public boolean isLevelReady() {
            if (ready) client.level = land;
            return ready;
        }
    }

    static class Choice extends WorldCreationUiState {
        Choice(WorldCreationContext c) { super(folder, c, Optional.of(WorldPresets.NORMAL), OptionalLong.empty()); }

        @Override public WorldCreationContext getSettings() {
            if (StackWalker.getInstance().walk(s -> s.skip(1).findFirst().get().getMethodName()).equals("onCreate")) throw new Made();
            return super.getSettings();
        }
    }

    static void create() {
        if (face.now instanceof CreateWorldScreen s && (all || able.contains("selectWorld.create"))) say(told(s));
    }

    static String told(CreateWorldScreen s) {
        WorldCreationUiState u = s.getUiState();
        return "create " + u.getName() + "|" + u.getTargetFolder() + "|" + u.getGameMode().ordinal() + "|" + u.getDifficulty().ordinal() + "|" + u.isAllowCommands() + "|"
            + u.getWorldType().preset().unwrapKey().get().identifier().getPath() + "|" + u.getSeed() + "|" + u.isGenerateStructures() + "|" + u.isBonusChest();
    }

    static Screen creation(Runnable closed) {
        try {
            CreateWorldScreen s = creation.newInstance(client, closed, context, Optional.of(WorldPresets.NORMAL), OptionalLong.empty(), null);
            return PlayerOracle.set(s, "uiState", new Choice(context));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static class Client extends Minecraft {
        Client() { super(null); }

        @Override public boolean isRunning() { return true; }
        @Override public boolean allowsTelemetry() { return false; }
        @Override public boolean allowsMultiplayer() { return true; }
        @Override public WorldOpenFlows createWorldOpenFlows() { return new Flows(); }
        @Override public net.minecraft.server.packs.resources.ResourceManager getResourceManager() { return GuiOracle.resources; }
        @Override public void stop() { say("quit"); }
        @Override public void disconnectFromWorld(Component message) {
            disconnectWithSavingScreen();
            leaving = false;
        }
        @Override public void disconnectWithSavingScreen() {
            say("leave");
            gui.setScreen(new GenericMessageScreen(SAVING));
            leaving = true;
        }
        @Override public void updateMaxMipLevel(int levels) {}
        @Override public CompletableFuture<Void> delayTextureReload() { return null; }
        @Override public CompletableFuture<Void> reloadResourcePacks() { return null; }
        @Override public void invalidateSurfaceConfiguration() {}
        @Override public void onTextInputFocusChange(GuiEventListener element, boolean focused) {}
        @Override public void resizeGui() {
            window.setGuiScale(window.calculateScale(options.guiScale().get(), false));
            try {
                if (face.now != null) begin(face.now);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    static class Face extends Gui {
        Screen now;

        Face() { super(null, null, null); }

        @Override public SplashManager splashManager() { return new SplashManager(null) { @Override public SplashRenderer getSplash() { return splash; } }; }

        @Override public Screen screen() { return now; }
        @Override public ToastManager toastManager() { return toasts; }
        @Override public void setScreen(Screen next) {
            if (leaving && next instanceof TitleScreen) {
                leaving = false;
                return;
            }
            if (now != null) {
                now.clearFocus();
                now.removed();
            } else client.setLastInputType(InputType.NONE);
            if (next == null && client.level == null) next = new TitleScreen();
            now = next;
            if (next == null) return;
            next.added();
            try {
                if (next instanceof TitleScreen && PlayerOracle.get(next, "realmsNotificationsScreen") == null) {
                    PlayerOracle.set(next, "realmsNotificationsScreen", PlayerOracle.set(PlayerOracle.set(ShapesOracle.blank(News.class), "minecraft", client), "initialized", true));
                    PlayerOracle.set(PlayerOracle.get(next, "logoRenderer"), "showEasterEgg", false);
                }
                begin(next);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    static class Toasts extends ToastManager {
        Toasts() { super(null, null); }

        @Override public void setMusicToastDisplayState(MusicToastDisplayState state) {}
        @Override public void addToast(Toast toast) {}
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
        @Override public String getCurrentMusicTranslationKey() { return null; }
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

    static class Choices extends net.minecraft.client.Options {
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
            if (!(s instanceof TitleScreen || s instanceof PauseScreen || s instanceof DeathScreen)) {
                call(s, "repositionElements");
                return;
            }
            call(s, "clearWidgets");
            call(s, "clearFocus");
        }
        call(s, "init");
        lock(s.children());
        call(s, "setInitialFocus");
        PlayerOracle.set(s, "initialized", true);
    }

    static WorldSelectionList list(SelectWorldScreen s) {
        try {
            return (WorldSelectionList) PlayerOracle.get(s, "list");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static final Component SAVING = Component.translatable("menu.savingLevel");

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
                if (key.equals("selectWorld.create")) {
                    PlayerOracle.set(b, "onPress", (Button.OnPress) x -> {
                        if (face.now instanceof SelectWorldScreen s) {
                            WorldSelectionList list = list(s);
                            face.setScreen(creation(list::returnToScreen));
                        } else create();
                    });
                }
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
        PlayerOracle.set(client, "narrator", ShapesOracle.blank(Quiet.class));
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
        PlayerOracle.set(client, "playerSocialManager", ShapesOracle.blank(Alone.class));
        PlayerOracle.set(client, "reportingContext", ShapesOracle.blank(net.minecraft.client.multiplayer.chat.report.ReportingContext.class));
        PlayerOracle.set(client, "mouseHandler", ShapesOracle.blank(Mouse.class));
        PlayerOracle.set(client, "isLocalServer", true);
        PlayerOracle.set(client, "debugEntries", ShapesOracle.blank(Debug.class));
        saves = ShapesOracle.blank(Saves.class);
        PlayerOracle.set(client, "levelSource", saves);
        folder = Files.createTempDirectory(Path.of("").toAbsolutePath(), "saves");
        for (String f : FOLDERS) Files.createDirectory(folder.resolve(f));
        land = ShapesOracle.blank(Land.class);
        hero = ShapesOracle.blank(Hero.class);
        ClientPacketListener link = PlayerOracle.set(ShapesOracle.blank(ClientPacketListener.class), "registryAccess",
            new RegistryAccess.ImmutableRegistryAccess(List.of(new MappedRegistry<Dialog>(Registries.DIALOG, Lifecycle.stable()).freeze())).freeze());
        PlayerOracle.set(hero, "connection", PlayerOracle.set(link, "serverLinks", ServerLinks.EMPTY));
        PlayerOracle.set(client, "player", hero);
        MappedRegistry<WorldPreset> presets = new MappedRegistry<>(Registries.WORLD_PRESET, Lifecycle.stable());
        Map<ResourceKey<LevelStem>, LevelStem> stems = Map.of(LevelStem.OVERWORLD, new LevelStem(null, null));
        List<Holder<WorldPreset>> kinds = new ArrayList<>();
        for (ResourceKey<WorldPreset> kind : KINDS) kinds.add(presets.register(kind, new WorldPreset(stems), RegistrationInfo.BUILT_IN));
        presets.bindTags(Map.of(WorldPresetTags.NORMAL, kinds));
        LayeredRegistryAccess<RegistryLayer> access = RegistryLayer.createRegistryAccess().replaceFrom(RegistryLayer.WORLD,
            new RegistryAccess.ImmutableRegistryAccess(List.of(presets.freeze())).freeze());
        context = new WorldCreationContext(new WorldOptions(0L, true, false), null, new WorldDimensions(stems), access, null, WorldDataConfiguration.DEFAULT,
            new InitialWorldCreationOptions(WorldCreationUiState.SelectedGameMode.SURVIVAL, GameRuleMap.of(), null));
        @SuppressWarnings("unchecked")
        Constructor<CreateWorldScreen> made = (Constructor<CreateWorldScreen>) CreateWorldScreen.class.getDeclaredConstructors()[0];
        creation = made;
        creation.setAccessible(true);
        Method prepare = SplashManager.class.getDeclaredMethod("prepare", net.minecraft.server.packs.resources.ResourceManager.class, net.minecraft.util.profiling.ProfilerFiller.class);
        prepare.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<Component> lines = (List<Component>) prepare.invoke(new SplashManager(null), null, null);
        splashes = lines;
        TimeZone.setDefault(TimeZone.getTimeZone("GMT+2"));
        Util.setTimeSource(() -> now * 1000000L);
    }

    static class Mouse extends MouseHandler {
        Mouse() { super(null); }

        @Override public void grabMouse() {}
    }

    static void first(int kind, Options o) throws Exception {
        boolean inside = client.level != null;
        load = new Load();
        face.setScreen(switch (kind) {
            case 8, 9 -> new TitleScreen(true);
            case 10, 11 -> new SelectWorldScreen(null);
            case 12, 13 -> creation(() -> face.setScreen(null));
            case 14 -> inside ? new PauseScreen(true) : new TitleScreen();
            case 15 -> inside ? new DeathScreen(cause, hard, hero) : new TitleScreen();
            case 16 -> new LevelLoadingScreen(load, LevelLoadingScreen.Reason.OTHER);
            case 17 -> new GenericMessageScreen(SAVING);
            default -> page(kind, o);
        });
    }

    static Component cause;
    static boolean hard;

    static List<LevelSummary> worlds(RandomSource r) throws Exception {
        List<LevelSummary> out = new ArrayList<>();
        int count = r.nextInt(8);
        for (int i = 0; i < count; i++) {
            String id = FOLDERS[r.nextInt(9)] + " " + i;
            long played = PlayerOracle.chance(r, 80) ? r.nextInt(2000000000) * 1000L + r.nextInt(1000) : -1L;
            GameType mode = GameType.byId(r.nextInt(4));
            String name = NAMES[r.nextInt(8)];
            boolean hardcore = PlayerOracle.chance(r, 20), commands = PlayerOracle.chance(r, 40), experimental = PlayerOracle.chance(r, 20);
            String version = VERSIONS[r.nextInt(4)];
            int state = r.nextInt(14);
            if (state == 6) {
                out.add(new LevelSummary.CorruptedLevelSummary(id, folder.resolve("icon"), played));
                continue;
            }
            LevelSettings settings = new LevelSettings(name, mode, new LevelSettings.DifficultySettings(Difficulty.NORMAL, hardcore, false), commands, WorldDataConfiguration.DEFAULT);
            int data = state == 4 ? 99999 : state == 5 ? 100 : SharedConstants.getCurrentVersion().dataVersion().version();
            Constructor<LevelVersion> c = LevelVersion.class.getDeclaredConstructor(int.class, long.class, String.class, int.class, String.class, boolean.class);
            c.setAccessible(true);
            out.add(new LevelSummary(settings, c.newInstance(19133, played, version, data, state == 3 ? "side" : "main", false), id, state == 2, state == 5, state == 1, experimental,
                folder.resolve("icon")));
        }
        return out;
    }

    static void arrive(RandomSource r) throws Exception {
        if (pending == null) return;
        List<LevelSummary> found = worlds(r);
        if (found.isEmpty()) loose = true;
        else pending.complete(found);
        pending = null;
    }

    static void show(WorldSelectionList list) throws Exception {
        Method poll = WorldSelectionList.class.getDeclaredMethod("pollLevelsIgnoreErrors"), handle = WorldSelectionList.class.getDeclaredMethod("handleNewLevels", List.class);
        poll.setAccessible(true);
        handle.setAccessible(true);
        Object found = poll.invoke(list);
        if (found != PlayerOracle.get(list, "currentlyDisplayedLevels")) handle.invoke(list, found);
    }

    static void load(RandomSource r) throws Exception {
        if (face.now instanceof GenericMessageScreen) {
            client.level = null;
            face.setScreen(new TitleScreen());
            return;
        }
        if (!(face.now instanceof LevelLoadingScreen)) return;
        load.started = PlayerOracle.chance(r, 80);
        load.progress = r.nextInt(101) / 100.0F;
        load.ready = PlayerOracle.chance(r, 20);
        load.cells = null;
        if (!PlayerOracle.chance(r, 80)) return;
        int radius = r.nextInt(6), wide = radius * 2 + 1;
        ChunkStatus[] cells = new ChunkStatus[wide * wide];
        List<ChunkStatus> steps = ChunkStatus.getStatusList();
        for (int i = 0; i < cells.length; i++) {
            int at = r.nextInt(11);
            cells[i] = at < steps.size() ? steps.get(at) : null;
        }
        load.cells = new ChunkLoadStatusView() {
            @Override public void moveTo(ResourceKey<net.minecraft.world.level.Level> dimension, net.minecraft.world.level.ChunkPos center) {}
            @Override public ChunkStatus get(int x, int z) { return cells[x * wide + z]; }
            @Override public int radius() { return radius; }
        };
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
        PlayerOracle.set(client, "level", PlayerOracle.chance(r, 40) ? land : null);
        said = 0;
        pending = null;
        leaving = loose = false;
        Options o = new Choices();
        PlayerOracle.set(client, "options", o);
        order = order(o);
        all = PlayerOracle.chance(r, 60);
        able = new HashSet<>();
        usable = new HashSet<>();
        for (String s : LEADS) if (PlayerOracle.chance(r, 70)) able.add(s);
        for (OptionInstance<?> i : order) if (PlayerOracle.chance(r, 70)) usable.add(i);
        hard = PlayerOracle.chance(r, 50);
        hero.score = r.nextInt(5000);
        cause = PlayerOracle.chance(r, 70) ? Component.literal("Alex a été tué par un Zombie") : null;
        splash = new SplashRenderer(splashes.get(r.nextInt(splashes.size())));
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
            if (face.now == null) first(seed % 5 == 0 ? 10 : r.nextInt(20), client.options);
            now += r.nextInt(150);
            PlayerOracle.set(window, "fullscreenRequested", false);
            int kind = seed % 5 != 0 ? r.nextInt(25) : PlayerOracle.chance(r, 20) ? 21 : r.nextInt(8);
            double ox = x, oy = y;
            if (kind < 8) {
                x = PlayerOracle.chance(r, 70) ? window.getGuiScaledWidth() / 2 - 160 + r.nextInt(1280) / 4.0 : r.nextInt(window.getGuiScaledWidth() * 4) / 4.0;
                y = r.nextInt(window.getGuiScaledHeight() * 4) / 4.0;
                if (PlayerOracle.chance(r, 50) && !face.now.children().isEmpty()) {
                    ScreenRectangle a = face.now.children().get(r.nextInt(face.now.children().size())).getRectangle();
                    x = a.left() + a.width() / 2;
                    y = a.top() + a.height() / 2;
                }
            }
            Screen screen = face.now;
            if (kind < 6) {
                int button = PlayerOracle.chance(r, 90) ? 1 : r.nextInt(4);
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
                try {
                    if (!stuck(screen, key[1])) screen.keyPressed(new KeyEvent(key[0], key[1], mods));
                } catch (Made e) {
                    create();
                }
            } else if (kind == 16) screen.charTyped(new CharacterEvent(CHARS[r.nextInt(CHARS.length)]));
            else if (kind == 17) screen.tick();
            else if (kind == 18) {
                if (PlayerOracle.chance(r, 40)) {
                    PlayerOracle.set(window, "framebufferWidth", 400 + r.nextInt(2200));
                    PlayerOracle.set(window, "framebufferHeight", 300 + r.nextInt(1400));
                    client.resizeGui();
                }
            } else if (kind == 19) now += 700;
            else if (kind < 22) arrive(r);
            else if (kind == 22) for (int i = 0; i < 20 && face.now != null; i++) face.now.tick();
            else load(r);
            if (loose && face.now instanceof SelectWorldScreen) {
                loose = false;
                face.setScreen(creation(() -> face.setScreen(null)));
            }
            if (face.now instanceof SelectWorldScreen s) show(list(s));
            long h = GuiOracle.mix(GuiOracle.mix(said, clicks), languages.getSelected());
            if (face.now != null) {
                lock(face.now.children());
                ScreensOracle.Recorder state = new ScreensOracle.Recorder();
                GuiGraphicsExtractor g = new GuiGraphicsExtractor(client, state, (int) x, (int) y);
                state.h = h;
                face.now.extractRenderStateWithTooltipAndSubtitles(g, (int) x, (int) y, 0.0F);
                h = GuiOracle.mix(state.h, (long) ScreensOracle.CURSORS.indexOf(PlayerOracle.get(g, "pendingCursor")));
                if (face.now instanceof CreateWorldScreen s) h = GuiOracle.mix(h, told(s));
            }
            Oracle.line("page", h);
        }
    }

    static void dump(long seed, String code) throws Exception {
        if (client == null) prepare();
        ScreensOracle.replace(WorldSelectionList.class, "DATE_FORMAT", java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(Locale.forLanguageTag(code.replace('_', '-'))));
        for (long i = 0; i < COUNT; i++) walk(seed * 1000 + i, code);
    }

    static final long COUNT = 450;
}
