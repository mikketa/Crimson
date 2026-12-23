// Prints what random ticks, fire, saplings and weather do in a real server world, in the same order as parity/alive.blood.
// It plays in the arena of PlayOracle. Whole chunks go through ServerLevel.tickChunk, one after the other, without the spawn of creatures.
// The ground far below the arena has no random ticks, as the other side doesn't have it.
import java.util.*;
import java.lang.reflect.Field;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.world.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.levelgen.*;

public class AliveOracle extends PlayOracle {
    static final String[] GROUND = {
        "grass_block", "dirt", "farmland", "sand", "soul_sand", "end_stone", "netherrack", "dripstone_block", "sulfur", "mud",
        "stone", "jungle_log", "mycelium", "podzol", "budding_amethyst", "crimson_nylium", "oak_leaves", "moss_block",
    };
    static final String[] AROUND = {
        "air", "air", "air", "short_grass", "water", "torch", "glowstone", "stone", "dirt", "oak_leaves", "netherrack", "snow",
        "copper_block", "weathered_copper", "oxidized_cut_copper", "poppy", "vine", "glass",
    };
    static final String[] LANDS = {
        "plains", "snowy_plains", "jungle", "desert", "frozen_peaks", "swamp", "forest", "mushroom_fields", "flower_forest",
        "pale_garden",
    };
    static final String[] BASINS = {"cauldron", "water_cauldron", "powder_snow_cauldron"};
    static final String[] FUEL = {
        "oak_planks", "oak_log", "white_wool", "oak_leaves", "netherrack", "short_grass", "hay_block", "bookshelf", "coal_block",
        "vine", "soul_sand", "stone", "oak_stairs", "air", "air", "air", "magma_block", "chest", "obsidian", "oak_door",
    };
    static final String[] SAPLINGS = {
        "oak_sapling", "spruce_sapling", "birch_sapling", "jungle_sapling", "acacia_sapling", "cherry_sapling",
        "dark_oak_sapling", "pale_oak_sapling", "poplar_sapling", "mangrove_propagule",
    };

    static long clock;
    static int speed;

    static BlockState oneOf(String[] names) { return block(names[random.nextInt(names.length)]).defaultBlockState(); }

    static void quietly(BlockPos p, BlockState state) { level.setBlock(p, state, QUIET); }

    static void hour(long ticks) {
        clock = ticks;
        level.getServer().clockManager().setTotalTicks(level.registryAccess().getOrThrow(WorldClocks.OVERWORLD), clock);
        level.environmentAttributes().invalidateTickCache();
        level.updateSkyBrightness();
    }

    static void climate() throws Exception {
        level.setRainLevel(random.nextInt(3) * 0.5F);
        level.setThunderLevel(random.nextInt(2));
        hour(random.nextInt(24000));
        level.getServer().getWorldData().setDifficulty(Difficulty.byId(random.nextInt(4)));
        field(Level.class, "randValue").setInt(level, random.nextInt(1000000));
        land(LANDS[random.nextInt(LANDS.length)]);
    }

    static void land(String name) {
        Holder<Biome> land = level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(ResourceKey.create(Registries.BIOME, Identifier.withDefaultNamespace(name)));
        for (int x = -3; x <= 2; x++) for (int z = -3; z <= 2; z++) {
            ChunkAccess chunk = level.getChunk(x, z, net.minecraft.world.level.chunk.status.ChunkStatus.FEATURES);
            for (LevelChunkSection section : chunk.getSections()) section.fillBiomesFromNoise((qx, qy, qz) -> land, 0, 0, 0);
        }
    }

