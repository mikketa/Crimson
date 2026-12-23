// The game's side of what parity/sound.blood does with places: a real LocalPlayer with its own ambient sound handlers, a real camera probe and a real
// MusicManager go around made-up biomes in each dimension, while songs and sounds end at random.
import com.mojang.blaze3d.audio.Channel;
import java.io.PrintStream;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.sounds.*;
import net.minecraft.tags.*;
import net.minecraft.util.*;
import net.minecraft.world.*;
import net.minecraft.world.attribute.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.Vec3;

public class PlacesOracle {
    static int noise(int x, int y, int z) {
        int h = x * 73428767 ^ y * 912931 ^ z * 42317861;
        return h ^ h >>> 13;
    }

    static class Venue extends PlayerOracle.World {
        BiomeManager places;
        boolean dark, columns;

        @Override public BiomeManager getBiomeManager() { return places; }
        @Override public RegistryAccess registryAccess() { return ViewOracle.registries; }
        @Override public boolean hasChunk(int x, int z) { return true; }
        @Override public int getMinY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public BlockState getBlockState(BlockPos p) {
            int h = noise(p.getX(), p.getY(), p.getZ());
            return columns && Math.floorMod(h, 9) == 0 ? Blocks.BUBBLE_COLUMN.defaultBlockState().setValue(BubbleColumnBlock.DRAG_DOWN, (h & 64) != 0) : Blocks.AIR.defaultBlockState();
        }
        @Override public int getBrightness(LightLayer layer, BlockPos p) {
            int h = noise(p.getX(), p.getY(), p.getZ());
            return layer == LightLayer.SKY ? (dark ? 0 : h & 15) : (h >> 5 & 7) == 0 ? h >> 8 & 15 : 0;
        }
        @Override public void playLocalSound(double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch, boolean delay) {
            try {
                Method play = ClientLevel.class.getDeclaredMethod("playSound", double.class, double.class, double.class, SoundEvent.class, SoundSource.class, float.class,
                    float.class, boolean.class, long.class);
                play.setAccessible(true);
                play.invoke(this, x, y, z, sound, source, volume, pitch, delay, getRandom().nextLong());
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        }
    }

    static class Diver extends LocalPlayer {
        boolean under;

        Diver(Venue level) { super(PlayerOracle.client, level, PlayerOracle.connection, null, null, Input.EMPTY, false, null, null); }

        @Override public GameType gameMode() { return GameType.SURVIVAL; }
        @Override public boolean isEyeInFluid(TagKey<Fluid> fluid) { return under; }
        @Override protected boolean updateIsUnderwater() { return super.updateIsUnderwater(); }
    }

    static class Toasts extends ToastManager {
        Toasts() { super(null, null); }

        @Override public void showNowPlayingToast() {}
        @Override public void hideNowPlayingToast() {}
    }

