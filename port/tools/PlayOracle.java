// The game's side of parity/play.blood: a real server without network, and a real player who is never sent anything.
// The arena hangs in the sky across four chunks, over a floor that hides the ground. Game time, block ticks, fluid ticks, block events and moving pistons run as in ServerLevel.tick, everything else waits.
// The game's light engines run on the server's thread, without the queue that ThreadedLevelLightEngine puts in front of them.
// An armor stand has the player's box, because the player isn't among the entities of the level and would never stand in the way.
// Tripwire hooks are never placed: they look for tripwire beyond the chunks that are there. GAPS lists every block whose reactions the port leaves out. The other side fails if it meets one that isn't listed.
import com.mojang.authlib.GameProfile;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;
import io.netty.channel.ChannelFutureListener;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.*;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.minecraft.tags.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.lighting.*;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.*;
import net.minecraft.world.ticks.*;

class PlayOracle {
    static final int QUIET = 2 | 16 | 32 | 256 | 512;
    static final BlockPos ARENA = new BlockPos(0, 200, 0);
    static final Set<String> GAPS = Set.of(
        "comparator", "dispenser", "dropper", "crafter", "tripwire", "tripwire_hook",
        "sculk_sensor", "calibrated_sculk_sensor", "sculk_shrieker", "creaking_heart", "command_block", "chain_command_block",
        "repeating_command_block", "structure_block", "test_block", "sniffer_egg", "potent_sulfur", "frogspawn",
        "carved_pumpkin", "jack_o_lantern", "wither_skeleton_skull", "wither_skeleton_wall_skull", "void_air");
    static final Set<String> MENUS = Set.of(
        "furnace", "blast_furnace", "smoker", "barrel", "brewing_stand", "grindstone", "hopper", "loom", "stonecutter", "dragon_egg", "daylight_detector",
        "decorated_pot", "crafting_table", "cartography_table", "enchanting_table", "smithing_table", "beacon", "lectern", "jukebox", "respawn_anchor",
        "cave_vines", "cave_vines_plant", "sweet_berry_bush", "pumpkin", "composter", "cake", "chiseled_bookshelf");
    static final String[] MENU_ENDS = {"chest", "anvil", "shulker_box", "_bed", "_sign", "golem_statue", "candle_cake", "cauldron", "campfire"};
    static final String[] COMMON = {
        "stone", "stone", "dirt", "grass_block", "farmland", "sand", "soul_sand", "oak_fence", "cobblestone_wall", "oak_slab", "oak_stairs", "glass",
        "oak_leaves", "oak_log", "oak_planks", "water", "water", "lava", "redstone_block", "redstone_wire", "lever", "short_grass", "snow", "iron_bars",
        "oak_fence_gate", "oak_trapdoor", "end_stone", "mud", "clay", "crimson_nylium", "jungle_log", "netherrack"};
    static final String[] TOOLS = {
        "air", "air", "wooden_pickaxe", "stone_pickaxe", "iron_pickaxe", "diamond_pickaxe", "golden_pickaxe", "copper_pickaxe", "netherite_pickaxe", "iron_axe",
        "stone_shovel", "diamond_hoe", "iron_sword", "shears", "mace", "trident", "stone"};
    static final String[] THEMES = {
        "redstone redstone_torch repeater lever stone_button oak_button redstone_block redstone_lamp stone observer oak_door iron_door oak_trapdoor oak_fence_gate copper_bulb target powered_rail note_block hopper",
        "water lava sponge sand stone oak_slab kelp seagrass soul_sand magma_block ice torch rail oak_fence big_dripleaf blue_ice soul_soil redstone",
        "sand gravel anvil scaffolding pointed_dripstone torch oak_pressure_plate white_concrete_powder ladder stone dirt snow vine red_sand water",
        "rail powered_rail detector_rail activator_rail stone redstone_block lever oak_slab oak_stairs redstone_torch",
        "oak_fence cobblestone_wall iron_bars glass_pane oak_fence_gate oak_door red_bed oak_stairs oak_slab chest stone torch lantern iron_chain oak_sign oak_hanging_sign bell",
        "bamboo cactus sugar_cane sunflower rose_bush wheat_seeds farmland grass_block sand dirt water oak_leaves oak_log vine glow_berries twisting_vines weeping_vines chorus_flower chorus_plant sweet_berries cocoa_beans jungle_log",
    };