    static void floor(BlockPos center, int radius, BlockState state) {
        for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) quietly(center.offset(x, -1, z), state);
    }

    static BlockPos near(BlockPos center) { return center.offset(random.nextInt(3) - 1, random.nextInt(3) - 1, random.nextInt(3) - 1); }

    static void grow(BlockPos p) {
        seed();
        BlockState state = level.getBlockState(p);
        if (state.isRandomlyTicking()) state.randomTick(level, p, level.getRandom());
        if (state.getFluidState().isRandomlyTicking()) state.getFluidState().randomTick(level, p, level.getRandom());
    }

    static void pass() throws Exception {
        seed();
        hour(clock + 1);
        beat();
        for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++) level.tickChunk(level.getChunk(x, z), speed);
        deals();
        movers();
        light.runLightUpdates();
    }

    static void sprout() throws Exception {
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block.getStateDefinition().getPossibleStates().stream().noneMatch(s -> s.isRandomlyTicking() || s.getFluidState().isRandomlyTicking())) continue;
            Oracle.line("alive_block", name(block).hashCode());
            for (int n = 0; n < 24; n++) {
                BlockPos center = somewhere();
                clear(center, 8);
                climate();
                if (n % 3 == 0) scene(center, block, 1);
                else {
                    floor(center, 2, oneOf(GROUND));
                    for (int i = 0; i < 6; i++) {
                        BlockPos at = near(center);
                        quietly(at, random.nextBoolean() ? oneOf(AROUND) : anyState(block));
                    }
                }
                quietly(center, anyState(block));
                light.runLightUpdates();
                for (int i = 0; i < 48; i++) {
                    grow(random.nextBoolean() ? center : near(center));
                    if (i % 8 == 7) look(center, 4);
                }
                for (int i = 0; i < 8; i++) pass();
                look(center, 6);
            }
        }
    }

    static void blaze() throws Exception {
        for (int n = 0; n < 240; n++) {
            BlockPos center = somewhere();
            clear(center, 9);
            climate();
            for (int y = -2; y <= 2; y++) for (int z = -2; z <= 2; z++) for (int x = -2; x <= 2; x++) quietly(center.offset(x, y, z), oneOf(FUEL));
            if (random.nextInt(3) == 0) quietly(center.above(2), Blocks.LAVA.defaultBlockState());
            for (int i = 0; i < 3; i++) {
                BlockPos at = near(center);
                seed();
                level.setBlock(at, BaseFireBlock.getState(level, at), 3);
            }
            look(center, 4);
            for (int i = 0; i < 160; i++) {
                pass();
                if (i % 20 == 0) grow(center.above(2));
                if (i % 10 == 9) look(center, 8);
            }
            shine(center, 6);
        }
    }

    static void gates() {
        for (int n = 0; n < 300; n++) {
            BlockPos center = somewhere();
            clear(center, 7);
            int wide = random.nextInt(4) + 1;
            int tall = random.nextInt(4) + 2;
            Direction along = random.nextBoolean() ? Direction.EAST : Direction.SOUTH;
            for (int i = -1; i <= wide; i++) for (int y = -1; y <= tall; y++) {
                boolean rim = i == -1 || y == -1 || i == wide || y == tall;
                boolean corner = (i == -1 || i == wide) && (y == -1 || y == tall);
                if (!rim || corner && random.nextBoolean() || random.nextInt(60) == 0) continue;
                quietly(center.above(y).relative(along, i), Blocks.OBSIDIAN.defaultBlockState());
            }
            BlockPos at = center.relative(along, random.nextInt(wide));
            seed();
            level.setBlock(at, BaseFireBlock.getState(level, at), 3);
            look(center, 6);
            int side = random.nextInt(wide + 2) - 1;
            int up = random.nextInt(tall + 2) - 1;
            seed();
            level.setBlock(center.above(up).relative(along, side), Blocks.AIR.defaultBlockState(), 3);
            look(center, 6);
        }
    }

    static void wipe(BlockPos center) {
        clear(center, 7);
        for (int y = -4; y <= 36; y++) for (int z = -14; z <= 14; z++) for (int x = -14; x <= 14; x++) {
            BlockPos p = center.offset(x, y, z);
            if (!level.getBlockState(p).isAir()) quietly(p, Blocks.AIR.defaultBlockState());
        }
    }

    static void survey(BlockPos center) {
        long hash = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = -4; y <= 36; y++) for (int z = -14; z <= 14; z++) for (int x = -14; x <= 14; x++) {
            hash = mix(hash, Block.getId(level.getBlockState(p.setWithOffset(center, x, y, z))));
        }
        Oracle.line("alive_tree", hash);
        look(center, 3);
    }

    static void woods() throws Exception {
        for (int n = 0; n < 200; n++) {
            BlockPos center = somewhere();
            wipe(center);
            climate();
            hour(6000);
            int soil = random.nextInt(4);
            floor(center, 7, (soil == 0 ? Blocks.PODZOL : soil == 1 ? Blocks.DIRT : Blocks.GRASS_BLOCK).defaultBlockState());
            Block sapling = block(SAPLINGS[n % SAPLINGS.length]);
            boolean square = random.nextBoolean() || sapling == Blocks.DARK_OAK_SAPLING || sapling == Blocks.PALE_OAK_SAPLING;
            for (int i = 0; i < (square ? 4 : 1); i++) quietly(center.offset(i & 1, 0, i >> 1), sapling.defaultBlockState());
            for (int i = random.nextInt(5); i > 0; i--) {
                BlockPos at = center.offset(random.nextInt(5) - 2, random.nextInt(5), random.nextInt(5) - 2);
                BlockState state = oneOf(AROUND);
                if (level.getBlockState(at).isAir()) quietly(at, state);
            }
            light.runLightUpdates();
            for (int i = 0; i < 60 && level.getBlockState(center).is(sapling); i++) grow(center);
            survey(center);
            for (int i = 0; i < 6; i++) pass();
            survey(center);
            shine(center, 8);
        }
    }

    static void still() throws Exception {
        for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++) {
            for (int y = level.getMinSectionY(); y < 11; y++) {
                LevelChunkSection section = level.getChunk(x, z).getSection(level.getSectionIndexFromSectionY(y));
                for (String count : List.of("tickingBlockCount", "tickingFluidCount")) field(LevelChunkSection.class, count).setShort(section, (short) 0);
            }
        }
    }

    static void seasons() throws Exception {
        still();
        for (int n = 0; n < 60; n++) {
            BlockPos center = new BlockPos(0, 200, 0);
            wipe(center);
            climate();
            for (int z = -10; z <= 10; z++) for (int x = -10; x <= 10; x++) {
                quietly(center.offset(x, -1, z), oneOf(GROUND));
                BlockState above = oneOf(AROUND);
                if (random.nextBoolean()) quietly(center.offset(x, 0, z), above);
            }
            for (int i = 0; i < 6; i++) {
                BlockPos at = center.offset(random.nextInt(17) - 8, 0, random.nextInt(17) - 8);
                quietly(at, (random.nextBoolean() ? Blocks.LAVA : Blocks.WATER).defaultBlockState());
            }
            light.runLightUpdates();
            speed = 30;
            for (int i = 0; i < 12; i++) {
                pass();
                Oracle.line("alive_dark", level.getSkyDarken());
                survey(center);
            }
            speed = 0;
            shine(center, 9);
        }
    }

    static void basins() throws Exception {
        still();
        for (int n = 0; n < 12; n++) {
            BlockPos center = new BlockPos(0, 200, 0);
            wipe(center);
            climate();
            for (int z = -10; z <= 10; z++) for (int x = -10; x <= 10; x++) {
                quietly(center.offset(x, 0, z), anyState(oneOf(BASINS).getBlock()));
            }
            light.runLightUpdates();
            speed = 30;
            for (int i = 0; i < 30; i++) pass();
            speed = 0;
            survey(center);
        }
    }

    static void live(WorldOracle.Server server) {
        try {
            open(server);
            random = new XoroshiroRandomSource(263);
            level.getServer().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
            sprout();
            blaze();
            gates();
            woods();
            seasons();
            basins();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception { dump(AliveOracle::live); }
}
