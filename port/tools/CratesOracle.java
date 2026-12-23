// The game's side of parity/crates.blood: containers that a real player places, opens, clicks in, walks away from and breaks, while hoppers and furnaces run.
// The player is among the entities here, so that containers find who looks inside, but the level is never told: it would load chunks around them.
// The dice of the player are seeded with the number of the last entity, for what they throw. Nothing lies or flows around while a shulker box is open: it would be pushed. Nothing hangs on one either: it would fall.
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.entity.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.*;

public class CratesOracle extends BodiesOracle {
    static final String[] BOXES = "chest chest trapped_chest trapped_chest barrel barrel shulker_box red_shulker_box ender_chest furnace furnace smoker blast_furnace hopper hopper hopper hopper hopper copper_chest exposed_copper_chest crafting_table".split(" ");
    static final String[] AROUND = "air air stone glass redstone_block redstone_lamp redstone_lamp oak_fence_gate cactus oak_slab iron_trapdoor beehive".split(" ");
    static final String[] GOODS = "oak_planks stick iron_ingot diamond_sword bucket lava_bucket bundle shulker_box ender_pearl coal coal leather_chestplate redstone dirt torch apple ender_pearl red_shulker_box chest".split(" ");
    static final String[] COOKED = "iron_ore beef raw_gold potato sand wet_sponge oak_log".split(" ");
    static final String[] LOOTS = "chests/simple_dungeon chests/abandoned_mineshaft chests/nether_bridge chests/spawn_bonus_chest chests/desert_pyramid".split(" ");
    static final String[] SHERDS = "brick angler_pottery_sherd heart_pottery_sherd skull_pottery_sherd".split(" ");
    static final ContainerInput[] INPUTS = {
        ContainerInput.PICKUP, ContainerInput.QUICK_MOVE, ContainerInput.SWAP, ContainerInput.CLONE, ContainerInput.THROW, ContainerInput.QUICK_CRAFT,
        ContainerInput.PICKUP_ALL};

    static String cooked = "";
    static Vec3 perch = Vec3.ZERO;
    static RegistryOps<Tag> ops;

    static class Dice extends LegacyRandomSource {
        int last = -1;

        Dice() { super(0); }

        @Override public int next(int bits) {
            if (counter != null && last != counter.get()) {
                last = counter.get();
                setSeed(last);
            }
            return super.next(bits);
        }
    }

