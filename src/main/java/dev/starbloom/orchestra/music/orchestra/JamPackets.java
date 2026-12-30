package dev.starbloom.orchestra.music.orchestra;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/** 客户端只发操作和选中的目标，不接受客户端指定的总谱、成员表或播放时间。 */
public final class JamPackets {
    private JamPackets() {}

    public enum Action {
        OPEN, AT, SELF, NEARBY, JOIN, INVITE, IMPORT, DECLINE, LEAVE, DISBAND, REMOVE,
        SCORE, PLAY, TEMPO, LOOP, COUNT, ARRANGE, MODE, PART, SHARE, RESET, REFRESH
    }

    public record Request(Action action, UUID session, BlockPos pos, int value) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeEnum(action);
            buf.writeUUID(session);
            buf.writeBlockPos(pos);
            buf.writeInt(value);
        }

        public static Request decode(FriendlyByteBuf buf) {
            return new Request(buf.readEnum(Action.class), buf.readUUID(), buf.readBlockPos(), buf.readInt());
        }
    }

    /** 客户端仍按纸带编号向服务器请求音符。 */
    public record State(CompoundTag data) {
        public void encode(FriendlyByteBuf buf) { buf.writeNbt(data); }
        public static State decode(FriendlyByteBuf buf) { return new State(buf.readNbt()); }
    }

    public static void handle(Request request, ServerPlayer player) {
        JamSessions.control(player, request);
    }
}
