// The game's side of parity/chests.blood: components taken away, shapeless recipes made for this, halves of double chests, enchantments,
// maps that lead to a structure, and every table of loot that a container can hold, on the same server as MenusOracle.
import java.util.*;
import java.util.stream.Stream;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.*;
import net.minecraft.core.component.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.saveddata.maps.*;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.functions.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.Vec3;

class ChestsOracle {
    static final Set<String> GONE = new TreeSet<>(List.of((
        "additional_trade_cost attack_animation attack_range attribute_modifiers banner_patterns base_color bees block_entity_data block_state "
        + "block_transformer blocks_attacks break_sound brewing_fuel bucket_entity_data bundle_contents can_break can_place_on charged_projectiles "
        + "chicken/variant compostable consumable container container_loot cooking_fuel creative_slot_lock cushion/color custom_data custom_model_data "
        + "custom_name damage damage_resistant damage_type death_protection debug_stick_state dye dyed_color enchantable enchantment_glint_override "
        + "enchantments entity_data equippable firework_explosion fireworks food glider instrument intangible_projectile interact_animation item_model "
        + "item_name jukebox_playable kinetic_weapon lock lodestone_tracker lore map_decorations map_id map_post_processing max_damage max_stack_size "
        + "minimum_attack_charge mob_visibility ominous_bottle_amplifier piercing_weapon pot_decorations potion_contents potion_duration_scale "
        + "provides_banner_patterns provides_pottery_pattern provides_trim_material rarity recipes repair_cost repairable sign_text_back "
        + "sign_text_front stored_enchantments suspicious_stew_effects tool tooltip_display trim unbreakable use_cooldown use_effects use_remainder "
        + "villager_food waxed weapon writable_book_content written_book_content").split(" ")));
    static final String[] TRAITS = {"enchantable", "map_decorations", "suspicious_stew_effects", "ominous_bottle_amplifier", "instrument"};
    static final String[] LIKELY = {"stick", "stone", "coal", "paper", "bone", "string"};
    static final String[] TAGS = {"on_random_loot", "in_enchanting_table", "treasure", "tradeable"};
    static final int[][] SPOTS = {
        {8, 200, 8}, {1248, 70, 1376}, {-256, 70, 32}, {-1952, 70, -576}, {512, 70, -544}, {-480, 70, -416}, {-2396, 70, 2500}, {-96, 70, 224},
        {-128, 70, 160}, {128, -2, 128}};
    static final int[] SIZES = {27, 27, 54, 9, 5};
    static final int SEEDS = 40;
    static final String[] WAYS = (
        "abandoned_camp_bamboo_jungle abandoned_camp_birch_forest abandoned_camp_cherry_grove abandoned_camp_dappled_forest "
        + "abandoned_camp_flower_forest abandoned_camp_pale_garden abandoned_camp_swamp abandoned_camp_windswept_forest ancient_city_maps "
        + "buried_trial_chambers_maps desert_pyramid_maps desert_village_maps jungle_pyramid_maps mineshaft_maps ocean_monument_maps "
        + "ocean_ruin_warm_maps plains_village_maps savanna_village_maps snowy_village_maps swamp_hut_maps taiga_village_maps treasure_maps "
        + "woodland_mansion_maps").split(" ");

    static ServerLevel level;
    static RandomSource dice;

    static long mix(long hash, long value) { return MenusOracle.mix(hash, value); }

    static long hash(ItemStack stack) { return MenusOracle.hash(stack); }