    static void admit() throws Exception {
        Object manager = field(ServerLevel.class, "entityManager").get(level);
        Field callbacks = field(PersistentEntitySectionManager.class, "callbacks");
        Object old = callbacks.get(manager);
        callbacks.set(manager, Proxy.newProxyInstance(CratesOracle.class.getClassLoader(), new Class<?>[] { LevelCallback.class }, (self, method, args) -> {
            if (args[0] == player) return null;
            Start before = start;
            if (args[0] instanceof ItemEntity e && start == Start.USUAL && e.getDeltaMovement().y != 0.2) start = Start.TOSSED;
            Object result = method.invoke(old, args);
            start = before;
            return result;
        }));
        ((PersistentEntitySectionManager<Entity>) manager).addNewEntity(player);
        players.add(player);
        field(Entity.class, "permanentlyInvulnerable").setBoolean(player, true);
        field(Entity.class, "random").set(player, new Dice());
        Object distances = field(ChunkMap.class, "distanceManager").get(level.getChunkSource().chunkMap);
        Object tracker = field(DistanceManager.class, "simulationChunkTracker").get(distances);
        Map<Long, Byte> levels = (Map<Long, Byte>) field(tracker.getClass(), "chunks").get(tracker);
        Map<Long, Object> loads = (Map<Long, Object>) field(PersistentEntitySectionManager.class, "chunkLoadStatuses").get(manager);
        Object loaded = null;
        for (Class<?> inner : PersistentEntitySectionManager.class.getDeclaredClasses()) if (inner.isEnum()) for (Object each : inner.getEnumConstants()) if (each.toString().equals("LOADED")) loaded = each;
        for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++) {
            long key = ChunkPos.pack(x, z);
            levels.put(key, (byte) 31);
            loads.put(key, loaded);
            level.getChunk(x, z).setFullStatus(() -> FullChunkStatus.ENTITY_TICKING);
        }
    }

    static String any(String[] names) { return names[random.nextInt(names.length)]; }

    static BlockState dry(BlockState state) { return state.hasProperty(BlockStateProperties.WATERLOGGED) ? state.setValue(BlockStateProperties.WATERLOGGED, false) : state; }

    static BlockPos cell(BlockPos center) {
        int x = random.nextInt(3) - 1;
        int y = random.nextInt(3);
        return center.offset(x, y, random.nextInt(3) - 1);
    }

    static CompoundTag goods(int deep) {
        String name = random.nextInt(4) == 0 ? cooked : any(GOODS);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:" + name);
        tag.putInt("count", 1 + random.nextInt(item(name).getDefaultMaxStackSize()));
        CompoundTag more = new CompoundTag();
        if (random.nextInt(8) == 0) more.putString("minecraft:custom_name", "goods " + random.nextInt(2));
        if (deep > 0 && name.endsWith("shulker_box")) more.put("minecraft:container", inside(27, deep - 1, false));
        if (deep > 0 && name.equals("bundle")) {
            ListTag list = new ListTag();
            for (int i = random.nextInt(3); i > 0; i--) list.add(one(any(COOKED), 1 + random.nextInt(4)));
            more.put("minecraft:bundle_contents", list);
        }
        if (!more.isEmpty()) tag.put("components", more);
        return tag;
    }

    static CompoundTag one(String name, int count) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:" + name);
        tag.putInt("count", count);
        return tag;
    }

    static ListTag inside(int size, int deep, boolean saved) {
        ListTag list = new ListTag();
        int odds = random.nextInt(4) == 0 ? 1 : 5;
        for (int i = 0; i < size; i++) {
            if (random.nextInt(odds) != 0) continue;
            CompoundTag tag = goods(deep);
            if (saved) tag.putByte("Slot", (byte) i);
            else {
                CompoundTag whole = new CompoundTag();
                whole.putInt("slot", i);
                whole.put("item", tag);
                tag = whole;
            }
            list.add(tag);
        }
        return list;
    }

    static CompoundTag filling(String name) {
        CompoundTag tag = new CompoundTag();
        boolean oven = name.endsWith("furnace") || name.equals("smoker");
        int size = oven ? 3 : name.equals("hopper") ? 5 : name.startsWith("d") ? 9 : 27;
        if (!oven && random.nextInt(4) == 0) {
            tag.putString("LootTable", "minecraft:" + any(LOOTS));
            if (random.nextInt(3) != 0) tag.putLong("LootTableSeed", random.nextInt(1000000) + 1);
        } else if (oven) {
            ListTag list = new ListTag();
            if (random.nextInt(5) != 0) list.add(slotted(one(cooked, 1 + random.nextInt(3)), 0));
            if (random.nextInt(4) != 0) list.add(slotted(one(random.nextInt(3) == 0 ? "lava_bucket" : "coal", 1), 1));
            tag.put("Items", list);
            tag.putShort("cooking_time_spent", (short) random.nextInt(100));
            tag.putShort("cooking_total_time", (short) 100);
            if (random.nextInt(3) == 0) {
                tag.putShort("lit_time_remaining", (short) random.nextInt(300));
                tag.putShort("lit_total_time", (short) 300);
            }
        } else tag.put("Items", inside(size, 1, true));
        if (name.equals("hopper") && random.nextBoolean()) tag.putInt("TransferCooldown", random.nextInt(9));
        if (random.nextInt(6) == 0) tag.putString("CustomName", "box " + random.nextInt(2));
        if (random.nextInt(24) == 0) {
            CompoundTag lock = new CompoundTag();
            lock.putString("items", "minecraft:nether_star");
            tag.put("lock", lock);
        }
        return tag;
    }

    static CompoundTag slotted(CompoundTag tag, int slot) {
        tag.putByte("Slot", (byte) slot);
        return tag;
    }

    static ItemStack made(CompoundTag tag) { return ItemStack.CODEC.parse(ops, tag).getOrThrow(); }

    static CompoundTag crate(String name) {
        CompoundTag tag = one(name, 1 + random.nextInt(2));
        CompoundTag more = new CompoundTag();
        if (name.equals("decorated_pot")) {
            if (random.nextInt(4) != 0) {
                CompoundTag sides = new CompoundTag();
                for (String side : List.of("back", "left", "right", "front")) if (random.nextInt(4) != 0) sides.put(side, StringTag.valueOf("minecraft:" + any(SHERDS)));
                more.put("minecraft:pot_decorations", sides);
            }
        } else if (!name.equals("crafting_table")) {
            if (random.nextInt(3) == 0) more.putString("minecraft:custom_name", "crate " + random.nextInt(2));
            if (random.nextInt(4) == 0) more.putInt("minecraft:repair_cost", 3);
            int roll = random.nextInt(5);
            if (roll == 0 && !name.equals("ender_chest")) more.put("minecraft:container", inside(3, 1, false));
            if (roll == 1 && !name.equals("ender_chest") && !name.endsWith("furnace") && !name.equals("smoker")) {
                CompoundTag loot = new CompoundTag();
                loot.putString("loot_table", "minecraft:" + any(LOOTS));
                if (random.nextBoolean()) loot.putLong("seed", random.nextInt(1000) + 1);
                more.put("minecraft:container_loot", loot);
            }
            if (roll == 2) {
                CompoundTag data = filling(name);
                data.putString("id", random.nextInt(5) == 0 ? "minecraft:sign" : kind(name));
                more.put("minecraft:block_entity_data", data);
            }
        }
        if (!more.isEmpty()) tag.put("components", more);
        return tag;
    }

    static String kind(String name) {
        return "minecraft:" + (name.endsWith("shulker_box") ? "shulker_box" : name.endsWith("copper_chest") ? "chest" : name);
    }

    static ValueInput input(CompoundTag tag) { return TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag); }

    static boolean holds(BlockEntity e) { return e instanceof BaseContainerBlockEntity || e instanceof EnderChestBlockEntity; }

    static void fill(BlockPos p) {
        String name = name(level.getBlockState(p).getBlock());
        BlockEntity e = level.getBlockEntity(p);
        if (!(e instanceof BaseContainerBlockEntity)) return;
        e.loadWithComponents(input(filling(name)));
        e.setChanged();
    }

    static void perch(BlockPos center, boolean far) {
        int reach = far ? 40 : 10;
        double x = (random.nextInt(reach * 2 + 1) - reach) * 0.25;
        double y = (random.nextInt(9) - 1) * 0.25;
        player.setPos(center.getX() + 0.5 + x, center.getY() + y, center.getZ() + 0.5 + (random.nextInt(reach * 2 + 1) - reach) * 0.25);
        perch = player.position();
        player.setYRot(random.nextInt(16) * 22.5F - 180.0F);
        player.setYHeadRot(player.getYRot());
        player.setXRot((random.nextInt(13) - 6) * 15.0F);
        player.setShiftKeyDown(false);
        player.setOnGround(true);
        creative(random.nextInt(4) == 0);
        for (int i = 0; i < 3; i++) {
            int slot = random.nextInt(41);
            player.getInventory().setItem(slot, slot > 35 && slot < 40 ? ItemStack.EMPTY : made(goods(1)));
        }
    }

    static void leave() {
        if (player.containerMenu == player.inventoryMenu) player.inventoryMenu.removed(player); else player.closeContainer();
    }

    static void check() { if (!player.containerMenu.stillValid(player)) player.closeContainer(); }

    static void spin() throws Exception {
        seed();
        hour(clock + 1);
        beat();
        for (int x = -2; x <= 1; x++) for (int z = -2; z <= 1; z++) level.tickChunk(level.getChunk(x, z), 0);
        Method events = ServerLevel.class.getDeclaredMethod("runBlockEvents");
        events.setAccessible(true);
        events.invoke(level);
        check();
        ticking.forEach(e -> { if (e != stand && !e.isRemoved()) level.tickNonPassenger(e); });
        level.tickBlockEntities();
        player.setPos(perch);
        check();
        light.runLightUpdates();
        for (Entity e : added()) if (Math.abs(e.getX()) > 24.0 || Math.abs(e.getZ()) > 24.0 || e.getY() < 186.0) e.discard();
    }

    static void tidy(BlockPos center) {
        for (int y = 0; y < 5; y++) for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) {
            if (level.getBlockEntity(center.offset(x, y, z)) instanceof ShulkerBoxBlockEntity box && !box.isClosed()) {
                for (Entity e : added()) e.discard();
                return;
            }
        }
    }


    static void examine(BlockPos center) throws Exception {
        long boxes = 7;
        for (int y = -1; y < 5; y++) for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) {
            BlockEntity e = level.getBlockEntity(center.offset(x, y, z));
            if (e instanceof DecoratedPotBlockEntity) {
                CompoundTag tag = e.saveWithFullMetadata(level.registryAccess());
                for (String name : List.of("sherds", "components")) boxes = mix(boxes, tag.get(name) == null ? 0 : MenusOracle.hash(tag.get(name)));
            }
            if (!holds(e)) continue;
            boxes = mix(boxes, MenusOracle.hash(e.saveWithFullMetadata(level.registryAccess())));
            if (e instanceof ShulkerBoxBlockEntity box) {
                boxes = mix(boxes, number(ShulkerBoxBlockEntity.class, "openCount", e));
                boxes = mix(mix(boxes, Float.floatToRawIntBits(box.getProgress(0.0F))), Float.floatToRawIntBits(box.getProgress(1.0F)));
            } else if (e instanceof ChestBlockEntity || e instanceof BarrelBlockEntity || e instanceof EnderChestBlockEntity) {
                Class<?> type = e instanceof ChestBlockEntity ? ChestBlockEntity.class : e.getClass();
                boxes = mix(boxes, ((ContainerOpenersCounter) field(type, "openersCounter").get(e)).getOpenerCount());
            }
        }
        Oracle.line("crates_boxes", boxes);
        long hash = 7;
        for (int i = 0; i < 41; i++) hash = mix(hash, MenusOracle.hash(player.getInventory().getItem(i)));
        for (int i = 0; i < 27; i++) hash = mix(hash, MenusOracle.hash(player.getEnderChestInventory().getItem(i)));
        Oracle.line("crates_pockets", hash);
        hash = 7;
        for (Slot slot : player.containerMenu.slots) hash = mix(hash, MenusOracle.hash(slot.getItem()));
        Oracle.line("crates_menu", mix(hash, MenusOracle.hash(player.containerMenu.getCarried())));
        hash = 7;
        for (Entity e : added()) if (e instanceof ItemEntity item) hash = mix(hash, MenusOracle.hash(item.getItem()));
        Oracle.line("crates_ground", hash);
        watch(center, 4);
    }

    static void press(int slot, int button, ContainerInput input) {
        seed();
        if (!player.containerMenu.stillValid(player)) return;
        player.containerMenu.clicked(slot, button, input, player);
        player.containerMenu.broadcastChanges();
        Oracle.line("crates_click", mix(MenusOracle.hash(player.containerMenu.getCarried()), level.getRandom().nextInt(1000000)));
    }

    static void clicks() {
        int size = player.containerMenu.slots.size();
        for (int i = random.nextInt(8); i >= 0; i--) {
            int slot = random.nextInt(3) == 0 ? random.nextInt(Math.min(size, 12)) : random.nextInt(size);
            int roll = random.nextInt(12);
            if (roll < 5) press(slot, random.nextInt(2), ContainerInput.PICKUP);
            else if (roll < 8) press(slot, random.nextInt(2), ContainerInput.QUICK_MOVE);
            else if (roll < 9) press(-999, random.nextInt(2), ContainerInput.PICKUP);
            else if (roll < 10) {
                int way = random.nextInt(3);
                press(-999, way << 2, ContainerInput.QUICK_CRAFT);
                for (int n = 0; n < 3; n++) press((slot + n) % size, 1 | way << 2, ContainerInput.QUICK_CRAFT);
                press(-999, 2 | way << 2, ContainerInput.QUICK_CRAFT);
            } else press(slot, random.nextInt(9), INPUTS[random.nextInt(INPUTS.length)]);
        }
    }

    static void touch(BlockHitResult hit) {
        seed();
        InteractionResult result = player.isWithinBlockInteractionRange(hit.getBlockPos(), 1.0)
            ? player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit) : InteractionResult.PASS;
        Oracle.line("crates_used", mix(result.consumesAction() ? 1 : 0, player.containerMenu == player.inventoryMenu ? 0 : player.containerMenu.slots.size()));
    }

    static void pair(BlockPos p) {
        Direction facing = Direction.from2DDataValue(random.nextInt(4));
        BlockState state = block(any("chest chest trapped_chest copper_chest".split(" "))).defaultBlockState().setValue(ChestBlock.FACING, facing);
        level.setBlock(p, state.setValue(ChestBlock.TYPE, ChestType.LEFT), 2);
        level.setBlock(p.relative(facing.getClockWise()), state.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
        fill(p);
        fill(p.relative(facing.getClockWise()));
    }

    static void reload(BlockPos center) {
        leave();
        List<BlockPos> places = new ArrayList<>();
        List<CompoundTag> tags = new ArrayList<>();
        for (int y = -1; y < 5; y++) for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) {
            BlockPos p = center.offset(x, y, z);
            BlockEntity e = level.getBlockEntity(p);
            if (!holds(e)) continue;
            places.add(p);
            tags.add(e.saveWithFullMetadata(level.registryAccess()));
            level.removeBlockEntity(p);
        }
        for (int i = 0; i < tags.size(); i++) level.setBlockEntity(BlockEntity.loadStatic(places.get(i), level.getBlockState(places.get(i)), tags.get(i), level.registryAccess()));
    }

    static void act(BlockPos center) throws Exception {
        int roll = random.nextInt(29);
        BlockPos p = cell(center);
        if (roll < 4) {
            player.getInventory().setItem(player.getInventory().getSelectedSlot(), made(crate(any(BOXES))));
            player.setShiftKeyDown(random.nextInt(3) != 0 || level.getBlockState(p).is(Blocks.HOPPER));
            touch(hit(p, Direction.from3DDataValue(random.nextInt(6))));
            player.setShiftKeyDown(false);
        } else if (roll < 6) {
            BlockState state = dry(anyState(block(any(random.nextBoolean() ? BOXES : AROUND))));
            seed();
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(p, state, 3);
        } else if (roll < 7) {
            seed();
            leave();
            pair(p);
        } else if (roll < 9) {
            seed();
            leave();
            fill(p);
        } else if (roll < 14) {
            for (int i = 0; i < 6 && !takesMenu(name(level.getBlockState(p).getBlock())); i++) p = cell(center);
            String name = name(level.getBlockState(p).getBlock());
            if (takesMenu(name) && !Set.of("hopper", "decorated_pot").contains(name)) {
                BlockHitResult hit = hit(p, Direction.from3DDataValue(random.nextInt(6)));
                for (Entity e : added()) if (name.endsWith("shulker_box")) e.discard();
                touch(hit);
            }
        } else if (roll < 18) clicks();
        else if (roll < 19) {
            seed();
            leave();
        } else if (roll < 21) destroy(p);
        else if (roll < 22) {
            seed();
            level.destroyBlock(p, random.nextInt(4) != 0);
        } else if (roll < 23) {
            seed();
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        } else if (roll < 24) perch(center, random.nextInt(3) == 0);
        else if (roll < 26) {
            for (int i = random.nextInt(4); i >= 0; i--) {
                BlockPos at = cell(center);
                double x = at.getX() + 0.25 + random.nextInt(3) * 0.25;
                ItemEntity made = new ItemEntity(level, x, at.getY() + 0.75, at.getZ() + 0.25 + random.nextInt(3) * 0.25, made(goods(1)), 0, 0, 0);
                start = Start.HURLED;
                level.addFreshEntity(made);
                start = Start.USUAL;
            }
        } else if (roll < 27) {
            int long_ = random.nextInt(3) == 0 ? 210 : 30;
            for (int i = 0; i < long_; i++) {
                spin();
                tidy(center);
            }
        } else if (roll < 28) {
            BlockState state = level.getBlockState(p);
            seed();
            Oracle.line("crates_signal", holds(level.getBlockEntity(p)) && state.hasAnalogOutputSignal() ? state.getAnalogOutputSignal(level, p, Direction.NORTH) : 0);
        } else if (random.nextInt(4) == 0) {
            PrimedTnt tnt = new PrimedTnt(level, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, null);
            tnt.setFuse(2);
            level.addFreshEntity(tnt);
            tnt.setDeltaMovement(Vec3.ZERO);
        } else reload(center);
        seed();
    }

    static void lids() throws Exception {
        for (int n = 0; n < 60; n++) {
            BlockPos center = somewhere();
            leave();
            empty(center, 12, n * 1000);
            floor(center, 5, Blocks.STONE.defaultBlockState());
            cooked = any(COOKED);
            perch(center.west(2), false);
            Direction east = Direction.EAST;
            BlockPos over = center.above();
            BlockPos beside = over.relative(east).above();
            Direction other = random.nextBoolean() ? Direction.DOWN : Direction.from3DDataValue(random.nextInt(6));
            level.setBlock(center, block(any("chest trapped_chest ender_chest barrel".split(" "))).defaultBlockState(), 2);
            level.setBlock(over, Blocks.SHULKER_BOX.defaultBlockState().setValue(ShulkerBoxBlock.FACING, east), 2);
            level.setBlock(beside, Blocks.SHULKER_BOX.defaultBlockState().setValue(ShulkerBoxBlock.FACING, other), 2);
            for (int i = 0; i < 12; i++) {
                int pick = random.nextInt(4);
                if (pick == 3) {
                    seed();
                    leave();
                } else touch(hit(pick == 0 ? center : pick == 1 ? over : beside, Direction.from3DDataValue(random.nextInt(6))));
                for (int t = random.nextInt(9); t > 0; t--) spin();
                examine(center);
            }
        }
    }

    static void pots() throws Exception {
        for (int n = 0; n < 200; n++) {
            BlockPos center = somewhere();
            leave();
            empty(center, 12, n * 1000);
            climate();
            floor(center, 5, Blocks.STONE.defaultBlockState());
            cooked = any(COOKED);
            perch(center, false);
            String name = any("decorated_pot decorated_pot dispenser dropper".split(" "));
            player.getInventory().setItem(0, made(crate(name)));
            touch(hit(center.below(), Direction.UP));
            examine(center);
            if (!name.equals("decorated_pot")) {
                seed();
                level.setBlock(center.above(), Blocks.HOPPER.defaultBlockState(), 2);
                fill(center.above());
                for (int i = 0; i < 40; i++) spin();
                examine(center);
            }
            if (random.nextBoolean()) player.getInventory().setItem(0, made(one("diamond_pickaxe", 1)));
            if (random.nextInt(3) != 0) destroy(center);
            else {
                seed();
                level.destroyBlock(center, true);
            }
            examine(center);
        }
    }

    static void crates() throws Exception {
        for (int n = 0; n < 300; n++) {
            BlockPos center = somewhere();
            leave();
            empty(center, 12, n * 1000);
            player.getInventory().clearContent();
            player.getInventory().setSelectedSlot(0);
            player.getEnderChestInventory().clearContent();
            climate();
            floor(center, 5, Blocks.STONE.defaultBlockState());
            cooked = any(COOKED);
            wet = false;
            perch(center, false);
            for (int i = 0; i < 10; i++) {
                BlockPos p = cell(center);
                BlockState state = dry(anyState(block(any(BOXES))));
                seed();
                level.setBlock(p, state, 2);
                fill(p);
            }
            light.runLightUpdates();
            for (int i = 0; i < 40; i++) {
                act(center);
                examine(center);
                for (int t = random.nextInt(5); t > 0; t--) {
                    spin();
                    tidy(center);
                }
                examine(center);
            }
        }
    }

    static void shoved() throws Exception {
        for (int n = 0; n < 160; n++) {
            BlockPos center = somewhere();
            leave();
            empty(center, 12, n * 1000);
            climate();
            floor(center.below(2), 5, Blocks.STONE.defaultBlockState());
            cooked = any(COOKED);
            perch(center, true);
            Direction way = Direction.from3DDataValue(random.nextInt(6));
            BlockPos at = center.relative(way);
            BlockState state = dry(anyState(block(any(BOXES))));
            boolean sticky = random.nextBoolean();
            seed();
            level.setBlock(at, state, 2);
            fill(at);
            if (random.nextBoolean()) level.setBlock(at, Blocks.SLIME_BLOCK.defaultBlockState(), 2);
            level.setBlock(at.relative(way), dry(anyState(block(any(BOXES)))), 2);
            fill(at.relative(way));
            level.setBlock(center, (sticky ? Blocks.STICKY_PISTON : Blocks.PISTON).defaultBlockState().setValue(BlockStateProperties.FACING, way), 2);
            light.runLightUpdates();
            BlockPos button = center.relative(way.getOpposite());
            for (int i = 0; i < 4; i++) {
                seed();
                level.setBlock(button, (i % 2 == 0 ? Blocks.REDSTONE_BLOCK : Blocks.AIR).defaultBlockState(), 3);
                for (int t = 0; t < 4; t++) spin();
                examine(center);
            }
        }
    }

    static void pockets() throws Exception {
        EntityEquipment worn = (EntityEquipment) field(LivingEntity.class, "equipment").get(player);
        String[] places = "feet legs chest head offhand".split(" ");
        leave();
        for (int n = 0; n < 200; n++) {
            cooked = any(COOKED);
            CompoundTag tag = new CompoundTag();
            player.getInventory().clearContent();
            player.getInventory().setSelectedSlot(random.nextInt(9));
            if (random.nextInt(8) != 0) tag.put("Inventory", inside(38, 1, true));
            if (random.nextInt(8) != 0) tag.put("EnderItems", inside(29, 1, true));
            CompoundTag on = new CompoundTag();
            for (String place : places) if (random.nextInt(3) == 0) on.put(place, goods(1));
            if (!on.isEmpty()) tag.put("equipment", on);
            ValueInput from = input(tag);
            player.getInventory().load(from.listOrEmpty("Inventory", net.minecraft.world.ItemStackWithSlot.CODEC));
            player.getEnderChestInventory().fromSlots(from.listOrEmpty("EnderItems", net.minecraft.world.ItemStackWithSlot.CODEC));
            worn.setAll(from.read("equipment", EntityEquipment.CODEC).orElseGet(EntityEquipment::new));
            long hash = 7;
            for (int i = 0; i < 41; i++) hash = mix(hash, MenusOracle.hash(player.getInventory().getItem(i)));
            for (int i = 0; i < 27; i++) hash = mix(hash, MenusOracle.hash(player.getEnderChestInventory().getItem(i)));
            Oracle.line("pockets_read", hash);
            for (int i = 0; i < 6; i++) player.getInventory().setItem(random.nextInt(41), random.nextInt(3) == 0 ? ItemStack.EMPTY : made(goods(1)));
            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            player.getInventory().save(out.list("Inventory", net.minecraft.world.ItemStackWithSlot.CODEC));
            player.getEnderChestInventory().storeAsSlots(out.list("EnderItems", net.minecraft.world.ItemStackWithSlot.CODEC));
            if (!worn.isEmpty()) out.store("equipment", EntityEquipment.CODEC, worn);
            Oracle.line("pockets_kept", MenusOracle.hash(out.buildResult()));
        }
    }

    static void busy(WorldOracle.Server server) {
        try {
            counter = (java.util.concurrent.atomic.AtomicInteger) field(ServerLevel.class, "ENTITY_COUNTER").get(null);
            counter.set(1000000000);
            ChestsOracle.open(server.overworld());
            open(server);
            random = new XoroshiroRandomSource(263);
            ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            MenusOracle.ops = ops;
            hook();
            admit();
            stand.setPos(0, 300, 0);
            crates();
            lids();
            pots();
            shoved();
            pockets();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception { dump(CratesOracle::busy); }
}
