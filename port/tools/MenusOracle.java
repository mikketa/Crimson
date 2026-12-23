// The game's side of parity/menus.blood: every item, stacks written and read as NBT, every recipe, clicks in the real menus and furnaces that burn.
// The player is a real one on a real server, but what they drop is only listed. The random source of the level is seeded again before each click.
import com.mojang.authlib.GameProfile;
import java.util.*;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.core.*;
import net.minecraft.core.component.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.minecraft.util.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.phys.*;

class MenusOracle {
    static final String[] POOL = {
        "stone", "stone", "oak_planks", "oak_planks", "oak_log", "stick", "iron_ingot", "diamond_sword", "diamond_sword", "iron_helmet", "golden_boots",
        "elytra", "shield", "bucket", "bucket", "lava_bucket", "water_bucket", "honey_bottle", "bundle", "red_bundle", "shulker_box", "white_banner",
        "ender_pearl", "ender_pearl", "carved_pumpkin", "coal", "coal", "leather_chestplate", "red_dye", "wet_sponge", "iron_sword", "milk_bucket"};
    static final String[] SPECIAL = {
        "leather_chestplate", "leather_boots", "red_dye", "blue_dye", "yellow_dye", "white_banner", "white_banner", "red_banner", "shield", "written_book",
        "writable_book", "gunpowder", "gunpowder", "paper", "firework_star", "firework_star", "fire_charge", "diamond", "glowstone_dust", "feather",
        "gold_nugget", "iron_sword", "iron_sword", "fishing_rod", "fishing_rod", "creeper_head", "red_shulker_box", "red_bundle", "filled_map", "map",
        "lingering_potion", "arrow", "brick", "angler_pottery_sherd", "wolf_armor", "honey_bottle"};
    static final String[][] GROUPS = {
        {"red_banner", "red_banner", "white_banner"}, {"white_banner", "red_banner", "shield"}, {"written_book", "writable_book", "writable_book"},
        {"gunpowder", "red_dye", "blue_dye", "glowstone_dust", "diamond", "feather", "creeper_head", "fire_charge"}, {"paper", "gunpowder", "gunpowder", "firework_star"},
        {"filled_map", "map", "map"}, {"leather_boots", "red_dye", "yellow_dye", "blue_dye"}, {"firework_star", "red_dye", "blue_dye"}, {"iron_sword", "fishing_rod"}};
    static final String[] TRAITS = {
        "max_stack_size", "max_damage", "damage", "repair_cost", "enchantments", "stored_enchantments", "potion_contents", "lore", "dye", "fireworks",
        "pot_decorations", "bundle_contents", "charged_projectiles", "banner_patterns", "container", "bees"};
    static final String[] SHAPES = {"minecraft:small_ball", "minecraft:star", "minecraft:burst"};
    static final String[] GONE = {"max_damage", "rarity", "trim", "cooking_fuel", "equippable", "item_name", "bees"};
    static final String[] COOKED = {"iron_ore", "beef", "wet_sponge", "oak_log", "raw_gold", "potato", "sand"};
    static final ContainerInput[] INPUTS = {
        ContainerInput.PICKUP, ContainerInput.QUICK_MOVE, ContainerInput.SWAP, ContainerInput.CLONE, ContainerInput.THROW, ContainerInput.QUICK_CRAFT,
        ContainerInput.PICKUP_ALL};
    static final BlockPos STOVE = PlayOracle.ARENA;

    static ServerLevel level;
    static ServerPlayer player;
    static RegistryOps<Tag> ops;
    static RandomSource dice;
    static long dropped;
    static List<Item> sorted;

    static long mix(long hash, long value) { return hash * 31 + value; }

    static long hash(Tag tag) {
        long h = tag.getId();
        switch (tag) {
            case FloatTag t -> h = mix(h, Float.floatToRawIntBits(t.floatValue()) & 0xFFFFFFFFL);
            case DoubleTag t -> h = mix(h, Double.doubleToRawLongBits(t.doubleValue()));
            case NumericTag t -> h = mix(h, t.longValue());
            case StringTag t -> h = mix(h, t.value().hashCode());
            case CompoundTag t -> {
                long sum = 0;
                for (String key : t.keySet()) sum += mix(mix(7, key.hashCode()), hash(t.get(key))) * 0x9E3779B97F4A7C15L;
                h = mix(h, sum);
            }
            case CollectionTag t -> {
                for (Tag each : t) h = mix(h, hash(each));
            }
            default -> {}
        }
        return h;
    }

    static long hash(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        long h = hash(ItemStack.CODEC.encodeStart(ops, stack).getOrThrow());
        return mix(h, BundleItem.getSelectedItemIndex(stack));
    }

    static String name(Item item) { return PlayOracle.name(item); }

