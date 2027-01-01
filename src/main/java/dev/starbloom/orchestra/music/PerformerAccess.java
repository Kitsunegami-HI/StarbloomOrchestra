package dev.starbloom.orchestra.music;

import dev.starbloom.orchestra.music.orchestra.JamSessions;
import dev.starbloom.orchestra.music.orchestra.PodiumBlockEntity;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** 给外部乐手使用的服务端接口。只用正式的座位和实时音符，不转移乐器或纸带。 */
public final class PerformerAccess {
    private PerformerAccess() {}

    /** 位置是座位主格，音源是实际发声的方块。双人凳只有一个座位。 */
    public record Station(BlockPos seat, BlockPos source, Vec3 feet, Direction facing, String kind, boolean bench) {
        public Entity occupant(Level world) {
            return bench ? StarbloomBenchBlock.occupant(world,seat) : InstrumentPosts.occupant(world,seat);
        }
        public boolean take(Mob musician) {
            var level=musician.level();
            if (level.isClientSide || musician.isPassenger() || musician.distanceToSqr(feet)>4
                    || !equals(find(level,seat)) || occupant(level)!=null) return false;
            return bench ? StarbloomBenchBlock.sit(level,seat,musician) : InstrumentPosts.take(level,source,musician);
        }
    }

    /** 满谱架前面对谱架的琴凳或踏板。物品仍在谱架上，乐手只借用它的音色。 */
    public static @Nullable BlockPos stand(Level level, BlockPos bench) {
        if (!level.hasChunkAt(bench)) return null;
        var seat=level.getBlockState(bench);
        if (!(seat.getBlock() instanceof StarbloomBenchBlock b)) return null;
        var front=seat.getValue(InstrumentBlock.FACING);
        for (var cell:b.cells(seat,bench)) {
            var pos=cell.relative(front);
            if (!level.hasChunkAt(pos)) continue;
            var s=level.getBlockState(pos);
            if (s.getBlock() instanceof MusicStandBlock block && s.getValue(InstrumentBlock.FACING)==front.getOpposite()
                    && block.kind(s)!=null) return pos.immutable();
        }
        return null;
    }

    private static Station bench(Level level, BlockPos pos) {
        BlockPos seat=StarbloomBenchBlock.main(level,pos);
        var s=level.getBlockState(seat);
        if (!(s.getBlock() instanceof StarbloomBenchBlock)) return null;
        BlockPos main=StarbloomBenchBlock.linked(level,seat);
        boolean linked=main!=null;
        if (!linked) main=stand(level,seat);
        if (main==null) main=seat;
        if (!level.hasChunkAt(main)) return null;
        var be=InstrumentBlock.entityAt(level,main);
        String kind=be!=null && be.playable() ? be.kind().id() : "";
        return new Station(seat,main,StarbloomBenchBlock.seatPosition(seat,s,linked),s.getValue(InstrumentBlock.FACING),kind,true);
    }

    public static @Nullable Station find(Level level, BlockPos hit) {
        if (!level.hasChunkAt(hit)) return null;
        var s=level.getBlockState(hit);
        if (!(s.getBlock() instanceof InstrumentBlock b)) return null;
        if (b instanceof StarbloomBenchBlock) return bench(level,hit);
        BlockPos main=b.mainPos(s,hit).immutable();
        if (!level.hasChunkAt(main)) return null;
        var base=level.getBlockState(main);
        if (base.getBlock()!=b || !b.isMain(base)) return null;
        var kind=b.kind(base);
        Direction facing=base.getValue(InstrumentBlock.FACING);
        var look=StarbloomBenchBlock.performerFacing(kind,base);
        if (b instanceof MusicStandBlock) look=facing.getOpposite();
        if (look!=null) for (var cell:b.cells(base,main)) {
            var pos=cell.relative(look.getOpposite());
            if (!level.hasChunkAt(pos) || !(level.getBlockState(pos).getBlock() instanceof StarbloomBenchBlock)) continue;
            var found=bench(level,pos);
            if (found!=null && (main.equals(found.source) || kind==InstrumentKind.TIMPANI
                    && StarbloomBenchBlock.linkedAll(level,pos).contains(main))) return found;
        }
        if (!InstrumentPosts.has(kind)) return null;
        return new Station(main,main,InstrumentPosts.position(main,facing,kind),
                InstrumentPosts.performerFacing(kind,facing),kind.id(),false);
    }

