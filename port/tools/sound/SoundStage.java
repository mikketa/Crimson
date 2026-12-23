// The game's own SoundManager, SoundEngine and ChannelAccess, without a device: stubs/Channel.java stands for the sources of OpenAL.
// Their tables become ordered ones, so that sounds due on the same tick start in the order they were asked. Randoms that the game takes from the clock
// are drawn from `seeds` instead.
import com.google.common.collect.*;
import com.google.gson.*;
import com.mojang.blaze3d.audio.*;
import it.unimi.dsi.fastutil.objects.Object2FloatOpenHashMap;
import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.*;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.*;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;

public class SoundStage {
    static final AudioFormat FORMAT = new AudioFormat(44100.0F, 16, 1, true, false);
    static final Map<Object, String> NAMES = Collections.synchronizedMap(new IdentityHashMap<>());

    static class Desk extends SoundManager {
        SoundEngine engine;
        RandomSource seeds;
        long plays;

        Desk() { super(null); }

        @Override public SoundEngine.PlayResult play(SoundInstance sound) {
            try {
                if (sound.isRelative()) PlayerOracle.set(sound, "random", RandomSource.create(seeds.nextLong()));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            plays++;
            SoundEngine.PlayResult result = engine.play(sound);
            settle(engine);
            return result;
        }
    }

    static class Buffers extends SoundBufferLibrary {
        Buffers() { super(null); }

        @Override public CompletableFuture<SoundBuffer> getCompleteBuffer(Identifier location) {
            SoundBuffer buffer = new SoundBuffer(ByteBuffer.allocate(0), FORMAT);
            NAMES.put(buffer, location.getPath());
            return CompletableFuture.completedFuture(buffer);
        }

        @Override public CompletableFuture<AudioStream> getStream(Identifier location, boolean looping) {
            AudioStream stream = (AudioStream) Proxy.newProxyInstance(SoundStage.class.getClassLoader(), new Class<?>[]{AudioStream.class}, (self, method, args) ->
                switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == args[0];
                    case "getFormat" -> FORMAT;
                    default -> null;
                });
            NAMES.put(stream, location.getPath() + (looping ? "+" : ""));
            return CompletableFuture.completedFuture(stream);
        }
    }