    static Venue venue(PalettedContainerFactory factory, int dimension) throws Exception {
        PlayerOracle.World plain = PlayerOracle.world(factory, new ShapesOracle.Cells(factory, 1, 60), false);
        Venue level = ShapesOracle.blank(Venue.class);
        for (Class<?> c = PlayerOracle.World.class; c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                f.set(level, f.get(plain));
            }
        }
        level.places = new BiomeManager(ViewOracle::biome, 0);
        ResourceKey<DimensionType> key = ResourceKey.create(Registries.DIMENSION_TYPE, Identifier.withDefaultNamespace(ViewOracle.DIMENSIONS[dimension]));
        PlayerOracle.set(level, "dimensionTypeRegistration", ViewOracle.registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(key));
        ViewOracle.put(Level.class, level, "dimension", List.of(Level.OVERWORLD, Level.NETHER, Level.END).get(dimension));
        PlayerOracle.set(level, "tickRateManager", new TickRateManager());
        ClientLevel.ClientLevelData data = new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false);
        ViewOracle.put(ClientLevel.class, level, "clientLevelData", data);
        ViewOracle.put(Level.class, level, "levelData", data);
        ViewOracle.put(ClientPacketListener.class, PlayerOracle.connection, "clockManager", new ClientClockManager());
        ViewOracle.put(ClientLevel.class, level, "connection", PlayerOracle.connection);
        level.attributes = EnvironmentAttributeSystem.builder().addDefaultLayers(level).build();
        return level;
    }

    static void bosses(Minecraft client, boolean music) throws Exception {
        BossHealthOverlay overlay = client.gui.hud.getBossOverlay();
        Map<UUID, LerpingBossEvent> events = new LinkedHashMap<>();
        LerpingBossEvent bar = ShapesOracle.blank(LerpingBossEvent.class);
        bar.setPlayBossMusic(music);
        events.put(new UUID(0, 1), bar);
        ViewOracle.put(BossHealthOverlay.class, overlay, "events", events);
    }

    static void walk(PrintStream out, Map<Identifier, WeighedSoundEvents> registry, PalettedContainerFactory factory, int dimension, int ticks) throws Exception {
        Minecraft client = PlayerOracle.client;
        Options sounds = SoundStage.options();
        ViewOracle.put(Options.class, client.options, "soundSourceVolumes", PlayerOracle.get(sounds, "soundSourceVolumes"));
        SoundStage.Desk desk = SoundStage.desk(registry, client.options, dimension);
        ViewOracle.put(Minecraft.class, client, "soundManager", desk);
        Venue level = venue(factory, dimension);
        Diver p = new Diver(level);
        PlayerOracle.set(client, "player", p);
        PlayerOracle.set(client, "level", level);
        Camera camera = new Camera();
        ViewOracle.put(GameRenderer.class, client.gameRenderer, "mainCamera", camera);
        ViewOracle.option("musicFrequency", MusicManager.MusicFrequency.DEFAULT);
        ViewOracle.put(Gui.class, client.gui, "toastManager", ShapesOracle.blank(Toasts.class));
        ViewOracle.put(Gui.class, client.gui, "screen", null);
        MusicManager music = new MusicManager(client);
        PlayerOracle.set(music, "random", RandomSource.create(dimension + 77));
        List<AmbientSoundHandler> handlers = (List<AmbientSoundHandler>) PlayerOracle.get(p, "ambientSoundHandlers");
        RandomSource r = RandomSource.create(dimension * 13 + 3);
        level.dark = true;
        bosses(client, false);
        p.setPos(0.0, 0.0, 0.0);
        long hash = 0;
        for (int tick = 0; tick < ticks; tick++) {
            Vec3 to = p.position();
            if (r.nextInt(150) == 0) to = new Vec3(r.nextDouble() * 400.0 - 200.0, r.nextDouble() * 200.0 - 20.0, r.nextDouble() * 400.0 - 200.0);
            if (r.nextInt(80) == 0) p.under = r.nextBoolean();
            if (r.nextInt(60) == 0) level.columns = r.nextInt(3) == 0;
            if (r.nextInt(6000) == 0) level.dark = r.nextInt(3) != 0;
            if (r.nextInt(3000) == 0) p.getAbilities().instabuild = p.getAbilities().mayfly = r.nextBoolean();
            if (r.nextInt(5000) == 0) bosses(client, r.nextInt(3) == 0);
            if (r.nextInt(5000) == 0) ViewOracle.put(Gui.class, client.gui, "screen", r.nextInt(4) == 0 ? ShapesOracle.blank(LevelLoadingScreen.class) : null);
            if (r.nextInt(12000) == 0) music.setMinutesBetweenSongs(MusicManager.MusicFrequency.values()[r.nextInt(3)]);
            int ending = r.nextInt(900);
            p.updateIsUnderwater();
            p.setPos(to);
            for (AmbientSoundHandler handler : handlers) handler.tick();
            level.attributes.invalidateTickCache();
            camera.attributeProbe().tick(level, p.getEyePosition());
            music.tick();
            SoundStage.settle(desk.engine);
            List<Channel> live = new ArrayList<>(Channel.LIVE);
            live.sort(Comparator.comparingLong(c -> c.id));
            if (ending < live.size()) live.get(ending).state = Channel.STOPPED;
            desk.engine.tick(false);
            SoundStage.settle(desk.engine);
            hash = SoundStage.channels(hash);
            hash = SoundStage.mix(SoundStage.mix(hash, p.getCurrentMood()), ((Integer) PlayerOracle.get(music, "nextSongDelay")) & 0xFFFFFFFFL);
            if (tick % 200 == 199) out.println("places " + dimension + " " + desk.plays + " " + Channel.LIVE.size() + " " + Long.toUnsignedString(hash));
        }
        SoundStage.close(desk);
    }

    static void dump(PrintStream out, String assets, String index, java.nio.file.Path jar) throws Exception {
        ViewOracle.data(jar);
        ViewOracle.prepare();
        Oracle.Terrain t = new Oracle.Terrain(net.minecraft.data.registries.VanillaRegistries.createWorldLookup(), "minecraft:overworld", 7);
        Map<Identifier, WeighedSoundEvents> registry = SoundStage.registry(assets, index);
        for (int dimension = 0; dimension < 3; dimension++) walk(out, registry, WorldOracle.writer(t), dimension, 60000);
    }
}
