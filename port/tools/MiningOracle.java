// The game's side of parity/mining.blood. The real Minecraft.startAttack, startUseItem and continueAttack run on a client that was never opened, whose
// level is the server's own, so that the client and the server share one world as in the port. What the client would send goes straight to the server's player.
// What falls stays where it started until it is compared, so it must not stop the player from building there.
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.tutorial.Tutorial;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.*;

class MiningOracle extends PlayOracle {
    static final String[] HELD = {
        "air", "air", "stone", "torch", "potato", "poppy", "candle", "iron_sword", "powder_snow_bucket", "glowstone", "white_banner",
        "oak_hanging_sign", "white_shulker_box", "kelp"};
    static final String[] POCKET = {"stone", "torch", "oak_sign", "red_bed", "iron_pickaxe", "dirt", "sand", "snow"};

    static class Mirror extends ClientLevel {
        Mirror() { super(null, null, null, null, 0, 0, null, false, 0, 0); }

        @Override public BlockState getBlockState(BlockPos p) { return level.getBlockState(p); }
        @Override public FluidState getFluidState(BlockPos p) { return level.getFluidState(p); }
        @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override public boolean setBlock(BlockPos p, BlockState state, int flags, int limit) { return false; }
        @Override public WorldBorder getWorldBorder() { return level.getWorldBorder(); }
        @Override public FeatureFlagSet enabledFeatures() { return level.enabledFeatures(); }
        @Override public void destroyBlockProgress(int id, BlockPos p, int progress) {}
        @Override public void addBreakingBlockEffects(BlockPos p, Direction side, boolean sound) {}
        @Override public void addParticle(ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {}
        @Override public void playSound(Entity except, BlockPos p, SoundEvent sound, SoundSource source, float volume, float pitch) {}
        @Override public void playSound(Entity except, double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch) {}
        @Override public void levelEvent(Entity source, int type, BlockPos p, int data) {}
        @Override public void gameEvent(Holder<net.minecraft.world.level.gameevent.GameEvent> event, Vec3 p, net.minecraft.world.level.gameevent.GameEvent.Context context) {}
    }

    static class Hands extends LocalPlayer {
        Hands() { super(null, null, null, null, null, null, false, null, null); }

        @Override public ItemStack getItemInHand(InteractionHand hand) { return player.getItemInHand(hand).copy(); }
        @Override public ItemStack getMainHandItem() { return player.getMainHandItem().copy(); }
        @Override public Abilities getAbilities() { return player.getAbilities(); }
        @Override public Inventory getInventory() { return player.getInventory(); }
        @Override public float getDestroySpeed(BlockState state) { return player.getDestroySpeed(state); }
        @Override public boolean hasCorrectToolForDrops(BlockState state) { return player.hasCorrectToolForDrops(state); }
        @Override public boolean blockActionRestricted(Level level, BlockPos p, GameType type) { return false; }
        @Override public boolean canUseGameMasterBlocks() { return player.canUseGameMasterBlocks(); }
        @Override public boolean cannotAttackWithItem(ItemStack stack, int tolerance) { return false; }
        @Override public int getId() { return 1; }
        @Override public boolean isUsingItem() { return false; }
        @Override public boolean isHandsBusy() { return false; }
        @Override public boolean swing(InteractionHand hand, SwingAnimation animation, boolean sent) { return true; }
        @Override public void itemUsed(InteractionHand hand) {}
        @Override public void resetAttackStrengthTicker() {}
    }

    static class Wire extends ClientPacketListener {
        Wire() { super(null, null, null); }

        @Override public void send(Packet<?> packet) {
            if (packet instanceof ServerboundPlayerActionPacket action) player.gameMode.handleBlockBreakAction(action.getPos(), action.getAction(), action.getDirection(), level.getMaxY(), action.getSequence());
        }
    }

    static class Mode extends MultiPlayerGameMode {
        Mode(Minecraft client, ClientPacketListener wire) { super(client, wire); }

        @Override public InteractionResult useItemOn(LocalPlayer who, InteractionHand hand, BlockHitResult hit) {
            if (!player.isWithinBlockInteractionRange(hit.getBlockPos(), 1.0)) return InteractionResult.PASS;
            InteractionResult result = player.gameMode.useItemOn(player, level, player.getItemInHand(hand), hand, hit);
            if (player.containerMenu != player.inventoryMenu) player.containerMenu = player.inventoryMenu;
            return result;
        }
        @Override public InteractionResult useItem(Player who, InteractionHand hand) { return player.gameMode.useItem(player, level, player.getItemInHand(hand), hand); }
    }