    static void settle(SoundEngine engine) {
        try {
            ((SoundEngineExecutor) PlayerOracle.get(engine, "executor")).submit(() -> {}).join();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static Object pool(int limit) throws Exception {
        Constructor<?> c = Class.forName("com.mojang.blaze3d.audio.Library$CountingChannelPool").getDeclaredConstructor(int.class);
        c.setAccessible(true);
        return c.newInstance(limit);
    }

    static Map<Identifier, WeighedSoundEvents> registry(String assets, String index) throws Exception {
        JsonObject objects = JsonParser.parseString(Files.readString(Path.of(assets, "indexes", index + ".json"))).getAsJsonObject().getAsJsonObject("objects");
        Map<Identifier, Resource> files = new HashMap<>();
        for (String key : objects.keySet()) {
            if (key.startsWith("minecraft/sounds/")) files.put(Identifier.withDefaultNamespace(key.substring(10)), new Resource(null, () -> null));
        }
        Constructor<?> make = Class.forName("net.minecraft.client.sounds.SoundManager$Preparations").getDeclaredConstructor();
        make.setAccessible(true);
        Object preparations = make.newInstance();
        PlayerOracle.set(preparations, "soundCache", files);
        Method add = preparations.getClass().getDeclaredMethod("handleRegistration", Identifier.class, SoundEventRegistration.class);
        add.setAccessible(true);
        String hash = objects.getAsJsonObject("minecraft/sounds.json").get("hash").getAsString();
        Gson gson = (Gson) PlayerOracle.field(SoundManager.class, "GSON").get(null);
        JsonObject events = JsonParser.parseString(Files.readString(Path.of(assets, "objects", hash.substring(0, 2), hash))).getAsJsonObject();
        for (String key : events.keySet()) add.invoke(preparations, Identifier.withDefaultNamespace(key), gson.fromJson(events.get(key), SoundEventRegistration.class));
        return (Map<Identifier, WeighedSoundEvents>) PlayerOracle.get(preparations, "registry");
    }

    static Options options() throws Exception {
        Options options = ShapesOracle.blank(Options.class);
        Map<SoundSource, OptionInstance<Double>> volumes = new EnumMap<>(SoundSource.class);
        for (SoundSource source : SoundSource.values()) volumes.put(source, PlayerOracle.set(ShapesOracle.blank(OptionInstance.class), "value", 1.0));
        return PlayerOracle.set(options, "soundSourceVolumes", volumes);
    }

    static Desk desk(Map<Identifier, WeighedSoundEvents> registry, Options options, long seed) throws Exception {
        Channel.reset();
        Desk desk = ShapesOracle.blank(Desk.class);
        desk.seeds = RandomSource.create(seed);
        PlayerOracle.set(desk, "registry", registry);
        SoundEngine engine = ShapesOracle.blank(SoundEngine.class);
        Library library = new Library();
        PlayerOracle.set(library, "staticChannels", pool(247));
        PlayerOracle.set(library, "streamingChannels", pool(8));
        SoundEngineExecutor executor = new SoundEngineExecutor();
        DeviceTracker tracker = (DeviceTracker) Proxy.newProxyInstance(SoundStage.class.getClassLoader(), new Class<?>[]{DeviceTracker.class},
            (self, method, args) -> method.getName().equals("currentDevices") ? DeviceList.EMPTY : null);
        Object2FloatOpenHashMap<SoundSource> gains = new Object2FloatOpenHashMap<>();
        gains.defaultReturnValue(1.0F);
        Map<String, Object> parts = new HashMap<>();
        parts.put("soundManager", desk);
        parts.put("options", options);
        parts.put("loaded", true);
        parts.put("library", library);
        parts.put("listener", library.getListener());
        parts.put("soundBuffers", new Buffers());
        parts.put("executor", executor);
        parts.put("channelAccess", new ChannelAccess(library, executor));
        parts.put("lastSeenDevices", DeviceList.EMPTY);
        parts.put("deviceTracker", tracker);
        parts.put("instanceToChannel", new LinkedHashMap<>());
        parts.put("instanceBySource", LinkedHashMultimap.create());
        parts.put("gainBySource", gains);
        parts.put("queuedSounds", new LinkedHashMap<>());
        parts.put("soundDeleteTime", new HashMap<>());
        for (String list : new String[]{"tickingSounds", "listeners", "queuedTickableSounds", "preloadQueue"}) parts.put(list, new ArrayList<>());
        for (Map.Entry<String, Object> part : parts.entrySet()) PlayerOracle.set(engine, part.getKey(), part.getValue());
        desk.engine = engine;
        PlayerOracle.set(desk, "soundEngine", engine);
        return desk;
    }

    static void close(Desk desk) throws Exception { ((SoundEngineExecutor) PlayerOracle.get(desk.engine, "executor")).shutDown(); }

    static long mix(long hash, long value) { return hash * 31 + value; }

    static long mix(long hash, float value) { return mix(hash, Float.floatToRawIntBits(value) & 0xFFFFFFFFL); }

    static long channels(long hash) {
        List<Channel> live = new ArrayList<>(Channel.LIVE);
        live.sort(Comparator.comparingLong(c -> c.id));
        for (Channel c : live) {
            String name = NAMES.get(c.sound);
            boolean repeats = c.repeats || name.endsWith("+");
            if (name.endsWith("+")) name = name.substring(0, name.length() - 1);
            hash = mix(mix(hash, c.id), name.substring(7, name.length() - 4).hashCode() & 0xFFFFFFFFL);
            hash = mix(hash, (c.streams ? 16 : 0) + (repeats ? 8 : 0) + (c.relative ? 4 : 0) + c.state);
            hash = mix(mix(mix(hash, c.volume), c.pitch), c.reach);
            for (float v : c.at) hash = mix(hash, v);
        }
        return hash;
    }
}
