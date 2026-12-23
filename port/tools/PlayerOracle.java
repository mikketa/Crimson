// The game's side of parity/player.blood: a real LocalPlayer ticks in a ClientLevel that reads made-up blocks or generated terrain.
// The game only makes them with a window and a connection, so what they hold is allocated without its constructor and given the few fields
// that movement reads. Keys go through the game's own KeyboardInput. Sounds, particles, splashes and fall damage are silenced.
import com.mojang.authlib.GameProfile;
import java.lang.reflect.Field;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.client.*;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.player.*;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.*;
import net.minecraft.client.tutorial.Tutorial;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.*;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.attribute.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

public class PlayerOracle {
    static final KeyMapping[] KEYS = new KeyMapping[7];
    static Minecraft client;
    static ClientPacketListener connection;

    static long mix(long hash, long value) { return hash * 31 + value; }

    static long mix(long hash, double value) { return mix(hash, Double.doubleToRawLongBits(value)); }

    static Field field(Class<?> type, String name) throws Exception {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!f.getName().equals(name)) continue;
                f.setAccessible(true);
                return f;
            }
        }
        throw new NoSuchFieldException(name);
    }

    static <T> T set(T object, String name, Object value) throws Exception {
        field(object.getClass(), name).set(object, value);
        return object;
    }

    static Object get(Object object, String name) throws Exception { return field(object.getClass(), name).get(object); }

    static class World extends ClientLevel {
        ShapesOracle.Cells cells;
        EnvironmentAttributeSystem attributes;
        Map<ProtoChunk, LevelChunk> loaded;
        LevelChunk missing;
        WorldBorder border;

        World() { super(null, null, null, null, 0, 0, null, false, 0, 0); }

        @Override public BlockState getBlockState(BlockPos p) { return cells.getBlockState(p); }
        @Override public FluidState getFluidState(BlockPos p) { return cells.getFluidState(p); }
        @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean load) {
            ProtoChunk chunk = cells.chunk(x, z);
            return chunk != null ? loaded.get(chunk) : load ? missing : null;
        }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return cells.chunk(x, z); }
        @Override public boolean hasChunk(int x, int z) { return cells.chunk(x, z) != null; }
        @Override public int getMinY() { return cells.getMinY(); }
        @Override public int getHeight() { return cells.getHeight(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public EnvironmentAttributeSystem environmentAttributes() { return attributes; }
        @Override public List<Entity> getEntities(Entity except, AABB box, Predicate<? super Entity> selector) { return List.of(); }
        @Override public List<Entity> getPushableEntities(Entity pusher, AABB box) { return List.of(); }
        @Override public List<VoxelShape> getEntityCollisions(Entity source, AABB box) { return List.of(); }
        @Override public boolean isRainingAt(BlockPos p) { return false; }
        @Override public void addParticle(ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {}
        @Override public void playLocalSound(double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch, boolean delay) {}
        @Override public void playSound(Entity except, double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch) {}
        @Override public void playSound(Entity except, BlockPos pos, SoundEvent sound, SoundSource source, float volume, float pitch) {}
        @Override public void levelEvent(Entity source, int type, BlockPos pos, int data) {}
        @Override public void gameEvent(Holder<GameEvent> event, Vec3 pos, GameEvent.Context context) {}
    }

    static class Silence extends SoundManager {
        Silence() { super(null); }

        @Override public SoundEngine.PlayResult play(SoundInstance sound) { return null; }
    }

    static class Walker extends LocalPlayer {
        Walker(World level) throws Exception {
            super(client, level, PlayerOracle.connection, null, null, Input.EMPTY, false, null, null);
            input = new KeyboardInput(client.options);
            ((List<?>) PlayerOracle.get(this, "ambientSoundHandlers")).clear();
        }

        @Override public GameType gameMode() { return GameType.SURVIVAL; }
        @Override public void onUpdateAbilities() {}
        @Override public void playSound(SoundEvent sound, float volume, float pitch) {}
        @Override protected void doWaterSplashEffect() {}
        @Override public boolean causeFallDamage(double distance, float modifier, DamageSource source) { return false; }
    }

    static void prepare() throws Exception {
        ShapesOracle.bindFluids();
        for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
            for (Object holder : registry.listElements().toList()) if (get(holder, "tags") == null) ShapesOracle.bind((Holder.Reference<?>) holder, List.of());
        }
        Options options = ShapesOracle.blank(Options.class);
        String[] names = {"keyUp", "keyDown", "keyLeft", "keyRight", "keyJump", "keyShift", "keySprint"};
        for (int i = 0; i < 7; i++) set(options, names[i], KEYS[i] = ShapesOracle.blank(KeyMapping.class));
        set(options, "sprintWindow", set(ShapesOracle.blank(OptionInstance.class), "value", 7));
        client = ShapesOracle.blank(Minecraft.class);
        set(client, "options", options);
        set(client, "gameRenderer", set(ShapesOracle.blank(GameRenderer.class), "mainCamera", ShapesOracle.blank(Camera.class)));
        set(client, "gui", ShapesOracle.blank(Gui.class));
        set(client, "soundManager", ShapesOracle.blank(Silence.class));
        set(client, "tutorial", ShapesOracle.blank(Tutorial.class));
        set(client, "gameMode", set(ShapesOracle.blank(MultiPlayerGameMode.class), "localPlayerMode", GameType.SURVIVAL));
        connection = ShapesOracle.blank(ClientPacketListener.class);
        set(connection, "localGameProfile", new GameProfile(new UUID(0, 0), "Player"));
        set(connection, "clientLoaded", true);
    }

    static LevelChunk full(ShapesOracle.Cells cells, LevelChunkSection[] sections) throws Exception {
        return set(set(ShapesOracle.blank(LevelChunk.class), "sections", sections), "levelHeightAccessor", cells);
    }

    static World world(PalettedContainerFactory factory, ShapesOracle.Cells cells, boolean fastLava) throws Exception {
        World w = ShapesOracle.blank(World.class);
        w.cells = cells;
        w.loaded = new IdentityHashMap<>();
        for (ProtoChunk chunk : cells.chunks) w.loaded.put(chunk, full(cells, chunk.getSections()));
        w.missing = full(cells, new ProtoChunk(ChunkPos.ZERO, UpgradeData.EMPTY, cells, factory, null).getSections());
        w.border = new WorldBorder();
        w.attributes = EnvironmentAttributeSystem.builder().addConstantLayer(EnvironmentAttributes.FAST_LAVA, v -> fastLava).build();
        set(w, "random", RandomSource.create(0));
        set(w, "isClientSide", true);
        set(w, "minecraft", client);
        set(w, "damageSources", ShapesOracle.blank(DamageSources.class));
        return w;
    }

    static void rules(ShapesOracle.Cells c) {
        long traits = 0;
        for (int i = 0; i < Block.BLOCK_STATE_REGISTRY.size(); i++) {
            BlockState s = Block.stateById(i);
            Block b = s.getBlock();
            for (float v : new float[]{b.getFriction(), b.getSpeedFactor(), b.getJumpFactor(), b.getBounceRestitution()}) traits = mix(traits, Float.floatToRawIntBits(v) & 0xFFFFFFFFL);
            traits = mix(traits, s.isSuffocating(c, BlockPos.ZERO) ? 1 : 0);
            if (i % 100 == 99) Oracle.line("footing", traits);
        }
        Oracle.line("footing", traits);
    }

    static boolean chance(RandomSource r, int percent) { return r.nextInt(100) < percent; }

    static void walk(PalettedContainerFactory factory, ShapesOracle.Cells cells, long seed, int x, int z, int floor, int height) throws Exception {
        RandomSource r = Oracle.source(false, seed);
        Walker p = new Walker(world(factory, cells, seed % 3 == 1));
        set(client, "player", p);
        client.gameRenderer.mainCamera().setEntity(p);
        p.setPos(x, floor, z);
        p.setYRot(0.0F);
        p.setXRot(0.0F);
        for (KeyMapping key : KEYS) key.setDown(false);
        set(p, "autoJumpEnabled", seed % 2 == 0);
        p.getAbilities().mayfly = seed % 4 == 3;
        Field crouching = field(LocalPlayer.class, "crouching"), underwater = field(Player.class, "wasUnderwater"), stuck = field(Entity.class, "stuckSpeedMultiplier");
        Field empty = field(Entity.class, "onGroundNoBlocks"), jumpDelay = field(LivingEntity.class, "noJumpDelay"), sprintTime = field(LocalPlayer.class, "sprintTriggerTime");
        Field flyTime = field(Player.class, "jumpTriggerTime"), autoJump = field(LocalPlayer.class, "autoJumpTime");
        long motion = 0, state = 0, aims = 0;
        for (int i = 0; i < 2400; i++) {
            if (i % 120 == 0) {
                double dx = r.nextDouble() * 40.0 - 20.0;
                int dy = r.nextInt(height);
                double dz = r.nextDouble() * 40.0 - 20.0;
                if (r.nextInt(4) == 0) dx = dz = (double) (r.nextInt(80) - 40) / 2.0;
                p.setPos((double) x + dx, floor + dy, (double) z + dz);
                p.getFoodData().setFoodLevel(r.nextInt(8) != 0 ? 20 : 0);
                if (r.nextInt(3) == 0) {
                    double push = r.nextInt(3) == 0 ? 3.0 : 1.0;
                    p.setDeltaMovement(new Vec3(r.nextDouble() * 2.0 - 1.0, r.nextDouble() * 4.0 - 3.0, r.nextDouble() * 2.0 - 1.0).scale(push));
                }
            }
            if (r.nextInt(8) == 0) for (int k = 0; k < 7; k++) KEYS[k].setDown(chance(r, new int[]{75, 12, 20, 20, 40, 25, 40}[k]));
            if (r.nextInt(4) == 0) {
                p.setYRot(p.getYRot() + (r.nextFloat() * 60.0F - 30.0F));
                p.setXRot(r.nextFloat() * 180.0F - 90.0F);
            }
            if (r.nextInt(60) == 0) p.setYRot(r.nextInt(8) * 45);
            p.commonTick();
            p.tick();
            Vec3 at = p.position(), v = p.getDeltaMovement(), s = (Vec3) stuck.get(p);
            for (double d : new double[]{at.x, at.y, at.z, v.x, v.y, v.z}) motion = mix(motion, d);
            state = mix(mix(mix(state, p.fallDistance), p.getFluidHeight(net.minecraft.tags.FluidTags.WATER)), p.getFluidHeight(net.minecraft.tags.FluidTags.LAVA));
            state = mix(mix(mix(state, s.x), s.y), s.z);
            long bits = p.getPose().ordinal();
            for (boolean f : new boolean[]{
                p.onGround(), p.horizontalCollision, p.minorHorizontalCollision, p.verticalCollision, p.isSprinting(), p.isSwimming(), crouching.getBoolean(p),
                p.getAbilities().flying, p.isJumping(), underwater.getBoolean(p), p.isEyeInFluid(net.minecraft.tags.FluidTags.WATER),
                p.isEyeInFluid(net.minecraft.tags.FluidTags.LAVA), empty.getBoolean(p)}) bits = bits * 2 + (f ? 1 : 0);
            state = mix(state, bits);
            for (Field f : new Field[]{jumpDelay, sprintTime, flyTime, autoJump}) state = mix(state, f.getInt(p) & 0xFFFFFFFFL);
            for (float f : new float[]{p.xxa, p.zza}) state = mix(state, Float.floatToRawIntBits(f) & 0xFFFFFFFFL);
            state = mix(mix(state, p.getEyeY()), p.getBoundingBox().maxY);
            if (p.mainSupportingBlockPos.isPresent()) {
                BlockPos b = p.mainSupportingBlockPos.get();
                for (int c : new int[]{b.getX(), b.getY(), b.getZ()}) state = mix(state, c & 0xFFFFFFFFL);
            }
            if (i % 8 == 0) {
                Vec3 eye = p.getEyePosition(), aim = eye.add(Vec3.directionFromRotation(p.getXRot(), p.getYRot()).scale(4.5));
                aims = ShapesOracle.hit(aims, p.level().clip(new ClipContext(eye, aim, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p)));
            }
            if (i % 40 == 39) {
                Oracle.line("player_motion", motion);
                Oracle.line("player_state", state);
                Oracle.line("player_aims", aims);
            }
        }
    }

    static void dump(HolderLookup.Provider lookup) throws Exception {
        prepare();
        Oracle.Terrain t = new Oracle.Terrain(lookup, "minecraft:overworld", 7);
        PalettedContainerFactory factory = WorldOracle.writer(t);
        ShapesOracle.warm(factory);
        rules(new ShapesOracle.Cells(factory, 0, 0));
        for (int seed = 0; seed < 48; seed++) walk(factory, new ShapesOracle.Cells(factory, 100 + seed, 80 + seed % 5 * 60), seed, 0, 0, 1, 34);
        RandomSource r = Oracle.source(false, 7);
        for (int seed = 0; seed < 12; seed++) {
            int x = r.nextInt(2000) - 1000, z = r.nextInt(2000) - 1000;
            ProtoChunk[] chunks = new ProtoChunk[9];
            for (int i = 0; i < 9; i++) {
                t.fill(x + i % 3, z + i / 3);
                chunks[i] = t.chunk;
            }
            walk(factory, new ShapesOracle.Cells(chunks[0], chunks, x, z, 3, false), 1000 + seed, x * 16 + 24, z * 16 + 24, 20, 90);
        }
    }
}
