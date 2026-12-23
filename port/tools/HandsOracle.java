// The game's side of parity/hands.blood: its own hands, swings, attributes and renderer, for a player that no world holds.
// Copied from the game because they need a world: the lines of Player.tick that count from the last swap, and those of LocalPlayer.applyInput that follow the look.
// Called by ItemsOracle, which bakes the models and hashes what is drawn.
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.*;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import org.joml.*;

public class HandsOracle {
    static long state = 5;

    static int roll(int sides) {
        state = state * 1103515245 + 12345 & 0x7FFFFFFF;
        return (int) ((state >> 8) % sides);
    }

    static class Someone extends LocalPlayer {
        ItemStack[] held;

        Someone() { super(null, null, null, null, null, null, false, null, null); }
        @Override public ItemStack getMainHandItem() { return held[0]; }
        @Override public ItemStack getOffhandItem() { return held[1]; }
        @Override public ItemStack getItemInHand(InteractionHand hand) { return held[hand.ordinal()]; }
        @Override public boolean isHandsBusy() { return false; }
        @Override public boolean isUsingItem() { return false; }
        @Override public boolean isScoping() { return false; }
        @Override public int getUseItemRemainingTicks() { return 0; }
        @Override public HumanoidArm getMainArm() { return HumanoidArm.RIGHT; }
        @Override public float getViewXRot(float partial) { return getXRot(); }
        @Override public float getViewYRot(float partial) { return getYRot(); }
    }

    static class Models extends ModelManager {
        Map<Identifier, ItemModel> models;
        Map<Identifier, ClientItem> infos;

        Models() { super(null, null, null); }
        @Override public ItemModel getItemModel(Identifier id) { return models.get(id); }
        @Override public ClientItem.Properties getItemProperties(Identifier id) { return infos.get(id).properties(); }
    }

