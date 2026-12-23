// The game's side of parity/marks.blood: the lines around every shape, and the cracks that the client lays on every model, on chests and on bells.
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.feature.BlockModelFeatureRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;

public class MarksOracle {
    static long hash;

    static final VertexConsumer POINTS = ViewOracle.stub(VertexConsumer.class, Map.of(
        "addVertex", a -> { for (int i = 0; i < 3; i++) add((Float) a[i]); return null; },
        "setUv", a -> { add((Float) a[0]); add((Float) a[1]); return null; }));

    static void add(float value) { hash = MeshOracle.mix(hash, value + 0.0F); }

    static void dumpWear() {
        for (int durability : new int[]{32, 59, 131, 238, 1561, 2031}) {
            long h = 0;
            ItemStack stack = new ItemStack(Holder.direct(Items.STICK, DataComponentMap.builder().set(DataComponents.MAX_DAMAGE, durability).set(DataComponents.MAX_STACK_SIZE, 1).build()));
            for (int damage = 0; damage <= durability; damage++) {
                stack.set(DataComponents.DAMAGE, damage);
                h = MeshOracle.mix(MeshOracle.mix(h, (long) Items.STICK.getBarWidth(stack)), Items.STICK.getBarColor(stack) | 0xFF000000L);
            }
            MeshOracle.line("wear", h);
        }
    }

    static void dump(BlockStateModelSet models) throws Exception {
        Method put = ViewOracle.method(BlockModelFeatureRenderer.class, "putPartQuads", BlockStateModelPart.class, PoseStack.Pose.class, QuadInstance.class, int.class, int[].class, VertexConsumer.class);
        QuadInstance instance = new QuadInstance();
        RandomSource random = RandomSource.createThreadLocalInstance(0L);
        List<BlockStateModelPart> parts = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            long lines = 0, cracks = 0, soft = 0;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                int id = Block.getId(state);
                BlockPos pos = new BlockPos(id * 31 % 1009 - 500, id % 97, id * 17 % 911 - 400);
                hash = lines;
                state.getShape(EmptyBlockGetter.INSTANCE, pos, CollisionContext.empty()).forAllEdges((x1, y1, z1, x2, y2, z2) -> {
                    for (int i = 0; i < 4; i++) {
                        add((float) (i < 2 ? x1 : x2));
                        add((float) (i < 2 ? y1 : y2));
                        add((float) (i < 2 ? z1 : z2));
                        add(x2 > x1 ? 0 : y2 > y1 ? 1 : 2);
                        add(2.5F);
                    }
                });
                lines = hash;
                hash = cracks;
                BlockStateModel model = models.get(state);
                if (state.getRenderShape() == RenderShape.MODEL) {
                    PoseStack poses = new PoseStack();
                    poses.translate((double) (id % 16), (double) (id / 16 % 16), (double) (id / 7 % 16));
                    poses.translate(state.getOffset(pos));
                    random.setSeed(state.getSeed(pos));
                    parts.clear();
                    model.collectParts(random, parts);
                    VertexConsumer out = new SheetedDecalTextureGenerator(POINTS, poses.last(), 1.0F);
                    for (BlockStateModelPart part : parts) put.invoke(null, part, poses.last(), instance, 0, new int[0], out);
                }
                cracks = hash;
                soft = MeshOracle.mix(soft, model.hasMaterialFlag(1) ? 1L : 0L);
            }
            MeshOracle.line("lines", lines);
            MeshOracle.line("cracks", cracks);
            MeshOracle.line("soft", soft);
        }
    }
}
