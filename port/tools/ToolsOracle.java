// Prints what tools, bone meal, buckets and fire do to blocks in a real server world, in the same order as parity/tools.blood.
// It plays in the arena of PlayOracle, with the weather and biomes of AliveOracle. Dropped items are read, then thrown away.
import java.util.List;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.phys.*;

public class ToolsOracle extends AliveOracle {
    static final String[] FEED = {
        "wheat|farmland dirt|air water torch short_grass",
        "carrots|farmland|air torch",
        "potatoes|farmland|air torch",
        "beetroots|farmland|air torch",
        "torchflower_crop|farmland|air torch",
        "pitcher_crop|farmland|air air torch stone",
        "pumpkin_stem|farmland dirt|air air grass_block dirt",
        "melon_stem|farmland dirt|air air grass_block dirt",
        "bamboo|dirt sand|air bamboo bamboo stone",
        "bamboo_sapling|dirt sand|air stone",
        "azalea|dirt clay|air air water stone",
        "flowering_azalea|dirt moss_block|air air stone",
        "big_dripleaf|clay dirt|air water stone big_dripleaf_stem",
        "big_dripleaf_stem|clay|air water big_dripleaf big_dripleaf_stem",
        "small_dripleaf|clay moss_block|air water stone small_dripleaf",
        "kelp|sand stone|water water kelp_plant stone",
        "kelp_plant|sand stone|water kelp kelp kelp_plant",
        "twisting_vines|netherrack|air air twisting_vines_plant stone",
        "twisting_vines_plant|netherrack|air twisting_vines twisting_vines_plant",
        "weeping_vines|air stone|air air weeping_vines_plant stone",
        "weeping_vines_plant|air stone|air weeping_vines weeping_vines_plant",
        "cave_vines|air stone|air cave_vines_plant stone",
        "cave_vines_plant|air stone|air cave_vines stone",
        "moss_block|stone dirt|air air stone dirt deepslate",
        "pale_moss_block|stone dirt|air air stone dirt oak_log",
        "crimson_nylium|netherrack crimson_nylium|air air air netherrack",
        "warped_nylium|netherrack warped_nylium|air air air netherrack",
        "grass_block|grass_block grass_block dirt|air air air short_grass grass_block poppy",
        "netherrack|netherrack crimson_nylium warped_nylium|air glass stone crimson_nylium warped_nylium",
        "bush|grass_block dirt|air air stone",
        "red_shrub|grass_block dirt sand|air air stone",
        "firefly_bush|grass_block dirt|air air stone",
        "tall_dry_grass|sand dirt|air air stone",
        "short_dry_grass|sand dirt|air stone",
        "short_grass|grass_block stone|air air stone",
        "fern|grass_block dirt|air air stone",
        "cocoa|jungle_log|air jungle_log jungle_log",
        "sweet_berry_bush|grass_block|air stone",
        "shelf_mushroom|oak_log stone|air oak_log stone",
        "pink_petals|grass_block|air stone",
        "wildflowers|grass_block|air stone",
        "sunflower|grass_block|air sunflower stone",
        "lilac|grass_block|air lilac",
        "rose_bush|grass_block|air rose_bush",
        "peony|grass_block|air peony",
        "glow_lichen|stone dirt|air air water stone glow_lichen oak_slab",
        "pale_hanging_moss|air stone|air pale_oak_leaves pale_hanging_moss stone",
        "pale_moss_carpet|stone|air air stone stone pale_moss_carpet short_grass",
        "mangrove_leaves|air stone|air mangrove_leaves stone water",
        "crimson_fungus|crimson_nylium crimson_nylium warped_nylium|air air stone",
        "warped_fungus|warped_nylium warped_nylium crimson_nylium|air air stone",
        "brown_mushroom|mycelium podzol dirt|air air stone",
        "red_mushroom|mycelium podzol dirt|air air oak_leaves",
        "rooted_dirt|air dirt|air air stone",
        "mangrove_propagule|dirt mud mangrove_leaves|air air water mangrove_leaves",
        "oak_sapling|grass_block dirt|air air poppy oak_sapling",
        "dark_oak_sapling|grass_block|air dark_oak_sapling dark_oak_sapling",
        "seagrass|sand dirt|water water seagrass stone",
        "sea_pickle|brain_coral_block tube_coral_block sand|water water brain_coral_block stone",
        "stone|stone sand|water water water stone brain_coral_block",
        "sand|sand dirt|water water water oak_slab seagrass",
        "moss_block|stone dirt|air air poppy rail nether_sprouts redstone_wire dirt",
        "pale_moss_block|stone dirt|air rail poppy crimson_roots dead_bush repeater stone",
        "warped_nylium|warped_nylium|air air rail torch warped_fungus crimson_fungus",
        "oak_sapling|grass_block|air air air rail redstone_wire repeater oak_sapling",
        "azalea|dirt moss_block|air air air rail poppy redstone_wire",
        "mangrove_propagule|dirt mud|air air air rail redstone_wire repeater",
        "brown_mushroom|mycelium podzol|air air air rail redstone_wire torch",
    };
    static final String[] HANDY = {"iron_axe", "diamond_shovel", "stone_hoe", "shears", "flint_and_steel", "fire_charge", "honeycomb"};
    static final String[] PAILS = {"bucket", "water_bucket", "lava_bucket", "powder_snow_bucket", "bucket", "stone"};
    static final String[] POURED = {
        "water", "lava", "water", "powder_snow", "kelp", "seagrass", "oak_slab", "oak_fence", "short_grass", "torch", "hanging_roots", "campfire", "candle",
        "stone", "sand", "bubble_column", "barrier", "oak_leaves",
    };

