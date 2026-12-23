// Points as near to two biomes of the climate table. Climate.RTree then keeps the biome that the same thread found last, and any thread may make a
// chunk after any other, so the first point of a chunk can have several right answers: the game itself changes from run to run.
// Crimson gives the answer of a thread that has searched nothing yet. fresh() makes a real server do the same: it forgets the last search of every
// thread before it asks for the biomes of a chunk, one chunk at a time.
// Arguments of main: a world folder, then x and z of a chunk of the Nether. It prints every answer that the game's own classes give for it, by
// searching each entry of the table before the chunk, and fails if there is only one.
import com.mojang.datafixers.util.Pair;
import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

class BiomeTies {
    record Found(int age, Object leaf) {}

    static class Last extends ThreadLocal<Object> {
        final AtomicInteger age = new AtomicInteger();
        final ThreadLocal<Found> found = new ThreadLocal<>();

        @Override public Object get() {
            Found last = found.get();
            return last == null || last.age() != age.get() ? null : last.leaf();
        }

        @Override public void set(Object leaf) { found.set(new Found(age.get(), leaf)); }
    }

    static Climate.ParameterList<?> table(MultiNoiseBiomeSource source) throws Exception {
        Method parameters = MultiNoiseBiomeSource.class.getDeclaredMethod("parameters");
        parameters.setAccessible(true);
        return (Climate.ParameterList<?>) parameters.invoke(source);
    }

    static void forget(ServerLevel level) {
        if (!(level.getChunkSource().getGenerator().getBiomeSource() instanceof MultiNoiseBiomeSource source)) return;
        try {
            Climate.ParameterList<?> table = table(source);
            if (!(BiomesOracle.lastResult(table) instanceof Last)) {
                Field index = Climate.ParameterList.class.getDeclaredField("index");
                index.setAccessible(true);
                Field last = index.get(table).getClass().getDeclaredField("lastResult");
                last.setAccessible(true);
                last.set(index.get(table), new Last());
            }
            ((Last) (Object) BiomesOracle.lastResult(table)).age.incrementAndGet();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void fresh(ServerLevel level, int radius) {
        for (int z = WholeOracle.at.z() - radius; z <= WholeOracle.at.z() + radius; z++) for (int x = WholeOracle.at.x() - radius; x <= WholeOracle.at.x() + radius; x++) {
            level.getChunkSource().getChunk(x, z, ChunkStatus.STRUCTURE_REFERENCES, true);
            forget(level);
            level.getChunkSource().getChunk(x, z, ChunkStatus.BIOMES, true);
        }
    }

    static long middle(Climate.Parameter p) { return (p.min() + p.max()) / 2; }

    static Set<String> answers(ServerLevel level, ChunkPos pos) {
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) level.getChunkSource().getGenerator().getBiomeSource();
        ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, level, level.palettedContainerFactory(), null);
        Climate.Sampler sampler = level.getChunkSource().randomState().createClimateSampler(SamplerContext.EMPTY_UNCACHED);
        BiomeResolver resolver = source.createResolverForChunk(sampler, QuartPos.fromBlock(pos.getMinBlockX()), QuartPos.fromBlock(chunk.getMinY()),
            QuartPos.fromBlock(pos.getMinBlockZ()), 4, QuartPos.fromBlock(chunk.getHeight()), 4);
        Set<String> out = new LinkedHashSet<>();
        try {
            for (Object value : table(source).values()) {
                Climate.ParameterPoint p = (Climate.ParameterPoint) ((Pair<?, ?>) value).getFirst();
                source.getNoiseBiome(new Climate.TargetPoint(middle(p.temperature()), middle(p.humidity()), middle(p.continentalness()),
                    middle(p.erosion()), middle(p.depth()), middle(p.weirdness())));
                chunk.fillBiomesFromNoise(resolver);
                StringBuilder answer = new StringBuilder();
                for (LevelChunkSection section : chunk.getSections()) {
                    answer.append(level.palettedContainerFactory().biomeContainerCodec().encodeStart(NbtOps.INSTANCE, section.getBiomes()).getOrThrow()).append(' ');
                }
                out.add(answer.toString());
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    public static void main(String[] args) {
        try {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            ChunkPos pos = new ChunkPos(Integer.parseInt(args[1]), Integer.parseInt(args[2]));
            WholeOracle.open(WorldOracle.emptyCopy(Path.of(args[0]).toAbsolutePath()), server -> {
                Set<String> answers = answers(server.getLevel(net.minecraft.world.level.Level.NETHER), pos);
                WorldOracle.check(answers.size() > 1, "the game has one answer only for " + pos);
                System.out.println("ties: the game gives " + answers.size() + " answers for the biomes of the Nether chunk " + pos + ", after what it searched before");
                for (String answer : answers) System.out.println("ties: " + answer);
            });
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}