    static ServerLevel level;
    static ServerPlayer player;
    static LevelLightEngine light;
    static ArmorStand stand;
    static RandomSource random;
    static boolean wet;
    static BiConsumer<BlockPos, Block> tickBlock;
    static BiConsumer<BlockPos, Fluid> tickFluid;
    static long time;

    static long mix(long hash, long value) { return FeaturesOracle.mix(hash, value); }

    static long mix(long hash, BlockPos p) { return FeaturesOracle.mix(hash, p); }

    static Field field(Class<?> type, String name) throws Exception {
        Field found = type.getDeclaredField(name);
        found.setAccessible(true);
        return found;
    }

    static <T> BiConsumer<BlockPos, T> ticker(String name, Class<T> type) throws Exception {
        Method method = ServerLevel.class.getDeclaredMethod(name, BlockPos.class, type);
        method.setAccessible(true);
        return (pos, what) -> {
            try {
                method.invoke(level, pos, what);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    static void open(WorldOracle.Server server) throws Exception {
        level = server.overworld();
        for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++) {
            level.getChunk(x, z);
            Object manager = field(ServerLevel.class, "entityManager").get(level);
            for (Method m : manager.getClass().getDeclaredMethods()) {
                if (m.getName().equals("updateChunkStatus") && m.getParameterTypes()[1] == FullChunkStatus.class) m.invoke(manager, new ChunkPos(x, z), FullChunkStatus.ENTITY_TICKING);
            }
        }
        WholeOracle.settle(level);
        ServerChunkCache source = level.getChunkSource();
        light = new LevelLightEngine(source, true, true);
        for (String engine : List.of("blockEngine", "skyEngine")) field(LevelLightEngine.class, engine).set(light, field(LevelLightEngine.class, engine).get(source.getLightEngine()));
        ThreadedLevelLightEngine direct = new ThreadedLevelLightEngine(source, source.chunkMap, true, null, null) {
            @Override public void checkBlock(BlockPos p) { light.checkBlock(p); }
            @Override public void updateSectionStatus(SectionPos p, boolean empty) { light.updateSectionStatus(p, empty); }
            @Override public LayerLightEventListener getLayerListener(LightLayer layer) { return light.getLayerListener(layer); }
            @Override public int getRawBrightness(BlockPos p, int darker) { return light.getRawBrightness(p, darker); }
            @Override public boolean lightOnInColumn(long column) { return light.lightOnInColumn(column); }
        };
        field(ServerChunkCache.class, "lightEngine").set(source, direct);
        for (Object ticks : List.of(level.getBlockTicks(), level.getFluidTicks())) field(LevelTicks.class, "tickCheck").set(ticks, (LongPredicate) key -> true);
        tickBlock = ticker("tickBlock", Block.class);
        tickFluid = ticker("tickFluid", Fluid.class);
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(new UUID(1, 2), "player"), false);
        player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation()) {
            @Override public boolean isEyeInFluid(TagKey<Fluid> type) { return wet && type == FluidTags.WATER; }
        };
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, ChannelFutureListener listener) {}
        };
        stand = new ArmorStand(level, 0, 250, 0) {
            @Override protected AABB makeBoundingBox(Vec3 at) { return EntityDimensions.scalable(0.6F, 1.8F).makeBoundingBox(at); }
        };
        level.addFreshEntity(stand);
        time = level.getGameTime();
        for (int x = -32; x < 32; x++) for (int z = -32; z < 32; z++) level.setBlock(new BlockPos(x, ARENA.getY() - 12, z), Blocks.STONE.defaultBlockState(), QUIET);
    }

    static Block block(String name) { return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)); }

    static String name(Block block) { return BuiltInRegistries.BLOCK.getKey(block).getPath(); }

    static Item item(String name) { return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(name)); }

    static String name(Item item) { return BuiltInRegistries.ITEM.getKey(item).getPath(); }

    static BlockState anyState(Block block) { return SurvivalOracle.random(random, block); }

    static boolean isGap(Block block) { return GAPS.contains(name(block)) || name(block).startsWith("infested_") || name(block).endsWith("_shelf") && block != Blocks.CHISELED_BOOKSHELF; }

    static BlockState anyBlock() {
        while (true) {
            Block block = BuiltInRegistries.BLOCK.byId(random.nextInt(BuiltInRegistries.BLOCK.size()));
            if (!isGap(block)) return anyState(block);
        }
    }

    static BlockState common(Block own) {
        int roll = random.nextInt(20);
        if (roll < 6) return Blocks.AIR.defaultBlockState();
        if (roll < 9 && !isGap(own)) return anyState(own);
        if (roll < 10) return anyBlock();
        Block block = block(COMMON[random.nextInt(COMMON.length)]);
        return roll < 18 ? block.defaultBlockState() : anyState(block);
    }

    static void clear(BlockPos center, int radius) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = -radius; y <= radius; y++) for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            p.setWithOffset(center, x, y, z);
            if (!level.getBlockState(p).isAir()) level.setBlock(p.immutable(), Blocks.AIR.defaultBlockState(), QUIET);
        }
        BoundingBox all = new BoundingBox(-32, -64, -32, 31, 319, 31);
        level.clearBlockEvents(all);
        level.getBlockTicks().clearArea(all);
        level.getFluidTicks().clearArea(all);
        for (Entity e : added()) e.discard();
    }

    static List<Entity> added() {
        List<Entity> found = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e != stand && e != player) found.add(e);
        found.sort(Comparator.comparingInt(Entity::getId));
        return found;
    }

    static long stack(long hash, ItemStack stack) {
        if (stack.isEmpty()) return mix(hash, 0);
        return mix(mix(mix(hash, BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().hashCode()), stack.getCount()), stack.getDamageValue());
    }

    static long entities(long hash) {
        long experience = 0;
        for (Entity e : added()) {
            if (e instanceof ItemEntity item) {
                if (item.getItem().isEmpty()) continue;
                hash = stack(hash, item.getItem());
                hash = mix(mix(mix(hash, Double.doubleToRawLongBits(e.getX())), Double.doubleToRawLongBits(e.getY())), Double.doubleToRawLongBits(e.getZ()));
            } else if (e instanceof FallingBlockEntity falling) {
                hash = mix(mix(hash, falling.getStartPos()), Block.getId(falling.getBlockState()));
            } else if (e instanceof PrimedTnt tnt) {
                hash = mix(mix(hash, tnt.blockPosition()), Double.doubleToRawLongBits(tnt.getDeltaMovement().x));
            } else if (e instanceof ExperienceOrb orb) {
                try {
                    experience += (long) orb.getValue() * field(ExperienceOrb.class, "count").getInt(orb);
                } catch (Exception x) {
                    throw new IllegalStateException(x);
                }
            } else if (!(e instanceof Mob)) {
                throw new IllegalStateException("an entity that nobody expected: " + e);
            }
            e.discard();
        }
        return mix(hash, experience);
    }

    static long scheduled(boolean fluid) {
        long sum = 0;
        for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++) {
            LevelChunkTicks<?> chunk = (LevelChunkTicks<?>) (fluid ? level.getChunk(x, z).getFluidTicks() : level.getChunk(x, z).getBlockTicks());
            for (ScheduledTick<?> t : chunk.getAll().toList()) {
                long kind = fluid ? NeighborsOracle.FLUIDS.indexOf(t.type()) : BuiltInRegistries.BLOCK.getId((Block) t.type());
                sum += mix(mix(mix(mix(7, t.pos()), kind), t.triggerTick() - time), t.priority().getValue());
            }
        }
        return sum;
    }

    static void look(BlockPos center, int radius) {
        long hash = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = -radius; y <= radius; y++) for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            hash = mix(hash, Block.getId(level.getBlockState(p.setWithOffset(center, x, y, z))));
        }
        Oracle.line("play_blocks", hash);
        Oracle.line("play_drops", entities(0));
        Oracle.line("play_ticks", mix(scheduled(false), scheduled(true)));
    }

    static void heights(BlockPos center, int radius) {
        long hash = 0;
        for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            for (Heightmap.Types type : WorldOracle.FINAL) hash = mix(hash, level.getHeight(type, center.getX() + x, center.getZ() + z));
        }
        Oracle.line("play_heights", hash);
    }

    static void shine(BlockPos center, int radius) {
        heights(center, radius);
        long hash = 0;
        light.runLightUpdates();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                p.setWithOffset(center, x, y, z);
                hash = mix(hash, level.getBrightness(LightLayer.SKY, p) * 16 + level.getBrightness(LightLayer.BLOCK, p));
            }
        }
        Oracle.line("play_light", hash);
    }

    static void seed() { level.getRandom().setSeed(random.nextInt(1000000)); }

    static void tick() {
        seed();
        turn();
    }

    static void turn() {
        beat();
        deals();
        Map<Entity, Vec3> places = new IdentityHashMap<>();
        for (Entity e : added()) places.put(e, e.position());
        movers();
        places.forEach(Entity::setPos);
        light.runLightUpdates();
    }

    static void deals() {
        try {
            ObjectLinkedOpenHashSet<BlockEventData> events = (ObjectLinkedOpenHashSet<BlockEventData>) field(ServerLevel.class, "blockEvents").get(level);
            Method run = ServerLevel.class.getDeclaredMethod("doBlockEvent", BlockEventData.class);
            run.setAccessible(true);
            while (!events.isEmpty()) run.invoke(level, events.removeFirst());
            field(ServerLevel.class, "handlingTick").setBoolean(level, false);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void movers() {
        try {
            List<TickingBlockEntity> all = (List<TickingBlockEntity>) field(Level.class, "blockEntityTickers").get(level);
            List<TickingBlockEntity> later = (List<TickingBlockEntity>) field(Level.class, "pendingBlockEntityTickers").get(level);
            Field busy = field(Level.class, "tickingBlockEntities");
            busy.setBoolean(level, true);
            all.addAll(later);
            later.clear();
            for (Iterator<TickingBlockEntity> i = all.iterator(); i.hasNext();) {
                TickingBlockEntity ticker = i.next();
                if (ticker.isRemoved()) i.remove();
                else if (level.getBlockEntity(ticker.getPos()) instanceof PistonMovingBlockEntity mover) PistonMovingBlockEntity.tick(level, ticker.getPos(), level.getBlockState(ticker.getPos()), mover);
            }
            busy.setBoolean(level, false);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void beat() {
        time++;
        try {
            field(ServerLevel.class, "handlingTick").setBoolean(level, true);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        ((ServerLevelData) level.getLevelData()).setGameTime(time);
        ((LevelTicks<Block>) level.getBlockTicks()).tick(time, 65536, tickBlock);
        ((LevelTicks<Fluid>) level.getFluidTicks()).tick(time, 65536, tickFluid);
    }

    static BlockPos somewhere() { return ARENA.offset(random.nextInt(4) - 2, 0, random.nextInt(4) - 2); }

    static void creative(boolean on) {
        player.gameMode.changeGameModeForPlayer(on ? GameType.CREATIVE : GameType.SURVIVAL);
        try {
            Method update = ServerPlayer.class.getDeclaredMethod("updatePlayerAttributes");
            update.setAccessible(true);
            update.invoke(player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void stand(BlockPos center) {
        boolean near = random.nextInt(5) == 0;
        double x = near ? random.nextInt(12) * 0.25 - 1 : 3.5;
        double y = near ? random.nextInt(48) * 0.0625 - 1.5 : 0;
        double z = near ? random.nextInt(12) * 0.25 - 1 : 0.5;
        player.setPos(center.getX() + x, center.getY() + y, center.getZ() + z);
        player.setYRot(random.nextInt(16) * 22.5F - 180.0F + random.nextInt(3) * 7.3F);
        player.setYHeadRot(player.getYRot());
        player.setXRot((random.nextInt(13) - 6) * 15.0F);
        player.setShiftKeyDown(random.nextInt(4) == 0);
        player.setOnGround(random.nextInt(4) != 0);
        wet = random.nextInt(4) == 0;
        stand.setPos(player.position());
        creative(random.nextInt(3) == 0);
    }

    static boolean takesMenu(String name) {
        boolean opens = MENUS.contains(name);
        for (String end : MENU_ENDS) opens |= name.endsWith(end);
        return opens;
    }

    static void close(BlockPos p) {
        Block block = level.getBlockState(p).getBlock();
        if (takesMenu(name(block))) level.setBlock(p, Blocks.STONE.defaultBlockState(), QUIET);
    }

    static BlockHitResult hit(BlockPos p, Direction side) {
        double[] at = new double[3];
        for (int i = 0; i < 3; i++) at[i] = random.nextInt(16) / 16.0 + 0.03125;
        at[side.getAxis().ordinal()] = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0 : 0.0;
        return new BlockHitResult(new Vec3(p.getX() + at[0], p.getY() + at[1], p.getZ() + at[2]), side, p, false);
    }

    static ItemStack hold(Item item, int count) {
        player.getInventory().clearContent();
        player.getInventory().setSelectedSlot(0);
        if (item.components().has(DataComponents.CONSUMABLE)) creative(false);
        ItemStack stack = item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item, Math.min(count, item.getDefaultMaxStackSize()));
        player.getInventory().setItem(0, stack);
        return stack;
    }

    static void use(BlockHitResult hit) {
        seed();
        InteractionResult result = click(hit);
        Oracle.line("play_used", result.consumesAction() ? 1 : 0);
        hands();
    }

    static InteractionResult click(BlockHitResult hit) {
        ItemStack stack = player.getMainHandItem();
        InteractionResult result = player.isWithinBlockInteractionRange(hit.getBlockPos(), 1.0)
            ? player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit) : InteractionResult.PASS;
        if (player.containerMenu != player.inventoryMenu) player.containerMenu = player.inventoryMenu;
        return result;
    }

    static void hands() {
        long hash = 0;
        for (int i = 0; i < 3; i++) hash = stack(hash, player.getInventory().getItem(i));
        Oracle.line("play_hands", hash);
    }

    static void destroy(BlockPos p) {
        seed();
        player.gameMode.destroyBlock(p);
        hands();
    }

    static void scene(BlockPos center, Block own, int radius) {
        for (int y = -radius; y <= radius; y++) for (int z = -radius; z <= radius; z++) for (int x = -radius; x <= radius; x++) {
            level.setBlock(center.offset(x, y, z), common(own), QUIET);
        }
    }

    static void place() {
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block == Blocks.TRIPWIRE_HOOK || !(block.asItem() instanceof BlockItem item) || item.getBlock() != block) continue;
            Oracle.line("placeable", BuiltInRegistries.ITEM.getKey(item).getPath().hashCode());
            for (Direction side : Direction.values()) {
                for (int i = 0; i < 4; i++) {
                    BlockPos center = somewhere();
                    clear(center, 4);
                    scene(center, block, 1);
                    if (i % 2 == 0) level.setBlock(center, block(COMMON[random.nextInt(COMMON.length)]).defaultBlockState(), QUIET);
                    if (i == 0) level.setBlock(center.relative(side), Blocks.AIR.defaultBlockState(), QUIET);
                    if (isGap(block)) {
                        clear(center, 1);
                        level.setBlock(center, Blocks.STONE.defaultBlockState(), QUIET);
                    }
                    close(center);
                    stand(center);
                    if (i == 0) light.runLightUpdates();
                    hold(item, 2);
                    use(hit(center, side));
                    if (isGap(block)) {
                        Oracle.line("play_placed", Block.getId(level.getBlockState(center)));
                        Oracle.line("play_placed", Block.getId(level.getBlockState(center.relative(side))));
                        continue;
                    }
                    look(center, 3);
                    if (i == 0) {
                        for (int n = 0; n < 6; n++) tick();
                        look(center, 4);
                        shine(center, 3);
                    }
                }
            }
        }
    }

    static void live() {
        for (int n = 0; n < 3000; n++) {
            Block block = anyBlock().getBlock();
            BlockPos center = somewhere();
            clear(center, 7);
            scene(center, block, 1);
            stand(center);
            light.runLightUpdates();
            for (int i = 0; i < 3; i++) {
                BlockPos p = center.offset(random.nextInt(3) - 1, random.nextInt(3) - 1, random.nextInt(3) - 1);
                if (random.nextBoolean()) {
                    BlockState state = random.nextBoolean() ? anyState(block) : common(block);
                    seed();
                    level.setBlock(p, state, 3);
                } else {
                    hold(item(TOOLS[random.nextInt(TOOLS.length)]), 1);
                    destroy(p);
                }
                look(center, 3);
                for (int t = random.nextInt(8); t > 0; t--) tick();
                look(center, 5);
            }
            shine(center, 4);
        }
    }

    static void build() {
        for (int n = 0; n < 240; n++) {
            String[] theme = THEMES[n % THEMES.length].split(" ");
            BlockPos center = somewhere();
            clear(center, 9);
            for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) level.setBlock(center.offset(x, -2, z), Blocks.STONE.defaultBlockState(), QUIET);
            for (int i = 0; i < 30; i++) {
                BlockPos p = center.offset(random.nextInt(5) - 2, random.nextInt(4) - 2, random.nextInt(5) - 2);
                Direction side = Direction.from3DDataValue(random.nextInt(6));
                close(p);
                stand(center);
                light.runLightUpdates();
                int roll = random.nextInt(10);
                Item item = item(theme[random.nextInt(theme.length)]);
                if (roll < 6) {
                    hold(item, 3);
                    use(hit(p, side));
                } else if (roll < 8) {
                    hold(item(TOOLS[random.nextInt(TOOLS.length)]), 1);
                    destroy(p);
                } else {
                    BlockState state = Block.byItem(item(theme[random.nextInt(theme.length)])).defaultBlockState();
                    seed();
                    level.setBlock(p, state, 3);
                }
                look(center, 4);
                for (int t = random.nextInt(6); t > 0; t--) tick();
                look(center, 6);
            }
            shine(center, 5);
        }
    }

    static void run(WorldOracle.Server server) {
        try {
            open(server);
            random = new XoroshiroRandomSource(263);
            place();
            live();
            build();
            MiningOracle.speeds();
            MiningOracle.uses();
            MiningOracle.pockets();
            MiningOracle.dig();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception { dump(PlayOracle::run); }

    static void dump(java.util.function.Consumer<WorldOracle.Server> work) throws Exception {
        org.apache.logging.log4j.core.config.Configurator.setAllLevels("", org.apache.logging.log4j.Level.FATAL);
        try {
            FeaturesOracle.serve(42, work);
        } catch (Throwable e) {
            e.printStackTrace(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true));
            Runtime.getRuntime().halt(1);
        }
    }
}
