// The game's side of parity/sound.blood. Arguments: the output file, then a part and its own arguments, in the same order as `crimson parity-sound`.
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import com.mojang.blaze3d.audio.Channel;
import net.minecraft.SharedConstants;
import net.minecraft.client.*;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

public class SoundOracle {
    static long mix(long hash, long value) { return hash * 31 + value; }

    static void decode(PrintStream out, String objects, String list) throws Exception {
        for (String hash : Files.readAllLines(Path.of(list))) {
            if (hash.isEmpty()) continue;
            try (JOrbisAudioStream stream = new JOrbisAudioStream(new BufferedInputStream(Files.newInputStream(Path.of(objects, hash.substring(0, 2), hash))))) {
                ByteBuffer all = stream.readAll();
                long sum = 0;
                int count = all.remaining() / 2;
                for (int i = 0; i < count; i++) sum = mix(sum, all.getShort() & 0xFFFFL);
                out.println("decode " + hash + " " + stream.getFormat().getChannels() + " " + (int) stream.getFormat().getSampleRate() + " " + count + " " + Long.toUnsignedString(sum));
            }
        }
    }

    static void library(PrintStream out, String assets, String index) throws Exception {
        Map<Identifier, WeighedSoundEvents> registry = SoundStage.registry(assets, index);
        for (Identifier id : new TreeSet<>(registry.keySet())) {
            WeighedSoundEvents event = registry.get(id);
            StringBuilder line = new StringBuilder("event " + id.getPath() + " " + event.getWeight());
            for (long seed = 0; seed < 12; seed++) {
                RandomSource random = RandomSource.create(seed * 7919);
                Sound sound = event.getSound(random);
                if (sound == SoundManager.EMPTY_SOUND) line.append(" -");
                else line.append(" ").append(sound.getLocation().getPath()).append(",").append(Float.floatToRawIntBits(sound.getVolume().sample(random)))
                    .append(",").append(Float.floatToRawIntBits(sound.getPitch().sample(random))).append(",").append(sound.shouldStream()).append(",")
                    .append(sound.getAttenuationDistance());
                line.append(" ").append(random.nextInt());
            }
            out.println(line);
        }
    }

    static class Follower extends ItemEntity {
        Follower() { super(null, null); }

        @Override public boolean isSilent() { return false; }
    }

    static SoundInstance made(RandomSource r, List<Identifier> names, Camera camera, Entity[] bodies) throws Exception {
        SoundEvent event = SoundEvent.createVariableRangeEvent(names.get(r.nextInt(names.size())));
        int kind = r.nextInt(6);
        SoundSource source = SoundSource.values()[r.nextInt(11)];
        float volume = r.nextInt(10) == 0 ? 0.0F : r.nextFloat() * 3.0F, pitch = r.nextFloat() * 3.0F;
        double x = r.nextDouble() * 200.0 - 100.0, y = r.nextDouble() * 200.0 - 100.0, z = r.nextDouble() * 200.0 - 100.0;
        long seed = r.nextLong();
        boolean looping = r.nextInt(4) == 0;
        int delay = r.nextInt(3) * 7;
        RandomSource own = RandomSource.create(seed);
        SoundInstance made = switch (kind) {
            case 0 -> new SimpleSoundInstance(event, source, volume, pitch, own, x, y, z);
            case 1 -> new SimpleSoundInstance(event.location(), source, volume, pitch, own, looping, delay, SoundInstance.Attenuation.LINEAR, x, y, z, false);
            case 2 -> SimpleSoundInstance.forMusic(event);
            case 3 -> SimpleSoundInstance.forLocalAmbience(event, pitch, volume);
            case 4 -> new EntityBoundSoundInstance(event, source, volume, pitch, bodies[delay / 7], seed);
            default -> new DirectionalSoundInstance(event, source, own, camera, volume * 30.0F, pitch * 100.0F);
        };
        return PlayerOracle.set(made, "random", own);
    }

