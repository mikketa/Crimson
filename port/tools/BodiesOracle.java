// The game's side of parity/bodies.blood: items on the ground, falling blocks, experience orbs and primed TNT, ticked by ServerLevel.tickNonPassenger.
// The game seeds the dice of an entity with the clock. Here they are seeded with its number when it enters the world, and the draws of its constructor are done again.
// The shape of flowing fluid that rays hit depends on what lay above the first one the game ever looked at. Here nothing did.
// The player is on the list of players, so that orbs follow them, but not among the entities. Blasts push a stand-in of the same size instead.
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

public class BodiesOracle extends AliveOracle {
    static final String[] BRUSHED = "air air air air air air stone stone water water lava slime_block honey_block ice blue_ice soul_sand cobweb powder_snow fire soul_fire cactus water_cauldron powder_snow_cauldron lava_cauldron oak_pressure_plate stone_pressure_plate light_weighted_pressure_plate heavy_weighted_pressure_plate red_bed oak_slab oak_stairs oak_fence cobblestone_wall oak_fence_gate farmland dirt_path snow big_dripleaf redstone_ore ladder scaffolding hay_block pointed_dripstone short_grass chest iron_chain lily_pad bubble_column shelf_mushroom sweet_berry_bush campfire magma_block torch sand".split(" ");
    static final String[] LOOT = "stone dirt sand oak_planks diamond_sword netherite_ingot nether_star ender_pearl cobblestone stone stone torch".split(" ");
    static final String[] HEAVY = "sand gravel anvil chipped_anvil damaged_anvil white_concrete_powder red_concrete_powder dragon_egg pointed_dripstone scaffolding stone oak_fence suspicious_sand snow".split(" ");
    static final String[] RUINS = "air air air stone cobblestone oak_planks glass oak_log dirt grass_block sand gravel water lava obsidian tnt tnt chest redstone_ore coal_ore oak_leaves torch redstone_wire oak_door ladder white_wool iron_block netherrack fire snow bookshelf furnace short_grass diamond_ore spawner candle anvil".split(" ");
    static final String[] FALLS = "sand gravel anvil white_concrete_powder tnt pointed_dripstone scaffolding red_sand stone oak_pressure_plate water torch redstone_block light_weighted_pressure_plate slime_block snow air air farmland redstone_wire oak_fence heavy_weighted_pressure_plate".split(" ");

    enum Start { USUAL, TOSSED, HURLED, LOADED }

    static Start start = Start.USUAL;
    static AtomicInteger counter;
    static EntityTickList ticking;
    static List<ServerPlayer> players;

    static class Target extends ArmorStand {
        long told;
        float harm;

        Target(Level level) { super(level, 0, 250, 0); }

        @Override protected AABB makeBoundingBox(Vec3 at) { return EntityDimensions.scalable(0.6F, 1.8F).makeBoundingBox(at); }
        @Override public boolean hurtServer(ServerLevel level, DamageSource source, float damage) { harm = damage; return true; }
        @Override public void pushFromExplosion(Vec3 push) { told = mix(vector(1, push), Float.floatToRawIntBits(harm) & 0xFFFFFFFFL); }
    }

    static int number(Class<?> type, String name, Object from) throws Exception { return field(type, name).getInt(from); }

    static void born(Entity e) throws Exception {
        LegacyRandomSource dice = new LegacyRandomSource(e.getId());
        field(Entity.class, "random").set(e, dice);
        if (start == Start.LOADED) {
            if (e instanceof ItemEntity) for (int i = 0; i < 2; i++) dice.nextFloat();
            return;
        }
        if (e instanceof ItemEntity) {
            dice.nextFloat();
            e.setYRot(dice.nextFloat() * 360.0F);
            if (start == Start.HURLED) return;
            double x = dice.nextDouble() * 0.2 - 0.1;
            double z = dice.nextDouble() * 0.2 - 0.1;
            if (start == Start.USUAL) e.setDeltaMovement(x, 0.2, z);
        } else if (e instanceof ExperienceOrb) {
            e.setYRot(dice.nextFloat() * 360.0F);
            e.setDeltaMovement((dice.nextDouble() * 0.2 - 0.1) * 2.0, dice.nextDouble() * 0.2 * 2.0, (dice.nextDouble() * 0.2 - 0.1) * 2.0);
        } else if (e instanceof Mob mob) {
            field(LivingEntity.class, "activeEffects").set(mob, new java.util.TreeMap<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, net.minecraft.world.effect.MobEffectInstance>(
                java.util.Comparator.comparingInt(spell -> net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getId(spell.value()))));
            mob.yHeadRot = dice.nextFloat() * (float) (Math.PI * 2);
            if (start == Start.HURLED) mob.setYRot(mob.yHeadRot);
            if (mob instanceof net.minecraft.world.entity.animal.chicken.Chicken chicken) chicken.eggTime = dice.nextInt(6000) + 6000;
        }
    }

