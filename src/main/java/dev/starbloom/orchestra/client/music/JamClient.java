package dev.starbloom.orchestra.client.music;

import dev.starbloom.orchestra.music.InstrumentKind;
import dev.starbloom.orchestra.music.Instruments;
import dev.starbloom.orchestra.music.MusicRoll;
import dev.starbloom.orchestra.music.orchestra.*;
import net.minecraft.core.UUIDUtil;
import java.util.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** 客户端按队伍编号对时。手动席只显示节拍和声部，不再播放同一份自动伴奏。 */
final class JamClient {
    static final KeyMapping KEY = new KeyMapping("key.starbloom_orchestra.jam", GLFW.GLFW_KEY_J, KeyMapping.Category.GAMEPLAY);
    private static final Map<UUID, JamClient> LIVE = new HashMap<>();
    private static final Map<UUID, InstrumentKind> CARRIED = new HashMap<>();
    private final MusicClient.Clock clock = new MusicClient.Clock();
    private final Map<String, MusicClient.Track> tracks = new HashMap<>();
    private final net.minecraft.client.multiplayer.ClientLevel world = Minecraft.getInstance().level;
    private CompoundTag state;
    private long updated;
    private BeatMap beats;
    private MusicRoll score;
    private int lastBeat = Integer.MIN_VALUE;
    private int ownMask, mode;
    private boolean involved;
    static boolean click = true;

    static Component tr(String key, Object... args) {
        return Component.translatable("jam.starbloom_orchestra." + key, args);
    }

    static void open(@Nullable BlockPos pos) {
        ClientPacketDistributor.sendToServer(new JamPackets.Request(pos == null ? JamPackets.Action.OPEN : JamPackets.Action.AT,
            JamSession.NONE, pos == null ? BlockPos.ZERO : pos, 0));
    }

    static void tick() {
        while (KEY.consumeClick()) if (Minecraft.getInstance().screen == null) open(null);
    }

