package dev.starbloom.orchestra.music;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
 import net.minecraft.world.level.ScheduledTickAccess;
 import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/** 舞台乐器。朝北时电子琴主块在左端，架子鼓主块是前排中间，鼓凳在后排中间。 */
public abstract class BandInstrumentBlock extends InstrumentBlock {
    private static final java.util.Map<Direction, VoxelShape> KEYS =
        net.minecraft.world.phys.shapes.Shapes.rotateHorizontal(Block.box(0, 0, 0, 16, 15, 12));

    static final class Keyboard extends BandInstrumentBlock {
        static final IntegerProperty PART = IntegerProperty.create("part", 0, 1);
        Keyboard(Properties p) { super(p); }
        @Override public InstrumentKind kind() { return InstrumentKind.ELECTRONIC_KEYBOARD; }
        @Override IntegerProperty part() { return PART; }
    }

    static final class Drums extends BandInstrumentBlock {
        static final IntegerProperty PART = IntegerProperty.create("part", 0, 5);
        Drums(Properties p) { super(p); }
        @Override public InstrumentKind kind() { return InstrumentKind.DRUM_KIT; }
        @Override IntegerProperty part() { return PART; }
    }

    abstract IntegerProperty part();

    protected BandInstrumentBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(part(), 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, part());
    }

    private int lateral(int i) {
        return kind() == InstrumentKind.ELECTRONIC_KEYBOARD ? i : switch (i % 3) {
            case 1 -> -1;
            case 2 -> 1;
            default -> 0;
        };
    }

    private BlockPos offset(BlockPos pos, Direction facing, int i, int sign) {
        return pos.relative(facing.getClockWise(), sign * lateral(i)).relative(facing, -sign * (i / 3));
    }

    @Override public boolean isMain(BlockState state) { return state.getValue(part()) == 0; }

    @Override
    public BlockPos mainPos(BlockState state, BlockPos pos) {
        return offset(pos, state.getValue(FACING), state.getValue(part()), -1);
    }

    @Override
    public List<BlockPos> cells(BlockState state, BlockPos main) {
        List<BlockPos> cells = new ArrayList<>();
        for (int i = 0; i < part().getPossibleValues().size(); i++) cells.add(offset(main, state.getValue(FACING), i, 1));
        return cells;
    }

    @Override
    protected Vec3 centerOf(BlockState state, BlockPos main) {
        return Vec3.atCenterOf(main).lerp(Vec3.atCenterOf(cells(state, main).get(kind() == InstrumentKind.DRUM_KIT ? 3 : 1)), 0.5);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (kind() == InstrumentKind.ELECTRONIC_KEYBOARD) return KEYS.get(state.getValue(FACING));
        return Block.box(0, 0, 0, 16, state.getValue(part()) == 3 ? 10 : 16, 16);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState state = defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        Level level = ctx.getLevel();
        var all = cells(state, ctx.getClickedPos());
        for (int i = 0; i < all.size(); i++) {
            BlockPos cell = all.get(i);
            if (!level.getWorldBorder().isWithinBounds(cell) || !level.getBlockState(cell).canBeReplaced(ctx)) return null;
            if (i > 0 && !level.isUnobstructed(state.setValue(part(), i), cell, CollisionContext.empty())) return null;
        }
        return state;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack stack) {
        var all = cells(state, pos);
        // 六格先全部就位再通知邻格，避免尚未补齐的另一排被误判为已拆除。
        for (int i = 1; i < all.size(); i++) level.setBlock(all.get(i), state.setValue(part(), i), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
        for (BlockPos cell : all) level.updateNeighborsAt(cell, this);
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction direction, BlockPos next, BlockState neighbor, RandomSource random) {
        if (direction.getAxis().isHorizontal()) {
            int i = cells(state, mainPos(state, pos)).indexOf(next);
            if (i >= 0 && (!neighbor.is(this) || neighbor.getValue(part()) != i
                    || neighbor.getValue(FACING) != state.getValue(FACING))) return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, level, ticks, pos, direction, next, neighbor, random);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.isCreative() && !isMain(state)) {
            BlockPos main = mainPos(state, pos);
            BlockState root = level.getBlockState(main);
            if (root.is(this) && isMain(root)) level.setBlock(main, Blocks.AIR.defaultBlockState(), UPDATE_SUPPRESS_DROPS | UPDATE_ALL);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