    static void hook() throws Exception {
        Object manager = field(ServerLevel.class, "entityManager").get(level);
        Field callbacks = field(PersistentEntitySectionManager.class, "callbacks");
        Object old = callbacks.get(manager);
        callbacks.set(manager, Proxy.newProxyInstance(BodiesOracle.class.getClassLoader(), new Class<?>[] { LevelCallback.class }, (self, method, args) -> {
            if (method.getName().equals("onCreated")) born((Entity) args[0]);
            method.setAccessible(true);
            return method.invoke(old, args);
        }));
        for (Method m : manager.getClass().getDeclaredMethods()) {
            if (!m.getName().equals("updateChunkStatus") || m.getParameterTypes()[1] != FullChunkStatus.class) continue;
            for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++) m.invoke(manager, new ChunkPos(x, z), FullChunkStatus.ENTITY_TICKING);
        }
        for (net.minecraft.world.level.material.Fluid fluid : net.minecraft.core.registries.BuiltInRegistries.FLUID) {
            if (!(fluid instanceof FlowingFluid flowing)) continue;
            Map<FluidState, VoxelShape> shapes = (Map<FluidState, VoxelShape>) field(FlowingFluid.class, "shapes").get(flowing);
            for (FluidState state : fluid.getStateDefinition().getPossibleStates()) shapes.put(state, Shapes.box(0.0, 0.0, 0.0, 1.0, state.getOwnHeight(), 1.0));
        }
        ticking = (EntityTickList) field(ServerLevel.class, "entityTickList").get(level);
        players = (List<ServerPlayer>) field(ServerLevel.class, "players").get(level);
    }

    static Vec3 point(BlockPos center, int reach) {
        double x = center.getX() + 0.5 + (random.nextInt(reach * 32 + 1) - reach * 16) / 16.0;
        double y = center.getY() + (random.nextInt(reach * 32 + 1) - reach * 16) / 16.0;
        return new Vec3(x, y, center.getZ() + 0.5 + (random.nextInt(reach * 32 + 1) - reach * 16) / 16.0);
    }

    static Vec3 speed() {
        double fast = random.nextInt(6) == 0 ? 1.5 : 0.3;
        double x = (random.nextDouble() - 0.5) * fast;
        double y = (random.nextDouble() - 0.5) * fast;
        return new Vec3(x, y, (random.nextDouble() - 0.5) * fast);
    }

    static void hurl(BlockPos center, int reach) throws Exception {
        Vec3 at = point(center, reach);
        Vec3 velocity = speed();
        int kind = random.nextInt(8);
        Entity made;
        if (kind < 4) {
            Item item = item(LOOT[random.nextInt(LOOT.length)]);
            int count = Math.min(random.nextInt(64) + 1, item.getDefaultMaxStackSize());
            made = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(item, count), 0, 0, 0);
            field(ItemEntity.class, "pickupDelay").setInt(made, random.nextInt(20));
            field(ItemEntity.class, "age").setInt(made, random.nextInt(8) == 0 ? 5970 : random.nextInt(100));
        } else if (kind < 6) {
            made = new ExperienceOrb(level, at.x, at.y, at.z, random.nextInt(3) + 1);
        } else if (kind < 7) {
            BlockState state = oneOf(HEAVY);
            Constructor<FallingBlockEntity> build = FallingBlockEntity.class.getDeclaredConstructor(Level.class, double.class, double.class, double.class, BlockState.class);
            build.setAccessible(true);
            FallingBlockEntity falling = build.newInstance(level, at.x, at.y, at.z, state);
            int harm = random.nextInt(3);
            if (harm > 0) falling.setHurtsEntities(harm, 40);
            made = falling;
        } else {
            PrimedTnt tnt = new PrimedTnt(level, at.x, at.y, at.z, null);
            tnt.setFuse(random.nextInt(80) + 1);
            made = tnt;
        }
        made.setPos(at);
        start = Start.HURLED;
        level.addFreshEntity(made);
        start = Start.USUAL;
        made.setDeltaMovement(velocity);
    }

    static void empty(BlockPos center, int radius, int id) {
        clear(center, radius);
        mend();
        counter.set(id);
    }

    static void mend() {
        for (int x = -32; x < 32; x++) for (int z = -32; z < 32; z++) {
            BlockPos p = new BlockPos(x, 188, z);
            if (!level.getBlockState(p).is(Blocks.STONE)) quietly(p, Blocks.STONE.defaultBlockState());
        }
    }

    static long vector(long hash, Vec3 v) {
        return mix(mix(mix(hash, Double.doubleToRawLongBits(v.x)), Double.doubleToRawLongBits(v.y)), Double.doubleToRawLongBits(v.z));
    }

    static int peek(Entity e) throws Exception {
        long raw = ((AtomicLong) field(LegacyRandomSource.class, "seed").get(field(Entity.class, "random").get(e))).get();
        return new LegacyRandomSource(raw ^ 0x5DEECE66DL).nextInt();
    }

    static void bodies() throws Exception {
        long places = 0;
        long speeds = 0;
        long kinds = 0;
        List<Entity> all = added();
        for (Entity e : all) {
            places = vector(mix(places, e.getId()), e.position());
            speeds = mix(mix(vector(speeds, e.getDeltaMovement()), e.onGround() ? 1 : 0), Double.doubleToRawLongBits(e.fallDistance));
            kinds = mix(mix(mix(mix(kinds, Float.floatToRawIntBits(e.getYRot()) & 0xFFFFFFFFL), e.getRemainingFireTicks()), e.getTicksFrozen()), e.tickCount);
            if (e instanceof ItemEntity item) {
                kinds = stack(kinds, item.getItem());
                for (String part : List.of("age", "pickupDelay", "health")) kinds = mix(kinds, number(ItemEntity.class, part, e));
            } else if (e instanceof ExperienceOrb orb) {
                kinds = mix(kinds, orb.getValue());
                for (String part : List.of("count", "age", "health")) kinds = mix(kinds, number(ExperienceOrb.class, part, e));
            } else if (e instanceof FallingBlockEntity falling) {
                kinds = mix(mix(mix(kinds, Block.getId(falling.getBlockState())), falling.time), falling.getStartPos());
                kinds = mix(kinds, field(FallingBlockEntity.class, "cancelDrop").getBoolean(e) ? 1 : 0);
            } else if (e instanceof PrimedTnt tnt) kinds = mix(kinds, tnt.getFuse());
            else if (!(e instanceof Mob)) throw new IllegalStateException("an entity that nobody expected: " + e);
            kinds = mix(kinds, peek(e));
        }
        Oracle.line("bodies_count", all.size());
        Oracle.line("bodies_places", places);
        Oracle.line("bodies_speeds", speeds);
        Oracle.line("bodies_kinds", kinds);
    }

    static void watch(BlockPos center, int radius) throws Exception {
        Oracle.line("bodies_dice", level.getRandom().nextInt(1000000));
        long hash = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = -radius; y <= radius; y++) for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            hash = mix(hash, Block.getId(level.getBlockState(p.setWithOffset(center, x, y, z))));
        }
        Oracle.line("bodies_blocks", hash);
        Oracle.line("bodies_ticks", mix(scheduled(false), scheduled(true)));
        bodies();
    }

    static void step() throws Exception {
        seed();
        hour(clock + 1);
        beat();
        for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++) level.tickChunk(level.getChunk(x, z), 0);
        deals();
        ticking.forEach(e -> { if (e != stand && !e.isRemoved()) level.tickNonPassenger(e); });
        movers();
        light.runLightUpdates();
        for (Entity e : added()) if (Math.abs(e.getX()) > 24.0 || Math.abs(e.getZ()) > 24.0 || e.getY() < 186.0) e.discard();
    }

    static void drift() throws Exception {
        for (int n = 0; n < 500; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            BlockState solid = oneOf(BRUSHED);
            for (int y = -2; y <= 2; y++) for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) {
                BlockState state = random.nextInt(4) == 0 ? solid : oneOf(BRUSHED);
                if (random.nextInt(4) == 0) state = anyState(state.getBlock());
                if (y == -2 && random.nextInt(3) != 0) state = Blocks.STONE.defaultBlockState();
                quietly(center.offset(x, y, z), state);
            }
            light.runLightUpdates();
            for (int i = 0; i < 14; i++) hurl(center, 3);
            for (int i = 0; i < 60; i++) {
                step();
                if (i % 8 == 0) {
                    seed();
                    BlockPos at = near(center);
                    BlockState state = level.getBlockState(at);
                    if (state.isRandomlyTicking()) state.randomTick(level, at, level.getRandom());
                    if (state.getFluidState().isRandomlyTicking()) state.getFluidState().randomTick(level, at, level.getRandom());
                }
                if (i % 3 == 2) watch(center, 5);
            }
        }
    }

    static void tumble() throws Exception {
        for (int n = 0; n < 250; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            floor(center, 4, Blocks.STONE.defaultBlockState());
            light.runLightUpdates();
            for (int i = 0; i < 40; i++) {
                BlockPos at = center.offset(random.nextInt(5) - 2, random.nextInt(7), random.nextInt(5) - 2);
                BlockState state = oneOf(FALLS);
                seed();
                if (random.nextBoolean()) level.setBlock(at, state, 3); else level.destroyBlock(at, true);
                for (int t = random.nextInt(6); t > 0; t--) step();
                if (i % 2 == 1) watch(center, 7);
            }
            for (int i = 0; i < 90; i++) step();
            watch(center, 9);
        }
    }

    static void boom() throws Exception {
        for (int n = 0; n < 120; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            for (int y = -4; y <= 4; y++) for (int z = -5; z <= 5; z++) for (int x = -5; x <= 5; x++) quietly(center.offset(x, y, z), oneOf(RUINS));
            light.runLightUpdates();
            seed();
            level.setBlock(center, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(center.above(), Blocks.AIR.defaultBlockState(), 3);
            seed();
            TntBlock.prime(level, center);
            for (int i = 0; i < 4; i++) hurl(center, 4);
            for (int i = 0; i < 130; i++) {
                step();
                if (i % 5 == 4) watch(center, 9);
            }
            mend();
            shine(center, 6);
        }
    }

    static void reap() throws Exception {
        level.setRainLevel(0.0F);
        players.add(player);
        for (int n = 0; n < 300; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            floor(center, 5, Blocks.STONE.defaultBlockState());
            light.runLightUpdates();
            stand(center);
            stand.setPos(0, 300, 0);
            player.setPos(center.getX() + 1.5, center.getY(), center.getZ() + 0.5);
            hold(Items.STONE, random.nextInt(64) + 1);
            player.experienceLevel = 0;
            player.experienceProgress = 0.0F;
            player.totalExperience = 0;
            player.giveExperiencePoints(random.nextInt(2000));
            player.takeXpDelay = 0;
            LegacyRandomSource picks = new LegacyRandomSource(n);
            for (int i = 0; i < 16; i++) hurl(center, 4);
            for (int i = 0; i < 40; i++) {
                if (i % 10 == 3) {
                    field(Entity.class, "random").set(player, new LegacyRandomSource(counter.get() + 1));
                    boolean all = random.nextBoolean();
                    start = Start.TOSSED;
                    player.drop(all);
                    start = Start.USUAL;
                }
                step();
                if (player.takeXpDelay > 0) player.takeXpDelay--;
                List<Entity> orbs = new ArrayList<>();
                for (Entity e : level.getEntities(player, player.getBoundingBox().inflate(1.0, 0.5, 1.0))) {
                    if (e instanceof ExperienceOrb) orbs.add(e); else if (!e.isRemoved()) e.playerTouch(player);
                }
                if (!orbs.isEmpty()) orbs.get(picks.nextInt(orbs.size())).playerTouch(player);
                if (i % 4 == 3) {
                    watch(center, 5);
                    hands();
                    Oracle.line("bodies_points", mix(mix(player.experienceLevel, Float.floatToRawIntBits(player.experienceProgress) & 0xFFFFFFFFL), player.totalExperience));
                }
            }
        }
        players.remove(player);
    }

    static long hash(Tag tag) {
        long hash = tag.getId();
        if (tag instanceof FloatTag v) return mix(hash, Float.floatToRawIntBits(v.floatValue()) & 0xFFFFFFFFL);
        if (tag instanceof DoubleTag v) return mix(hash, Double.doubleToRawLongBits(v.doubleValue()));
        if (tag instanceof NumericTag v) return mix(hash, v.longValue());
        if (tag instanceof StringTag v) return mix(hash, v.value().hashCode());
        if (tag instanceof ListTag list) for (Tag item : list) hash = mix(hash, hash(item));
        if (tag instanceof CompoundTag all) for (String name : new TreeSet<>(all.keySet())) hash = mix(mix(hash, name.hashCode()), hash(all.get(name)));
        return hash;
    }

    static void store() throws Exception {
        for (int n = 0; n < 200; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            floor(center, 4, Blocks.STONE.defaultBlockState());
            for (int i = 0; i < 40; i++) {
                BlockPos at = near(center);
                quietly(at, oneOf(BRUSHED));
            }
            light.runLightUpdates();
            for (int i = 0; i < 16; i++) hurl(center, 3);
            for (int i = random.nextInt(30) + 1; i > 0; i--) step();
            List<CompoundTag> saved = new ArrayList<>();
            long told = 0;
            for (Entity e : added()) {
                TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                e.save(out);
                CompoundTag tag = out.buildResult();
                tag.remove("UUID");
                told = mix(told, hash(tag));
                saved.add(tag);
                e.discard();
            }
            Oracle.line("bodies_saved", told);
            counter.set(n * 1000 + 700);
            for (CompoundTag tag : saved) {
                Entity e = EntityType.create(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag), level, new EntitySpawnRequest(EntitySpawnReason.LOAD, true)).orElseThrow();
                start = Start.LOADED;
                level.addFreshEntity(e);
                start = Start.USUAL;
            }
            bodies();
            for (int i = 0; i < 20; i++) {
                step();
                if (i % 5 == 4) watch(center, 5);
            }
        }
    }

    static void knocks() throws Exception {
        Method hurt = ServerExplosion.class.getDeclaredMethod("hurtEntities");
        hurt.setAccessible(true);
        for (int n = 0; n < 600; n++) {
            BlockPos center = somewhere();
            empty(center, 4, 0);
            for (int i = 0; i < 12; i++) {
                BlockPos at = near(center);
                quietly(at, oneOf(BRUSHED));
            }
            stand(center);
            stand.setPos(0, 300, 0);
            Target target = new Target(level);
            field(Entity.class, "eyeHeight").setFloat(target, 1.62F);
            target.setPos(point(center, 3));
            level.addFreshEntity(target);
            Vec3 from = point(center, 3);
            float power = random.nextInt(6) + 0.5F;
            hurt.invoke(new ServerExplosion(level, null, null, null, from, power, false, Explosion.BlockInteraction.DESTROY));
            Oracle.line("bodies_knock", target.told);
            target.discard();
        }
    }

    static void live(WorldOracle.Server server) {
        try {
            counter = (AtomicInteger) field(ServerLevel.class, "ENTITY_COUNTER").get(null);
            counter.set(1000000000);
            open(server);
            random = new XoroshiroRandomSource(263);
            level.getServer().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
            hook();
            stand.setPos(0, 300, 0);
            drift();
            tumble();
            boom();
            reap();
            store();
            knocks();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception { dump(BodiesOracle::live); }
}