    static void dice() { Oracle.line("tools_dice", level.getRandom().nextInt()); }

    static void feed() throws Exception {
        for (String line : FEED) {
            String[] parts = line.split("\\|");
            Block own = block(parts[0]);
            String[] soils = parts[1].split(" "), around = parts[2].split(" ");
            Oracle.line("tools_fed", parts[0].hashCode());
            for (int n = 0; n < 20; n++) {
                BlockPos center = somewhere();
                wipe(center);
                climate();
                if (n % 4 == 0) land("warm_ocean");
                floor(center, 4, oneOf(soils));
                if (around[0].equals("water")) {
                    for (int y = 0; y <= 3; y++) for (int z = -2; z <= 2; z++) for (int x = -2; x <= 2; x++) quietly(center.offset(x, y, z), Blocks.WATER.defaultBlockState());
                }
                for (int i = 0; i < 10; i++) {
                    BlockPos at = center.offset(random.nextInt(5) - 2, random.nextInt(5) - 1, random.nextInt(5) - 2);
                    BlockState state = random.nextInt(4) == 0 ? anyState(own) : oneOf(around);
                    quietly(at, state);
                }
                quietly(center, anyState(own));
                light.runLightUpdates();
                for (int i = 0; i < 4; i++) {
                    BlockPos at = random.nextInt(4) == 0 ? near(center) : center;
                    mendLeaf(at);
                    stand(center);
                    player.setShiftKeyDown(true);
                    hold(Items.BONE_MEAL, 3);
                    use(hit(at, Direction.from3DDataValue(random.nextInt(6))));
                    dice();
                    look(center, 4);
                }
                survey(center);
                for (int i = 0; i < 3; i++) tick();
                survey(center);
            }
        }
    }

    static void mendLeaf(BlockPos p) {
        BlockState leaf = level.getBlockState(p), below = level.getBlockState(p.below());
        if (!leaf.is(Blocks.SMALL_DRIPLEAF) || leaf.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER) return;
        if (!below.is(Blocks.SMALL_DRIPLEAF) || below.getValue(DoublePlantBlock.HALF) != DoubleBlockHalf.LOWER) quietly(p, Blocks.STONE.defaultBlockState());
    }

    static void push() {
        List<Entity> dropped = added();
        Vec3 v = dropped.isEmpty() ? null : dropped.get(0).getDeltaMovement();
        Oracle.line("tools_push", v == null ? 0 : mix(mix(mix(0, Double.doubleToRawLongBits(v.x)), Double.doubleToRawLongBits(v.y)), Double.doubleToRawLongBits(v.z)));
    }

