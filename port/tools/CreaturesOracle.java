// The game's side of parity/creatures.blood: real farm animals with all their goals, ticked by ServerLevel.tickNonPassenger.
// Their dice are seeded as in BodiesOracle. The player only stands there: on the list of players, not among the entities.
// A creature gets one effect at a time, because the game walks through several in an order that changes at each launch.
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.*;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.animal.chicken.*;
import net.minecraft.world.entity.animal.cow.*;
import net.minecraft.world.entity.animal.pig.*;
import net.minecraft.world.entity.animal.sheep.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.*;
import net.minecraft.world.phys.*;

public class CreaturesOracle extends BodiesOracle {
    static final String[] PASTURE = "air air air air grass_block grass_block dirt stone water water lava oak_fence cobblestone_wall oak_fence_gate oak_trapdoor oak_door iron_door white_carpet snow oak_leaves rail powered_rail cauldron water_cauldron honey_block slime_block oak_slab oak_stairs cactus sweet_berry_bush campfire magma_block wither_rose powder_snow lily_pad cobweb short_grass fern fire ladder vine farmland farmland farmland farmland dirt_path soul_sand ice bubble_column pointed_dripstone cocoa chest big_dripleaf amethyst_block turtle_egg oak_pressure_plate stone_pressure_plate hay_block red_bed scaffolding glass_pane lantern flower_pot soul_campfire lava_cauldron".split(" ");
    static final String[] OFFERS = "wheat carrot potato beetroot wheat_seeds melon_seeds pumpkin_seeds carrot_on_a_stick stone shears".split(" ");
    static final List<EntityType<? extends Animal>> BREEDS = List.of(EntityTypes.COW, EntityTypes.PIG, EntityTypes.SHEEP, EntityTypes.CHICKEN);
    static final List<Holder<MobEffect>> SPELLS = List.of(MobEffects.SPEED, MobEffects.SLOWNESS, MobEffects.JUMP_BOOST, MobEffects.REGENERATION, MobEffects.RESISTANCE,
        MobEffects.FIRE_RESISTANCE, MobEffects.WATER_BREATHING, MobEffects.POISON, MobEffects.WITHER, MobEffects.ABSORPTION, MobEffects.LEVITATION, MobEffects.SLOW_FALLING,
        MobEffects.INSTANT_HEALTH, MobEffects.INSTANT_DAMAGE);

    record Single(BlockState state) implements BlockGetter {
        public BlockEntity getBlockEntity(BlockPos p) { return null; }
        public BlockState getBlockState(BlockPos p) { return state; }
        public FluidState getFluidState(BlockPos p) { return state.getFluidState(); }
        public int getHeight() { return 16; }
        public int getMinY() { return 0; }
    }

    static void wake() throws Exception {
        Object tracker = field(net.minecraft.server.level.DistanceManager.class, "simulationChunkTracker").get(level.getChunkSource().chunkMap.getDistanceManager());
        var levels = (it.unimi.dsi.fastutil.longs.Long2ByteMap) field(net.minecraft.server.level.SimulationChunkTracker.class, "chunks").get(tracker);
        for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++) {
            levels.put(ChunkPos.pack(x, z), (byte) 31);
            level.getChunk(x, z).setFullStatus(() -> net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
        }
    }

