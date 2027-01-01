package dev.starbloom.orchestra.music.orchestra;

import dev.starbloom.orchestra.music.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** 一次合奏共用一份总谱和一个实时时钟。队长只负责操作，播放不依赖队长在线。 */
public final class JamSession {
    static final int MAX = 8, RANGE = 32, GRACE = 100;
    static final int AUTO = 0, MANUAL = 1, FREE = 2;
    public static final UUID NONE = new UUID(0, 0);

    /** 方块按真正保存乐器的主块去重。手持乐器只存实体 UUID，运行时再解析网络实体号。 */
    static final class Seat {
        final BlockPos pos;
        final UUID entity;
        UUID player;
        boolean fixed, direct;
        int mode, mask, lock = -1, missing;
        InstrumentKind kind;
        int follow = -1;
        String name = "";

        Seat(BlockPos pos, UUID entity) {
            this.pos = pos;
            this.entity = entity;
        }

        boolean same(Seat other) {
            return pos != null ? pos.equals(other.pos) : entity.equals(other.entity);
        }

        boolean resolve(ServerLevel level, BlockPos center) {
            if (pos != null) {
                if (!pos.closerThan(center, RANGE + 0.01) || !level.isLoaded(pos)
                        || !(level.getBlockEntity(pos) instanceof InstrumentBlockEntity be) || !be.playable()
                        || be.kind() == null || be.conductedBy() != null || be.hasPlayback()) return false;
                if (be.getBlockState().getBlock() instanceof StarbloomBenchBlock) {
                    if (StarbloomBenchBlock.linked(level, pos) != null) return false;
                    // 右键琴凳也不能绕过持琴玩家的同意。
                    if (StarbloomBenchBlock.occupant(level, pos) instanceof Player p && !p.getUUID().equals(player)) return false;
                }
                if (be.performer() != null && !be.performer().equals(player) && level.getPlayerByUUID(be.performer()) != null) return false;
                kind = be.kind();
                name = pos.toShortString();
                return true;
            }
            if (!(level.getEntity(entity) instanceof LivingEntity e) || !e.isAlive() || e.isSpectator()
                    || !e.blockPosition().closerThan(center, RANGE + 0.01)
                    || e.getVehicle() instanceof InstrumentSeat || e.getVehicle() instanceof BenchSeat) return false;
            InstrumentKind held = Instruments.heldKind(e.getMainHandItem());
            if (held == null) held = Instruments.heldKind(e.getOffhandItem());
            if (held == null) return false;
            kind = held;
            follow = e.getId();
            name = e.getName().getString();
            return true;
        }
    }

    final ServerLevel level;
    final BlockPos center;
    final UUID id = UUID.randomUUID();
    final MusicBoxEntity box;
    private final UUID runtime;
    final List<Seat> seats = new ArrayList<>();
    UUID owner;
    boolean playing, loop, count = true, adaptive = true, open;
    int tempo = 100;
    long touched, start, revision;
    private int offset, pendingAt = -1;
    private MusicRoll roll;
    private RollInfo info;
    private BeatMap beats;
    private long lastSent;

    JamSession(ServerLevel level, BlockPos center, UUID owner, @Nullable MusicBoxEntity box) {
        this.level = level;
        this.runtime = JamSessions.runtime(level);
        this.center = center.immutable();
        this.owner = owner;
        this.box = box;
        touched = level.getGameTime();
    }

