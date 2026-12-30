package dev.starbloom.orchestra.music;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 踏板在脚尖前。沿用琴凳的持琴、指挥和拴绳规则，站在地面上，空手再点可独立操作纸带。 */
public final class PedalboardBlock extends StarbloomBenchBlock {
    /** 0 直通，1 音量颤动，2 渐强，3 音高颤动。效果在新音发声时读取。 */
    public static final IntegerProperty EFFECT = IntegerProperty.create("effect", 0, 3);
    private static final Map<Direction, VoxelShape> SHAPES =
        InstrumentShapes.rotateHorizontal(Block.box(1, 0, 0, 15, 2.6, 6));

    public PedalboardBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(EFFECT, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(EFFECT);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (stack.is(Items.REDSTONE)) {
            // 红石粉点选实体踏板，再点同一块旁通，不消耗粉。以乐手右手方向为正。
            if (!level.isClientSide()) {
                Direction right = state.getValue(FACING).getClockWise();
                Vec3 d = hit.getLocation().subtract(Vec3.atCenterOf(pos));
                double x = 16 * (d.x * right.getStepX() + d.z * right.getStepZ());
                int button = x < -2.2 ? 1 : x > 2.2 ? 3 : 2;
                int effect = state.getValue(EFFECT) == button ? 0 : button;
                level.setBlock(pos, state.setValue(EFFECT, effect), Block.UPDATE_CLIENTS);
                player.displayClientMessage(Component.translatable("message.starbloom_orchestra.pedalboard." + effect), true);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide());
        }
        BlockPos linked = linked(level, pos);
        if (Instruments.isRoll(stack) && (linked != null || kind(state) != null)) {
            return insertRoll(stack, level, linked != null ? linked : pos, player);
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isSecondaryUseActive() && occupant(level, pos) != null) {
            BlockPos linked = linked(level, pos);
            if (linked != null || kind(state) != null) {
                if (level.isClientSide()) dev.starbloom.orchestra.client.music.MusicClient.openInstrument(linked == null ? pos : linked);
                return InteractionResult.sidedSuccess(level.isClientSide());
            }
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }
}