    static void items() {
        for (Item item : sorted) {
            ItemStack stack = new ItemStack(item);
            long h = name(item).hashCode();
            if (item != Items.AIR) {
                h = mix(h, stack.getMaxStackSize());
                h = mix(h, stack.getMaxDamage());
                var worn = stack.get(DataComponents.EQUIPPABLE);
                h = mix(h, worn == null ? 0 : switch (worn.slot()) {
                    case FEET -> 1;
                    case LEGS -> 2;
                    case CHEST -> 3;
                    case HEAD -> 4;
                    case OFFHAND -> 5;
                    default -> 6;
                });
                h = mix(h, item.getCraftingRemainder() == null ? 0 : name(item.getCraftingRemainder().create().getItem()).hashCode());
                h = mix(h, item.canFitInsideContainerItems() ? 0 : 1);
                h = mix(h, item instanceof BannerItem banner ? banner.getColor().getId() : -1);
                for (String trait : TRAITS) {
                    DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(Identifier.withDefaultNamespace(trait));
                    TypedDataComponent<?> found = stack.getComponents().getTyped(type);
                    h = mix(h, found == null ? 0 : hash(found.encodeValue(ops).getOrThrow()));
                }
                for (Block block : List.of(Blocks.FURNACE, Blocks.SMOKER)) {
                    AbstractFurnaceBlockEntity oven = stove(block);
                    h = mix(h, burning(oven, "getBurnDuration", stack).intValue());
                    h = mix(h, Float.floatToRawIntBits(burning(oven, "getSpeedMultiplier", stack).floatValue()));
                }
            }
            Oracle.line("menu_item", h);
        }
    }