    static void grounds() throws Exception {
        var type = WalkNodeEvaluator.class.getDeclaredMethod("getPathTypeFromState", BlockGetter.class, BlockPos.class);
        type.setAccessible(true);
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            int kind = ((PathType) type.invoke(null, new Single(state), BlockPos.ZERO)).ordinal();
            Oracle.line("creatures_ground", mix(kind, state.isPathfindable(PathComputationType.LAND) ? 1 : 0));
        }
        for (EntityType<? extends Animal> breed : BREEDS) {
            Animal e = breed.create(level, EntitySpawnReason.COMMAND);
            for (PathType ground : PathType.values()) Oracle.line("creatures_toll", Float.floatToRawIntBits(e.getPathfindingMalus(ground)) & 0xFFFFFFFFL);
        }
        Animal target = BREEDS.get(0).create(level, EntitySpawnReason.COMMAND);
        for (int i = 0; i < 2000; i++) {
            float amount = random.nextFloat() * 40.0F;
            float armor = random.nextFloat() * 24.0F;
            Oracle.line("creatures_armor", Float.floatToRawIntBits(net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(target, amount, level.damageSources().cactus(), armor, random.nextFloat() * 12.0F)) & 0xFFFFFFFFL);
        }
        for (int i = 0; i < 4000; i++) {
            double y = (random.nextDouble() - 0.5) * 20.0;
            double x = (random.nextDouble() - 0.5) * 20.0;
            Oracle.line("creatures_angle", Double.doubleToRawLongBits(Mth.atan2(y, x)));
        }
        var mixed = DyeColor.class.getDeclaredMethod("findColorMixInRecipes", net.minecraft.server.level.ServerLevel.class, DyeColor.class, DyeColor.class);
        mixed.setAccessible(true);
        for (int a = 0; a < 16; a++) for (int b = 0; b < 16; b++) {
            DyeColor found = (DyeColor) mixed.invoke(null, level, DyeColor.byId(a), DyeColor.byId(b));
            Oracle.line("creatures_mix", found != null ? found.getId() : a == b ? a : 99);
        }
    }

    static void landscape(BlockPos center) {
        int rough = random.nextInt(4) + 3;
        for (int z = -9; z <= 9; z++) for (int x = -9; x <= 9; x++) {
            BlockState ground = random.nextInt(3) == 0 ? oneOf(PASTURE) : Blocks.GRASS_BLOCK.defaultBlockState();
            if (random.nextInt(rough) != 0) ground = Blocks.GRASS_BLOCK.defaultBlockState();
            quietly(center.offset(x, -2, z), Blocks.STONE.defaultBlockState());
            quietly(center.offset(x, -1, z), ground);
            for (int y = 0; y < 2; y++) {
                if (random.nextInt(rough * (y + 1)) != 0) break;
                BlockState state = oneOf(PASTURE);
                if (random.nextInt(3) == 0) state = anyState(state.getBlock());
                quietly(center.offset(x, y, z), state);
            }
        }
        light.runLightUpdates();
    }

    static <T> Holder<T> variant(net.minecraft.resources.ResourceKey<Registry<T>> registry, int i) {
        String name = List.of("temperate", "warm", "cold").get(i);
        return level.registryAccess().lookupOrThrow(registry).getOrThrow(net.minecraft.resources.ResourceKey.create(registry, net.minecraft.resources.Identifier.withDefaultNamespace(name)));
    }

    static void raise(BlockPos center, int breeds) throws Exception {
        Vec3 at = point(center, 7);
        boolean high = random.nextInt(4) == 0;
        at = new Vec3(at.x, center.getY() + random.nextInt(high ? 14 : 3) * 0.5, at.z);
        Animal e = BREEDS.get(breeds < 4 ? breeds : random.nextInt(4)).create(level, EntitySpawnReason.COMMAND);
        int looks = random.nextInt(e instanceof Sheep ? 16 : 3);
        if (e instanceof Sheep sheep) sheep.setColor(DyeColor.byId(looks));
        if (e instanceof Cow cow) cow.setVariant(variant(Registries.COW_VARIANT, looks));
        if (e instanceof Chicken chicken) chicken.setVariant(variant(Registries.CHICKEN_VARIANT, looks));
        if (e instanceof Pig pig) {
            var set = Pig.class.getDeclaredMethod("setVariant", Holder.class);
            set.setAccessible(true);
            set.invoke(pig, variant(Registries.PIG_VARIANT, looks));
        }
        int young = random.nextInt(4);
        int age = random.nextInt(200);
        if (young < 2) e.setAge(young == 0 ? -age - 1 : age);
        int love = random.nextInt(3);
        int time = random.nextInt(600);
        if (love != 0) e.setInLoveTime(time);
        int egg = random.nextInt(120) + 1;
        if (random.nextInt(3) == 0) {
            e.getAttribute(Attributes.ARMOR).setBaseValue(8.0);
            e.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(3.0);
        }
        if (random.nextInt(10) == 0) e.setRemainingFireTicks(60);
        e.setPos(at);
        start = Start.HURLED;
        level.addFreshEntity(e);
        start = Start.USUAL;
        if (e instanceof Chicken chicken) chicken.eggTime = egg;
    }

    static List<Animal> animals() {
        List<Animal> found = new ArrayList<>();
        ticking.forEach(e -> { if (e instanceof Animal animal && !e.isRemoved()) found.add(animal); });
        return found;
    }

    static Animal pick() {
        List<Animal> found = animals();
        int n = random.nextInt(1000);
        return found.isEmpty() ? null : found.get(n % found.size());
    }

    static DamageSource cause(int i, Animal other) {
        DamageSources all = level.damageSources();
        return switch (i) {
            case 0 -> all.inFire();
            case 1 -> all.campfire();
            case 2 -> all.onFire();
            case 3 -> all.lava();
            case 4 -> all.hotFloor();
            case 5 -> all.inWall();
            case 6 -> all.cramming();
            case 7 -> all.drown();
            case 8 -> all.fall();
            case 9 -> all.stalagmite();
            case 10 -> all.cactus();
            case 11 -> all.sweetBerryBush();
            case 12 -> all.freeze();
            case 13 -> all.explosion(null, null);
            case 14 -> all.magic();
            case 15 -> all.wither();
            case 16 -> all.fellOutOfWorld();
            case 17 -> all.generic();
            case 18 -> all.mobAttack(other);
            default -> all.playerAttack(player);
        };
    }

    static void bother(BlockPos center) throws Exception {
        int kind = random.nextInt(8);
        int a = random.nextInt(1000);
        int b = random.nextInt(1000);
        int c = random.nextInt(1000);
        Animal e = pick();
        Animal other = pick();
        seed();
        if (kind < 2) {
            BlockPos at = center.offset(a % 13 - 6, b % 3 - 1, c % 13 - 6);
            BlockState state = oneOf(PASTURE);
            if (random.nextInt(3) == 0) state = Blocks.AIR.defaultBlockState();
            level.setBlock(at, state, 3);
            return;
        }
        if (e == null) return;
        if (kind == 6) {
            ItemStack held = player.getMainHandItem();
            ItemStack offer = new ItemStack(item(OFFERS[random.nextInt(OFFERS.length)]));
            if (offer.is(Items.SHEARS)) return;
            player.setItemInHand(InteractionHand.MAIN_HAND, offer);
            e.mobInteract(player, InteractionHand.MAIN_HAND);
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
        } else if (kind == 7) {
            if (e instanceof Sheep sheep && sheep.readyForShearing()) sheep.shear(level, net.minecraft.sounds.SoundSource.PLAYERS, new ItemStack(Items.SHEARS));
        } else if (kind == 5) {
            Holder<MobEffect> spell = e.getActiveEffects().isEmpty() ? SPELLS.get(a % 14) : e.getActiveEffects().iterator().next().getEffect();
            e.addEffect(new MobEffectInstance(spell, c % 90 + 1, b % 4));
        } else {
            if (a % 20 == 19 && !players.contains(player)) return;
            e.hurtServer(level, cause(a % 20, other), b % 13 * (c % 8 == 0 ? 2.5F : 0.5F));
        }
    }

    static long mix(long hash, float v) { return mix(hash, Float.floatToRawIntBits(v) & 0xFFFFFFFFL); }

    static Object get(Class<?> type, String name, Object from) throws Exception { return field(type, name).get(from); }

    static long body(long hash, Animal e) throws Exception {
        long out = mix(mix(mix(hash, e.getHealth()), e.getAbsorptionAmount()), field(LivingEntity.class, "lastHurt").getFloat(e));
        LivingEntity by = e.getLastHurtByMob();
        int[] all = {
            e.getAirSupply(), e.hurtTime, e.damageCooldownTime, e.deathTime, number(LivingEntity.class, "lastHurtByPlayerMemoryTime", e),
            by == null ? -1 : by == player ? -2 : by.getId(), e.getLastHurtByMobTimestamp(), e.getNoActionTime(), e.ambientSoundTime,
        };
        for (int v : all) out = mix(out, (long) v);
        for (MobEffectInstance f : e.getActiveEffects()) {
            for (MobEffectInstance g = f; g != null; g = (MobEffectInstance) get(MobEffectInstance.class, "hiddenEffect", g)) out = mix(mix(out, (long) g.getAmplifier()), (long) g.getDuration());
        }
        return mix(out, field(LivingEntity.class, "dead").getBoolean(e) ? 1L : 0L);
    }

    static long face(long hash, Animal e) throws Exception {
        Object control = get(Mob.class, "bodyRotationControl", e);
        long out = mix(mix(mix(mix(hash, e.getYRot()), e.getXRot()), e.yHeadRot), e.yBodyRot);
        out = mix(out, field(BodyRotationControl.class, "lastStableYHeadRot").getFloat(control));
        return mix(out, (long) number(BodyRotationControl.class, "headStableTime", control));
    }

    static long gait(long hash, Animal e) throws Exception {
        long out = mix(mix(vector(vector(hash, e.position()), e.getDeltaMovement()), e.onGround() ? 1L : 0L), Double.doubleToRawLongBits(e.fallDistance));
        out = mix(mix(out, e.moveDist), e.flyDist);
        out = mix(mix(mix(out, field(Entity.class, "nextStep").getFloat(e)), e.getSpeed()), e.zza);
        out = mix(mix(mix(out, (long) number(LivingEntity.class, "noJumpDelay", e)), (long) e.getRemainingFireTicks()), (long) e.getTicksFrozen());
        return mix(out, field(LivingEntity.class, "jumping").getBoolean(e) ? 1L : 0L);
    }

    static int time(Goal goal) throws Exception {
        for (Class<?> c = goal.getClass(); c != Object.class; c = c.getSuperclass()) {
            for (String name : List.of("calmDown", "loveTime", "timeToRecalcPath", "eatAnimationTick", "lookTime")) {
                try { return number(c, name, goal); } catch (NoSuchFieldException e) { continue; }
            }
        }
        return 0;
    }

    static long mind(long hash, Animal e) throws Exception {
        long out = hash;
        for (WrappedGoal goal : ((GoalSelector) get(Mob.class, "goalSelector", e)).getAvailableGoals()) out = mix(mix(out, (long) time(goal.getGoal())), goal.isRunning() ? 1L : 0L);
        PathNavigation way = e.getNavigation();
        Path path = way.getPath();
        if (path != null) {
            out = mix(mix(mix(out, (long) path.getNextNodeIndex()), path.getTarget()), path.canReach() ? 1L : 0L);
            for (int i = 0; i < path.getNodeCount(); i++) out = mix(mix(out, path.getNodePos(i)), (long) path.getNode(i).type.ordinal());
        }
        out = mix(mix(out, field(PathNavigation.class, "timeoutTimer").getLong(way)), Double.doubleToRawLongBits(field(PathNavigation.class, "timeoutLimit").getDouble(way)));
        long redone = field(PathNavigation.class, "timeLastRecompute").getLong(way);
        out = mix(mix(out, redone == 0 ? 0L : level.getGameTime() - redone + 1), field(PathNavigation.class, "hasDelayedRecomputation").getBoolean(way) ? 1L : 0L);
        MoveControl<?> move = e.getMoveControl();
        out = mix(out, (long) ((Enum<?>) get(MoveControl.class, "operation", move)).ordinal());
        for (double v : new double[] {move.getWantedX(), move.getWantedY(), move.getWantedZ(), move.getSpeedModifier()}) out = mix(out, Double.doubleToRawLongBits(v));
        return out;
    }

    static long farm(long hash, Animal e) throws Exception {
        long out = mix(mix(mix(hash, (long) e.getAge()), (long) number(AgeableMob.class, "forcedAge", e)), (long) number(AgeableMob.class, "forcedAgeTimer", e));
        out = mix(mix(out, (long) e.getInLoveTime()), (long) (e instanceof Sheep ? number(Sheep.class, "eatAnimationTick", e) : 0));
        out = mix(out, (long) (e instanceof Chicken chicken ? chicken.eggTime : 0));
        if (e instanceof Chicken c) out = mix(mix(mix(mix(out, c.flap), c.flapSpeed), c.flapping), field(Chicken.class, "nextFlap").getFloat(c));
        String look = e instanceof Sheep ? "" : ((Holder<?>) e.getClass().getMethod("getVariant").invoke(e)).getRegisteredName();
        out = mix(out, e instanceof Sheep sheep ? (long) sheep.getColor().getId() : (long) List.of("minecraft:temperate", "minecraft:warm", "minecraft:cold").indexOf(look));
        return mix(mix(out, e instanceof Sheep sheep && sheep.isSheared() ? 1L : 0L), (long) peek(e));
    }

    static void creatures() throws Exception {
        long[] sums = new long[5];
        List<Animal> all = animals();
        for (Animal e : all) {
            sums[0] = body(mix(sums[0], (long) e.getId()), e);
            sums[1] = face(sums[1], e);
            sums[2] = gait(sums[2], e);
            sums[3] = mind(sums[3], e);
            sums[4] = farm(sums[4], e);
        }
        Oracle.line("creatures_count", all.size());
        Oracle.line("creatures_body", sums[0]);
        Oracle.line("creatures_face", sums[1]);
        Oracle.line("creatures_gait", sums[2]);
        Oracle.line("creatures_mind", sums[3]);
        Oracle.line("creatures_farm", sums[4]);
    }

    static void pasture() throws Exception {
        for (int n = 0; n < 240; n++) {
            BlockPos center = somewhere();
            empty(center, 12, n * 1000);
            climate();
            landscape(center);
            stand.setPos(0, 300, 0);
            Vec3 at = point(center, 6);
            ItemStack main = new ItemStack(item(OFFERS[random.nextInt(OFFERS.length)]));
            ItemStack off = new ItemStack(item(OFFERS[random.nextInt(OFFERS.length)]));
            boolean sneaks = random.nextInt(3) == 0;
            players.remove(player);
            player.setPos(at.x, center.getY(), at.z);
            player.setItemInHand(InteractionHand.MAIN_HAND, main);
            player.setItemInHand(InteractionHand.OFF_HAND, off);
            player.setShiftKeyDown(sneaks);
            if (random.nextInt(4) != 0) players.add(player);
            int breeds = random.nextInt(8);
            for (int i = random.nextInt(8) + 3; i > 0; i--) raise(center, breeds);
            boolean calm = random.nextInt(3) == 0;
            for (int i = 0; i < 150; i++) {
                if (!calm && i % 7 == 3) bother(center);
                for (Animal e : animals()) e.checkDespawn();
                step();
                creatures();
                if (i % 10 == 9) watch(center, 6);
            }
        }
        players.remove(player);
    }

    static void live(WorldOracle.Server server) {
        try {
            counter = (java.util.concurrent.atomic.AtomicInteger) field(net.minecraft.server.level.ServerLevel.class, "ENTITY_COUNTER").get(null);
            counter.set(1000000000);
            open(server);
            random = new XoroshiroRandomSource(263);
            level.getServer().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
            hook();
            stand.setPos(0, 300, 0);
            wake();
            grounds();
            pasture();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception { dump(CreaturesOracle::live); }
}
