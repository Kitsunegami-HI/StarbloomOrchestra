package dev.starbloom.orchestra.music.orchestra;

import com.mojang.serialization.MapCodec;
import dev.starbloom.orchestra.music.Instruments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** 音乐盒用红石上升沿切换播放，短脉冲也能完整演奏一曲。 */
public final class MusicBoxBlock extends Block implements EntityBlock {
    public static final MapCodec<MusicBoxBlock> CODEC = simpleCodec(MusicBoxBlock::new);
    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty PLAYING = BooleanProperty.create("playing");

    public MusicBoxBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(PLAYING, false));
    }

    @Override protected MapCodec<MusicBoxBlock> codec() { return CODEC; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new MusicBoxEntity(pos, state); }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, PLAYING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext ctx) {
        return Block.box(1, 0, 1, 15, 13, 15);
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState s, @Nullable LivingEntity by, ItemStack stack) {
        if (by instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof MusicBoxEntity box) box.claim(p);
    }

    @Override protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player p, BlockHitResult hit) {
        if (p instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof MusicBoxEntity box) {
            if (sp.isShiftKeyDown()) box.exchange(sp, ItemStack.EMPTY);
            else box.open(sp);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos, Player p,
                                                        InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Instruments.MUSIC_ROLL_ITEM.get())) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (p instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof MusicBoxEntity box) box.exchange(sp, stack);
        return ItemInteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override protected void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos,
                                  net.minecraft.util.RandomSource random) {
        if (level.getBlockEntity(pos) instanceof MusicBoxEntity box) box.resume();
    }

    @Override protected void neighborChanged(BlockState s, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof MusicBoxEntity box) box.signal(level.hasNeighborSignal(pos));
    }

    @Override protected void onRemove(BlockState s, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!s.is(next.getBlock()) && !level.isClientSide() && level.getBlockEntity(pos) instanceof MusicBoxEntity box) box.eject();
        super.onRemove(s, level, pos, next, moving);
    }
}
