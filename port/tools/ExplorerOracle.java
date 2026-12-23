// The game's side of parity/explorer.blood. The game's own decoration runs on chunks in the order of their ranks.
// Each time, chunks further than one away have their structure starts and no block, as when the game has generated nothing more.
import java.lang.reflect.Field;
import java.util.*;
import net.minecraft.server.level.*;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;

class ExplorerOracle {
    static final int[] RANKS = {0, 1, 8, 5, 3, 4, 6, 2, 7};
    static final int AWAY = 4;

    record Spot(int x, int z) {
        int rank() { return RANKS[Math.floorMod(x, 3) + Math.floorMod(z, 3) * 3]; }
    }

    static final Map<Spot, ChunkAccess> FAR = new HashMap<>();

    static ChunkAccess far(ServerLevel level, Spot s) {
        ProtoChunk empty = new ProtoChunk(new ChunkPos(s.x, s.z), UpgradeData.EMPTY, level, level.palettedContainerFactory(), null);
        empty.setAllStarts(level.getChunk(s.x, s.z, ChunkStatus.STRUCTURE_STARTS).getAllStarts());
        return empty;
    }

    static void decorate(ServerLevel level, int x, int z) throws Exception {
        WorldGenRegion region = MoreFeaturesOracle.region(level, x, z);
        StaticCache2D<ChunkAccess> chunks = StaticCache2D.create(x, z, 8, (cx, cz) -> {
            if (Math.max(Math.abs(cx - x), Math.abs(cz - z)) < 2) return level.getChunk(cx, cz, ChunkStatus.TERRAIN);
            return FAR.computeIfAbsent(new Spot(cx, cz), s -> far(level, s));
        });
        Field cache = WorldGenRegion.class.getDeclaredField("cache");
        cache.setAccessible(true);
        cache.set(region, chunks);
        level.getChunkSource().getGenerator().applyBiomeDecoration(region, chunks.get(x, z), level.structureManager().forWorldGenRegion(region));
    }

    static void walk(ServerLevel level, int x, int z) throws Exception {
        FAR.clear();
        Set<Spot> needed = new LinkedHashSet<>();
        Deque<Spot> left = new ArrayDeque<>();
        for (int start : new int[]{x, x + AWAY}) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) left.add(new Spot(start + dx, z + dz));
        while (!left.isEmpty()) {
            Spot s = left.pop();
            if (!needed.add(s)) continue;
            for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
                Spot o = new Spot(s.x + dx, s.z + dz);
                if (o.rank() < s.rank()) left.add(o);
            }
        }
        List<Spot> order = new ArrayList<>(needed);
        order.sort(Comparator.comparingInt(Spot::rank));
        for (Spot s : order) decorate(level, s.x, s.z);
        for (int time = 0; time < 2; time++) for (int start : new int[]{x, x + AWAY}) MoreFeaturesOracle.area(level, start, z);
    }
}
