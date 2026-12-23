// The game's side of what parity/sound.blood does with blocks, steps and nature. The real blocks, LevelEventHandler, ClientLevel and a real LocalPlayer
// ask for sounds in a level that only writes them down: who asks, the volume, the pitch, the place and the seed drawn from the random of the level.
import java.io.PrintStream;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.player.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.attribute.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.*;

public class HeardOracle {
    static final boolean LOUD = System.getenv("HEARD") != null;
    static long hash;
    static int count;
    static RandomSource tones;

    static void note(String event, int source, float volume, float pitch, double x, double y, double z, boolean follows, long seed) {
        if (LOUD) System.out.println(event + " " + source + " " + volume + " " + pitch + " " + x + " " + y + " " + z + " " + seed);
        hash = SoundStage.mix(SoundStage.mix(hash, event.hashCode() & 0xFFFFFFFFL), source);
        hash = SoundStage.mix(SoundStage.mix(hash, Float.floatToRawIntBits(volume) & 0xFFFFFFFFL), Float.floatToRawIntBits(pitch) & 0xFFFFFFFFL);
        for (double v : new double[]{x, y, z}) hash = SoundStage.mix(hash, Double.doubleToRawLongBits(v));
        hash = SoundStage.mix(SoundStage.mix(hash, follows ? 1 : 0), seed);
        count++;
    }

    static class Recorder extends PlayerOracle.World {
        Map<BlockPos, BlockState> set;
        List<Entity> bodies;
        boolean quiet, walks;
        int mode;
        List<Long> seen;

        long draw() { return RandomSource.create(walks ? tones.nextLong() : getRandom().nextLong()).nextLong(); }

        @Override public void playLocalSound(double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch, boolean delay) {
            if (quiet || sound.location().getPath().startsWith("ambient.underwater")) return;
            note(sound.location().getPath(), source.ordinal(), volume, pitch, x, y, z, false, draw());
        }
        @Override public void playPlayerSound(SoundEvent sound, SoundSource source, float volume, float pitch) {
            note(sound.location().getPath(), source.ordinal(), volume, pitch, 0.0, 0.0, 0.0, true, draw());
        }
        @Override public void playSound(Entity except, BlockPos p, SoundEvent sound, SoundSource source, float volume, float pitch) {
            if (walks && except != PlayerOracle.client.player) return;
            playLocalSound((double) p.getX() + 0.5, (double) p.getY() + 0.5, (double) p.getZ() + 0.5, sound, source, volume, pitch, false);
        }
        @Override public BlockState getBlockState(BlockPos p) {
            if (seen != null) seen.add(p.asLong());
            if (set != null) return set.getOrDefault(p, Blocks.AIR.defaultBlockState());
            return walks ? super.getBlockState(p) : place(mode, p.getX(), p.getY(), p.getZ());
        }
        @Override public FluidState getFluidState(BlockPos p) { return walks ? super.getFluidState(p) : getBlockState(p).getFluidState(); }
        @Override public net.minecraft.world.flag.FeatureFlagSet enabledFeatures() { return net.minecraft.world.flag.FeatureFlags.VANILLA_SET; }
        @Override public void setBlocksDirty(BlockPos p, BlockState old, BlockState s) {}
        @Override public int getMaxLocalRawBrightness(BlockPos p) { return 15; }
        @Override public void scheduleTick(BlockPos p, Block b, int delay) {}
        @Override public void scheduleTick(BlockPos p, Fluid f, int delay) {}
        @Override public void addAlwaysVisibleParticle(net.minecraft.core.particles.ParticleOptions o, double x, double y, double z, double dx, double dy, double dz) {}
        @Override public void addDestroyBlockEffect(BlockPos p, BlockState s) {}
        @Override public boolean setBlock(BlockPos p, BlockState s, int flags, int limit) { return true; }
        @Override public void updateNeighborsAt(BlockPos p, Block b, net.minecraft.world.level.redstone.Orientation o) {}
        @Override public <T extends Entity> List<T> getEntitiesOfClass(Class<T> type, AABB box, java.util.function.Predicate<? super T> chosen) { return (List<T>) bodies; }
        @Override public int getHeight(Heightmap.Types type, int x, int z) { return walks ? super.getHeight(type, x, z) : roof(mode, type.ordinal(), x, z); }
        @Override public Biome.Precipitation getPrecipitationAt(BlockPos p) {
            return (PlacesOracle.noise(p.getX() >> 3, 5, p.getZ() >> 3) & 3) == 0 ? Biome.Precipitation.SNOW : Biome.Precipitation.RAIN;
        }
    }