    static Number burning(AbstractFurnaceBlockEntity oven, String name, ItemStack stack) {
        try {
            var method = AbstractFurnaceBlockEntity.class.getDeclaredMethod(name, ServerLevel.class, ItemStack.class);
            method.setAccessible(true);
            return (Number) method.invoke(oven, level, stack);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static AbstractFurnaceBlockEntity stove(Block block) {
        if (!level.getBlockState(STOVE).is(block)) level.setBlock(STOVE, block.defaultBlockState(), PlayOracle.QUIET);
        return (AbstractFurnaceBlockEntity) level.getBlockEntity(STOVE);
    }

    static CompoundTag part(String name, int count, boolean slots) {
        CompoundTag c = new CompoundTag();
        c.putString("id", "minecraft:" + name);
        if (count > 1 || slots) c.putInt("count", count);
        return c;
    }

    static ListTag parts(int size) {
        ListTag list = new ListTag();
        for (int i = 0; i < size; i++) {
            String name = POOL[dice.nextInt(POOL.length)];
            int limit = PlayOracle.item(name).getDefaultMaxStackSize();
            list.add(dice.nextInt(4) == 0 ? StringTag.valueOf("minecraft:" + name) : part(name, 1 + dice.nextInt(limit), dice.nextBoolean()));
        }
        return list;
    }

    static void component(CompoundTag c, int roll) {
        switch (roll) {
            case 0 -> {
                c.remove("custom_name");
                c.remove("minecraft:custom_name");
                if (dice.nextBoolean()) c.putString("minecraft:custom_name", "n" + dice.nextInt(2));
                else {
                    CompoundTag text = new CompoundTag();
                    text.putString("text", "n" + dice.nextInt(2));
                    c.put("custom_name", text);
                }
            }
            case 1 -> c.putInt("minecraft:damage", dice.nextInt(40));
            case 2 -> {
                CompoundTag levels = new CompoundTag();
                if (dice.nextInt(3) > 0) levels.putInt("minecraft:binding_curse", 1);
                if (dice.nextBoolean()) levels.putInt("sharpness", 1 + dice.nextInt(5));
                if (dice.nextInt(4) == 0) levels.putInt("minecraft:vanishing_curse", 1);
                c.put("minecraft:enchantments", levels);
            }
            case 3 -> c.putInt("minecraft:repair_cost", dice.nextInt(3));
            case 4 -> c.putInt("minecraft:max_stack_size", 1 + dice.nextInt(99));
            case 5 -> {
                String gone = GONE[dice.nextInt(GONE.length)];
                if (!c.contains("minecraft:" + gone)) c.put("!minecraft:" + gone, new CompoundTag());
            }
            case 6 -> c.put("minecraft:bundle_contents", parts(dice.nextInt(4)));
            case 7 -> {
                CompoundTag data = new CompoundTag();
                data.putLong("a", dice.nextInt(3));
                data.putString("b", "é");
                c.put("minecraft:custom_data", data);
            }
            case 8 -> c.put("minecraft:unbreakable", new CompoundTag());
            case 9 -> c.putInt("minecraft:dyed_color", dice.nextInt(1 << 24));
            case 10 -> {
                ListTag list = new ListTag();
                for (Tag each : parts(1 + dice.nextInt(3))) {
                    CompoundTag slot = new CompoundTag();
                    slot.putInt("slot", dice.nextInt(6));
                    slot.put("item", each);
                    list.add(slot);
                }
                c.put("minecraft:container", list);
            }
            case 11 -> {
                ListTag lines = new ListTag();
                for (int i = dice.nextInt(3); i > 0; i--) lines.add(StringTag.valueOf("line" + i));
                c.put("minecraft:lore", lines);
            }
            case 12 -> {
                int most = 1 + dice.nextInt(60);
                if (!c.contains("!minecraft:max_damage")) c.putInt("minecraft:max_damage", most);
            }
            case 13 -> {
                CompoundTag potion = new CompoundTag();
                potion.putString("potion", "minecraft:swiftness");
                c.put("minecraft:potion_contents", potion);
            }
            case 14 -> c.putString("minecraft:item_model", "minecraft:stone");
            case 15 -> {
                ListTag layers = new ListTag();
                for (int i = 1 + dice.nextInt(7); i > 0; i--) {
                    CompoundTag layer = new CompoundTag();
                    layer.putString("pattern", "minecraft:creeper");
                    layer.putString("color", "red");
                    layers.add(layer);
                }
                c.put("minecraft:banner_patterns", layers);
            }
            case 16 -> {
                CompoundTag book = new CompoundTag();
                CompoundTag title = new CompoundTag();
                title.putString("raw", "t");
                book.put("title", title);
                book.putString("author", "a");
                int generation = dice.nextInt(4);
                if (generation > 0) book.putInt("generation", generation);
                c.put("minecraft:written_book_content", book);
            }
            case 17 -> {
                CompoundTag star = new CompoundTag();
                star.putString("shape", SHAPES[dice.nextInt(3)].substring(10));
                star.put("colors", new IntArrayTag(new int[] {dice.nextInt(1 << 24), 5}));
                if (dice.nextBoolean()) star.putBoolean("has_trail", true);
                c.put("minecraft:firework_explosion", star);
            }
            case 18 -> c.putInt("minecraft:map_id", dice.nextInt(3));
            case 19 -> c.put("minecraft:stored_enchantments", new CompoundTag());
            default -> {}
        }
    }

    static CompoundTag any(String name) {
        CompoundTag tag = part(name, 1 + dice.nextInt(PlayOracle.item(name).getDefaultMaxStackSize()), true);
        CompoundTag c = new CompoundTag();
        if (dice.nextInt(3) == 0) component(c, dice.nextInt(4));
        if (name.endsWith("bundle") && dice.nextInt(3) > 0) c.put("minecraft:bundle_contents", parts(1 + dice.nextInt(2)));
        if (!c.isEmpty()) tag.put("components", c);
        return tag;
    }

    static ItemStack read(CompoundTag tag) { return ItemStack.CODEC.parse(ops, tag).result().orElse(ItemStack.EMPTY); }

    static ItemStack from(String[] pool) {
        ItemStack made = read(any(pool[dice.nextInt(pool.length)]));
        return made.getCount() > made.getMaxStackSize() ? ItemStack.EMPTY : made;
    }

    static void stacks() {
        ItemStack last = ItemStack.EMPTY;
        for (int i = 0; i < 6000; i++) {
            String name = dice.nextInt(3) == 0 ? name(sorted.get(1 + dice.nextInt(sorted.size() - 1))) : POOL[dice.nextInt(POOL.length)];
            CompoundTag tag = part(name, 1 + dice.nextInt(dice.nextInt(20) == 0 ? 110 : 64), dice.nextInt(4) > 0);
            CompoundTag c = new CompoundTag();
            for (int n = dice.nextInt(4); n > 0; n--) component(c, dice.nextInt(20));
            if (!c.isEmpty()) tag.put("components", c);
            ItemStack stack = read(tag);
            long h = hash(stack);
            if (!stack.isEmpty()) {
                h = mix(h, stack.getMaxStackSize());
                h = mix(h, stack.isDamageableItem() ? 1 : 0);
                h = mix(h, stack.getDamageValue());
                h = mix(h, stack.isStackable() ? 1 : 0);
                ItemStack twin = dice.nextBoolean() ? stack.copyWithCount(1) : read(any(name));
                h = mix(h, ItemStack.isSameItemSameComponents(stack, twin) ? 1 : 0);
                h = mix(h, ItemStack.isSameItemSameComponents(stack, last) ? 1 : 0);
                h = mix(h, hash(ItemStackTemplate.fromNonEmptyStack(stack).create()));
                last = stack;
            }
            Oracle.line("menu_stack", h);
        }
    }

    static ItemStack pick(Ingredient wanted) {
        List<String> names = new ArrayList<>(wanted.items().map(holder -> name(holder.value())).toList());
        Collections.sort(names);
        return new ItemStack(PlayOracle.item(names.get(dice.nextInt(names.size()))));
    }

    static void craft(List<ItemStack> cells, int width) {
        CraftingInput.Positioned positioned = CraftingInput.ofPositioned(width, width, cells);
        CraftingInput input = positioned.input();
        var found = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level);
        long h = 0;
        if (found.isPresent()) {
            h = mix(found.get().id().identifier().getPath().hashCode(), hash(found.get().value().assemble(input)));
            for (ItemStack left : found.get().value().getRemainingItems(input)) h = mix(h, hash(left));
        }
        Oracle.line("menu_recipe", h);
    }

    static void recipes() throws Exception {
        TreeMap<String, Integer> missing = new TreeMap<>();
        List<RecipeHolder<?>> all = new ArrayList<>(level.recipeAccess().getRecipes());
        all.sort(Comparator.comparing(holder -> holder.id().identifier().getPath()));
        for (RecipeHolder<?> holder : all) {
            if (holder.value() instanceof ShapedRecipe recipe) {
                for (int round = 0; round < 3; round++) {
                    int width = recipe.getWidth(), height = recipe.getHeight();
                    int left = dice.nextInt(4 - width), top = dice.nextInt(4 - height);
                    boolean flip = dice.nextBoolean();
                    List<ItemStack> cells = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
                    for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                        var wanted = recipe.getIngredients().get(x + y * width);
                        if (wanted.isPresent()) cells.set((flip ? width - 1 - x : x) + left + (y + top) * 3, pick(wanted.get()));
                    }
                    if (round == 2) cells.set(dice.nextInt(9), new ItemStack(PlayOracle.item(POOL[dice.nextInt(POOL.length)])));
                    craft(cells, 3);
                }
            } else if (holder.value() instanceof ShapelessRecipe recipe) {
                List<Ingredient> wanted = recipe.placementInfo().ingredients();
                for (int round = 0; round < 3; round++) {
                    List<ItemStack> cells = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
                    for (Ingredient each : wanted) {
                        int at = dice.nextInt(9);
                        while (!cells.get(at).isEmpty()) at = (at + 1) % 9;
                        cells.set(at, pick(each));
                    }
                    if (round == 2) cells.set(dice.nextInt(9), new ItemStack(PlayOracle.item(POOL[dice.nextInt(POOL.length)])));
                    craft(cells, 3);
                }
            } else if (Set.of("smithing_transform", "smithing_trim", "crafting_special_mapextending").contains(kind(holder)) || kind(holder).contains("brew")) {
                missing.merge(kind(holder), 1, Integer::sum);
            }
        }
        for (var each : missing.entrySet()) Oracle.line("menu_unported", mix(each.getKey().hashCode(), each.getValue()));
        for (int i = 0; i < 30000; i++) {
            List<ItemStack> cells = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
            int kinds = 1 + dice.nextInt(3);
            List<ItemStack> chosen = new ArrayList<>();
            String[] pool = dice.nextInt(3) == 0 ? SPECIAL : GROUPS[dice.nextInt(GROUPS.length)];
            for (int n = 0; n < kinds; n++) {
                String name = pool[dice.nextInt(pool.length)];
                CompoundTag tag = part(name, 1, true);
                CompoundTag c = new CompoundTag();
                if (dice.nextInt(3) == 0) component(c, dice.nextInt(19));
                if (name.equals("written_book")) component(c, 16);
                if (name.equals("filled_map")) component(c, 18);
                if (name.endsWith("_banner") && dice.nextBoolean()) component(c, 15);
                if (name.equals("firework_star") && dice.nextBoolean()) component(c, 17);
                if (name.startsWith("leather") && dice.nextBoolean()) component(c, 9);
                if (name.equals("iron_sword") || name.equals("fishing_rod")) {
                    component(c, 1);
                    if (dice.nextBoolean()) component(c, 2);
                }
                if (!c.isEmpty()) tag.put("components", c);
                chosen.add(read(tag));
            }
            boolean full = dice.nextInt(12) == 0;
            for (int at = 0; at < 9; at++) if (full || dice.nextInt(3) == 0) cells.set(at, chosen.get(dice.nextInt(kinds)).copy());
            craft(cells, 3);
        }
        for (int i = 0; i < 400; i++) {
            List<ItemStack> cells = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
            if (dice.nextBoolean()) {
                String[] parts = {"brick", "angler_pottery_sherd", "heart_pottery_sherd"};
                for (int at = 1; at < 9; at += 2) cells.set(at, new ItemStack(PlayOracle.item(parts[dice.nextInt(3)])));
            } else {
                CompoundTag tag = part("lingering_potion", 1, true);
                CompoundTag c = new CompoundTag();
                component(c, dice.nextBoolean() ? 13 : 0);
                tag.put("components", c);
                for (int at = 0; at < 9; at++) cells.set(at, at == 4 ? read(tag) : new ItemStack(Items.ARROW));
            }
            craft(cells, 3);
        }
        List<RecipeType<? extends SingleItemRecipe>> stations = List.of(
            RecipeType.SMELTING, RecipeType.BLASTING, RecipeType.SMOKING, RecipeType.CAMPFIRE_COOKING, RecipeType.STONECUTTING);
        for (var station : stations) for (Item item : sorted) {
            if (item == Items.AIR) continue;
            SingleRecipeInput input = new SingleRecipeInput(new ItemStack(item));
            long h = 0;
            for (RecipeHolder<?> holder : all) {
                if (holder.value().getType() != station || !((SingleItemRecipe) holder.value()).matches(input, level)) continue;
                h = mix(holder.id().identifier().getPath().hashCode(), hash(((SingleItemRecipe) holder.value()).assemble(input)));
                if (holder.value() instanceof AbstractCookingRecipe recipe) h = mix(mix(h, recipe.cookingTime()), Float.floatToRawIntBits(recipe.experience()));
                break;
            }
            Oracle.line("menu_cooked", h);
        }
    }

