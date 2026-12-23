// The game's side of parity/pistons.blood: machines with pistons, the blocks that they push and what these carry along.
// Only the block entities of moving pistons tick here. The armor stand is pushed like the player and never ticks: only its place and the side it is thrown to are told.
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.phys.*;

public class PistonsOracle extends CreaturesOracle {
    static final String[] PARTS = "piston sticky_piston sticky_piston piston redstone_block redstone_torch lever repeater observer observer redstone_wire slime_block slime_block honey_block honey_block stone stone sand glass oak_slab oak_stairs oak_fence cobblestone_wall chest obsidian white_glazed_terracotta torch oak_leaves rail powered_rail redstone_lamp tnt note_block water oak_trapdoor stone_button bell iron_bars grindstone".split(" ");
    static final String[] LOAD = "stone stone slime_block slime_block honey_block honey_block air air oak_slab oak_stairs oak_fence cobblestone_wall white_glazed_terracotta glass sand oak_leaves obsidian torch chest piston iron_bars oak_trapdoor soul_sand ice observer water lantern".split(" ");

    static final String[] ROW = "stone stone stone slime_block slime_block honey_block white_glazed_terracotta oak_planks oak_planks".split(" ");
    static final String[] EDGE = "torch oak_leaves lantern oak_button oak_pressure_plate skeleton_skull candle cobweb shulker_box jack_o_lantern oak_door repeater".split(" ");

    static class Pushed extends ArmorStand {
        long flung;

        Pushed(Level level) { super(level, 0, 250, 0); }

        @Override public boolean hurtServer(net.minecraft.server.level.ServerLevel level, net.minecraft.world.damagesource.DamageSource source, float damage) { return false; }
        @Override protected AABB makeBoundingBox(Vec3 at) { return EntityDimensions.scalable(0.6F, 1.8F).makeBoundingBox(at); }
        @Override public void setDeltaMovement(double x, double y, double z) {
            flung = mix(flung, (long) x + (long) y * 3L + (long) z * 9L);
        }
    }

    static Pushed pushed;

