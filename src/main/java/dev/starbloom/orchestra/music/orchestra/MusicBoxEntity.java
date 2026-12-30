package dev.starbloom.orchestra.music.orchestra;

import dev.starbloom.orchestra.music.Instruments;
import dev.starbloom.orchestra.music.RollInfo;
import net.minecraft.core.UUIDUtil;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 存纸带和编制，不保存临时加入的玩家。卸载时释放所有音，重新加载不擅自重播。 */
public final class MusicBoxEntity extends BlockEntity {
    private UUID owner = JamSession.NONE;
    private CompoundTag settings = new CompoundTag();
    private JamSession group;
    private boolean powered;
    ItemStack score = ItemStack.EMPTY;

    public MusicBoxEntity(BlockPos pos, BlockState state) {
        super(Orchestra.BOX_ENTITY.get(), pos, state);
    }

    boolean claim(ServerPlayer player) {
        if (!player.mayBuild() || player.isSpectator() || !player.level().mayInteract(player, worldPosition)) return false;
        if (owner.equals(JamSession.NONE)) {
            owner = player.getUUID();
            if (group != null) group.owner = owner;
            setChanged();
        }
        if (player.getUUID().equals(owner)) return true;
        player.sendSystemMessage(Component.translatable("jam.starbloom_orchestra.owner_only"), true);
        return false;
    }

    public JamSession session() {
        if (group == null) {
            group = new JamSession((ServerLevel) level, worldPosition, owner, this);
            group.select(score.get(Instruments.MUSIC_ROLL.get()));
            group.restore(settings);
            JamSessions.attach(group);
        }
        return group;
    }

    void open(ServerPlayer p) {
        if (claim(p)) JamSessions.openBox(p, session());
    }

    void exchange(ServerPlayer player, ItemStack stack) {
        if (!claim(player) || !stack.isEmpty() && !stack.is(Instruments.MUSIC_ROLL_ITEM.get())) return;
        var g = session();
        RollInfo next = stack.get(Instruments.MUSIC_ROLL.get());
        if (!stack.isEmpty() && next == null) return;
        g.stop();
        if (!g.select(next)) return;
        ItemStack old = score;
        score = stack.isEmpty() ? ItemStack.EMPTY : stack.split(1);
        if (!old.isEmpty() && !player.getInventory().add(old)) player.drop(old, false);
        setChanged();
    }

    public void signal(boolean value) {
        if (powered == value) return;
        powered = value;
        setChanged();
        if (value && !score.isEmpty()) {
            var g = session();
            if (g.playing) g.stop();
            else g.begin();
        }
    }

    void updated(boolean playing) {
        if (group == null || isRemoved() || level == null || level.getBlockState(worldPosition).getBlock() != Orchestra.BOX.get()) return;
        setChanged();
        if (getBlockState().getValue(MusicBoxBlock.PLAYING) != playing)
            level.setBlock(worldPosition, getBlockState().setValue(MusicBoxBlock.PLAYING, playing), Block.UPDATE_CLIENTS);
    }

    void eject() {
        if (!score.isEmpty()) {
            Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), score);
            score = ItemStack.EMPTY;
        }
        release();
    }

    void sleep() {
        release();
    }

    private void release() {
        if (group == null) return;
        var old = group;
        settings = old.save();
        group = null;
        JamSessions.detach(old);
    }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && getBlockState().getValue(MusicBoxBlock.PLAYING))
            server.scheduleTick(worldPosition, getBlockState().getBlock(), 5);
    }

    void resume() {
        if (group != null || !getBlockState().getValue(MusicBoxBlock.PLAYING)) return;
        var saved = settings;
        if (!session().resume(saved)) updated(false);
    }

    @Override public void onChunkUnloaded() {
        release();
        super.onChunkUnloaded();
    }

    @Override public void setRemoved() {
        super.setRemoved();
        release();
    }

    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel) eject();
    }

    @Override protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store("owner", UUIDUtil.CODEC, owner);
        output.putBoolean("powered", powered);
        output.store("roll", ItemStack.OPTIONAL_CODEC, score);
        output.store("jam", CompoundTag.CODEC, group == null ? settings.copy() : group.save());
    }

    @Override protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        owner = input.read("owner", UUIDUtil.CODEC).orElse(JamSession.NONE);
        powered = input.getBooleanOr("powered", false);
        score = input.read("roll", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
        settings = input.read("jam", CompoundTag.CODEC).orElseGet(CompoundTag::new);
    }
}