    static void receive(CompoundTag tag) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || tag == null || !tag.read("id", UUIDUtil.CODEC).isPresent()) return;
        UUID id = tag.read("id", UUIDUtil.CODEC).orElseThrow();
        JamClient old = LIVE.get(id);
        if (old != null && (!tag.getBooleanOr("playing", false) || tag.getLongOr("revision", 0L) != old.state.getLongOr("revision", 0L))) {
            old.stop();
            LIVE.remove(id);
            rebuildPoses();
        }
        if (tag.getBooleanOr("playing", false)) LIVE.computeIfAbsent(id, k -> new JamClient()).sync(tag);
        if (tag.getBooleanOr("show", false)) mc.setScreen(new JamScreen(tag));
        else if (mc.screen instanceof JamScreen screen && screen.id.equals(id)) {
            if (tag.getBooleanOr("closed", false)) mc.setScreen(null);
            else screen.update(tag);
        }
    }

    private void sync(CompoundTag tag) {
        long now = System.nanoTime();
        int ms = tag.getIntOr("position", 0);
        int drift = state == null ? 0 : Math.abs(clock.position(now) - ms);
        if (state == null || drift > 65 || state.getIntOr("tempo", 0) != tag.getIntOr("tempo", 0))
            clock.set(ms, tag.getIntOr("tempo", 0) / 100.0, now);
        state = tag;
        updated = now;
        UUID me = Minecraft.getInstance().player.getUUID();
        involved = me.equals(tag.read("owner", UUIDUtil.CODEC).orElseThrow());
        ownMask = 0;
        mode = 0;
        Set<String> keep = new HashSet<>();
        ListTag seats = tag.getListOrEmpty("seats");
        for (int i = 0; i < seats.size(); i++) {
            var row = seats.getCompoundOrEmpty(i);
            if (row.getBooleanOr("away", false)) continue;
            if (row.read("player", UUIDUtil.CODEC).isPresent() && row.read("player", UUIDUtil.CODEC).orElseThrow().equals(me)) {
                involved = true;
                ownMask = row.getIntOr("mask", 0);
                mode = row.getIntOr("mode", 0);
            }
            int follow = row.getIntOr("follow", 0);
            if (row.getIntOr("mode", 0) != 0 || !tag.read("roll", UUIDUtil.CODEC).isPresent() || row.getIntOr("mask", 0) == 0) continue;
            boolean held = row.read("entity", UUIDUtil.CODEC).isPresent();
            BlockPos pos = held ? BlockPos.ZERO : BlockPos.of(row.getLongOr("pos", 0L));
            String key = "jam:" + tag.read("id", UUIDUtil.CODEC).orElseThrow() + ":" + (held ? "e" + follow : "b" + pos.asLong());
            keep.add(key);
            var t = tracks.computeIfAbsent(key, k -> {
                var track = new MusicClient.Track(k, pos);
                track.shared = clock;
                track.ensemble = true;
                track.rollId = tag.read("roll", UUIDUtil.CODEC).orElseThrow();
                track.playing = true;
                return track;
            });
            int mask = row.getIntOr("mask", 0);
            InstrumentKind kind = InstrumentKind.values()[row.getIntOr("kind", 0)];
            if (t.partMask != mask || t.carried != kind || drift > 300) {
                VoiceBank.allOff(key);
                t.needSeek = true;
                t.shiftsFor = null;
            }
            t.partMask = mask;
            t.carried = kind;
            t.follow = follow;
        }
        for (String k : List.copyOf(tracks.keySet())) if (!keep.contains(k)) VoiceBank.allOff(tracks.remove(k).key);
        rebuildPoses();
    }

    private static void rebuildPoses() {
        CARRIED.clear();
        for (JamClient session : LIVE.values()) {
            if (session.state == null) continue;
            for (Tag member : session.state.getListOrEmpty("seats")) {
                var row = (CompoundTag) member;
                if (row.read("entity", UUIDUtil.CODEC).isPresent() && !row.getBooleanOr("away", false) && row.getIntOr("mode", 0) == 0 && row.getIntOr("mask", 0) != 0)
                    CARRIED.put(row.read("entity", UUIDUtil.CODEC).orElseThrow(), InstrumentKind.values()[row.getIntOr("kind", 0)]);
            }
        }
    }

    static @Nullable InstrumentKind held(LivingEntity e) {
        var kind = CARRIED.get(e.getUUID());
        return kind != null && (Instruments.heldKind(e.getMainHandItem()) == kind
            || Instruments.heldKind(e.getOffhandItem()) == kind) ? kind : null;
    }

    static void frame(long now) {
        var mc = Minecraft.getInstance();
        if (LIVE.isEmpty() || mc.isPaused()) return;
        for (var it = LIVE.values().iterator(); it.hasNext();) {
            JamClient g = it.next();
            if (now - g.updated > 8_000_000_000L || g.world != mc.level) {
                g.stop();
                it.remove();
                rebuildPoses();
                continue;
            }
            if (g.beats == null && g.state.read("roll", UUIDUtil.CODEC).isPresent()) {
                MusicRoll raw = MusicClient.roll(g.state.read("roll", UUIDUtil.CODEC).orElseThrow());
                if (raw != null) {
                    g.beats = BeatMap.of(raw);
                    g.score = OrchestraScore.of(raw).roll();
                }
            }
            for (var t : g.tracks.values()) t.advance(now);
            if (!g.involved) continue;
            var beat = g.beat(g.clock.position(now));
            int id = beat.bar() * 256 + beat.beat();
            if (g.lastBeat != id && click && (g.clock.position(now) < 0 || g.mode != 0 || !g.state.read("roll", UUIDUtil.CODEC).isPresent()))
                Metronome.click(beat.beat() == 0);
            g.lastBeat = id;
        }
    }

    private BeatMap.Beat beat(int ms) {
        if (beats != null && ms >= 0) return beats.at(ms);
        double interval = beats != null ? beats.at(0).beatMs() : 500;
        double pos = ms / interval;
        int n = (int) Math.floor(pos);
        return new BeatMap.Beat(Math.floorDiv(n, 4), Math.floorMod(n, 4), pos - n, 4, 4, interval);
    }

    private void stop() {
        for (String k : tracks.keySet()) VoiceBank.allOff(k);
        tracks.clear();
        CARRIED.clear();
    }

    static void clear() {
        LIVE.values().forEach(JamClient::stop);
        LIVE.clear();
        CARRIED.clear();
    }

    static int position(UUID id) {
        var g = LIVE.get(id);
        return g == null ? 0 : g.clock.position(System.nanoTime());
    }

    /** 谱单中间保留当前小节的拍点，空间不足时只显示紧凑的计数。 */
    static void meter(GuiGraphicsExtractor gui, UUID id, int x, int y, int width) {
        var group = LIVE.get(id);
        if (group == null) return;
        int ms = group.clock.position(System.nanoTime());
        var b = group.beat(ms);
        var font = Minecraft.getInstance().font;
        var text = ms < 0 ? tr("ready", Math.max(1, (int)Math.ceil(-ms / b.beatMs())))
            : tr("beat", b.bar()+1, b.beat()+1, b.beatsPerBar(), JamScreen.parts(group.ownMask));
        gui.fill(x,y,x+width,y+21,0x1B743B18);
        gui.text(font,text,x+7,y+7,0xFF57402E,false);
        int steps = Math.min(16,b.beatsPerBar());
        int unit = Math.min(30, 120 / steps);
        for (int i=0; i<steps; i++) {
            int at = x+width-8-unit*(steps-i);
            int color = b.beat()%steps == i ? (i==0 ? 0xFFA04B25 : 0xFF216058) : 0x497B592D;
            gui.fill(at,y+7,at+unit-3,y+14,color);
        }
    }

    static void hud(GuiGraphicsExtractor gui) {
        var mc = Minecraft.getInstance();
        if (mc.options.hideGui) return;
        for (var group : LIVE.values()) if (group.involved) {
            int ms = group.clock.position(System.nanoTime());
            var b = group.beat(ms);
            var line = ms < 0 ? tr("ready", Math.max(1, (int) Math.ceil(-ms / b.beatMs())))
                : tr("beat", b.bar() + 1, b.beat() + 1, b.beatsPerBar(), JamScreen.parts(group.ownMask));
            if (group.score != null && group.mode == 1 && group.ownMask != 0) {
                var events = group.score.events();
                int lo = 0, hi = events.size();
                while (lo < hi) {
                    int mid = (lo + hi) >>> 1;
                    if (events.get(mid).timeMs() < ms) lo = mid + 1; else hi = mid;
                }
                for (int i = lo; i < Math.min(events.size(), lo + 512); i++) {
                    var note = events.get(i);
                    if (note.type() != MusicRoll.NOTE || (group.ownMask & (1 << note.part())) == 0) continue;
                    int wait = note.timeMs() - ms;
                    if (wait > 600) line = line.copy().append(tr("cue", (int) Math.ceil(wait / b.beatMs())));
                    break;
                }
            }
            int x = gui.guiWidth() / 2;
            int half = mc.font.width(line) / 2 + 9;
            gui.fill(x - half, 6, x + half, 23, 0xDB281D1B);
            gui.fill(x - half, 22, x - half + (int) (2 * half * (1 - b.phase())), 24, 0xFFECC16E);
            gui.centeredText(mc.font, line, x, 11, 0xFFFFE8AF);
            break;
        }
    }
}
