package dev.starbloom.orchestra.music.orchestra;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** 点选乐器与乐手由交互事件处理，这里负责右键空气。 */
public final class TuningForkItem extends Item {
    public TuningForkItem(Properties p) { super(p); }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p && !p.isSpectator()) JamSessions.fork(p, p.isShiftKeyDown());
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    @Override public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable Level level, List<Component> out, TooltipFlag flag) {
        out.add(Component.translatable("jam.starbloom_orchestra.fork_hint"));
        out.add(Component.translatable("jam.starbloom_orchestra.quick_hint"));
    }
}
