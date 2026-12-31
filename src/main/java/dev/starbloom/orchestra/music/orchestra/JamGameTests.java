package dev.starbloom.orchestra.music.orchestra;

import dev.starbloom.orchestra.music.*;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** 在真正的服务端世界里核对席位归一、无指挥台播放、离队和音乐盒存取。 */
public final class JamGameTests {
    private JamGameTests() {}

    private static ItemStack score() {
        var roll = new MusicRoll("Jam", "Test", 12000, 4, 4, List.of(new MusicRoll.Part("Violin", 40)),
            List.of(MusicRoll.Event.note(0,0,62,88,300), MusicRoll.Event.note(10000,0,62,88,300)));
        try {
            byte[] bytes = roll.encode();
            var result = new ItemStack(Instruments.MUSIC_ROLL_ITEM.get());
            result.set(Instruments.MUSIC_ROLL.get(), RollInfo.of(RollStore.save(bytes), roll, MusicRoll.hash(bytes)));
            return result;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void keys(ServerLevel level, BlockPos main) {
        var b = Instruments.ELECTRONIC_KEYBOARD.get();
        var state = b.defaultBlockState().setValue(InstrumentBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(main, state);
        b.setPlacedBy(level, main, state, null, ItemStack.EMPTY);
    }

    public static void musicBox(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(2,1,2));
        BlockPos main = pos.south(2);
        keys(level, main);
        level.setBlockAndUpdate(pos, Orchestra.BOX.get().defaultBlockState());
        var box = (MusicBoxEntity) level.getBlockEntity(pos);
        box.score = score();
        var group = box.session();
        h.assertTrue(main.equals(JamSession.canonical(level, main.east())), "keyboard main");
        h.assertTrue(group.add(new JamSession.Seat(main, null)), "empty keyboard joins");
        h.assertTrue(!group.add(new JamSession.Seat(main, null)), "no duplicate");
        var mob = h.spawn(EntityType.HUSK, new BlockPos(4,1,2));
        mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Instruments.VIOLIN.get()));
        h.assertTrue(group.add(JamSession.musician(level, mob)), "portable musician");
        group.loop = true;
        group.speed(115);
        group.seats.get(0).lock = 1;
        level.setBlockAndUpdate(pos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        h.assertTrue(group.playing && level.getBlockState(pos).getValue(MusicBoxBlock.PLAYING), "rising edge starts");
        h.assertTrue(JamSessions.playing(level, main), "station reserved");
        var station=PerformerAccess.find(level,main.east());
        h.assertTrue(station!=null && main.equals(station.source()),"external station canonicalization");
        h.assertTrue(!PerformerAccess.available(level,main),"no independent play during score");
        long savedStart=group.start;
        group.start=System.nanoTime()-4_000_000_000L;
        h.assertTrue(group.id.equals(PerformerAccess.ensemble(mob)),"portable active voice");
        group.seats.get(1).missing=1;
        h.assertTrue(PerformerAccess.ensemble(mob)==null,"missing voice");
        group.seats.get(1).missing=0;
        group.start=savedStart;
        h.assertTrue(group.seats.get(1).mask == 1, "unison");
        level.destroyBlock(pos.west(), false);
        h.assertTrue(group.playing, "falling edge keeps playing");
        var tag = box.saveWithFullMetadata(level.registryAccess());
        box.signal(true);
        h.assertTrue(!group.playing && !JamSessions.playing(level, main), "second pulse stops");
        level.destroyBlock(pos, false);
        level.setBlockAndUpdate(pos, Orchestra.BOX.get().defaultBlockState());
        var restored = (MusicBoxEntity) level.getBlockEntity(pos);
        restored.loadWithComponents(tag, level.registryAccess());
        var saved = restored.session();
        h.assertTrue(saved.seats.size() == 2 && saved.loop && saved.tempo == 115 && saved.seats.get(0).lock == 1, "box roster and settings");
        h.assertTrue(!saved.playing, "no replay before the box has loaded");
        var snapshot = tag.getCompound("jam");
        snapshot.putLong("anchor", System.nanoTime() - 5_000_000_000L);
        h.assertTrue(saved.resume(snapshot) && saved.position() >= 3000, "same server resumes at playhead");
        saved.stop();
        snapshot.putLong("anchor", System.nanoTime() - 32_000_000_000L);
        h.assertTrue(saved.resume(snapshot) && saved.position() < 10500, "unattended loop wraps");
        saved.stop();
        saved.loop = false;
        h.assertTrue(!saved.resume(snapshot), "elapsed single song is not replayed");
        snapshot.putUUID("runtime", UUID.randomUUID());
        saved.loop = true;
        h.assertTrue(!saved.resume(snapshot), "a different server clock is never reused");
        h.assertTrue(saved.begin(), "restored roll and members");
        level.destroyBlock(pos, true);
        h.assertTrue(!saved.playing && !JamSessions.playing(level, main), "breaking releases all seats");
        h.succeed();
    }

    private static net.neoforged.neoforge.common.util.FakePlayer performer(ServerLevel level, String name, BlockPos place) {
        var actor = new net.neoforged.neoforge.common.util.FakePlayer(level,
            new com.mojang.authlib.GameProfile(UUID.randomUUID(), name));
        actor.setPos(Vec3.atCenterOf(place));
        actor.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Instruments.VIOLIN.get()));
        level.addNewPlayer(actor);
        return actor;
    }

    public static void invitations(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(2,1,2));
        var a = performer(level, "First", pos);
        var b = performer(level, "Second", pos.east());
        var g = new JamSession(level, pos, a.getUUID(), null);
        JamSessions.attach(g);
        h.assertTrue(g.add(JamSession.musician(level,a)), "host joins");
        var join = new JamPackets.Request(JamPackets.Action.JOIN, g.id, BlockPos.ZERO, 0);
        JamSessions.control(b, join);
        h.assertTrue(g.seats.size() == 1, "private group rejects an uninvited player");
        a.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Orchestra.FORK.get()));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
            new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(a, net.minecraft.world.InteractionHand.OFF_HAND, b));
        h.assertTrue(g.seats.size() == 1, "invite requires acceptance");
        h.runAfterDelay(2, () -> {
            JamSessions.control(b, join);
            h.assertTrue(g.seats.size() == 2 && g.player(b.getUUID()) != null, "second player accepted");
            h.assertTrue(g.begin(), "two players start a shared clock without a roll");
            a.setPos(Vec3.atCenterOf(pos.east(40)));
        });
        h.runAfterDelay(11, () -> {
            try {
                h.assertTrue(g.owner.equals(b.getUUID()) && g.playing, "guest succeeds departed leader");
                JamSessions.control(b,new JamPackets.Request(JamPackets.Action.MODE,g.id,BlockPos.ZERO,1));
                h.assertTrue(g.player(b.getUUID()).mode == JamSession.MANUAL, "guest controls their own part");
            } finally {
                JamSessions.detach(g);
                level.removePlayerImmediately(a,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                level.removePlayerImmediately(b,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
            h.succeed();
        });
    }

    public static void unattended(GameTestHelper h) {
        var level = h.getLevel();
        var origin = h.absolutePos(new BlockPos(2,1,2));
        keys(level, origin);
        var owner = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        owner.setPos(Vec3.atCenterOf(origin.north()));
        var roll = score();
        owner.getInventory().add(roll.copy());
        var group = new JamSession(level, origin, owner.getUUID(), null);
        JamSessions.attach(group);
        try {
            h.assertTrue(group.add(new JamSession.Seat(origin,null)), "empty station joins");
            h.assertTrue(group.select(roll.get(Instruments.MUSIC_ROLL.get())) && group.begin(owner), "starts with a real roll");
            var competing = new JamSession(level, origin, UUID.randomUUID(), null);
            h.assertTrue(!competing.add(new JamSession.Seat(origin,null)), "no stolen instrument");
            owner.setPos(Vec3.atCenterOf(origin.east(45)));
            group.start -= 3_000_000_000L;
            h.assertTrue(group.tick() && group.playing && group.position() >= 1000, "no host required after count-in");
            var mob = h.spawn(EntityType.HUSK, new BlockPos(4,1,2));
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Instruments.VIOLIN.get()));
            h.assertTrue(group.add(JamSession.musician(level, mob)) && group.seats.get(1).mask == 0, "wait until next bar");
            group.start -= 2_000_000_000L;
            group.tick();
            h.assertTrue(group.seats.get(1).mask == 1, "joined on the same clock");
            group.loop = true;
            group.start -= 15_000_000_000L;
            group.tick();
            h.assertTrue(!group.playing, "temporary group ends after one unattended song");
        } finally {
            JamSessions.detach(group);
        }
        h.succeed();
    }
}