    static BlockPos canonical(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return null;
        var state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof InstrumentBlock block)) return null;
        BlockPos main = block.mainPos(state, pos);
        if (block instanceof MusicStandBlock) {
            BlockPos bench = MusicStandBlock.seatedPlayer(level, pos, state);
            if (bench != null) return bench;
        }
        if (block instanceof StarbloomBenchBlock) {
            BlockPos linked = StarbloomBenchBlock.linked(level, main);
            if (linked != null) return linked;
            var stand = PerformerAccess.stand(level, main);
            if (stand != null && StarbloomBenchBlock.occupant(level,main) instanceof net.minecraft.world.entity.Mob)
                return stand;
        }
        return main;
    }

    static Seat musician(ServerLevel level, LivingEntity who) {
        BlockPos p = who.getVehicle() instanceof InstrumentSeat s ? s.instrument()
            : who.getVehicle() instanceof BenchSeat b ? b.bench() : null;
        if (p != null) {
            BlockPos source = PerformerAccess.source(who);
            p = canonical(level,source == null ? p : source);
        }
        Seat seat = new Seat(p, p == null ? who.getUUID() : null);
        if (who instanceof Player) seat.player = who.getUUID();
        return seat;
    }

    Seat player(UUID uid) {
        for (Seat s : seats) if (uid.equals(s.player)) return s;
        return null;
    }

    boolean near(Entity who) {
        return who.level() == level && who.distanceToSqr(Vec3.atCenterOf(center)) <= RANGE * RANGE;
    }

    boolean contains(Seat candidate) {
        for (Seat seat : seats) if (seat.same(candidate)) return true;
        return false;
    }

    boolean add(Seat seat) {
        if (seats.size() >= MAX || contains(seat) || !seat.resolve(level, center)
                || JamSessions.occupied(this, seat)) return false;
        seat.fixed = seat.player == null;
        seats.add(seat);
        changed();
        return true;
    }

    /** 临时队伍只引用背包里真实存在的纸带，音乐盒独立保管实物。 */
    boolean select(@Nullable RollInfo next) {
        if (playing) return false;
        MusicRoll decoded = null;
        if (next != null) {
            byte[] data = RollStore.load(next.id());
            if (data == null || MusicRoll.hash(data) != next.hash()) return false;
            try {
                decoded = MusicRoll.decode(data);
            } catch (MusicRoll.FormatException ex) {
                return false;
            }
        }
        if (info == null || next == null || !info.id().equals(next.id())) for (Seat s : seats) s.lock = -1;
        info = next;
        roll = decoded;
        beats = roll == null ? null : BeatMap.of(roll);
        changed();
        return true;
    }

    void nextRoll(Player player) {
        if (playing || box != null) return;
        boolean found = info == null;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            var stack = player.getInventory().getItem(i);
            if (!stack.is(Instruments.MUSIC_ROLL_ITEM.get())) continue;
            RollInfo candidate = stack.get(Instruments.MUSIC_ROLL.get());
            if (candidate == null) continue;
            if (info != null && candidate.id().equals(info.id())) found = true;
            else if (found && select(candidate)) return;
        }
        select(null);
    }

    int rollSlot(Player p) {
        if (info != null) for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            var stack = p.getInventory().getItem(i);
            if (stack.is(Instruments.MUSIC_ROLL_ITEM.get()) && info.equals(stack.get(Instruments.MUSIC_ROLL.get()))) return i;
        }
        return -1;
    }

    boolean hasScore() { return info != null; }

    private boolean hasRoll(@Nullable Player p) {
        if (info == null) return box == null;
        if (box != null) return info.equals(box.score.get(Instruments.MUSIC_ROLL.get()));
        if (p == null || !owner.equals(p.getUUID()) || !near(p)) return false;
        return rollSlot(p) >= 0;
    }

    int position() {
        return playing ? offset + (int) ((System.nanoTime() - start) * (tempo / 100.0) / 1_000_000.0) : 0;
    }

    void speed(int percent) {
        offset = position();
        start = System.nanoTime();
        tempo = Math.clamp(percent, 50, 200);
        publish();
    }

    private void assign() {
        pendingAt = -1;
        List<Seat> voices = new ArrayList<>();
        for (Seat s : seats) {
            s.mask = 0;
            if (s.kind != null && s.missing == 0 && s.mode != FREE) voices.add(s);
        }
        if (roll == null || voices.isEmpty()) return;
        List<OrchestraArranger.Member> members = new ArrayList<>();
        for (Seat s : voices) members.add(new OrchestraArranger.Member(s.kind, members.size(), s.lock));
        int[] masks = arrange(roll, members, adaptive);
        for (int i = 0; i < masks.length; i++) voices.get(i).mask = masks[i];
    }

    static int[] arrange(MusicRoll roll, List<OrchestraArranger.Member> members, boolean adaptive) {
        if (adaptive) {
            int[] masks = OrchestraArranger.assign(roll, members);
            if (roll.parts().size() == 1 && !roll.parts().getFirst().drums() && !OrchestraScore.of(roll).split()) {
                for (int i = 0; i < masks.length; i++) {
                    var m = members.get(i);
                    if (!m.kind().unpitched() && m.lockedMask() < 0) masks[i] = 1;
                }
            }
            return masks;
        }
        int[] masks = new int[members.size()];
        int[] percussion = OrchestraArranger.assign(roll, members);
        for (int i = 0; i < members.size(); i++) {
            var m = members.get(i);
            if (m.lockedMask() >= 0) masks[i] = m.lockedMask();
            else if (m.kind().unpitched()) masks[i] = percussion[i];
            else for (int part = 0; part < roll.parts().size(); part++) {
                var p = roll.parts().get(part);
                if (!p.drums() && OrchestraArranger.ofProgram(OrchestraArranger.program(p)) == m.kind()) masks[i] |= 1 << part;
            }
        }
        return masks;
    }

    int parts() {
        return roll == null ? 0 : (adaptive ? OrchestraScore.of(roll).roll() : roll).parts().size();
    }

    void changed() {
        if (playing && beats != null && position() >= 0) {
            int now = position();
            pendingAt = (int) Math.round(beats.barStartMs(beats.at(now).bar() + 1));
        } else assign();
        publish();
    }

    public boolean begin() {
        return begin(level.getPlayerByUUID(owner));
    }

    boolean begin(@Nullable Player initiator) {
        return startAt(initiator, count ? -(int) Math.round(4 * (beats == null ? 500 : beats.at(0).beatMs())) : 0);
    }

    private boolean startAt(@Nullable Player initiator, int position) {
        if (playing || !hasRoll(initiator)) return false;
        boolean any = false;
        for (Seat s : seats) {
            boolean valid = s.resolve(level, center) && !JamSessions.occupied(this, s);
            s.missing = valid ? 0 : 1;
            if (valid && (roll != null || s.player != null)) any = true;
        }
        if (!any) return false;
        assign();
        start = System.nanoTime();
        offset = position;
        playing = true;
        revision++;
        publish();
        return true;
    }

    public void stop() {
        if (!playing) return;
        playing = false;
        assign();
        publish();
    }

    void depart(Seat s) {
        if (s.player != null && s.fixed) {
            s.player = null;
            s.direct = false;
            s.mode = AUTO;
        } else seats.remove(s);
    }

    private boolean online(UUID uid) {
        var p = level.getPlayerByUUID(uid);
        return p != null && p.isAlive() && near(p);
    }

    /** 返回 false 时清理临时队伍。无人值守时照常走时钟，临时队伍只演完当前曲。 */
    boolean tick() {
        long time = level.getGameTime();
        if (playing && pendingAt >= 0 && position() >= pendingAt) {
            assign();
            broadcast();
        }
        if (playing && roll != null && position() >= roll.durationMs() + 150) {
            stop();
            if (loop && (box != null || online(owner))) begin();
        }
        if (time % 5 != 0) return true;
        boolean dirty = false;
        for (Seat seat : List.copyOf(seats)) {
            var old = seat.kind;
            int oldId = seat.follow;
            boolean valid = seat.resolve(level, center) && (!playing || !JamSessions.occupied(this, seat));
            if (seat.player != null) {
                var p = level.getPlayerByUUID(seat.player);
                valid &= p != null && near(p) && (musician(level, p).same(seat)
                    || seat.direct && p.distanceToSqr(Vec3.atCenterOf(seat.pos)) <= Instruments.REACH * Instruments.REACH);
            }
            if (!valid) {
                if (seat.missing == 0) {
                    seat.mask = 0;
                    dirty = true;
                }
                seat.missing = Math.min(GRACE, seat.missing + 5);
                boolean unloaded = !level.isLoaded(seat.pos == null ? center : seat.pos);
                if (seat.missing >= GRACE && (seat.player != null || box == null && !unloaded)) {
                    depart(seat);
                    dirty = true;
                }
            } else {
                if (seat.missing > 0 || seat.kind != old || seat.follow != oldId) dirty = true;
                if (old != null && old != seat.kind) {
                    seat.lock = -1;
                    seat.mask = 0;
                }
                seat.missing = 0;
            }
        }
        if (box == null && !online(owner)) {
            for (Seat s : seats) if (s.player != null && online(s.player)) {
                owner = s.player;
                dirty = true;
                break;
            }
            if (!online(owner) && (!playing || roll == null)) return false;
        }
        if (dirty) changed();
        if (playing && (seats.isEmpty() || roll == null && seats.stream().noneMatch(s -> s.player != null))) stop();
        if (playing && time - lastSent >= 40) broadcast();
        // 音乐盒长时间无人操作时只保留持久化数据，不逐刻探测远处的实体。
        if (box != null && !playing && time - touched >= 1200 && seats.stream().noneMatch(s -> s.player != null)) {
            box.sleep();
            return false;
        }
        return box != null || playing || time - touched < 12000;
    }

    void publish() {
        touched = level.getGameTime();
        if (box != null) box.updated(playing);
        broadcast();
    }

    void broadcast() {
        lastSent = level.getGameTime();
        CompoundTag tag = snapshot();
        Vec3 at = Vec3.atCenterOf(center);
        PacketDistributor.sendToPlayersNear(level, null, at.x, at.y, at.z, 96, new JamPackets.State(tag));
    }

    CompoundTag snapshot() {
        var tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putUUID("owner", owner);
        tag.putLong("center", center.asLong());
        tag.putBoolean("box", box != null);
        tag.putBoolean("playing", playing);
        tag.putLong("revision", revision);
        tag.putInt("position", position());
        tag.putInt("tempo", tempo);
        tag.putBoolean("loop", loop);
        tag.putBoolean("count", count);
        tag.putBoolean("adaptive", adaptive);
        tag.putBoolean("open", open);
        tag.putInt("next", pendingAt);
        if (info != null) {
            tag.putUUID("roll", info.id());
            tag.putString("title", roll.title());
            tag.putInt("duration", roll.durationMs());
            ListTag parts = new ListTag();
            for (var p : (adaptive ? OrchestraScore.of(roll).roll() : roll).parts())
                parts.add(net.minecraft.nbt.StringTag.valueOf(p.name()));
            tag.put("parts", parts);
        }
        tag.put("seats", writeSeats(false));
        return tag;
    }

    private ListTag writeSeats(boolean save) {
        ListTag list = new ListTag();
        for (Seat s : seats) {
            if (save && !s.fixed) continue;
            CompoundTag t = new CompoundTag();
            if (s.pos != null) t.putLong("pos", (save ? s.pos.subtract(center) : s.pos).asLong());
            else t.putUUID("entity", s.entity);
            t.putInt("lock", s.lock);
            if (!save) {
                if (s.player != null) t.putUUID("player", s.player);
                t.putInt("kind", s.kind == null ? -1 : s.kind.ordinal());
                t.putString("name", s.name);
                t.putInt("mode", s.mode);
                t.putInt("mask", s.mask);
                t.putInt("follow", s.follow);
                t.putBoolean("away", s.missing != 0);
            }
            list.add(t);
        }
        return list;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        ListTag fixed = writeSeats(true);
        tag.put("members", fixed);
        if (box != null && playing && roll != null && !fixed.isEmpty()) {
            tag.putUUID("runtime", runtime);
            tag.putLong("origin", center.asLong());
            tag.putLong("anchor", start);
            tag.putInt("offset", offset);
        }
        tag.putInt("tempo", tempo);
        tag.putBoolean("loop", loop);
        tag.putBoolean("count", count);
        tag.putBoolean("adaptive", adaptive);
        return tag;
    }

    /** 在同一次运行中重新加载音乐盒，跳过无人听到的音，不重放、不强制加载区块。 */
    boolean resume(CompoundTag tag) {
        if (box == null || roll == null || !tag.hasUUID("runtime") || !runtime.equals(tag.getUUID("runtime"))
                || center.asLong() != tag.getLong("origin")) return false;
        long elapsed = System.nanoTime() - tag.getLong("anchor");
        if (elapsed < 0) return false;
        long position = tag.getInt("offset") + (long) (elapsed * (tempo / 100.0) / 1_000_000.0);
        long prep = count ? Math.round(4 * beats.at(0).beatMs()) : 0;
        long end = roll.durationMs() + 150L;
        if (position >= end) {
            if (!loop) return false;
            position = (position + prep) % (end + prep) - prep;
        }
        return startAt(null, (int) Math.max(-prep, position));
    }

    void restore(CompoundTag tag) {
        if (!tag.contains("members")) return;
        tempo = Math.clamp(tag.getInt("tempo"), 50, 200);
        count = tag.getBoolean("count");
        loop = tag.getBoolean("loop");
        adaptive = tag.getBoolean("adaptive");
        for (Tag raw : tag.getList("members", Tag.TAG_COMPOUND)) {
            if (seats.size() == MAX) break;
            var t = (CompoundTag) raw;
            if (!t.contains("pos") && !t.hasUUID("entity")) continue;
            Seat s = t.contains("pos") ? new Seat(center.offset(BlockPos.of(t.getLong("pos"))), null) : new Seat(null, t.getUUID("entity"));
            if (s.pos != null && !s.pos.closerThan(center, RANGE + 0.01)) continue;
            s.lock = t.getInt("lock");
            s.fixed = true;
            s.missing = 1;
            seats.add(s);
        }
    }
}