    static void gone() {
        List<DataComponentType<?>> types = new ArrayList<>();
        for (String name : GONE) types.add(BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(Identifier.withDefaultNamespace(name)));
        for (var type : BuiltInRegistries.DATA_COMPONENT_TYPE)
            if (!types.contains(type) && !type.isTransient()) System.err.println("ERROR no such line: " + BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type));
        for (Item item : MenusOracle.sorted) {
            if (item == Items.AIR) continue;
            long h = 0;
            for (var type : types) {
                ItemStack stack = new ItemStack(item);
                stack.remove(type);
                h = mix(h, stack.getComponentsPatch().isEmpty() ? 0 : 1);
            }
            for (String trait : TRAITS) {
                var found = new ItemStack(item).getComponents().getTyped(BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(Identifier.withDefaultNamespace(trait)));
                h = mix(h, found == null ? 0 : MenusOracle.hash(found.encodeValue(MenusOracle.ops).getOrThrow()));
            }
            Oracle.line("chest_gone", h);
        }
    }

    static void shapeless() {
        for (int i = 0; i < 3000; i++) {
            int size = dice.nextInt(4) + 2;
            StringJoiner parts = new StringJoiner(",");
            for (int j = 0; j < size; j++) {
                Set<String> any = new LinkedHashSet<>();
                int wide = dice.nextInt(3) + 1;
                for (int n = 0; n < wide; n++) any.add("\"minecraft:" + LIKELY[dice.nextInt(6)] + "\"");
                parts.add("[" + String.join(",", any) + "]");
            }
            String json = "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[" + parts + "],\"result\":{\"id\":\"minecraft:stick\"}}";
            var recipe = (CraftingRecipe) Recipe.CODEC.parse(level.registryAccess().createSerializationContext(JsonOps.INSTANCE), JsonParser.parseString(json)).getOrThrow().value();
            long h = 0;
            for (int j = 0; j < 8; j++) {
                List<ItemStack> cells = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
                for (int at = 0; at < size; at++) cells.set(at, new ItemStack(PlayOracle.item(LIKELY[dice.nextInt(6)])));
                h = mix(h, recipe.matches(CraftingInput.of(3, 3, cells), level) ? 1 : 0);
            }
            Oracle.line("chest_shapeless", h);
        }
    }

    static void halves() {
        for (Direction facing : List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST))
            for (ChestType half : List.of(ChestType.SINGLE, ChestType.LEFT, ChestType.RIGHT)) {
                var state = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing).setValue(ChestBlock.TYPE, half);
                long h = 0;
                if (half != ChestType.SINGLE) {
                    BlockPos here = PlayOracle.ARENA.above(3);
                    Direction toward = ChestBlock.getConnectedDirection(state);
                    level.setBlock(here, state, PlayOracle.QUIET);
                    level.setBlock(here.relative(toward), state.setValue(ChestBlock.TYPE, half.getOpposite()), PlayOracle.QUIET);
                    var both = ChestBlock.getContainer((ChestBlock) Blocks.CHEST, state, level, here, true);
                    ((net.minecraft.world.Container) level.getBlockEntity(here)).setItem(0, new ItemStack(Items.STONE));
                    h = mix(toward.get3DDataValue(), both.getItem(0).isEmpty() ? 0 : both.getContainerSize() == 54 ? 1 : 2);
                    level.setBlock(here, Blocks.AIR.defaultBlockState(), PlayOracle.QUIET);
                    level.setBlock(here.relative(toward), Blocks.AIR.defaultBlockState(), PlayOracle.QUIET);
                }
                Oracle.line("chest_half", h);
            }
    }

    static void enchantments() throws Exception {
        var registry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        List<Holder.Reference<Enchantment>> all = new ArrayList<>(registry.listElements().toList());
        all.sort(Comparator.comparing(h -> h.key().identifier().toString()));
        for (var one : all) {
            Enchantment own = one.value();
            var definition = own.definition();
            long h = mix(mix(mix(one.key().identifier().toString().hashCode(), own.getWeight()), own.getMaxLevel()), own.getAnvilCost());
            h = mix(mix(h, definition.minCost().base()), definition.minCost().perLevelAboveFirst());
            h = mix(mix(h, definition.maxCost().base()), definition.maxCost().perLevelAboveFirst());
            for (var other : all) h = mix(h, Enchantment.areCompatible(one, other) ? 1 : 0);
            for (Item item : MenusOracle.sorted) {
                ItemStack stack = new ItemStack(item);
                h = mix(mix(h, own.canEnchant(stack) ? 1 : 0), own.isPrimaryItem(stack) ? 1 : 0);
            }
            Oracle.line("chest_enchantment", h);
        }
        for (int i = 0; i < MenusOracle.sorted.size(); i++) {
            Item item = MenusOracle.sorted.get(i);
            if (item == Items.AIR || !item.components().has(DataComponents.ENCHANTABLE) && i % 40 != 0) continue;
            for (int round = 0; round < 12; round++) {
                ItemStack stack = new ItemStack(item);
                if (round % 4 == 1) stack.set(DataComponents.ENCHANTABLE, new Enchantable(dice.nextInt(60) + 1));
                if (round % 4 == 2) {
                    var which = all.get(dice.nextInt(43));
                    stack.enchant(which, dice.nextInt(6));
                }
                if (round == 11) stack.remove(DataComponents.ENCHANTMENTS);
                var from = registry.getOrThrow(TagKey.create(Registries.ENCHANTMENT, Identifier.withDefaultNamespace(TAGS[dice.nextInt(4)])));
                int cost = dice.nextInt(60) + 1;
                int slot = dice.nextInt(3);
                int shelves = dice.nextInt(20);
                RandomSource random = new LegacyRandomSource(dice.nextInt());
                long h = mix(0, EnchantmentHelper.getEnchantmentCost(random, slot, shelves, stack));
                h = mix(h, hash(EnchantmentHelper.enchantItem(random, stack.copy(), cost, level.registryAccess(), Optional.of(from))));
                LootContext context = new LootContext.Builder(new LootParams.Builder(level).create(LootContextParamSets.EMPTY)).withOptionalRandomSource(random).create(Optional.empty());
                h = mix(h, hash(EnchantRandomlyFunction.randomEnchantment().withOneOf(from).build().apply(stack, context)));
                Oracle.line("chest_enchanted", mix(h, random.nextInt()));
            }
        }
    }

    static long map(ItemStack stack) {
        MapId id = stack.get(DataComponents.MAP_ID);
        if (id == null) return 0;
        MapItemSavedData data = level.getMapData(id);
        CompoundTag tag = (CompoundTag) MapItemSavedData.CODEC.encodeStart(MenusOracle.ops, data).getOrThrow();
        long h = 0;
        for (String name : List.of("dimension", "xCenter", "zCenter", "scale", "trackingPosition", "unlimitedTracking", "locked"))
            if (tag.contains(name)) h = mix(mix(h, name.hashCode()), MenusOracle.hash(tag.get(name)));
        for (byte color : data.colors) h = mix(h, color);
        return h;
    }

    static LootParams at(Vec3 pos) { return new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, pos).withLuck(2).create(LootContextParamSets.CHEST); }

    static void ways() {
        for (String way : WAYS) {
            var set = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(TagKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("on_" + way)));
            BlockPos at = new BlockPos(dice.nextInt(6000) - 3000, 64, dice.nextInt(6000) - 3000);
            int reach = 50;
            for (int i = 0; i < 3; i++) {
                ItemStack map = new ItemStack(Items.FILLED_MAP);
                var lead = ExplorationMapFunction.makeExplorationMap(set).setMapDecoration(MapDecorationTypes.RED_X).setZoom((byte) dice.nextInt(5)).setSearchRadius(reach).build();
                map = lead.apply(map, new LootContext.Builder(at(Vec3.atCenterOf(at))).create(Optional.empty()));
                Oracle.line("chest_way", hash(map));
                Oracle.line("chest_map", map(map));
                BlockPos next = level.findNearestMapStructure(set, at.offset(1500, 0, 0), reach, false);
                if (next == null) {
                    Oracle.line("chest_known", 0);
                    break;
                }
                Oracle.line("chest_known", FeaturesOracle.mix(7, next));
                var chunk = level.getChunk(next.getX() >> 4, next.getZ() >> 4, ChunkStatus.STRUCTURE_STARTS);
                for (var one : set) {
                    StructureStart start = chunk.getStartForStructure(one.value());
                    if (start != null && start.isValid()) at = start.getBoundingBox().getCenter();
                }
                reach = dice.nextBoolean() ? 50 : 2;
            }
        }
    }

    static void chests() {
        var tables = level.getServer().reloadableRegistries();
        List<ResourceKey<LootTable>> keys = new ArrayList<>(tables.lookup().lookupOrThrow(Registries.LOOT_TABLE).listElementIds().filter(
            key -> Stream.of("chests/", "barrels/", "dispensers/", "pots/").anyMatch(key.identifier().getPath()::startsWith)).toList());
        keys.sort(Comparator.comparing(key -> key.identifier().getPath()));
        for (var key : keys) {
            Oracle.line("chest_table", key.identifier().getPath().hashCode());
            for (int i = 0; i < SEEDS; i++) {
                int[] spot = SPOTS[dice.nextInt(10)];
                BlockPos pos = new BlockPos(spot[0], spot[1], spot[2]);
                SimpleContainer box = new SimpleContainer(SIZES[dice.nextInt(5)]);
                if (dice.nextInt(4) == 0) for (int slot = 0; slot < box.getContainerSize(); slot++) if (dice.nextInt(3) != 0) box.setItem(slot, new ItemStack(Items.STONE));
                long seed = dice.nextInt(6) == 0 ? 0 : dice.nextLong();
                if (!level.isLoaded(pos)) System.err.println("ERROR not loaded " + pos);
                tables.getLootTable(key).fill(box, at(Vec3.atCenterOf(pos)), seed);
                long h = 0;
                for (int slot = 0; slot < box.getContainerSize(); slot++) h = mix(mix(h, hash(box.getItem(slot))), map(box.getItem(slot)));
                Oracle.line("chest_filled", h);
            }
        }
    }

    static void open(ServerLevel world) {
        for (int[] spot : SPOTS) world.getChunk(spot[0] >> 4, spot[2] >> 4);
    }

    static void run() throws Exception {
        level = MenusOracle.level;
        dice = new LegacyRandomSource(77);
        gone();
        shapeless();
        halves();
        enchantments();
        ways();
        chests();
    }
}
