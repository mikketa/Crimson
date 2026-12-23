// The game's side of the hall in parity/sound.blood: the real Minecraft.startAttack, startUseItem and continueAttack, a real LocalPlayer that walks, the real
// level events, music, ambience and SoundEngine, in the order of Minecraft.tick. The client guesses what it does in its own view of the world, then the
// server of PlayOracle, whose packets come straight back, does it for good. What is written is every sound that starts, how many are alive, and what the randoms would say next.
// Beyond the four by four chunks of the arena, and below its floor, the client sees only air. The particles of levers and gravel, which the port leaves out, do not move the random.
// The game draws the seeds of sounds and particles from the same randoms: here each phase of the tick has its own, as in the port.
import com.mojang.blaze3d.audio.Channel;
import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFutureListener;
import java.io.PrintStream;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.client.*;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.player.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.*;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.attribute.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.VoxelShape;

class HallOracle extends PlayOracle {
    static final String[] GROUND = {
        "stone", "oak_planks", "grass_block", "sand", "gravel", "white_wool", "red_sand", "dirt", "glass", "iron_block", "netherrack", "soul_sand",
        "snow_block", "mud", "honey_block", "amethyst_block"};
    static final String[] THINGS = {
        "oak_fence_gate", "oak_trapdoor", "stone", "oak_planks", "glass", "white_wool", "candle", "glowstone", "lever", "stone_button", "oak_button", "oak_door",
        "bamboo_door", "cherry_trapdoor", "crimson_fence_gate", "redstone_lamp", "snow", "short_grass", "torch", "white_carpet", "redstone_block",
        "copper_bulb", "soul_campfire", "red_candle", "iron_door", "iron_trapdoor"};
    static final String[] TOOLS = {"air", "stone_pickaxe", "iron_pickaxe", "diamond_pickaxe", "netherite_pickaxe", "golden_pickaxe", "wooden_pickaxe", "iron_sword"};
    static final String[] HELD = {
        "air", "stone", "oak_planks", "oak_slab", "snow", "candle", "torch", "sand", "oak_door", "oak_fence", "stone_button", "lever", "white_carpet",
        "oak_trapdoor", "glass", "sea_pickle", "red_bed", "sunflower"};

    static final RandomSource junk = RandomSource.create(1), steps = RandomSource.create(5), around = RandomSource.create(5);
    static RandomSource own = junk;
    static final LevelChunk[] chunks = new LevelChunk[16];
    static boolean moving, late, hushed;
    static View view;
    static Body body;
    static SoundStage.Desk desk;
    static final Map<BlockPos, BlockState> guessed = new HashMap<>();
    static final List<SoundInstance> begun = new ArrayList<>();
    static final Set<SoundInstance> lateOnes = Collections.newSetFromMap(new IdentityHashMap<>());

    static void phase(RandomSource drawn, RandomSource seeds) throws Exception {
        PlayerOracle.set(view, "random", drawn);
        PlayerOracle.set(view, "soundSeedGenerator", seeds);
        own = seeds;
    }

    static boolean inside(int x, int z) { return x >= -2 && x < 2 && z >= -2 && z < 2; }

    static class Listening extends SoundStage.Desk {
        @Override public SoundEngine.PlayResult play(SoundInstance sound) {
            if (hushed) return SoundEngine.PlayResult.NOT_STARTED;
            SoundEngine.PlayResult result = super.play(sound);
            if (result != SoundEngine.PlayResult.NOT_STARTED) {
                begun.add(sound);
                if (late) lateOnes.add(sound);
            }
            return result;
        }
    }

    static class View extends ClientLevel {
        EnvironmentAttributeSystem attributes;
        Method strike, sound;
        RandomSource stirred;
        java.util.concurrent.atomic.AtomicLong drawn;

        View() { super(null, null, null, null, 0, 0, null, false, 0, 0); }

