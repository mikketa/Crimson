// The game's side of the mixer in parity/sound.blood: the real Channel, Listener, SoundBuffer and JOrbisAudioStream play through the OpenAL Soft of the game,
// on its loopback device, which gives the samples back and never opens anything that can be heard. Written as raw floats, then what has stopped.
import com.mojang.blaze3d.audio.*;
import java.io.*;
import java.lang.reflect.Method;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import com.google.gson.*;
import net.minecraft.client.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.openal.*;
import org.lwjgl.system.MemoryUtil;

public class MixOracle {
    static final int FRAMES = 800;
    static long device;
    static Path assets;
    static JsonObject objects;
    static final Map<String, SoundBuffer> BUFFERS = new HashMap<>();

    static class Live {
        Channel channel;
        boolean paused, ended;
        float reach;
    }

    static JOrbisAudioStream open(String name) throws Exception { return new JOrbisAudioStream(raw(name)); }

    static void device() {
        device = SOFTLoopback.alcLoopbackOpenDeviceSOFT((ByteBuffer) null);
        ALCCapabilities all = ALC.createCapabilities(device);
        int[] wanted = {SOFTLoopback.ALC_FORMAT_CHANNELS_SOFT, SOFTLoopback.ALC_STEREO_SOFT, SOFTLoopback.ALC_FORMAT_TYPE_SOFT, SOFTLoopback.ALC_FLOAT_SOFT,
            ALC10.ALC_FREQUENCY, 48000, SOFTHRTF.ALC_HRTF_SOFT, 0, SOFTOutputLimiter.ALC_OUTPUT_LIMITER_SOFT, 1, 0};
        ALC10.alcMakeContextCurrent(ALC10.alcCreateContext(device, wanted));
        AL.createCapabilities(all);
        AL10.alEnable(EXTSourceDistanceModel.AL_SOURCE_DISTANCE_MODEL);
    }

    static Live start(String name, boolean stream, boolean repeats, float volume, float pitch, Vec3 at, float reach, boolean relative) throws Exception {
        Method create = Channel.class.getDeclaredMethod("create");
        create.setAccessible(true);
        Live live = new Live();
        Channel c = live.channel = (Channel) create.invoke(null);
        c.setPitch(pitch);
        c.setVolume(volume);
        if (reach > 0.0F) c.linearAttenuation(reach);
        else c.disableAttenuation();
        c.setLooping(repeats && !stream);
        c.setSelfPosition(at);
        c.setRelative(relative);
        if (stream) {
            c.attachBufferStream(repeats ? new LoopingAudioStream(JOrbisAudioStream::new, raw(name)) : open(name));
        } else {
            if (!BUFFERS.containsKey(name)) {
                try (JOrbisAudioStream s = open(name)) { BUFFERS.put(name, new SoundBuffer(s.readAll(), s.getFormat())); }
            }
            c.attachStaticBuffer(BUFFERS.get(name));
        }
        c.play();
        return live;
    }

    static InputStream raw(String name) throws Exception {
        String hash = objects.getAsJsonObject("minecraft/sounds/" + name + ".ogg").get("hash").getAsString();
        return new ByteArrayInputStream(Files.readAllBytes(assets.resolve("objects").resolve(hash.substring(0, 2)).resolve(hash)));
    }

    static Vec3 somewhere(RandomSource r) {
        double x = r.nextDouble() * 40.0 - 20.0, y = r.nextDouble() * 16.0 - 8.0;
        return new Vec3(x, y, r.nextDouble() * 40.0 - 20.0);
    }

    static void dump(OutputStream out, String folder, String index, int turns) throws Exception {
        assets = Path.of(folder);
        objects = JsonParser.parseString(Files.readString(assets.resolve("indexes").resolve(index + ".json"))).getAsJsonObject().getAsJsonObject("objects");
        List<String> names = new ArrayList<>();
        for (String key : objects.keySet()) if (key.startsWith("minecraft/sounds/")) names.add(key.substring(17, key.length() - 4));
        Collections.sort(names);
        List<String> songs = names.stream().filter(n -> n.startsWith("music/")).toList(), noises = names.stream().filter(n -> !n.startsWith("music/") && !n.startsWith("records/")).toList();
        device();
        Listener listener = new Listener();
        RandomSource r = RandomSource.create(12);
        List<Live> lives = new ArrayList<>();
        FloatBuffer samples = MemoryUtil.memAllocFloat(FRAMES * 2);
        for (int turn = 0; turn < turns; turn++) {
            if (turn % 40 == 0) {
                Vec3 at = somewhere(r);
                float pitch = r.nextFloat() * 180.0F - 90.0F, yaw = r.nextFloat() * 360.0F;
                listener.setTransform(new ListenerTransform(at, Vec3.directionFromRotation(pitch, yaw), Vec3.directionFromRotation(pitch - 90.0F, yaw)));
            }
            int busy = 0;
            for (Live live : lives) if (!live.ended) busy++;
            if (r.nextInt(3) == 0 && busy < 10) {
                boolean stream = r.nextInt(6) == 0;
                List<String> list = stream ? songs : noises;
                String name = list.get(r.nextInt(list.size()));
                boolean repeats = r.nextInt(4) == 0;
                float volume = r.nextFloat() * 0.1F, pitch = r.nextInt(3) == 0 ? 1.0F : 0.5F + r.nextFloat() * 1.5F;
                Vec3 at = somewhere(r);
                float reach = r.nextInt(4) == 0 ? 0.0F : 8.0F + r.nextFloat() * 24.0F;
                boolean relative = r.nextInt(4) == 0;
                if (relative && r.nextBoolean()) at = Vec3.ZERO;
                lives.add(start(name, stream, repeats, volume, pitch, at, reach, relative));
            }
            for (Live live : lives) {
                if (live.ended) continue;
                int act = r.nextInt(60);
                if (act == 0) live.channel.setVolume(r.nextFloat() * 0.1F);
                if (act == 1) live.channel.setSelfPosition(somewhere(r));
                if (act == 2) live.channel.setPitch(0.5F + r.nextFloat() * 1.5F);
                if (act == 3 && !live.paused) {
                    live.channel.pause();
                    live.paused = true;
                } else if (act > 40 && live.paused) {
                    live.channel.unpause();
                    live.paused = false;
                }
                if (act == 4) {
                    live.channel.stop();
                    live.ended = true;
                }
                if (live.ended) live.channel.destroy();
                else live.channel.updateStream();
            }
            samples.clear();
            SOFTLoopback.alcRenderSamplesSOFT(device, samples, FRAMES);
            ByteBuffer bytes = ByteBuffer.allocate(FRAMES * 8 + 4).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < FRAMES * 2; i++) bytes.putFloat(samples.get(i));
            int stopped = 0;
            for (int i = 0; i < lives.size(); i++) {
                if (!lives.get(i).ended && lives.get(i).channel.stopped()) {
                    lives.get(i).ended = true;
                    lives.get(i).channel.destroy();
                    stopped = stopped * 31 + i + 1;
                }
            }
            bytes.putInt(stopped);
            out.write(bytes.array());
        }
    }
}