    static long shapes(BlockPos center, int radius) {
        long hash = 0;
        for (int y = -radius; y <= radius; y++) for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            BlockPos p = center.offset(x, y, z);
            BlockState state = level.getBlockState(p);
            if (!state.is(Blocks.MOVING_PISTON)) continue;
            int sides = 0;
            for (Direction side : Direction.values()) for (SupportType type : SupportType.values()) if (state.isFaceSturdy(level, p, side, type)) sides |= 1 << side.get3DDataValue() * 3 + type.ordinal();
            hash = mix(mix(ShapesOracle.boxes(hash, state.getCollisionShape(level, p).move(p)), p), sides);
        }
        return hash;
    }

    static void inspect(BlockPos center, int radius) throws Exception {
        Oracle.line("pistons_shapes", shapes(center, radius));
        watch(center, radius);
    }

    static void kinds() {
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            int push = switch (state.getPistonPushReaction()) { case PUSH_PULL -> 0; case PUSH -> 1; case POPPED -> 2; default -> 3; };
            Oracle.line("pistons_kind", mix(mix(name(block).hashCode(), push), state.hasBlockEntity() ? 1 : 0));
        }
    }

    static void engines() throws Exception {
        for (int n = 0; n < 160; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            floor(center.below(3), 4, Blocks.STONE.defaultBlockState());
            creative(random.nextInt(3) == 0);
            for (int i = 0; i < 40; i++) {
                BlockPos p = center.offset(random.nextInt(5) - 2, random.nextInt(5) - 2, random.nextInt(5) - 2);
                quietly(p, anyState(oneOf(PARTS).getBlock()));
            }
            light.runLightUpdates();
            for (int i = 0; i < 24; i++) {
                BlockPos p = center.offset(random.nextInt(5) - 2, random.nextInt(5) - 2, random.nextInt(5) - 2);
                BlockState state = anyState(oneOf(PARTS).getBlock());
                int roll = random.nextInt(9);
                seed();
                if (roll < 5) level.setBlock(p, state, 3);
                else if (roll < 6) level.destroyBlock(p, true);
                else if (roll == 8) for (int y = -2; y <= 2; y++) for (int z = -2; z <= 2; z++) for (int x = -2; x <= 2; x++) {
                    level.getBlockState(center.offset(x, y, z)).attack(level, center.offset(x, y, z), player);
                }
                else {
                    hold(item(TOOLS[random.nextInt(TOOLS.length)]), 1);
                    destroy(p);
                }
                for (int t = random.nextInt(5); t > 0; t--) {
                    step();
                    if (random.nextInt(3) == 0) inspect(center, 5);
                }
                inspect(center, 5);
            }
        }
    }

    static void rows() throws Exception {
        for (int n = 0; n < 70; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            Direction way = Direction.from3DDataValue(random.nextInt(6));
            BlockPos base = center.relative(way, -6);
            quietly(base, (random.nextInt(3) != 0 ? Blocks.STICKY_PISTON : Blocks.PISTON).defaultBlockState().setValue(PistonBaseBlock.FACING, way));
            int length = 2 + random.nextInt(12);
            for (int i = 1; i <= length; i++) {
                BlockPos at = base.relative(way, i);
                quietly(at, anyState(oneOf(ROW).getBlock()));
                for (Direction side : Direction.values()) {
                    if (random.nextInt(2) != 0 || side.getAxis() == way.getAxis()) continue;
                    quietly(at.relative(side), anyState(oneOf(random.nextInt(3) == 0 ? ROW : EDGE).getBlock()));
                }
            }
            quietly(base.relative(way, length + 1), anyState(oneOf(EDGE).getBlock()));
            light.runLightUpdates();
            BlockPos button = base.relative(way, -1);
            for (boolean on : new boolean[]{true, false, true}) {
                seed();
                level.setBlock(button, (on ? Blocks.REDSTONE_BLOCK : Blocks.AIR).defaultBlockState(), 3);
                for (int i = 0; i < 4; i++) {
                    step();
                    if (i % 2 == 0) inspect(center, 7);
                }
            }
        }
    }

    static void shoves() throws Exception {
        players.add(player);
        for (int n = 0; n < 420; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            level.setRainLevel(0.0F);
            Direction way = Direction.from3DDataValue(random.nextInt(6));
            boolean sticky = random.nextInt(3) != 0;
            for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                BlockState state = anyState(oneOf(LOAD).getBlock());
                if (random.nextInt(3) != 0) quietly(center.offset(x, y, z), state);
            }
            BlockPos base = center.relative(way, -2);
            quietly(base, (sticky ? Blocks.STICKY_PISTON : Blocks.PISTON).defaultBlockState().setValue(PistonBaseBlock.FACING, way));
            floor(center.below(3), 4, Blocks.STONE.defaultBlockState());
            light.runLightUpdates();
            BlockPos button = base.relative(way, -1);
            pushed.setPos(point(center, 2));
            pushed.setDeltaMovement(Vec3.ZERO);
            pushed.setOnGround(random.nextInt(4) == 0);
            boolean still = pushed.onGround();
            for (int i = 0; i < 10; i++) hurl(center, 2);
            for (int i = 0; i < 26; i++) {
                boolean on = level.getBlockState(button).isAir();
                if (random.nextInt(4) == 0) {
                    seed();
                    level.setBlock(button, (on ? Blocks.REDSTONE_BLOCK : Blocks.AIR).defaultBlockState(), 3);
                }
                if (i % 7 == 0) hurl(center, 2);
                pushed.flung = 0;
                pushed.setDeltaMovement(Vec3.ZERO);
                pushed.setOnGround(still);
                player.setPos(pushed.position());
                step();
                Oracle.line("pistons_player", mix(vector(0, pushed.position()), pushed.flung));
                inspect(center, 4);
            }
        }
        players.remove(player);
    }

    static void flocks() throws Exception {
        for (int n = 0; n < 60; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            Direction way = Direction.from3DDataValue(random.nextInt(6));
            for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                BlockState state = anyState(oneOf(LOAD).getBlock());
                if (random.nextInt(3) != 0) quietly(center.offset(x, y, z), state);
            }
            BlockPos base = center.relative(way, -2);
            quietly(base, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, way));
            floor(center.below(2), 4, Blocks.STONE.defaultBlockState());
            light.runLightUpdates();
            BlockPos button = base.relative(way, -1);
            for (int i = 0; i < 7; i++) {
                raise(center, 9);
                Vec3 at = point(center, 2);
                List<Animal> all = animals();
                all.get(all.size() - 1).setPos(at);
            }
            for (int i = 0; i < 40; i++) {
                if (i % 5 == 0) {
                    boolean on = level.getBlockState(button).isAir();
                    seed();
                    level.setBlock(button, (on ? Blocks.REDSTONE_BLOCK : Blocks.AIR).defaultBlockState(), 3);
                }
                for (Animal e : animals()) e.checkDespawn();
                step();
                creatures();
                if (i % 5 == 1) inspect(center, 4);
            }
        }
    }

    static void live(WorldOracle.Server server) {
        try {
            counter = (java.util.concurrent.atomic.AtomicInteger) field(net.minecraft.server.level.ServerLevel.class, "ENTITY_COUNTER").get(null);
            counter.set(1000000000);
            open(server);
            random = new XoroshiroRandomSource(263);
            level.getServer().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
            hook();
            stand.discard();
            pushed = new Pushed(level);
            stand = pushed;
            level.addFreshEntity(pushed);
            pushed.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT).setBaseValue(0.6);
            pushed.setPos(0, 300, 0);
            kinds();
            engines();
            rows();
            shoves();
            pushed.setPos(0, 300, 0);
            wake();
            flocks();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception { dump(PistonsOracle::live); }
}