    static void shut(BlockPos p) {
        String name = name(level.getBlockState(p).getBlock());
        if (!name.equals("pumpkin") && !name.endsWith("cauldron") && !name.endsWith("campfire") && !name.endsWith("candle_cake")) close(p);
    }

    static void work() {
        for (Block block : BuiltInRegistries.BLOCK) {
            if (isGap(block)) continue;
            String name = name(block);
            for (String tool : HANDY) {
                BlockPos center = somewhere();
                clear(center, 4);
                scene(center, block, 1);
                quietly(center, anyState(block));
                shut(center);
                stand(center);
                hold(item(tool), 2);
                if (name.endsWith("candle_cake") && !tool.equals("flint_and_steel") && !tool.equals("fire_charge")) creative(false);
                use(hit(center, Direction.from3DDataValue(random.nextInt(6))));
                if (name.equals("rooted_dirt") && tool.equals("stone_hoe") || name.equals("pumpkin") && tool.equals("shears")) push();
                dice();
                look(center, 3);
                for (int i = 0; i < 2; i++) tick();
                look(center, 4);
            }
        }
    }

    static void combs() {
        for (int n = 0; n < 60; n++) {
            Block hive = n % 2 == 0 ? Blocks.BEEHIVE : Blocks.BEE_NEST;
            BlockPos center = somewhere();
            clear(center, 4);
            quietly(center, anyState(hive));
            stand(center);
            hold(Items.SHEARS, 2);
            use(hit(center, Direction.UP));
            dice();
            look(center, 3);
        }
    }

    static void brew() {
        for (String name : List.of("cauldron", "water_cauldron", "lava_cauldron", "powder_snow_cauldron")) {
            Block block = block(name);
            for (int n = 0; n < 120; n++) {
                BlockPos center = somewhere();
                clear(center, 4);
                scene(center, block, 1);
                quietly(center, anyState(block));
                stand(center);
                hold(item(PAILS[n % 6]), 2);
                use(hit(center, Direction.UP));
                look(center, 3);
                for (int i = 0; i < 2; i++) tick();
                look(center, 4);
            }
        }
    }

    static void pour() {
        for (int n = 0; n < 1500; n++) {
            Block block = anyBlock().getBlock();
            BlockPos center = somewhere();
            clear(center, 6);
            scene(center, block, 1);
            for (int i = 0; i < 8; i++) {
                BlockPos at = near(center);
                quietly(at, anyState(oneOf(POURED).getBlock()));
            }
            stand(center);
            for (int i = 0; i < 3; i++) {
                double x = random.nextInt(8) * 0.25 - 0.5, z = random.nextInt(8) * 0.25 - 0.5;
                player.setPos(center.getX() + x, center.getY() + 1.5, center.getZ() + z);
                player.setYRot(random.nextInt(16) * 22.5F - 180.0F);
                player.setYHeadRot(player.getYRot());
                player.setXRot(45.0F + random.nextInt(7) * 7.5F);
                player.setShiftKeyDown(random.nextInt(4) == 0);
                stand.setPos(player.position());
                ItemStack pail = hold(item(PAILS[random.nextInt(3)]), 2);
                if (random.nextBoolean()) player.getInventory().setItem(1, new ItemStack(Items.WATER_BUCKET));
                seed();
                InteractionResult used = player.gameMode.useItem(player, level, pail, InteractionHand.MAIN_HAND);
                Oracle.line("play_used", used.consumesAction() ? 1 : 0);
                hands();
                dice();
                look(center, 4);
                for (int t = 0; t < 3; t++) tick();
                look(center, 5);
            }
        }
    }

    static void handle(WorldOracle.Server server) {
        try {
            open(server);
            random = new XoroshiroRandomSource(263);
            level.getServer().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
            feed();
            work();
            combs();
            brew();
            pour();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception { dump(ToolsOracle::handle); }
}
