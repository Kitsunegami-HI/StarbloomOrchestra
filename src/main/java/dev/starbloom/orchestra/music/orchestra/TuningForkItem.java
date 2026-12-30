package dev.starbloom.orchestra.music.orchestra;

import java.util.function.Consumer;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** 点选乐器与乐手由交互事件处理，这里负责右键空气。 */
public final class TuningForkItem extends Item {
    public TuningForkItem(Properties p) { super(p); }

    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p && !p.isSpectator()) JamSessions.fork(p, p.isShiftKeyDown());
        return InteractionResult.SUCCESS;
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.translatable("jam.starbloom_orchestra.fork_hint"));
        out.accept(Component.translatable("jam.starbloom_orchestra.quick_hint"));
    }
}
