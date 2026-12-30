package dev.starbloom.orchestra.music.orchestra;

import dev.starbloom.orchestra.StarbloomOrchestra;
import dev.starbloom.orchestra.music.ClientPayloadHandlers;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 客户端只发操作和选中的目标，不接受客户端指定的总谱、成员表或播放时间。 */
public final class JamPackets {
    private JamPackets() {}

    public enum Action {
        OPEN, AT, SELF, NEARBY, JOIN, INVITE, IMPORT, DECLINE, LEAVE, DISBAND, REMOVE,
        SCORE, PLAY, TEMPO, LOOP, COUNT, ARRANGE, MODE, PART, SHARE, RESET, REFRESH
    }

    public record Request(Action action, UUID session, BlockPos pos, int value) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(StarbloomOrchestra.id("jam_request"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((b, p) -> {
            b.writeEnum(p.action);
            b.writeUUID(p.session);
            b.writeBlockPos(p.pos);
            b.writeInt(p.value);
        }, b -> new Request(b.readEnum(Action.class), b.readUUID(), b.readBlockPos(), b.readInt()));

        @Override public Type<Request> type() { return TYPE; }
    }

    /** 只由服务端写入，成员最多八个。播放用的纸带仍走原有的按需请求和本地缓存。 */
    public record State(CompoundTag data) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(StarbloomOrchestra.id("jam_state"));
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
            (b, p) -> b.writeNbt(p.data), b -> new State(b.readNbt()));
        @Override public Type<State> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1");
        r.playToServer(Request.TYPE, Request.CODEC, (p, c) -> c.enqueueWork(() -> {
            if (c.player() instanceof ServerPlayer player) JamSessions.control(player, p);
        }));
        r.playToClient(State.TYPE, State.CODEC, ClientPayloadHandlers.dispatch(State.TYPE));
    }
}