    static Field field(Class<?> type, String name) throws Exception {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) for (Field f : c.getDeclaredFields()) if (f.getName().equals(name)) {
            f.setAccessible(true);
            return f;
        }
        throw new NoSuchFieldException(name);
    }

    static void put(Object target, String name, Object value) throws Exception { MeshOracle.put(target, field(target.getClass(), name).getDeclaringClass(), name, value); }

    static long arm;
    static int faces;

    static final SubmitNodeCollector DRAWS = (SubmitNodeCollector) Proxy.newProxyInstance(HandsOracle.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class}, (self, method, a) -> {
        if (method.getName().equals("submitItem")) return ItemsOracle.DRAWS.getClass().getMethod(method.getName(), method.getParameterTypes()).invoke(ItemsOracle.DRAWS, a);
        if (method.getName().equals("order")) return self;
        if (method.getName().equals("submitModelPart") && a.length == 6 && MobsOracle.texture((net.minecraft.client.renderer.rendertype.RenderType) a[2]).startsWith("textures/entity/player/")) {
            ItemsOracle.POINTS.hash = arm;
            int[] seen = {0};
            ((ModelPart) a[0]).visit((PoseStack) a[1], (pose, path, index, cube) -> seen[0] += cube.polygons.length);
            ((ModelPart) a[0]).render((PoseStack) a[1], ItemsOracle.POINTS, (Integer) a[3], (Integer) a[4]);
            arm = ItemsOracle.POINTS.hash;
            faces += seen[0];
        }
        return null;
    });

    static class Quiet implements net.minecraft.client.renderer.special.SpecialModelRenderer<Object> {
        @Override public void submit(Object what, PoseStack poses, SubmitNodeCollector to, int light, int overlay, boolean foil, int outline) {}
        @Override public void getExtents(java.util.function.Consumer<Vector3fc> output) {}
        @Override public Object extractArgument(ItemStack stack) { return null; }
    }

    static void hush(ItemStackRenderState held) throws Exception {
        Object layers = field(ItemStackRenderState.class, "layers").get(held);
        Field special = field(ItemStackRenderState.LayerRenderState.class, "specialRenderer");
        for (int i = 0; i < field(ItemStackRenderState.class, "activeLayerCount").getInt(held); i++) if (special.get(Array.get(layers, i)) != null) special.set(Array.get(layers, i), new Quiet());
    }

    static void swing(Someone p, InteractionHand hand, SwingAnimation animation) { p.swing(hand, animation, false); }

    static void dump(Map<Identifier, ItemModel> models, Map<Identifier, ClientItem> infos, List<Item> items) throws Exception {
        for (int i = 0; i < 36; i++) {
            var skin = DefaultPlayerSkin.get(new UUID((long) (i * 7919) << 32 | (i - 11) & 0xFFFFFFFFL, (long) (i * i) << 32 | -i & 0xFFFFFFFFL));
            MeshOracle.OUT.append("skin " + skin.body().texturePath().getPath().replace("textures/entity/player/", "").replace(".png", "") + " " + (skin.model() == PlayerModelType.SLIM) + "\n");
        }
        Models manager = ShapesOracle.blank(Models.class);
        manager.models = models;
        manager.infos = infos;
        Minecraft client = Minecraft.getInstance();
        put(client, "itemModelResolver", new ItemModelResolver(manager));
        Map<PlayerModelType, AvatarRenderer<?>> renderers = new HashMap<>();
        EntityModelSet baked = EntityModelSet.vanilla();
        for (PlayerModelType type : PlayerModelType.values()) {
            AvatarRenderer<?> renderer = ShapesOracle.blank(AvatarRenderer.class);
            boolean slim = type == PlayerModelType.SLIM;
            put(renderer, "model", new PlayerModel(baked.bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim));
            renderers.put(type, renderer);
        }
        EntityRenderDispatcher dispatcher = ShapesOracle.blank(EntityRenderDispatcher.class);
        put(dispatcher, "playerRenderers", renderers);
        put(client, "entityRenderDispatcher", dispatcher);
        var renderer = new FirstPersonHandsAndItemsRenderer(client);
        GameRenderer game = ShapesOracle.blank(GameRenderer.class);
        Method sway = ViewOracle.method(GameRenderer.class, "bobView", CameraRenderState.class, PoseStack.class);
        Method ticks = null;
        for (Class<?> c : LivingEntity.class.getDeclaredClasses()) if (c.getSimpleName().equals("SwingState")) ticks = c.getDeclaredMethod("tick");
        ticks.setAccessible(true);
        Someone p = ShapesOracle.blank(Someone.class);
        p.held = new ItemStack[]{ItemStack.EMPTY, ItemStack.EMPTY};
        p.setId(1);
        put(p, "minecraft", client);
        put(p, "attributes", new AttributeMap(Player.createAttributes().build()));
        put(p, "activeEffects", new HashMap<>());
        LivingEntity.SwingState swings = new LivingEntity.SwingState();
        put(p, "swingState", swings);
        FirstPersonHandsAndItems hands = new FirstPersonHandsAndItems();
        Field swaps = field(Player.class, "itemSwapTicker"), attacks = field(Player.class, "attackStrengthTicker");
        Field[] heights = {field(FirstPersonHandsAndItems.class, "mainHandHeight"), field(FirstPersonHandsAndItems.class, "offHandHeight")};
        Field shown = field(FirstPersonHandsAndItems.class, "mainHandItem");
        ItemStack last = ItemStack.EMPTY;
        ItemStack worn = ItemStack.EMPTY;
        float walked = 0.0F, oldWalked, bob = 0.0F, oldBob;
        int next = 0, calm = 0, t = 0;
        while (next < items.size()) {
            t++;
            int act = calm > 0 ? 10 + roll(9) : roll(19);
            if (calm > 0) calm--;
            if (act < 4) {
                p.held[0] = new ItemStack(items.get(next), 1 + roll(3));
                next++;
                calm = roll(8) + (BuiltInRegistries.ITEM.getKey(p.held[0].getItem()).getPath().endsWith("_spear") ? 60 : 0);
            } else if (act < 6) {
                p.held[1] = new ItemStack(items.get(roll(items.size())));
            } else if (act < 8) {
                p.held[act - 6] = ItemStack.EMPTY;
            } else if (act == 8) {
                p.held[0] = p.held[0].copy();
                if (!p.held[0].isEmpty()) p.held[0].grow(1);
            } else if (act == 9) {
                if (!p.held[0].isEmpty()) p.held[0].shrink(1);
                hands.itemUsed(InteractionHand.MAIN_HAND);
            } else if (act == 10) {
                hands.itemUsed(InteractionHand.OFF_HAND);
            } else if (act < 14) {
                if (!p.cannotAttackWithItem(p.held[0], 0)) {
                    swing(p, InteractionHand.MAIN_HAND, p.held[0].getAttackAnimation());
                    attacks.setInt(p, 0);
                }
            } else if (act == 14) {
                swing(p, InteractionHand.OFF_HAND, p.held[1].getInteractAnimation());
            } else if (act == 15) {
                p.resetAttackStrengthTicker();
            } else if (act == 16 && p.held[0].isDamageableItem()) {
                p.held[0] = p.held[0].copy();
                p.held[0].setDamageValue(1 + p.held[0].getDamageValue() % 9);
            }
            p.setYRot(p.getYRot() + roll(200) * 0.37F - 37.0F);
            p.setXRot(roll(181) - 90.0F);
            oldWalked = walked;
            walked = walked + roll(30) * 0.01F;
            oldBob = bob;
            bob = roll(11) * 0.01F;
            ticks.invoke(swings);
            p.yBobO = p.yBob;
            p.xBobO = p.xBob;
            p.xBob = p.xBob + (p.getXRot() - p.xBob) * 0.5F;
            p.yBob = p.yBob + (p.getYRot() - p.yBob) * 0.5F;
            attacks.setInt(p, attacks.getInt(p) + 1);
            swaps.setInt(p, swaps.getInt(p) + 1);
            if (!ItemStack.isSameItem(last, p.held[0])) p.resetAttackStrengthTicker();
            last = p.held[0].copy();
            worn.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> p.getAttributes().getInstance(attribute).removeModifier(modifier));
            worn = p.held[0].copy();
            worn.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> p.getAttributes().getInstance(attribute).addTransientModifier(modifier));
            hands.tick(p);
            float partial = roll(8) / 8.0F;
            int light = roll(16) << 4 | roll(16) << 20;
            PlayerRenderState seen = new PlayerRenderState();
            seen.hasPlayer = true;
            AvatarRenderState look = new AvatarRenderState();
            seen.avatarRenderState = look;
            look.skin = DefaultPlayerSkin.get(new UUID(0L, t % 2 == 0 ? 9L : 0L));
            look.mainArm = HumanoidArm.RIGHT;
            look.showLeftSleeve = look.showRightSleeve = true;
            look.swingAnimation = p.getSwingAnimation(partial);
            look.currentSwing = p.getCurrentSwing();
            look.xRot = p.getXRot();
            look.lightCoords = light;
            hands.extractRenderState(p, partial, seen.firstPersonHandsAndItems);
            hush(seen.firstPersonHandsAndItems.mainHandRenderState);
            hush(seen.firstPersonHandsAndItems.offHandRenderState);
            CameraRenderState camera = new CameraRenderState();
            camera.entityRenderState.isPlayer = true;
            camera.entityRenderState.backwardsInterpolatedWalkDistance = -(walked + (walked - oldWalked) * partial);
            camera.entityRenderState.bob = net.minecraft.util.Mth.lerp(partial, oldBob, bob);
            Quaternionf turn = new Quaternionf().rotationYXZ((float) java.lang.Math.PI - p.getYRot() * (float) (java.lang.Math.PI / 180.0), -p.getXRot() * (float) (java.lang.Math.PI / 180.0), 0.0F);
            camera.viewRotationMatrix.rotation(turn.conjugate(new Quaternionf()));
            PoseStack poses = new PoseStack();
            poses.pushPose();
            poses.mulPose(camera.viewRotationMatrix.invert(new Matrix4f()));
            if (t % 7 != 0) sway.invoke(game, camera, poses);
            Arrays.fill(ItemsOracle.sums, 0);
            arm = 0;
            faces = 0;
            renderer.submitHandsWithItems(partial, poses, DRAWS, seen, seen.firstPersonHandsAndItems);
            StringBuilder line = new StringBuilder("hands " + ((ItemStack) shown.get(hands)).getCount());
            for (Field f : heights) line.append(' ').append(Integer.toUnsignedLong(Float.floatToRawIntBits(f.getFloat(hands))));
            line.append(' ').append(Integer.toUnsignedLong(Float.floatToRawIntBits(p.getSwingAnimation(1.0F)))).append(' ').append(swaps.getInt(p));
            line.append(' ').append(Long.toUnsignedString(arm)).append(' ').append(faces);
            for (long sum : ItemsOracle.sums) line.append(' ').append(Long.toUnsignedString(sum));
            MeshOracle.OUT.append(line).append('\n');
        }
    }
}