    static void engine(PrintStream out, String assets, String index) throws Exception {
        Map<Identifier, WeighedSoundEvents> registry = SoundStage.registry(assets, index);
        List<Identifier> names = new ArrayList<>(new TreeSet<>(registry.keySet()));
        names.add(Identifier.withDefaultNamespace("no.such.event"));
        for (int run = 0; run < 8; run++) {
            Options options = SoundStage.options();
            SoundStage.Desk desk = SoundStage.desk(registry, options, run);
            SoundEngine engine = desk.engine;
            RandomSource r = RandomSource.create(run * 31 + 5);
            Camera camera = ShapesOracle.blank(Camera.class);
            PlayerOracle.set(camera, "position", Vec3.ZERO);
            Entity[] bodies = new Entity[3];
            for (int i = 0; i < 3; i++) PlayerOracle.set(bodies[i] = ShapesOracle.blank(Follower.class), "position", Vec3.ZERO);
            List<SoundInstance> known = new ArrayList<>();
            List<SoundInstance> tickable = new ArrayList<>();
            long hash = 0;
            for (int step = 0; step < 6000; step++) {
                int op = r.nextInt(run == 0 ? 6 : 24);
                if (op < 7 || op == 23) {
                    SoundInstance made = made(r, names, camera, bodies);
                    SoundEngine.PlayResult result = engine.play(made);
                    known.add(made);
                    hash = mix(hash, result.ordinal());
                } else if (op < 9) {
                    SoundInstance made = made(r, names, camera, bodies);
                    engine.playDelayed(made, r.nextInt(30));
                    known.add(made);
                } else if (op == 9) {
                    SoundInstance made = made(r, names, camera, bodies);
                    if (made instanceof TickableSoundInstance ticking) {
                        engine.queueTickingSound(ticking);
                        known.add(made);
                    }
                } else if (op == 10 && !known.isEmpty()) {
                    engine.stop(known.get(known.size() - 1 - r.nextInt(Math.min(known.size(), 20))));
                } else if (op == 11) {
                    SoundSource source = SoundSource.values()[r.nextInt(11)];
                    float volume = r.nextInt(4) == 0 ? 0.0F : r.nextFloat();
                    PlayerOracle.set(options.getSoundSourceOptionInstance(source), "value", (double) volume);
                    engine.refreshCategoryVolume(source);
                } else if (op == 12) {
                    engine.updateCategoryVolume(SoundSource.values()[r.nextInt(11)], r.nextFloat() * 1.4F - 0.2F);
                } else if (op == 13) {
                    if (r.nextBoolean()) engine.pauseAllExcept(SoundSource.MUSIC, SoundSource.UI);
                    else engine.resume();
                } else if (op == 14) {
                    Identifier name = known.isEmpty() ? names.get(0) : known.get(known.size() - 1).getIdentifier();
                    SoundSource source = SoundSource.values()[r.nextInt(11)];
                    int kind = r.nextInt(3);
                    engine.stop(kind == 2 ? null : name, kind == 0 ? null : source);
                } else if (op == 15 && r.nextInt(60) == 0) {
                    engine.stopAll();
                } else if (op == 16) {
                    int i = r.nextInt(3);
                    Vec3 to = new Vec3(r.nextDouble() * 1000.0, r.nextDouble() * 1000.0, r.nextDouble() * 1000.0);
                    if (r.nextInt(12) == 0) {
                        PlayerOracle.set(bodies[i], "removalReason", Entity.RemovalReason.DISCARDED);
                        PlayerOracle.set(bodies[i] = ShapesOracle.blank(Follower.class), "position", to);
                    } else {
                        PlayerOracle.set(bodies[i], "position", to);
                    }
                    PlayerOracle.set(camera, "position", to.scale(0.5));
                }
                SoundStage.settle(engine);
                int ending = r.nextInt(run == 0 ? 400 : 6);
                List<Channel> live = new ArrayList<>(Channel.LIVE);
                live.sort(Comparator.comparingLong(c -> c.id));
                if (ending < live.size() && live.get(ending).state == Channel.PLAYING) live.get(ending).state = Channel.STOPPED;
                hash = SoundStage.channels(hash);
                if (r.nextInt(run == 0 ? 20 : 2) == 0) {
                    engine.tick(r.nextInt(12) == 0);
                    SoundStage.settle(engine);
                    hash = SoundStage.channels(hash);
                }
                for (int i = Math.max(0, known.size() - 12); i < known.size(); i++) hash = mix(hash, engine.isActive(known.get(i)) ? 1 : 0);
                if (step % 50 == 49) out.println("engine " + run + " " + Channel.LIVE.size() + " " + Long.toUnsignedString(hash));
            }
            SoundStage.close(desk);
        }
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        PrintStream out = new PrintStream(new BufferedOutputStream(new FileOutputStream(args[0])), false, "UTF-8");
        if (args[1].equals("decode")) decode(out, args[2], args[3]);
        if (args[1].equals("library")) library(out, args[2], args[3]);
        if (args[1].equals("engine")) engine(out, args[2], args[3]);
        if (args[1].equals("mixer")) MixOracle.dump(out, args[2], args[3], 1200);
        if (args[1].equals("hall")) HallOracle.dump(out, args[2], args[3]);
        if (args[1].equals("places")) PlacesOracle.dump(out, args[2], args[3], Path.of(args[4]));
        if (List.of("blocks", "steps", "nature").contains(args[1])) HeardOracle.dump(out, args[1], Path.of(args[2]));
        out.close();
    }
}