        void tell(double x, double y, double z, SoundEvent event, SoundSource source, float volume, float pitch, boolean delay) {
            try {
                sound.invoke(this, x, y, z, event, source, volume, pitch, delay, own.nextLong());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override public BlockState getBlockState(BlockPos p) {
            BlockState guess = guessed.isEmpty() ? null : guessed.get(p);
            if (guess != null) return guess;
            int x = p.getX() >> 4, z = p.getZ() >> 4;
            return p.getY() >= ARENA.getY() - 12 && inside(x, z) ? chunks[(z + 2) * 4 + x + 2].getBlockState(p) : Blocks.AIR.defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override public boolean setBlock(BlockPos p, BlockState state, int flags, int limit) {
            guessed.put(p.immutable(), state);
            return true;
        }
        @Override public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean load) { return level.getChunk(x, z, status, load); }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return level.getChunkForCollisions(x, z); }
        @Override public boolean hasChunk(int x, int z) { return inside(x, z); }
        @Override public int getMinY() { return level.getMinY(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getHeight(Heightmap.Types type, int x, int z) { return inside(x >> 4, z >> 4) ? level.getHeight(type, x, z) : getMinY(); }
        @Override public LevelLightEngine getLightEngine() { return light; }
        @Override public int getBrightness(LightLayer layer, BlockPos p) { return light.getLayerListener(layer).getLightValue(p); }
        @Override public WorldBorder getWorldBorder() { return level.getWorldBorder(); }
        @Override public FeatureFlagSet enabledFeatures() { return level.enabledFeatures(); }
        @Override public RegistryAccess registryAccess() { return level.registryAccess(); }
        @Override public BiomeManager getBiomeManager() { return level.getBiomeManager(); }
        @Override public int getSeaLevel() { return level.getSeaLevel(); }
        @Override public EnvironmentAttributeSystem environmentAttributes() { return attributes; }
        @Override public List<Entity> getEntities(Entity except, AABB box, Predicate<? super Entity> chosen) { return moving ? List.of() : level.getEntities(except, box, chosen); }
        @Override public List<Entity> getPushableEntities(Entity pusher, AABB box) { return List.of(); }
        @Override public List<VoxelShape> getEntityCollisions(Entity source, AABB box) { return List.of(); }
        @Override public boolean isRainingAt(BlockPos p) { return false; }
        @Override public void destroyBlockProgress(int id, BlockPos p, int progress) {}
        @Override public void addDestroyBlockEffect(BlockPos p, BlockState state) {}
        @Override public void setBlocksDirty(BlockPos p, BlockState old, BlockState now) {}
        @Override public void updateNeighborsAt(BlockPos p, Block block, net.minecraft.world.level.redstone.Orientation orientation) {}
        @Override public void scheduleTick(BlockPos p, Block block, int delay) {}
        @Override public void scheduleTick(BlockPos p, Fluid fluid, int delay) {}
        @Override public void addParticle(ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {}
        @Override public void addAlwaysVisibleParticle(ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {}
        @Override public void gameEvent(Holder<net.minecraft.world.level.gameevent.GameEvent> event, Vec3 p, net.minecraft.world.level.gameevent.GameEvent.Context context) {}
        @Override public void addBreakingBlockEffects(BlockPos p, Direction side, boolean heard) {
            try {
                if (heard && !getBlockState(p).isAir()) strike.invoke(this, p, getBlockState(p));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        @Override public void playLocalSound(double x, double y, double z, SoundEvent event, SoundSource source, float volume, float pitch, boolean delay) {
            tell(x, y, z, event, source, volume, pitch, delay);
        }
        @Override public void playPlayerSound(SoundEvent event, SoundSource source, float volume, float pitch) {
            desk.play(new EntityBoundSoundInstance(event, source, volume, pitch, body, own.nextLong()));
        }
        @Override public int getClientLeafTintColor(BlockPos p) { return 0; }
        @Override public void animateTick(int x, int y, int z) {
            stirred = RandomSource.create(steps.nextLong());
            try {
                drawn = (java.util.concurrent.atomic.AtomicLong) PlayerOracle.get(stirred, "seed");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            super.animateTick(x, y, z);
        }
        @Override public void doAnimateTick(int x, int y, int z, int r, RandomSource shared, Block marked, BlockPos.MutableBlockPos p) {
            long before = drawn.get();
            super.doAnimateTick(x, y, z, r, stirred, marked, p);
            Block block = getBlockState(p).getBlock();
            if (block instanceof LeverBlock || block == Blocks.GRAVEL) drawn.set(before);
        }
    }

    static class Chunks extends ClientChunkCache {
        Chunks() { super(null, 0); }

        @Override public boolean hasChunk(int x, int z) { return inside(x, z); }
    }

    static class Models extends net.minecraft.client.renderer.item.ItemModelResolver {
        Models() { super(null); }

        @Override public boolean shouldPlaySwapAnimation(ItemStack stack) { return false; }
    }

    static class Body extends LocalPlayer {
        Body(ClientPacketListener wire) throws Exception {
            super(PlayerOracle.client, view, wire, null, null, Input.EMPTY, false, null, null);
            input = new KeyboardInput(PlayerOracle.client.options);
            PlayerOracle.set(this, "random", new HeardOracle.Tones(1));
            ViewOracle.put(Player.class, this, "abilities", player.getAbilities());
            List<AmbientSoundHandler> handlers = (List<AmbientSoundHandler>) PlayerOracle.get(this, "ambientSoundHandlers");
            handlers.replaceAll(handler -> () -> {
                try {
                    phase(around, around);
                    handler.tick();
                    phase(junk, steps);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        }

        @Override public GameType gameMode() { return player.gameMode(); }
        @Override public void onUpdateAbilities() {}
        @Override public ItemStack getItemInHand(InteractionHand hand) { return player.getItemInHand(hand).copy(); }
        @Override public void setItemInHand(InteractionHand hand, ItemStack stack) {}
        @Override public ItemStack getMainHandItem() { return player.getMainHandItem().copy(); }
        @Override public ItemStack getOffhandItem() { return player.getOffhandItem().copy(); }
        @Override public Abilities getAbilities() { return player.getAbilities(); }
        @Override public Inventory getInventory() { return player.getInventory(); }
        @Override public float getDestroySpeed(BlockState state) { return player.getDestroySpeed(state); }
        @Override public boolean hasCorrectToolForDrops(BlockState state) { return player.hasCorrectToolForDrops(state); }
        @Override public boolean canUseGameMasterBlocks() { return player.canUseGameMasterBlocks(); }
        @Override public boolean blockActionRestricted(Level level, BlockPos p, GameType type) { return false; }
        @Override public boolean cannotAttackWithItem(ItemStack stack, int tolerance) { return false; }
        @Override public double blockInteractionRange() { return player.blockInteractionRange(); }
        @Override public boolean swing(InteractionHand hand, net.minecraft.world.item.component.SwingAnimation animation, boolean sent) { return true; }
        @Override public void itemUsed(InteractionHand hand) {}
        @Override public void resetAttackStrengthTicker() {}
        @Override protected void applyEffectsFromBlocks() {
            try {
                phase(junk, junk);
                hushed = true;
                super.applyEffectsFromBlocks();
                hushed = false;
                phase(junk, steps);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    static class Wire extends ClientPacketListener {
        Wire() { super(null, null, null); }

        @Override public boolean isFeatureEnabled(FeatureFlagSet wanted) { return true; }
        @Override public void send(Packet<?> packet) {
            Map<BlockPos, BlockState> kept = new HashMap<>(guessed);
            guessed.clear();
            if (packet instanceof ServerboundPlayerActionPacket action) {
                player.gameMode.handleBlockBreakAction(action.getPos(), action.getAction(), action.getDirection(), level.getMaxY(), action.getSequence());
            } else if (packet instanceof ServerboundUseItemOnPacket use) {
                if (!player.isWithinBlockInteractionRange(use.hitResult().getBlockPos(), 1.0)) return;
                player.gameMode.useItemOn(player, level, player.getItemInHand(use.hand()), use.hand(), use.hitResult());
                if (player.containerMenu != player.inventoryMenu) player.containerMenu = player.inventoryMenu;
            } else if (packet instanceof ServerboundUseItemPacket use) {
                player.gameMode.useItem(player, level, player.getItemInHand(use.hand()), use.hand());
            } else guessed.putAll(kept);
        }
    }

    static void hear(Packet<?> packet) {
        if (body == null) return;
        if (packet instanceof ClientboundSoundPacket s) {
            view.playSeededSound(body, s.getX(), s.getY(), s.getZ(), s.getSound(), s.getSource(), s.getVolume(), s.getPitch(), s.getSeed());
        } else if (packet instanceof ClientboundLevelEventPacket e) {
            if (e.isGlobalEvent()) view.globalLevelEvent(e.getType(), e.getPos(), e.getData());
            else view.levelEvent(null, e.getType(), e.getPos(), e.getData());
        } else if (packet instanceof ClientboundSoundEntityPacket) throw new IllegalStateException("a sound that follows an entity");
    }

    static void open(PrintStream out, String assets, String index, WorldOracle.Server server) throws Exception {
        PlayOracle.open(server);
        ViewOracle.prepare();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(new UUID(1, 2), "player"), false);
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override public void send(Packet<?> packet) { hear(packet); }
            @Override public void send(Packet<?> packet, ChannelFutureListener listener) { hear(packet); }
        };
        ((List<ServerPlayer>) PlayerOracle.field(PlayerList.class, "players").get(server.getPlayerList())).add(player);
        stand.discard();
        stand = new ArmorStand(level, 0, 250, 0) {
            @Override protected AABB makeBoundingBox(Vec3 at) { return body == null ? super.makeBoundingBox(at) : body.getBoundingBox(); }
        };
        level.addFreshEntity(stand);
        Minecraft client = PlayerOracle.client;
        ViewOracle.put(Options.class, client.options, "soundSourceVolumes", PlayerOracle.get(SoundStage.options(), "soundSourceVolumes"));
        SoundStage.Desk plain = SoundStage.desk(SoundStage.registry(assets, index), client.options, 5);
        desk = ShapesOracle.blank(Listening.class);
        for (String name : new String[]{"engine", "seeds", "plays"}) ViewOracle.put(SoundStage.Desk.class, desk, name, PlayerOracle.get(plain, name));
        for (String name : new String[]{"registry", "soundEngine"}) ViewOracle.put(SoundManager.class, desk, name, PlayerOracle.get(plain, name));
        PlayerOracle.set(desk.engine, "soundManager", desk);
        ViewOracle.put(Minecraft.class, client, "soundManager", desk);
        ViewOracle.put(Minecraft.class, client, "itemModelResolver", ShapesOracle.blank(Models.class));
        for (int i = 0; i < 16; i++) chunks[i] = level.getChunk((i & 3) - 2, (i >> 2) - 2);
        view = ShapesOracle.blank(View.class);
        view.strike = HeardOracle.method(ClientLevel.class, "playBreakingSound");
        view.sound = ClientLevel.class.getDeclaredMethod("playSound", double.class, double.class, double.class, SoundEvent.class, SoundSource.class, float.class, float.class, boolean.class, long.class);
        view.sound.setAccessible(true);
        Wire wire = ShapesOracle.blank(Wire.class);
        PlayerOracle.set(wire, "localGameProfile", new GameProfile(new UUID(0, 0), "Player"));
        PlayerOracle.set(wire, "clientLoaded", true);
        ViewOracle.put(ClientPacketListener.class, wire, "clockManager", new ClientClockManager());
        for (Map.Entry<String, Object> part : Map.of("minecraft", client, "blockStatePredictionHandler", new BlockStatePredictionHandler(), "connection", wire,
            "levelEventHandler", new LevelEventHandler(client, view), "chunkSource", ShapesOracle.blank(Chunks.class), "tickRateManager", new TickRateManager()).entrySet()) PlayerOracle.set(view, part.getKey(), part.getValue());
        PlayerOracle.set(view, "isClientSide", true);
        PlayerOracle.set(view, "damageSources", level.damageSources());
        PlayerOracle.set(view, "dimensionTypeRegistration", level.dimensionTypeRegistration());
        ViewOracle.put(Level.class, view, "dimension", Level.OVERWORLD);
        ClientLevel.ClientLevelData data = new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, false);
        ViewOracle.put(ClientLevel.class, view, "clientLevelData", data);
        ViewOracle.put(Level.class, view, "levelData", data);
        view.attributes = EnvironmentAttributeSystem.builder().addDefaultLayers(view).build();
        HeardOracle.tones = steps;
        phase(around, around);
        PlayerOracle.set(client, "level", view);
        body = new Body(wire);
        body.setId(1 << 20);
        PlayerOracle.set(client, "player", body);
        Camera camera = new Camera();
        ViewOracle.put(GameRenderer.class, client.gameRenderer, "mainCamera", camera);
        camera.setEntity(body);
        ViewOracle.option("musicFrequency", MusicManager.MusicFrequency.DEFAULT);
        PlayerOracle.set(body, "autoJumpEnabled", false);
        ViewOracle.option("particles", ParticleStatus.ALL);
        ViewOracle.option("weatherRadius", 10);
        ViewOracle.put(Gui.class, client.gui, "toastManager", ShapesOracle.blank(PlacesOracle.Toasts.class));
        ViewOracle.put(Gui.class, client.gui, "screen", null);
        PlacesOracle.bosses(client, false);
        play(out, client, wire, camera, data);
    }

    static BlockState dry(BlockState state) { return state.hasProperty(BlockStateProperties.WATERLOGGED) ? state.setValue(BlockStateProperties.WATERLOGGED, false) : state; }

    static String pick(String[] names) { return names[random.nextInt(names.length)]; }

    static void furnish(BlockPos center) {
        clear(center, 9);
        for (int z = -6; z <= 6; z++) for (int x = -6; x <= 6; x++) level.setBlock(center.offset(x, -2, z), Blocks.STONE.defaultBlockState(), QUIET);
        for (int z = -6; z <= 6; z += 2) for (int x = -6; x <= 6; x += 2) {
            BlockState ground = block(pick(GROUND)).defaultBlockState();
            for (int i = 0; i < 4; i++) level.setBlock(center.offset(x + (i & 1), -1, z + (i >> 1)), ground, QUIET);
        }
        for (int z = -6; z <= 6; z++) for (int x = -6; x <= 6; x++) {
            if (random.nextInt(5) != 0) continue;
            Block block = block(pick(THINGS));
            BlockState state = random.nextBoolean() ? dry(anyState(block)) : block.defaultBlockState();
            BlockPos p = center.offset(x, 0, z);
            if (block instanceof DoorBlock) {
                level.setBlock(p, state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), QUIET);
                level.setBlock(p.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), QUIET);
            } else level.setBlock(p, state, QUIET);
        }
    }

    static void follow() {
        player.setPos(body.position());
        player.setYRot(body.getYRot());
        player.setYHeadRot(body.getYRot());
        player.setXRot(body.getXRot());
        player.setOldPosAndRot();
        player.setShiftKeyDown(body.isShiftKeyDown());
        player.setPose(body.getPose());
        player.setOnGround(body.onGround());
        stand.setPos(player.position());
    }

    static int peek(RandomSource r) throws Exception {
        var seed = (java.util.concurrent.atomic.AtomicLong) PlayerOracle.get(r, "seed");
        long kept = seed.get();
        int v = r.nextInt();
        seed.set(kept);
        return v;
    }

    static String told(SoundInstance s) {
        String name = s.getIdentifier().getPath();
        long hash = 0;
        for (double v : new double[]{s.getX(), s.getY(), s.getZ()}) hash = SoundStage.mix(hash, Double.doubleToRawLongBits(v));
        try {
            float volume = (Float) PlayerOracle.get(s, "volume"), pitch = (Float) PlayerOracle.get(s, "pitch");
            String high = name.endsWith(".open") || name.endsWith(".close") ? "~" : Integer.toUnsignedString(Float.floatToRawIntBits(pitch));
            return name + ":" + s.getSource().ordinal() + ":" + Integer.toUnsignedString(Float.floatToRawIntBits(volume)) + ":" + high + ":" + Long.toUnsignedString(hash) + (lateOnes.contains(s) ? "+" : "");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void play(PrintStream out, Minecraft client, Wire wire, Camera camera, ClientLevel.ClientLevelData data) throws Exception {
        Method reach = LocalPlayer.class.getDeclaredMethod("filterHitResult", HitResult.class, Vec3.class, double.class);
        reach.setAccessible(true);
        Method attack = MiningOracle.button("startAttack"), use = MiningOracle.button("startUseItem"), keep = MiningOracle.button("continueAttack", boolean.class);
        Field missed = field(Minecraft.class, "missTime"), waits = field(Minecraft.class, "rightClickDelay");
        MusicManager music = new MusicManager(client);
        PlayerOracle.set(music, "random", RandomSource.create(5));
        Map<Long, Integer> born = new HashMap<>();
        random = new XoroshiroRandomSource(1008);
        time = 0;
        int now = 0;
        out.println("biome " + level.getBiome(ARENA).unwrapKey().orElseThrow().identifier());
        for (int n = 0; n < 30; n++) {
            BlockPos center = somewhere();
            furnish(center);
            light.runLightUpdates();
            creative(random.nextInt(4) == 0);
            player.getAbilities().flying = false;
            player.getInventory().clearContent();
            player.getInventory().setSelectedSlot(0);
            player.getInventory().setItem(0, new ItemStack(item(pick(TOOLS))));
            for (int slot = 1; slot < 4; slot++) {
                Item item = item(pick(HELD));
                if (item != Items.AIR) player.getInventory().setItem(slot, new ItemStack(item, item.getDefaultMaxStackSize()));
            }
            body.setPos(center.getX() + 0.5, center.getY() + 1.0 + random.nextInt(8), center.getZ() + 0.5);
            body.setDeltaMovement(Vec3.ZERO);
            view.setRainLevel(random.nextInt(3) == 0 ? 1.0F : 0.0F);
            MultiPlayerGameMode mode = new MultiPlayerGameMode(client, wire);
            mode.setLocalMode(player.gameMode.getGameModeForPlayer(), null);
            PlayerOracle.set(client, "gameMode", mode);
            around.setSeed(n);
            steps.setSeed(n);
            for (Channel c : Channel.LIVE) c.state = Channel.STOPPED;
            missed.setInt(client, 0);
            waits.setInt(client, 0);
            for (String name : new String[]{"isDestroyingBlock", "hasDelayedDestroy"}) field(ServerPlayerGameMode.class, name).setBoolean(player.gameMode, false);
            field(ServerPlayerGameMode.class, "lastSentState").setInt(player.gameMode, -1);
            field(ServerPlayerGameMode.class, "gameTicks").setInt(player.gameMode, 0);
            boolean digging = false, using = false;
            for (int k = 0; k < 160; k++, now++) {
                if (random.nextInt(12) == 0) for (int i = 0; i < 7; i++) PlayerOracle.KEYS[i].setDown(random.nextInt(100) < new int[]{35, 12, 15, 15, 15, 20, 20}[i]);
                if (random.nextInt(8) == 0) body.setYRot((random.nextInt(24) - 12) * 15.0F);
                if (random.nextInt(8) == 0) body.setXRot(random.nextInt(8) * 10.0F);
                if (random.nextInt(12) == 0) player.getInventory().setSelectedSlot(random.nextInt(4));
                if (random.nextInt(10) == 0) digging = random.nextInt(3) != 0;
                if (random.nextInt(16) == 0) using = random.nextInt(4) == 0;
                boolean struck = random.nextInt(12) == 0, used = random.nextInt(8) == 0, instant = false;
                if (body.getY() < center.getY() - 11) body.setPos(center.getX() + 0.5, center.getY() + 1.0, center.getZ() + 0.5);
                begun.clear();
                lateOnes.clear();
                late = moving = false;
                follow();
                seed();
                phase(junk, junk);
                camera.attributeProbe().tick(view, camera.position());
                if (waits.getInt(client) > 0) waits.setInt(client, waits.getInt(client) - 1);
                client.hitResult = (HitResult) reach.invoke(null, body.pick(player.blockInteractionRange(), 1.0F, false), body.getEyePosition(1.0F), player.blockInteractionRange());
                if (struck) instant = (boolean) attack.invoke(client);
                if (used) use.invoke(client);
                if (using && waits.getInt(client) == 0) use.invoke(client);
                keep.invoke(client, digging && !instant);
                if (missed.getInt(client) > 0) missed.setInt(client, missed.getInt(client) - 1);
                guessed.clear();
                turn();
                for (Entity e : added()) if (e instanceof FallingBlockEntity) e.blocksBuilding = false;
                player.gameMode.tick();
                moving = true;
                phase(junk, steps);
                body.commonTick();
                body.tick();
                PlayerOracle.set(camera, "position", body.getEyePosition());
                view.attributes.invalidateTickCache();
                phase(junk, junk);
                music.tick();
                desk.engine.tick(false);
                SoundStage.settle(desk.engine);
                late = true;
                phase(around, around);
                data.setGameTime(now + 1);
                view.tickWeatherEffects();
                view.animateTick(body.getBlockX(), body.getBlockY(), body.getBlockZ());
                SoundStage.settle(desk.engine);
                List<String> all = new ArrayList<>();
                for (SoundInstance s : begun) all.add(told(s));
                Collections.sort(all);
                out.println("hall " + n + " " + k + " " + Channel.LIVE.size() + " " + peek(around) + " " + peek(steps) + " " + String.join(" ", all));
                for (Channel c : new ArrayList<>(Channel.LIVE)) {
                    born.putIfAbsent(c.id, now);
                    int age = now - born.get(c.id);
                    if (age >= (c.streams ? 300 : 10)) c.state = Channel.STOPPED;
                }
            }
        }
        SoundStage.close(desk);
    }

    static void dump(PrintStream out, String assets, String index) throws Exception {
        dump(server -> {
            try {
                open(out, assets, index, server);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