    public static @Nullable BlockPos source(LivingEntity who) {
        if (who.getVehicle() instanceof InstrumentSeat post) return post.instrument();
        if (!(who.getVehicle() instanceof BenchSeat seat)) return null;
        var found=bench(who.level(),seat.bench());
        return found==null?null:found.source;
    }

    /** 不接管别人的实时键盘、纸带、合奏或指挥台。 */
    public static boolean available(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof InstrumentBlockEntity be && be.playable()
                && be.performer()==null && !be.hasPlayback() && be.conductedBy()==null && be.orchestra()==null
                && !JamSessions.reserved(level,pos);
    }

    public static boolean backing(ServerPlayer p,BlockPos pos) {
        return JamSessions.backing(p,pos);
    }

    /** 一次短音自带松键，起身、切换维度或移除乐器时不会残留持续音。 */
    public static boolean strike(Mob musician,@Nullable ServerPlayer lead,int pitch,int velocity,int millis) {
        if (!(musician.level() instanceof ServerLevel level)) return false;
        var pos=source(musician);
        if (pos==null || !level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof InstrumentBlockEntity be)
                || !be.playable() || be.performer()!=null || be.hasPlayback() || be.conductedBy()!=null) return false;
        if (!available(level,pos) && (lead==null || lead.level()!=level || !backing(lead,pos))) return false;
        var k=be.kind();
        int key=k.unpitched()?k.keys()[Math.floorMod(pitch,k.keys().length)]:k.fold(pitch);
        if (!k.sounds(key)) return false;
        var notes=List.of(new MusicPayloads.LiveNote(0,key,Math.clamp(velocity,1,127)),
                new MusicPayloads.LiveNote(Math.clamp(millis,35,950),key,0));
        Vec3 at=be.soundCenter();
        PacketDistributor.sendToPlayersNear(level,null,at.x,at.y,at.z,be.hearingRange(),
                new MusicPayloads.LiveNotesOut(pos,musician.getId(),false,notes));
        return true;
    }

    private record Hit(net.minecraft.resources.ResourceKey<Level> level, long when, BlockPos station, InstrumentKind held, int pitch) {}
    private static final Map<ServerPlayer,Hit> LAST=new WeakHashMap<>();

    static void played(ServerPlayer p, @Nullable BlockPos pos, InstrumentKind kind,List<MusicPayloads.LiveNote> notes) {
        for (var note:notes) if (note.velocity()>0 && note.pitch()<128 && kind.sounds(note.pitch())) {
            LAST.put(p,new Hit(p.level().dimension(),p.level().getGameTime(),pos,kind,note.pitch()));
            return;
        }
    }

    /** 最近两秒内经服务端验证的按键。松键、延音踏板和单纯打开乐器界面不算。 */
    public static int recentKey(ServerPlayer p) {
        var hit=LAST.get(p);
        if (hit==null || p.level().dimension()!=hit.level || p.level().getGameTime()<hit.when
                || p.level().getGameTime()-hit.when>=40) return -1;
        if (hit.station!=null) {
            if (!p.level().hasChunkAt(hit.station) || !(p.level().getBlockEntity(hit.station) instanceof InstrumentBlockEntity be)
                    || !p.getUUID().equals(be.performer()) || !Instruments.inReach(p,be)) return -1;
        } else if (Instruments.heldKind(p.getMainHandItem())!=hit.held && Instruments.heldKind(p.getOffhandItem())!=hit.held) return -1;
        return hit.pitch;
    }

    /** 正在演奏的同一编制才返回相同的标识。只站在指挥台旁、预备拍、静音和没有分谱都不算。 */
    public static @Nullable UUID ensemble(LivingEntity who) {
        if (!(who.level() instanceof ServerLevel level)) return null;
        var pos=source(who);
        if (pos!=null && level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof InstrumentBlockEntity be && be.conductedBy()!=null) {
            var at=be.conductedBy();
            if (level.hasChunkAt(at) && level.getBlockEntity(at) instanceof PodiumBlockEntity podium
                    && podium.isPlaying() && !podium.held() && podium.positionMs()>=0) {
                int mask=podium.mask(pos)&~podium.muteMask();
                if (podium.soloMask()!=0) mask&=podium.soloMask();
                if (mask!=0) return new UUID(0,at.asLong());
            }
            return null;
        }
        return JamSessions.ensemble(level,who,pos);
    }
}