    static void speeds() {
        for (Block block : BuiltInRegistries.BLOCK) {
            long hash = 0;
            for (int i = 0; i < 4; i++) {
                wet = i % 2 == 1;
                player.setOnGround(i < 2);
                for (String tool : TOOLS) {
                    hold(item(tool), 1);
                    hash = mix(hash, Float.floatToRawIntBits(block.defaultBlockState().getDestroyProgress(player, level, BlockPos.ZERO)) & 0xFFFFFFFFL);
                }
            }
            Oracle.line("play_speeds", hash);
        }
    }

    static void uses() {
        for (Block block : BuiltInRegistries.BLOCK) {
            if (List.of(Blocks.RESPAWN_ANCHOR, Blocks.DRAGON_EGG, Blocks.COMPOSTER, Blocks.VOID_AIR).contains(block)) continue;
            boolean apart = isGap(block) || takesMenu(name(block));
            for (int i = 0; i < 4; i++) {
                BlockPos center = somewhere();
                clear(center, 2);
                BlockState state = anyState(block);
                level.setBlock(center.below(), Blocks.STONE.defaultBlockState(), QUIET);
                level.setBlock(center, state, QUIET);
                stand(center);
                light.runLightUpdates();
                hold(item(HELD[random.nextInt(HELD.length)]), 2);
                Direction side = Direction.from3DDataValue(random.nextInt(6));
                BlockHitResult hit = hit(center, side);
                seed();
                Oracle.line("play_clicks", click(hit).consumesAction() ? 1 : 0);
                if (apart) continue;
                hands();
                look(center, 2);
            }
        }
    }

    static void pockets() throws Exception {
        Method pick = player.connection.getClass().getSuperclass().getDeclaredMethod("tryPickItem", ItemStack.class);
        pick.setAccessible(true);
        Inventory bag = player.getInventory();
        for (int n = 0; n < 60; n++) {
            hold(Items.AIR, 0);
            creative(random.nextInt(4) == 0);
            for (int k = 0; k < 80; k++) {
                int i = random.nextInt(POCKET.length);
                Item item = item(POCKET[i]);
                ItemStack left = ItemStack.EMPTY;
                switch (random.nextInt(8)) {
                    case 0 -> bag.setSelectedSlot(random.nextInt(9));
                    case 1 -> pick.invoke(player.connection, new ItemStack(item));
                    case 2 -> bag.setItem(random.nextInt(36), ItemStack.EMPTY);
                    case 3 -> {
                        ItemStack swap = player.getItemInHand(InteractionHand.OFF_HAND);
                        player.setItemInHand(InteractionHand.OFF_HAND, player.getItemInHand(InteractionHand.MAIN_HAND));
                        player.setItemInHand(InteractionHand.MAIN_HAND, swap);
                    }
                    default -> {
                        left = new ItemStack(item, random.nextInt(item.getDefaultMaxStackSize()) + 1);
                        if (i == 4) left.setDamageValue(random.nextInt(3));
                        bag.add(left);
                    }
                }
                long hash = stack(bag.getSelectedSlot(), left);
                for (int slot = 0; slot < 36; slot++) hash = stack(hash, bag.getItem(slot));
                Oracle.line("play_pockets", stack(hash, bag.getItem(Inventory.SLOT_OFFHAND)));
            }
        }
    }

    static void aim() {
        player.setYRot(90.0F + (random.nextInt(9) - 4) * 6.0F);
        player.setYHeadRot(player.getYRot());
        player.setXRot((random.nextInt(9) - 4) * 6.0F);
        player.setOldPosAndRot();
        player.yHeadRotO = player.yHeadRot;
    }

    static <T> T set(T object, String name, Object value) throws Exception { return PlayerOracle.set(object, name, value); }

