package dev.starbloom.orchestra.music.orchestra;

import dev.starbloom.orchestra.music.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import static dev.starbloom.orchestra.music.orchestra.JamPackets.Action.*;
import static dev.starbloom.orchestra.music.orchestra.JamSession.*;

/** 临时队伍按服务端维度管理。音乐盒拥有自己的队伍，只有打开、红石启动等操作才激活。 */
public final class JamSessions {
    private static final Map<ServerLevel, JamSessions> LEVELS = new IdentityHashMap<>();
    // 只在同一维度的本次运行里比较纳秒时钟。重启或换维度时令牌改变。
    private final UUID runtime = UUID.randomUUID();
    static UUID runtime(ServerLevel level) { return of(level).runtime; }

    private final Map<UUID, JamSession> groups = new LinkedHashMap<>();
    private final Map<UUID, UUID> focus = new HashMap<>();
    private final Map<UUID, Invite> invites = new HashMap<>();
    private final Map<UUID, Long> requests = new HashMap<>();
    private record Invite(UUID group, long until) {}

    private static JamSessions of(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, k -> new JamSessions());
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post e) -> {
            if (e.getLevel() instanceof ServerLevel level && LEVELS.containsKey(level)) of(level).tick(level);
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel level) LEVELS.remove(level);
        });
        NeoForge.EVENT_BUS.addListener(JamSessions::blockClick);
        NeoForge.EVENT_BUS.addListener(JamSessions::entityClick);
    }

    static void attach(JamSession group) {
        of(group.level).groups.put(group.id, group);
    }

    static void detach(JamSession group) {
        var manager = LEVELS.get(group.level);
        if (manager == null || !manager.groups.remove(group.id, group)) return;
        group.stop();
        manager.focus.values().removeIf(group.id::equals);
        manager.invites.values().removeIf(invite -> group.id.equals(invite.group));
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", group.id);
        tag.putBoolean("closed", true);
        var c = group.center;
        PacketDistributor.sendToPlayersNear(group.level, null, c.getX(), c.getY(), c.getZ(), 96, new JamPackets.State(tag));
    }

    private void tick(ServerLevel level) {
        for (var group : List.copyOf(groups.values())) {
            if (!group.tick()) detach(group);
        }
        if (level.getGameTime() % 100 == 0) {
            invites.values().removeIf(i -> i.until < level.getGameTime());
            requests.values().removeIf(t -> t < level.getGameTime() - 100);
            focus.entrySet().removeIf(e -> !groups.containsKey(e.getValue()) || level.getPlayerByUUID(e.getKey()) == null);
        }
    }

    static boolean occupied(JamSession group, Seat seat) {
        for (var other : of(group.level).groups.values()) {
            if (other == group) continue;
            if (seat.player != null && other.player(seat.player) != null) return true;
            if (other.playing || other.box == null) {
                for (Seat taken : other.seats) if (taken.same(seat) && taken.missing == 0) return true;
            }
        }
        return false;
    }

    /** 编制准备中也预留座位，外部乐手不能抢先发声。 */
    public static boolean reserved(ServerLevel level, BlockPos pos) {
        var manager=LEVELS.get(level);
        if (manager!=null) for (var g:manager.groups.values())
            if ((g.playing || g.box==null) && g.contains(new Seat(pos,null))) return true;
        return false;
    }

    /** 没有总谱时，可由同一编制中正在手弹的乐手带自动声部。 */
    public static boolean backing(ServerPlayer p, BlockPos pos) {
        var manager=LEVELS.get(p.serverLevel());
        if (manager==null || PerformerAccess.recentKey(p)<0) return false;
        for (var g:manager.groups.values()) {
            if (!g.playing || g.hasScore() || g.position()<0 || !g.near(p)) continue;
            var leader=g.player(p.getUUID());
            if (leader==null || leader.missing!=0) continue;
            for (var s:g.seats)
                if (s.missing==0 && s.mode==JamSession.AUTO && s.player==null && pos.equals(s.pos)) return true;
        }
        return false;
    }

    public static UUID ensemble(ServerLevel level,LivingEntity who,BlockPos pos) {
        var manager=LEVELS.get(level);
        if (manager==null) return null;
        for (var g:manager.groups.values()) {
            if (!g.playing || !g.near(who) || g.position()<0) continue;
            for (var s:g.seats) {
                if (s.missing!=0 || s.kind==null) continue;
                boolean direct=s.direct && who.getUUID().equals(s.player) && s.pos!=null && level.hasChunkAt(s.pos)
                        && level.getBlockEntity(s.pos) instanceof InstrumentBlockEntity be && who.getUUID().equals(be.performer());
                if (!direct && !(pos!=null ? pos.equals(s.pos) : who.getUUID().equals(s.entity))) continue;
                if (s.player!=null && !s.player.equals(who.getUUID())) continue;
                if (s.mode==JamSession.AUTO && s.mask!=0 && g.hasScore()) return g.id;
                if (who instanceof ServerPlayer p && PerformerAccess.recentKey(p)>=0 && s.player!=null) return g.id;
            }
        }
        return null;
    }

    public static boolean playing(ServerLevel level, BlockPos main) {
        var manager = LEVELS.get(level);
        if (manager != null) for (var g : manager.groups.values())
            if (g.playing && g.contains(new Seat(main, null))) return true;
        return false;
    }

    private JamSession current(ServerPlayer p) {
        JamSession selected = groups.get(focus.get(p.getUUID()));
        if (selected != null && selected.near(p) && (selected.owner.equals(p.getUUID()) || selected.player(p.getUUID()) != null))
            return selected;
        for (var g : groups.values()) {
            if (g.near(p) && (g.player(p.getUUID()) != null || g.box == null && g.owner.equals(p.getUUID()))) return g;
        }
        return null;
    }

    private JamSession ensure(ServerPlayer p) {
        JamSession g = current(p);
        if (g == null) {
            g = new JamSession(p.serverLevel(), p.blockPosition(), p.getUUID(), null);
            attach(g);
            g.nextRoll(p);
        }
        focus.put(p.getUUID(), g.id);
        return g;
    }

    private static void tell(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable("jam.starbloom_orchestra." + key, args), true);
    }

    static void openBox(ServerPlayer p, JamSession g) {
        if (!g.owner.equals(p.getUUID()) && g.player(p.getUUID()) == null) {
            tell(p, "owner_only");
            return;
        }
        of(g.level).show(p, g);
    }

    private JamSession transferable(ServerPlayer p, JamSession box) {
        if (box.box == null || box.playing || !box.seats.isEmpty() || !box.owner.equals(p.getUUID())) return null;
        for (JamSession g : groups.values()) {
            if (g.box == null && !g.playing && g.owner.equals(p.getUUID()) && g.near(p) && !g.seats.isEmpty()) return g;
        }
        return null;
    }

    /** 空盒接收编制，纸带从队长背包实际取出。临时玩家仍可演奏，但不会写入存档。 */
    private void transfer(ServerPlayer p, JamSession box) {
        var source = transferable(p, box);
        if (source == null || !reachable(p, box.center) || !box.box.claim(p)) return;
        for (Seat s : source.seats) if (!s.resolve(box.level, box.center)) { tell(p, "busy"); return; }
        int slot = source.rollSlot(p);
        if (box.box.score.isEmpty() && source.hasScore()) {
            if (slot < 0) { tell(p, "need_roll"); return; }
            box.box.exchange(p, p.getInventory().getItem(slot));
            if (box.box.score.isEmpty()) return;
        }
        box.tempo = source.tempo;
        box.count = source.count;
        box.loop = source.loop;
        box.adaptive = source.adaptive;
        box.open = source.open;
        box.seats.addAll(source.seats);
        source.seats.clear();
        detach(source);
        for (Seat s : box.seats) if (s.player != null) focus.put(s.player, box.id);
        box.changed();
        show(p, box);
    }

    private void show(ServerPlayer p, JamSession g) {
        g.touched = g.level.getGameTime();
        focus.put(p.getUUID(), g.id);
        CompoundTag tag = g.snapshot();
        tag.putBoolean("show", true);
        tag.putBoolean("import", transferable(p, g) != null);
        ListTag nearby = new ListTag();
        Invite invite = invites.get(p.getUUID());
        for (var other : groups.values()) {
            boolean invited = invite != null && invite.group.equals(other.id) && invite.until >= g.touched;
            if (other == g || !other.near(p) || !(invited || other.open)) continue;
            var data = new CompoundTag();
            data.putUUID("id", other.id);
            data.putBoolean("invited", invited);
            var leader = g.level.getPlayerByUUID(other.owner);
            data.putString("name", leader != null ? leader.getName().getString() : other.center.toShortString());
            if (invited) nearby.add(0, data);
            else if (nearby.size() < 8) nearby.add(data);
        }
        tag.put("nearby", nearby);
        PacketDistributor.sendToPlayer(p, new JamPackets.State(tag));
    }

    public static void fork(ServerPlayer p, boolean shortcut) {
        var manager = of(p.serverLevel());
        var g = manager.ensure(p);
        if (shortcut && g.owner.equals(p.getUUID())) {
            if (g.playing) g.stop();
            else if (!g.begin(p)) tell(p, "cannot_start");
        } else manager.show(p, g);
    }

    private static void blockClick(PlayerInteractEvent.RightClickBlock e) {
        if (!e.getItemStack().is(Orchestra.FORK.get())) return;
        var b = e.getLevel().getBlockState(e.getPos()).getBlock();
        if (!(b instanceof InstrumentBlock || b instanceof MusicBoxBlock)) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide()));
        if (!(e.getEntity() instanceof ServerPlayer p) || !reachable(p, e.getPos())) return;
        ServerLevel level = p.serverLevel();
        if (level.getBlockEntity(e.getPos()) instanceof MusicBoxEntity box) {
            box.open(p);
            return;
        }
        var g = of(level).ensure(p);
        BlockPos at = canonical(level, e.getPos());
        if (at != null) toggle(p, g, new Seat(at, null));
    }

    private static void entityClick(PlayerInteractEvent.EntityInteract e) {
        if (!e.getItemStack().is(Orchestra.FORK.get()) || !(e.getTarget() instanceof LivingEntity target)) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide()));
        if (!(e.getEntity() instanceof ServerPlayer p) || p.distanceToSqr(target) > 64 || p.isSpectator()) return;
        var manager = of(p.serverLevel());
        var g = manager.ensure(p);
        if (target instanceof ServerPlayer other) manager.invite(p, g, other);
        else if (target instanceof Mob && g.near(target)) toggle(p, g, musician(g.level, target));
    }

    private static boolean reachable(ServerPlayer p, BlockPos pos) {
        return !p.isSpectator() && p.serverLevel().isLoaded(pos) && p.distanceToSqr(Vec3.atCenterOf(pos)) <= 64
            && p.serverLevel().mayInteract(p, pos);
    }

    private static void toggle(ServerPlayer p, JamSession g, Seat seat) {
        if (!g.owner.equals(p.getUUID())) { tell(p, "owner_only"); return; }
        if (seat.pos != null && !reachable(p, seat.pos)) return;
        if (seat.pos != null && g.player(p.getUUID()) == null && musician(g.level, p).same(seat)) seat.player = p.getUUID();
        if (g.seats.removeIf(s -> s.same(seat))) {
            g.changed();
            tell(p, "removed");
        } else if (g.add(seat)) {
            Vec3 at = seat.pos == null ? g.level.getEntity(seat.entity).position() : Vec3.atCenterOf(seat.pos);
            g.level.sendParticles(ParticleTypes.NOTE, at.x, at.y + 1.4, at.z, 3, .18, .12, .18, .1);
            tell(p, "added", Component.translatable(seat.kind.nameKey()), g.seats.size());
        } else tell(p, "busy");
    }

    private void invite(ServerPlayer p, JamSession g, ServerPlayer target) {
        if (!p.getUUID().equals(g.owner) || !g.near(target) || target == p || target.isSpectator()
                || g.seats.size() >= MAX || g.player(target.getUUID()) != null) return;
        var old = invites.get(target.getUUID());
        if (old != null && old.until > g.level.getGameTime() + 500) return;
        invites.put(target.getUUID(), new Invite(g.id, g.level.getGameTime() + 600));
        target.sendSystemMessage(Component.translatable("jam.starbloom_orchestra.invited", p.getDisplayName()));
        tell(p, "sent", target.getDisplayName());
    }

    private void join(ServerPlayer p, JamSession g, Seat seat) {
        if (g.player(p.getUUID()) != null || occupied(g, seat)) { tell(p, "busy"); return; }
        for (Seat existing : g.seats) {
            if (seat.same(existing) && existing.player == null && seat.pos != null) {
                existing.player = p.getUUID();
                existing.direct = seat.direct;
                g.changed();
                show(p, g);
                return;
            }
        }
        if (!g.add(seat)) { tell(p, "need"); return; }
        show(p, g);
    }

    /** 只扫已加载的区块实体，不抢正式乐团的成员，不会替附近玩家确认。 */
    private static void gather(ServerPlayer p, JamSession g) {
        var level = g.level;
        int size = g.seats.size();
        int reach = 8;
        for (int x = (p.getBlockX()-reach) >> 4; x <= (p.getBlockX()+reach) >> 4; x++)
            for (int z = (p.getBlockZ()-reach) >> 4; z <= (p.getBlockZ()+reach) >> 4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x,z);
                if (chunk == null) continue;
                for (var be : chunk.getBlockEntities().values()) {
                    if (g.seats.size() >= MAX) break;
                    if (be instanceof InstrumentBlockEntity ib && ib.orchestra() == null && reachable(p, be.getBlockPos())) {
                        var pos = canonical(level, be.getBlockPos());
                        if (pos != null && pos.equals(be.getBlockPos())) g.add(new Seat(pos, null));
                    }
                }
            }
        for (Mob mob : level.getEntitiesOfClass(Mob.class, new AABB(p.blockPosition()).inflate(reach))) {
            if (g.seats.size() >= MAX) break;
            if (!mob.isPassenger() && mob.distanceToSqr(p) <= 64) g.add(musician(level, mob));
        }
        tell(p, "gathered", g.seats.size() - size);
    }

    static void control(ServerPlayer p, JamPackets.Request req) {
        if (p.isSpectator() || !p.isAlive()) return;
        var manager = of(p.serverLevel());
        var uid = p.getUUID();
        long now = p.serverLevel().getGameTime();
        if (manager.requests.getOrDefault(uid, -1L) == now) return;
        manager.requests.put(uid, now);
        var act = req.action();
        if (act == OPEN || act == AT) {
            if (act == AT && !reachable(p, req.pos())) return;
            JamSession g = manager.ensure(p);
            if (act == AT) {
                BlockPos at = canonical(g.level, req.pos());
                if (at != null && g.owner.equals(uid)) {
                    Seat direct = new Seat(at, null);
                    if (g.player(uid) == null && g.level.getBlockEntity(at) instanceof InstrumentBlockEntity be
                            && uid.equals(be.performer())) {
                        direct.player = uid;
                        direct.direct = true;
                        manager.join(p, g, direct);
                        return;
                    }
                    if (!g.contains(direct)) toggle(p, g, direct);
                }
            }
            manager.show(p, g);
            return;
        }
        JamSession g = manager.groups.get(req.session());
        if (g == null || !g.near(p)) return;
        if (act == JOIN) {
            var invite = manager.invites.get(uid);
            if (g.open || invite != null && invite.group.equals(g.id) && invite.until >= now) {
                JamSession old = manager.current(p);
                if (old != null && old != g && old.player(uid) != null) { tell(p,"leave_first"); return; }
                manager.join(p, g, musician(g.level, p));
                if (g.player(uid) != null) {
                    manager.invites.remove(uid);
                    if (old != null && old != g && old.box == null && old.seats.isEmpty()) detach(old);
                }
            }
            return;
        }
        if (!uid.equals(g.owner) && g.player(uid) == null) return;
        if (!g.id.equals(manager.focus.get(uid))) return;
        if (act == DECLINE) { manager.invites.remove(uid); manager.show(p, g); return; }
        if (act == REFRESH) { manager.show(p, g); return; }
        if (act == SELF) {
            manager.join(p, g, musician(g.level, p));
            return;
        }
        int index = req.value();
        Seat s = index >= 0 && index < g.seats.size() ? g.seats.get(index) : null;
        if (act == LEAVE) {
            if (g.player(uid) != null) g.depart(g.player(uid));
            manager.focus.remove(uid);
            if (g.box == null && uid.equals(g.owner)) {
                g.owner = g.seats.stream().map(a -> a.player).filter(Objects::nonNull).findFirst().orElse(NONE);
                if (g.owner.equals(NONE) && !g.playing) { detach(g); return; }
            }
            g.changed();
            return;
        }
        if (act == MODE && s != null && uid.equals(s.player)) {
            s.mode = (s.mode + 1) % 3;
            g.changed();
            return;
        }
        if (!uid.equals(g.owner)) return;
        switch (act) {
            case INVITE -> {
                if (g.level.getEntity(index) instanceof ServerPlayer target) manager.invite(p, g, target);
            }
            case IMPORT -> manager.transfer(p, g);
            case NEARBY -> gather(p, g);
            case DISBAND -> {
                g.stop();
                g.seats.clear();
                if (g.box == null) detach(g);
                else g.changed();
            }
            case REMOVE -> { if (s != null) { g.seats.remove(index); g.changed(); } }
            case SCORE -> g.nextRoll(p);
            case PLAY -> { if (g.playing) g.stop(); else if (!g.begin(p)) tell(p, "cannot_start"); }
            case TEMPO -> g.speed(g.tempo + Integer.signum(index) * 5);
            case LOOP -> { g.loop = !g.loop; g.publish(); }
            case COUNT -> { g.count = !g.count; g.publish(); }
            case SHARE -> { g.open = !g.open; g.publish(); }
            case ARRANGE -> {
                if (g.playing) return;
                g.adaptive = !g.adaptive;
                for (Seat a : g.seats) a.lock = -1;
                g.changed();
            }
            case PART -> {
                if (s == null || g.parts() == 0) return;
                int last = s.lock <= 0 ? -1 : Integer.numberOfTrailingZeros(s.lock);
                s.lock = s.lock == 0 ? -1 : last + 1 >= g.parts() ? 0 : 1 << (last + 1);
                g.changed();
            }
            case RESET -> { for (Seat a : g.seats) a.lock = -1; g.changed(); }
            default -> { }
        }
    }
}