    static BlockState[][] palette, ground;

    static int roof(int mode, int kind, int x, int z) { return mode == 2 ? 60 : 56 + (PlacesOracle.noise(x >> 1, kind, z >> 1) & 15); }

    static BlockState any(BlockState[][] list, int which, int state) {
        BlockState[] own = list[which % list.length];
        return own[state % own.length];
    }

    static BlockState place(int mode, int x, int y, int z) {
        int h = PlacesOracle.noise(x, y, z) >>> 4;
        if (mode == 0) return any(palette, h, h >> 8);
        if (mode == 1) return y >= roof(1, 1, x, z) ? Blocks.AIR.defaultBlockState() : any(ground, h, h >> 8);
        return y >= 60 ? Blocks.AIR.defaultBlockState() : (h & 63) == 0 ? Blocks.STONE.defaultBlockState() : Blocks.SAND.defaultBlockState();
    }

    static <T extends PlayerOracle.World> T level(PlayerOracle.World plain, Class<T> type) throws Exception {
        T level = ShapesOracle.blank(type);
        for (Class<?> c = PlayerOracle.World.class; c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                f.set(level, f.get(plain));
            }
        }
        return level;
    }

    static class Ear extends SoundManager {
        Ear() { super(null); }

        @Override public SoundEngine.PlayResult play(SoundInstance s) {
            try {
                float volume = (Float) PlayerOracle.get(s, "volume"), pitch = (Float) PlayerOracle.get(s, "pitch");
                note(s.getIdentifier().getPath(), s.getSource().ordinal(), volume, pitch, s.getX(), s.getY(), s.getZ(), false, 0);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return null;
        }
    }

    static Method method(Class<?> type, String name) {
        for (Method m : type.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.isBridge()) continue;
            m.setAccessible(true);
            return m;
        }
        throw new IllegalArgumentException(name);
    }

    static final BlockPos AT = new BlockPos(3, 70, -5);

    static void change(Recorder level, BlockState s, RandomSource r) throws Exception {
        Block b = s.getBlock();
        level.set = Map.of(AT, s);
        level.bodies = List.of();
        if (b instanceof DoorBlock door) door.setOpen(null, level, s, AT, !s.getValue(DoorBlock.OPEN));
        if (b instanceof TrapDoorBlock) method(TrapDoorBlock.class, "toggle").invoke(b, s, level, AT, null);
        if (b instanceof FenceGateBlock || b instanceof ComparatorBlock) method(b.getClass(), "useWithoutItem").invoke(b, s, level, AT, PlayerOracle.client.player, null);
        if (b instanceof LeverBlock lever) lever.pull(s, level, AT, null);
        if (b instanceof ButtonBlock) method(ButtonBlock.class, "playSound").invoke(b, null, level, AT, !s.getValue(ButtonBlock.POWERED));
        if (b instanceof BasePressurePlateBlock plate) {
            int signal = (Integer) method(plate.getClass(), "getSignalForState").invoke(plate, s);
            if (signal == 0) level.bodies = List.of(PlayerOracle.client.player);
            method(BasePressurePlateBlock.class, "checkPressed").invoke(plate, null, level, AT, s, signal);
        }
        if (b instanceof AbstractCandleBlock && s.getValue(AbstractCandleBlock.LIT)) AbstractCandleBlock.extinguish(null, s, level, AT);
        if (b instanceof TripWireHookBlock) {
            for (int k = 0; k < 4; k++) {
                method(TripWireHookBlock.class, "emitState").invoke(null, level, AT, (k & 1) != 0, (k & 2) != 0, s.getValue(TripWireHookBlock.ATTACHED), s.getValue(TripWireHookBlock.POWERED));
            }
        }
        if (b instanceof BigDripleafBlock) {
            method(BigDripleafBlock.class, "playTiltSound").invoke(null, level, AT, SoundEvents.BIG_DRIPLEAF_TILT_DOWN);
            method(BigDripleafBlock.class, "playTiltSound").invoke(null, level, AT, SoundEvents.BIG_DRIPLEAF_TILT_UP);
        }
    }

    static void blocks(PrintStream out, PalettedContainerFactory factory) throws Exception {
        Recorder level = level(PlayerOracle.world(factory, new ShapesOracle.Cells(factory, 1, 0), false), Recorder.class);
        PlayerOracle.set(level, "random", RandomSource.create(41));
        Treader p = new Treader(level);
        PlayerOracle.set(PlayerOracle.client, "player", p);
        ViewOracle.put(Minecraft.class, PlayerOracle.client, "soundManager", ShapesOracle.blank(Ear.class));
        PlayerOracle.set(level, "random", RandomSource.create(41));
        LevelEventHandler handler = new LevelEventHandler(PlayerOracle.client, level);
        RandomSource r = level.getRandom();
        Method strike = method(ClientLevel.class, "playBreakingSound");
        for (Block b : BuiltInRegistries.BLOCK) {
            for (BlockState s : b.getStateDefinition().getPossibleStates()) {
                SoundType t = s.getSoundType();
                for (SoundEvent e : new SoundEvent[]{t.getBreakSound(), t.getStepSound(), t.getPlaceSound(), t.getHitSound(), t.getFallSound()}) hash = SoundStage.mix(hash, e.location().getPath().hashCode() & 0xFFFFFFFFL);
                handler.levelEvent(2001, AT, Block.getId(s));
                if (!s.isAir()) strike.invoke(level, AT, s);
                level.playSound(null, AT, t.getPlaceSound(), SoundSource.BLOCKS, (t.getVolume() + 1.0F) / 2.0F, t.getPitch() * 0.8F);
                change(level, s, r);
            }
            out.println("block " + BuiltInRegistries.BLOCK.getKey(b).getPath() + " " + count + " " + Long.toUnsignedString(hash));
        }
        level.set = Map.of(AT, Blocks.COMPOSTER.defaultBlockState());
        for (int type = 1000; type < 1600; type++) {
            if (type == 1010 || type == 1011 || type == 1504) continue;
            for (int data = 0; data < 3; data++) {
                PlayerOracle.set(level, "random", RandomSource.create(type * 3 + data));
                handler.levelEvent(type, AT, data);
            }
            out.println("event " + type + " " + count + " " + Long.toUnsignedString(hash));
        }
    }

    static class Tones extends LegacyRandomSource {
        Tones(long seed) { super(seed); }

        @Override public float nextFloat() { return tones.nextFloat(); }
    }

    static class Treader extends LocalPlayer {
        Treader(Recorder level) throws Exception {
            super(PlayerOracle.client, level, PlayerOracle.connection, null, null, Input.EMPTY, false, null, null);
            input = new KeyboardInput(PlayerOracle.client.options);
            ((List<?>) PlayerOracle.get(this, "ambientSoundHandlers")).clear();
            PlayerOracle.set(this, "random", new Tones(1));
        }

        @Override public GameType gameMode() { return GameType.SURVIVAL; }
        @Override public void onUpdateAbilities() {}
        @Override protected void applyEffectsFromBlocks() {
            ((Recorder) level()).quiet = true;
            super.applyEffectsFromBlocks();
            ((Recorder) level()).quiet = false;
        }
    }

    static final String[] FLOOR = {"amethyst_block", "budding_amethyst", "stone", "hay_block", "honey_block", "red_bed", "slime_block", "powder_snow", "pointed_dripstone", "shelf_mushroom", "straw_bed", "grass_block"};
    static final String[] COVER = {"air", "white_carpet", "moss_carpet", "snow", "vine", "glow_lichen", "leaf_litter", "nether_sprouts", "air", "lily_pad", "rail", "cave_air"};

    static void carpet(ShapesOracle.Cells cells, RandomSource r) {
        BlockState[][] floor = states(FLOOR), cover = states(COVER);
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                int which = (x >> 2) + (z >> 2) * 3;
                cells.put(x, 3, z, any(floor, which, r.nextInt(1 << 20)));
                cells.put(x, 4, z, any(cover, r.nextInt(12), r.nextInt(1 << 20)));
                for (int y = 5; y < 26; y++) cells.put(x, y, z, Blocks.AIR.defaultBlockState());
            }
        }
    }

    static void walk(PrintStream out, PalettedContainerFactory factory, int seed) throws Exception {
        Recorder level = level(PlayerOracle.world(factory, new ShapesOracle.Cells(factory, 100 + seed, 80 + seed % 5 * 60), seed % 3 == 1), Recorder.class);
        level.walks = true;
        if (seed % 2 == 1) carpet(level.cells, RandomSource.create(seed));
        RandomSource r = Oracle.source(false, seed);
        tones = RandomSource.create(seed + 900);
        Treader p = new Treader(level);
        PlayerOracle.set(PlayerOracle.client, "player", p);
        PlayerOracle.client.gameRenderer.mainCamera().setEntity(p);
        p.setPos(0, 1, 0);
        p.setYRot(0.0F);
        p.setXRot(0.0F);
        for (KeyMapping key : PlayerOracle.KEYS) key.setDown(false);
        PlayerOracle.set(p, "autoJumpEnabled", seed % 2 == 0);
        p.getAbilities().mayfly = seed % 4 == 3;
        for (int i = 0; i < 2400; i++) {
            if (i % 120 == 0) {
                double dx = r.nextDouble() * 40.0 - 20.0;
                int dy = r.nextInt(34);
                p.setPos(dx, 1 + dy, r.nextDouble() * 40.0 - 20.0);
                p.getFoodData().setFoodLevel(20);
                if (r.nextInt(3) == 0) p.setDeltaMovement(new Vec3(r.nextDouble() * 2.0 - 1.0, r.nextDouble() * 4.0 - 3.0, r.nextDouble() * 2.0 - 1.0));
            }
            if (r.nextInt(8) == 0) for (int k = 0; k < 7; k++) PlayerOracle.KEYS[k].setDown(PlayerOracle.chance(r, new int[]{75, 12, 20, 20, 40, 25, 40}[k]));
            if (r.nextInt(4) == 0) {
                p.setYRot(p.getYRot() + (r.nextFloat() * 60.0F - 30.0F));
                p.setXRot(r.nextFloat() * 180.0F - 90.0F);
            }
            p.commonTick();
            p.tick();
            if (i % 40 == 39) out.println("steps " + seed + " " + i + " " + count + " " + Long.toUnsignedString(hash));
        }
    }

    static BlockState[][] states(String... names) {
        BlockState[][] all = new BlockState[names.length][];
        for (int i = 0; i < names.length; i++) {
            all[i] = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(names[i])).getStateDefinition().getPossibleStates().toArray(BlockState[]::new);
        }
        return all;
    }

    static final String[] PLANTS = {"firefly_bush", "open_eyeblossom", "closed_eyeblossom", "pale_hanging_moss", "sand", "red_sand", "dead_bush", "short_dry_grass", "tall_dry_grass"};
    static final String[] LIT = {"fire", "soul_fire", "campfire", "soul_campfire", "furnace", "blast_furnace", "smoker", "nether_portal", "respawn_anchor", "bubble_column",
        "candle", "white_candle", "candle_cake", "red_candle_cake", "dried_ghast", "potent_sulfur", "water", "lava"};

    static void stir(PrintStream out, PalettedContainerFactory factory) throws Exception {
        Recorder level = level(PlayerOracle.world(factory, new ShapesOracle.Cells(factory, 1, 0), false), Recorder.class);
        PlayerOracle.set(level, "random", RandomSource.create(77));
        palette = states("fire", "air", "water", "lava", "soul_sand", "pale_moss_block", "pale_oak_log", "pale_oak_leaves", "stone", "air", "air", "cave_air");
        ground = states("sand", "red_sand", "terracotta", "red_terracotta", "sand", "red_sand", "soul_sand", "soul_soil", "stone");
        level.attributes = EnvironmentAttributeSystem.builder().addConstantLayer(EnvironmentAttributes.FIREFLY_BUSH_SOUNDS, v -> true).build();
        RandomSource r = RandomSource.create(5);
        BlockState[][] plants = states(PLANTS), lit = states(LIT);
        for (int i = 0; i < 600000; i++) {
            level.mode = i % 3;
            int which = r.nextInt(1 << 20);
            BlockState s = any(i % 3 == 0 && i % 2 == 0 ? lit : plants, which, r.nextInt(1 << 20));
            if (i % 3 == 2) s = Blocks.SAND.defaultBlockState();
            BlockPos p = new BlockPos(r.nextInt(400) - 200, i % 3 == 2 ? 59 : 54 + r.nextInt(18), r.nextInt(400) - 200);
            RandomSource own = RandomSource.create(i * 7919L);
            s.getBlock().animateTick(s, level, p, own);
            if (!s.getFluidState().isEmpty()) s.getFluidState().animateTick(level, p, own);
            if (i % 5000 == 4999) out.println("stir " + i + " " + count + " " + Long.toUnsignedString(hash));
        }
        level.set = Map.of();
        level.attributes = EnvironmentAttributeSystem.builder().build();
        PlayerOracle.set(PlayerOracle.client, "player", new Treader(level));
        for (int i = 0; i < 5; i++) {
            level.seen = new ArrayList<>();
            level.animateTick(i * 50 - 99, 64, 7 - i * 31);
            long where = 0;
            for (long p : new LinkedHashSet<>(level.seen)) where = SoundStage.mix(where, p);
            level.seen = null;
            out.println("near " + i + " " + Long.toUnsignedString(where));
        }
        level.set = null;
        level.mode = 1;
        ClientLevel.ClientLevelData data = new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false);
        ViewOracle.put(ClientLevel.class, level, "clientLevelData", data);
        ViewOracle.put(Level.class, level, "levelData", data);
        for (int i = 0; i < 6000; i++) {
            if (i % 200 == 0) {
                ViewOracle.option("particles", ParticleStatus.values()[r.nextInt(3)]);
                ViewOracle.option("weatherRadius", 3 + r.nextInt(8));
                PlayerOracle.set(PlayerOracle.client.gameRenderer.mainCamera(), "position", new Vec3(r.nextDouble() * 900.0 - 450.0, 50.0 + r.nextDouble() * 30.0, r.nextDouble() * 900.0 - 450.0));
                level.setRainLevel(r.nextFloat());
            }
            data.setGameTime(i * 3L);
            level.tickWeatherEffects();
            if (i % 100 == 99) out.println("rain " + i + " " + count + " " + Long.toUnsignedString(hash));
        }
    }

    static void dump(PrintStream out, String part, java.nio.file.Path jar) throws Exception {
        ViewOracle.data(jar);
        ViewOracle.prepare();
        Oracle.Terrain t = new Oracle.Terrain(net.minecraft.data.registries.VanillaRegistries.createWorldLookup(), "minecraft:overworld", 7);
        PalettedContainerFactory factory = WorldOracle.writer(t);
        ShapesOracle.warm(factory);
        if (part.equals("blocks")) blocks(out, factory);
        if (part.equals("steps")) for (int seed = 0; seed < 32; seed++) walk(out, factory, seed);
        if (part.equals("nature")) stir(out, factory);
    }
}