    static Method button(String name, Class<?>... types) throws Exception {
        Method method = Minecraft.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    static void dig() throws Exception {
        Mirror mirror = set(set(set(ShapesOracle.blank(Mirror.class), "random", RandomSource.create(0)), "isClientSide", true), "blockStatePredictionHandler", new BlockStatePredictionHandler());
        Wire wire = ShapesOracle.blank(Wire.class);
        Hands hands = set(set(set(ShapesOracle.blank(Hands.class), "level", mirror), "connection", wire), "abilities", player.getAbilities());
        Minecraft client = set(set(set(ShapesOracle.blank(Minecraft.class), "level", mirror), "player", hands), "tutorial", ShapesOracle.blank(Tutorial.class));
        Method reach = net.minecraft.client.player.LocalPlayer.class.getDeclaredMethod("filterHitResult", net.minecraft.world.phys.HitResult.class, net.minecraft.world.phys.Vec3.class, double.class);
        reach.setAccessible(true);
        Method attack = button("startAttack"), use = button("startUseItem"), keep = button("continueAttack", boolean.class);
        Field missed = field(Minecraft.class, "missTime"), waits = field(Minecraft.class, "rightClickDelay");
        Field busy = field(MultiPlayerGameMode.class, "isDestroying"), pause = field(MultiPlayerGameMode.class, "destroyDelay");
        Field digs = field(ServerPlayerGameMode.class, "isDestroyingBlock"), ticks = field(ServerPlayerGameMode.class, "gameTicks"), late = field(ServerPlayerGameMode.class, "hasDelayedDestroy"), sent = field(ServerPlayerGameMode.class, "lastSentState");
        for (int n = 0; n < 200; n++) {
            Block block = anyBlock().getBlock();
            BlockPos center = somewhere();
            clear(center, 6);
            scene(center, block, 1);
            for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) close(center.offset(x, y, z));
            stand(center);
            light.runLightUpdates();
            player.setPos(center.getX() + 3.5, center.getY() + random.nextInt(4) * 0.5 - 1.5, center.getZ() + 0.5);
            stand.setPos(player.position());
            hold(Items.AIR, 0);
            for (int slot = 0; slot < 2; slot++) player.getInventory().setItem(slot, new ItemStack(item(TOOLS[random.nextInt(TOOLS.length)])));
            Item extra = item(COMMON[random.nextInt(COMMON.length)]);
            player.getInventory().setItem(2, new ItemStack(extra, 5));
            if (random.nextBoolean()) player.getInventory().setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.TORCH, 5));
            aim();
            Mode mode = new Mode(client, wire);
            mode.setLocalMode(player.gameMode.getGameModeForPlayer(), null);
            set(client, "gameMode", mode);
            missed.setInt(client, 0);
            waits.setInt(client, 0);
            digs.setBoolean(player.gameMode, false);
            late.setBoolean(player.gameMode, false);
            sent.setInt(player.gameMode, -1);
            ticks.setInt(player.gameMode, 0);
            boolean digging = true, using = false;
            for (int k = 0; k < 80; k++) {
                if (random.nextInt(6) == 0) aim();
                if (random.nextInt(15) == 0) player.getInventory().setSelectedSlot(random.nextInt(3));
                if (random.nextInt(10) == 0) player.setOnGround(!player.onGround());
                if (random.nextInt(8) == 0) digging = random.nextInt(3) != 0;
                if (random.nextInt(12) == 0) using = random.nextInt(4) == 0;
                boolean struck = random.nextInt(8) == 0, used = random.nextInt(16) == 0, instant = false;
                String tool = name(player.getMainHandItem().getItem());
                boolean able = !tool.endsWith("_axe") && !tool.endsWith("_shovel") && !tool.endsWith("_hoe") && !tool.equals("shears");
                seed();
                if (waits.getInt(client) > 0) waits.setInt(client, waits.getInt(client) - 1);
                client.hitResult = (net.minecraft.world.phys.HitResult) reach.invoke(null, player.pick(player.blockInteractionRange(), 1.0F, false), player.getEyePosition(1.0F), player.blockInteractionRange());
                if (struck) instant = (boolean) attack.invoke(client);
                if (used && able) use.invoke(client);
                if (using && able && waits.getInt(client) == 0) use.invoke(client);
                keep.invoke(client, digging && !instant);
                if (missed.getInt(client) > 0) missed.setInt(client, missed.getInt(client) - 1);
                turn();
                for (Entity e : added()) if (e instanceof FallingBlockEntity) e.blocksBuilding = false;
                player.gameMode.tick();
                long hash = mix(mix(mix(0, mode.getDestroyStage()), busy.getBoolean(mode) ? 1 : 0), pause.getInt(mode));
                hash = mix(mix(hash, missed.getInt(client)), Math.max(waits.getInt(client) - 1, 0));
                hash = mix(mix(mix(hash, digs.getBoolean(player.gameMode) ? 1 : 0), late.getBoolean(player.gameMode) ? 1 : 0), sent.getInt(player.gameMode));
                Oracle.line("play_dig", hash);
                hands();
                if (k % 8 == 7) look(center, 3);
            }
        }
    }
}