    static String kind(RecipeHolder<?> holder) { return BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()).getPath(); }

    static long look(AbstractContainerMenu menu) {
        long h = 7;
        for (Slot slot : menu.slots) h = mix(h, hash(slot.getItem()));
        for (int i = 36; i < 41; i++) h = mix(h, hash(player.getInventory().getItem(i)));
        return mix(mix(h, hash(menu.getCarried())), dropped);
    }

    static int experience() throws Exception {
        int sum = 0;
        for (Entity each : level.getEntities((Entity) null, new AABB(player.blockPosition()).inflate(30), e -> e instanceof ExperienceOrb || e instanceof ItemEntity)) {
            if (each instanceof ExperienceOrb orb) sum += orb.getValue() * (int) PlayOracle.field(ExperienceOrb.class, "count").get(orb);
            each.discard();
        }
        return sum;
    }

    static void act(AbstractContainerMenu menu, int slot, int button, ContainerInput input) throws Exception {
        long seed = dice.nextInt();
        level.getRandom().setSeed(seed);
        menu.clicked(slot, button, input, player);
        long probe = level.getRandom().nextInt();
        int gained = experience();
        Oracle.line("menu_click", mix(mix(look(menu), gained), gained > 0 ? 0 : probe));
    }

    static void clicks(AbstractContainerMenu menu, int count, AbstractFurnaceBlockEntity oven) throws Exception {
        int size = menu.slots.size();
        for (int i = 0; i < count; i++) {
            int slot = dice.nextInt(3) == 0 ? dice.nextInt(Math.min(size, 12)) : dice.nextInt(size);
            int roll = dice.nextInt(20);
            if (roll < 7) act(menu, slot, dice.nextInt(2), ContainerInput.PICKUP);
            else if (roll < 9) act(menu, slot, dice.nextInt(2), ContainerInput.QUICK_MOVE);
            else if (roll < 11) act(menu, slot, dice.nextInt(5) == 0 ? 40 : dice.nextInt(9), ContainerInput.SWAP);
            else if (roll < 12) act(menu, slot, 2, ContainerInput.CLONE);
            else if (roll < 13) act(menu, slot, dice.nextInt(2), ContainerInput.THROW);
            else if (roll < 15) act(menu, slot, dice.nextInt(2), ContainerInput.PICKUP_ALL);
            else if (roll < 17) {
                int way = dice.nextInt(3);
                act(menu, -999, way << 2, ContainerInput.QUICK_CRAFT);
                for (int n = dice.nextInt(5); n > 0; n--) act(menu, dice.nextInt(3) == 0 ? dice.nextInt(size) : (slot + n) % size, 1 | way << 2, ContainerInput.QUICK_CRAFT);
                act(menu, -999, 2 | way << 2, ContainerInput.QUICK_CRAFT);
            } else if (roll < 18) act(menu, -999, dice.nextInt(2), ContainerInput.PICKUP);
            else if (roll < 19) {
                int at = slot;
                for (int n = 0; n < size; n++) if (name(menu.slots.get((slot + n) % size).getItem().getItem()).endsWith("bundle")) {
                    at = (slot + n) % size;
                    break;
                }
                int entry = dice.nextInt(3);
                menu.setSelectedBundleItemIndex(at, entry);
                Oracle.line("menu_chosen", look(menu));
                if (dice.nextInt(3) == 0) menu.setSelectedBundleItemIndex(at, entry);
                Oracle.line("menu_chosen", look(menu));
            }
            else act(menu, slot, dice.nextInt(4), INPUTS[dice.nextInt(INPUTS.length)]);
            if (menu.getCarried().isEmpty() && dice.nextInt(3) == 0) menu.setCarried(from(POOL));
            if (dice.nextInt(12) == 0) player.getInventory().setItem(dice.nextInt(41), from(POOL));
            if (oven != null) {
                burn(oven, dice.nextInt(4) == 0 ? 1 + dice.nextInt(500) : dice.nextInt(3));
                if (dice.nextInt(4) == 0) act(menu, 2, dice.nextInt(2), dice.nextBoolean() ? ContainerInput.PICKUP : ContainerInput.QUICK_MOVE);
            }
        }
    }

    static void burn(AbstractFurnaceBlockEntity oven, int ticks) throws Exception {
        long h = 7;
        for (int i = 0; i < ticks; i++) {
            AbstractFurnaceBlockEntity.serverTick(level, STOVE, level.getBlockState(STOVE), oven);
            for (int n = 0; n < 4; n++) h = mix(h, ((ContainerData) PlayOracle.field(AbstractFurnaceBlockEntity.class, "dataAccess").get(oven)).get(n));
            h = mix(h, level.getBlockState(STOVE).getValue(AbstractFurnaceBlock.LIT) ? 1 : 0);
            for (int n = 0; n < 3; n++) h = mix(h, hash(oven.getItem(n)));
            for (ItemEntity each : level.getEntitiesOfClass(ItemEntity.class, new AABB(STOVE).inflate(2))) {
                h = mix(h, hash(each.getItem()));
                each.discard();
            }
        }
        Oracle.line("menu_burn", h);
    }

    static void scatter(net.minecraft.world.Container container, int size, int odds) {
        for (int i = 0; i < size; i++) container.setItem(i, dice.nextInt(odds) == 0 ? from(POOL) : ItemStack.EMPTY);
    }

    static void menus() throws Exception {
        Inventory own = player.getInventory();
        ContainerLevelAccess here = ContainerLevelAccess.create(level, STOVE);
        for (int round = 0; round < 180; round++) {
            boolean creative = dice.nextInt(4) == 0;
            player.gameMode.changeGameModeForPlayer(creative ? GameType.CREATIVE : GameType.SURVIVAL);
            scatter(own, 41, 2);
            own.setSelectedSlot(dice.nextInt(9));
            int size = round % 6 == 3 ? 54 : 27;
            SimpleContainer kept = new SimpleContainer(27), more = new SimpleContainer(27);
            Container box = size == 54 ? new CompoundContainer(kept, more) : kept;
            AbstractContainerMenu menu;
            AbstractFurnaceBlockEntity oven = null;
            switch (round % 6) {
                case 0 -> menu = player.inventoryMenu;
                case 1 -> menu = new CraftingMenu(1, own, here);
                case 2 -> {
                    scatter(box, size, 3);
                    menu = ChestMenu.threeRows(1, own, box);
                }
                case 3 -> {
                    scatter(box, size, 3);
                    menu = ChestMenu.sixRows(1, own, box);
                }
                case 4 -> menu = new ShulkerBoxMenu(1, own, box);
                default -> {
                    Block block = List.of(Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER).get(dice.nextInt(3));
                    level.setBlock(STOVE, Blocks.AIR.defaultBlockState(), PlayOracle.QUIET);
                    oven = stove(block);
                    String cooked = COOKED[dice.nextInt(COOKED.length)];
                    for (int i = 0; i < 9; i++) if (dice.nextBoolean()) own.setItem(i, new ItemStack(PlayOracle.item(cooked), 1 + dice.nextInt(20)));
                    CompoundTag lava = part("lava_bucket", 1 + dice.nextInt(3), true);
                    CompoundTag c = new CompoundTag();
                    c.putInt("minecraft:max_stack_size", 3);
                    lava.put("components", c);
                    if (dice.nextBoolean()) own.setItem(9, read(lava));
                    if (dice.nextBoolean()) oven.setItem(0, new ItemStack(PlayOracle.item(cooked), 1 + dice.nextInt(20)));
                    if (dice.nextInt(4) > 0) oven.setItem(1, dice.nextBoolean() ? read(lava) : new ItemStack(Items.COAL, 1 + dice.nextInt(9)));
                    menu = oven.createMenu(1, own, player);
                }
            }
            player.containerMenu = menu;
            menu.setCarried(ItemStack.EMPTY);
            dropped = 0;
            if (round % 6 < 2) for (int i = 1; i <= (round % 6 == 0 ? 4 : 9); i++) if (dice.nextInt(3) > 0) menu.slots.get(i).set(from(new String[] {"oak_planks", "oak_log", "stick", "iron_ingot", "stone", "coal", "honey_bottle", "iron_sword", "milk_bucket"}));
            if (round % 6 == 1 && dice.nextBoolean()) {
                for (int i = 1; i < 10; i++) menu.slots.get(i).set(ItemStack.EMPTY);
                CompoundTag banner = part("red_banner", 1 + dice.nextInt(5), true);
                CompoundTag c = new CompoundTag();
                component(c, 15);
                banner.put("components", c);
                menu.slots.get(1).set(read(banner));
                menu.slots.get(5).set(new ItemStack(PlayOracle.item("red_banner"), 1 + dice.nextInt(5)));
                for (int i = 0; i < 2; i++) act(menu, 0, dice.nextInt(2), dice.nextBoolean() ? ContainerInput.PICKUP : ContainerInput.QUICK_MOVE);
            }
            if (round % 6 == 1) {
                for (int i = 1; i < 10; i++) menu.slots.get(i).set(i == 1 || i == 4 ? new ItemStack(PlayOracle.item("oak_planks"), 1 + dice.nextInt(9)) : ItemStack.EMPTY);
                menu.setCarried(new ItemStack(Items.STICK, 1 + dice.nextInt(60)));
                act(menu, 2, dice.nextInt(2), ContainerInput.PICKUP_ALL);
            }
            if (round % 6 == 0) {
                CompoundTag helmet = part("iron_helmet", 1, true);
                CompoundTag c = new CompoundTag();
                component(c, 2);
                helmet.put("components", c);
                if (dice.nextBoolean()) for (int i = 0; i < 36; i++) if (own.getItem(i).isEmpty()) own.setItem(i, new ItemStack(Items.DIAMOND_SWORD));
                own.setItem(39, read(helmet));
                own.setItem(3, new ItemStack(PlayOracle.item("carved_pumpkin"), 1 + dice.nextInt(4)));
                for (int i = 0; i < 2; i++) act(menu, 5, i == 0 ? 3 : 0, i == 0 ? ContainerInput.SWAP : ContainerInput.PICKUP);
            }
            for (Slot slot : menu.slots) Oracle.line("menu_spot", mix(slot.x, slot.y));
            clicks(menu, 60, oven);
            if (menu instanceof AbstractFurnaceMenu furnace) {
                Oracle.f("menu_bar", furnace.getBurnProgress());
                Oracle.f("menu_bar", furnace.getLitProgress());
            }
            menu.removed(player);
            Oracle.line("menu_closed", look(menu));
            if (oven != null) Oracle.line("menu_saved", hash(oven.saveCustomOnly(level.registryAccess())));
            else if (round % 6 > 1) {
                NonNullList<ItemStack> list = NonNullList.withSize(27, ItemStack.EMPTY);
                for (int i = 0; i < 27; i++) list.set(i, kept.getItem(i));
                var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                ContainerHelper.saveAllItems(out, list);
                Oracle.line("menu_saved", hash(out.buildResult()));
            }
            player.containerMenu = player.inventoryMenu;
            experience();
        }
    }

    static void ovens() throws Exception {
        String[] fuels = {"stick", "bamboo", "red_carpet", "oak_slab", "oak_button", "bucket", "stone", "coal"};
        for (int round = 0; round < 90; round++) {
            level.setBlock(STOVE, Blocks.AIR.defaultBlockState(), PlayOracle.QUIET);
            AbstractFurnaceBlockEntity oven = stove(List.of(Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER).get(round % 3));
            String cooked = new String[] {"iron_ore", "raw_gold", "beef"}[round % 3];
            for (int turn = 0; turn < 25; turn++) {
                int roll = dice.nextInt(6);
                if (roll < 2) oven.setItem(0, new ItemStack(PlayOracle.item(cooked), 1 + dice.nextInt(5)));
                else if (roll < 4) oven.setItem(1, new ItemStack(PlayOracle.item(fuels[dice.nextInt(fuels.length)]), 1 + dice.nextInt(2)));
                else if (roll < 5) oven.setItem(dice.nextInt(3), ItemStack.EMPTY);
                burn(oven, 1 + dice.nextInt(90));
            }
        }
    }

    static BaseContainerBlockEntity holder(BlockPos at, int kind) {
        Block block = List.of(Blocks.CHEST, Blocks.FURNACE, Blocks.SHULKER_BOX, Blocks.HOPPER, Blocks.BARREL).get(kind);
        level.setBlock(at, Blocks.AIR.defaultBlockState(), PlayOracle.QUIET);
        level.setBlock(at, block.defaultBlockState(), PlayOracle.QUIET);
        BaseContainerBlockEntity made = (BaseContainerBlockEntity) level.getBlockEntity(at);
        int odds = 1 + dice.nextInt(4);
        boolean bare = dice.nextInt(3) == 0;
        for (int i = 0; i < made.getContainerSize(); i++) if (dice.nextInt(odds) == 0 && !bare) made.setItem(i, from(POOL));
        if (kind == 1 && dice.nextBoolean()) made.setItem(1, new ItemStack(PlayOracle.item(new String[] {"water_bucket", "bucket", "lava_bucket", "coal"}[dice.nextInt(4)])));
        return made;
    }

    static long look(BaseContainerBlockEntity box) throws Exception {
        long h = 7;
        for (int i = 0; i < box.getContainerSize(); i++) h = mix(h, hash(box.getItem(i)));
        if (box instanceof HopperBlockEntity) h = mix(h, (int) PlayOracle.field(HopperBlockEntity.class, "cooldownTime").get(box));
        if (box instanceof AbstractFurnaceBlockEntity) h = mix(h, ((ContainerData) PlayOracle.field(AbstractFurnaceBlockEntity.class, "dataAccess").get(box)).get(3));
        return h;
    }

    static void hoppers() throws Exception {
        for (int round = 0; round < 150; round++) {
            boolean down = dice.nextInt(3) > 0;
            BlockPos next = down ? STOVE.below() : STOVE.east();
            level.setBlock(STOVE.below(), Blocks.AIR.defaultBlockState(), PlayOracle.QUIET);
            level.setBlock(STOVE.east(), Blocks.AIR.defaultBlockState(), PlayOracle.QUIET);
            HopperBlockEntity own = (HopperBlockEntity) holder(STOVE, 3);
            BlockState state = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, down ? Direction.DOWN : Direction.EAST);
            level.setBlock(STOVE, state, PlayOracle.QUIET);
            BaseContainerBlockEntity above = holder(STOVE.above(), dice.nextInt(5));
            BaseContainerBlockEntity into = holder(next, dice.nextInt(5));
            for (int time = 1; time < 60; time++) {
                ((net.minecraft.world.level.storage.ServerLevelData) level.getLevelData()).setGameTime(time);
                boolean first = dice.nextBoolean();
                for (int turn = 0; turn < 3; turn++) {
                    BaseContainerBlockEntity acts = turn == 1 ? own : (turn == 0) == first ? above : into;
                    if (acts instanceof HopperBlockEntity hopper && (acts != into || down)) HopperBlockEntity.pushItemsTick(level, hopper.getBlockPos(), hopper.getBlockState(), hopper);
                }
                if (dice.nextInt(20) == 0) {
                    ItemEntity found = new ItemEntity(level, 0, 200, 0, from(POOL));
                    HopperBlockEntity.addItem(own, found);
                    Oracle.line("menu_picked", hash(found.getItem()));
                }
                if (dice.nextInt(6) == 0) own.clearContent();
                Oracle.line("menu_hopper", mix(mix(look(own), look(above)), look(into)));
            }
        }
    }

    static void run(WorldOracle.Server server) {
        try {
            ChestsOracle.open(server.overworld());
            PlayOracle.open(server);
            level = PlayOracle.level;
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(new UUID(3, 4), "player"), false);
            player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation()) {
                @Override public ItemEntity drop(ItemStack stack, boolean thrown, Prediction prediction) {
                    if (!stack.isEmpty()) dropped = mix(mix(dropped, hash(stack)), thrown ? 1 : 0);
                    return null;
                }
            };
            new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, cookie) {
                @Override public void send(Packet<?> packet) {}
                @Override public void send(Packet<?> packet, ChannelFutureListener listener) {}
            };
            player.setPos(STOVE.getX() + 3.5, STOVE.getY(), STOVE.getZ() + 0.5);
            ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            dice = new LegacyRandomSource(2026);
            sorted = new ArrayList<>(BuiltInRegistries.ITEM.stream().toList());
            sorted.sort(Comparator.comparing(MenusOracle::name));
            sorted.remove(Items.AIR);
            sorted.add(0, Items.AIR);
            items();
            stacks();
            recipes();
            menus();
            ovens();
            hoppers();
            ChestsOracle.run();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void dump() throws Exception {
        org.apache.logging.log4j.core.config.Configurator.setAllLevels("", org.apache.logging.log4j.Level.FATAL);
        try {
            FeaturesOracle.serve(42, MenusOracle::run);
        } catch (Throwable e) {
            e.printStackTrace(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true));
            Runtime.getRuntime().halt(1);
        }
    }
}
