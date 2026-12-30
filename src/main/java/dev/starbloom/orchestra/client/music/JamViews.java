package dev.starbloom.orchestra.client.music;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import dev.starbloom.orchestra.TestTravel;
import dev.starbloom.orchestra.music.*;
import dev.starbloom.orchestra.music.orchestra.Orchestra;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** 合奏实机检查。用测试用的同音脉冲检查三路播放、玩家接管与停止。 */
@LDLRegisterClient(name = "jam_session_ui", group = "instrument", registry = UIScenario.REGISTRY, environment = RegistrationEnvironment.DEV_ONLY)
public class JamViews implements UIScenario {
    private static final BlockPos BOX = new BlockPos(369, 223, 163);
    private static final BlockPos KEYS = BOX.offset(-2,0,-1);
    private static UUID session;
    private static int mob;

    @Override public void configure(ScenarioOptions o) {
        o.tags("instrument", "art").guiScale(3).defaultTimeoutMs(40000).scenarioTimeoutMs(160000);
    }

    private static ItemStack roll() {
        var notes = new ArrayList<MusicRoll.Event>();
        for (int i=0; i<120; i++) notes.add(MusicRoll.Event.note(i*500,0,60,94,450));
        var raw = new MusicRoll("Soundcheck", "Test", 12000, 4, 4, List.of(new MusicRoll.Part("Violin",40)), notes);
        try {
            var data = raw.encode();
            var stack = new ItemStack(Instruments.MUSIC_ROLL_ITEM.get());
            stack.set(Instruments.MUSIC_ROLL.get(), RollInfo.of(RollStore.save(data), raw, MusicRoll.hash(data)));
            return stack;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void click(int x, int y) {
        var s = (JamScreen) Minecraft.getInstance().screen;
        s.click((s.width-390)/2+x,(s.height-258)/2+y,0);
    }

    private static int voices(String address) { return VoiceBank.sounding("jam:"+session+":"+address); }
    private static int player() { return Minecraft.getInstance().player.getId(); }

    @Override public void define(ScenarioBuilder s) {
        s.step("Chinese interface",ctx -> {
                var mc = Minecraft.getInstance();
                mc.options.languageCode = "zh_cn";
                mc.getLanguageManager().setSelected("zh_cn");
                mc.reloadResourcePacks();
            }).waitUntil("language loaded",ctx -> Minecraft.getInstance().getOverlay()==null && JamClient.tr("title").getString().equals("即兴合奏"))
            .setGameMode(GameType.CREATIVE).runCommand("difficulty normal").runCommand("time set night").runCommand("weather clear")
            .server("prepare trio", ctx -> {
                var level = ctx.server().overworld();
                for (int x=-6; x<=6; x++) for (int z=-6; z<=6; z++) {
                    var pos = BOX.offset(x,0,z);
                    level.setBlockAndUpdate(pos.below(), Blocks.SPRUCE_PLANKS.defaultBlockState());
                    for (int y=0;y<5;y++) level.setBlockAndUpdate(pos.above(y),Blocks.AIR.defaultBlockState());
                    if (z == 3) for (int y=0;y<5;y++) {
                        var wall = y == 0 || y == 4 ? Blocks.DARK_OAK_PLANKS : x % 3 == 0 ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.CYAN_TERRACOTTA;
                        level.setBlockAndUpdate(pos.above(y),wall.defaultBlockState());
                    }
                }
                level.setBlockAndUpdate(BOX, Orchestra.BOX.get().defaultBlockState());
                for (int dx : new int[]{-3,3}) level.setBlockAndUpdate(BOX.offset(dx,0,0),Blocks.LANTERN.defaultBlockState());
                var keyboard = Instruments.ELECTRONIC_KEYBOARD.get();
                var state = keyboard.defaultBlockState().setValue(InstrumentBlock.FACING,Direction.NORTH);
                level.setBlockAndUpdate(KEYS,state);
                keyboard.setPlacedBy(level,KEYS,state,null,ItemStack.EMPTY);
                var musician = EntityType.HUSK.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
                musician.setNoAi(true);
                musician.setPos(Vec3.atBottomCenterOf(BOX.east(2)));
                musician.setYRot(180);
                musician.setYHeadRot(180);
                musician.setYBodyRot(180);
                musician.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Instruments.VIOLIN.get()));
                level.addFreshEntity(musician);
                mob = musician.getId();
                var inventory = ctx.player().getInventory();
                inventory.clearContent();
                inventory.setItem(0,new ItemStack(Orchestra.FORK.get()));
                inventory.setItem(1,roll());
                inventory.setItem(2,new ItemStack(Instruments.ACOUSTIC_GUITAR.get()));
                inventory.setSelectedSlot(0);
                TestTravel.teleport(ctx.player(),level,Vec3.atBottomCenterOf(BOX).add(0,0,-2.4),0,22);
            }).waitUntil("keyboard loaded", ctx -> MusicClient.kindAt(KEYS)==InstrumentKind.ELECTRONIC_KEYBOARD)
            .ticks(25).screenshot("box_and_fork")
            .step("fork on keys",ctx -> {
                var mc = Minecraft.getInstance();
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(KEYS), Direction.NORTH, KEYS, false));
            }).ticks(6)
            .step("open with fork",ctx -> {
                var mc=Minecraft.getInstance();
                mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);
            }).waitUntil("jam opened",ctx -> Minecraft.getInstance().screen instanceof JamScreen)
            .ticks(4).step("gather the violinist",ctx -> {
                session=((JamScreen)Minecraft.getInstance().screen).id;
                click(112,195);
            }).ticks(5)
            .server("hold the guitar",ctx -> ctx.player().getInventory().setItem(0,new ItemStack(Instruments.ACOUSTIC_GUITAR.get())))
            .ticks(6).step("join on guitar",ctx -> click(45,195)).ticks(5).screenshot("jam_roster")
            .step("play",ctx -> click(310,213)).ticks(10).screenshot("count_in")
            .waitUntil("block and two entity voices",ctx -> voices("b"+KEYS.asLong())>0 && voices("e"+mob)>0 && voices("e"+player())>0)
            .check("player pose uses the guitar",ctx -> JamClient.held(Minecraft.getInstance().player)==InstrumentKind.ACOUSTIC_GUITAR)
            .screenshot("jam_playing")
            .step("take over",ctx -> click(309,94)).ticks(15)
            .check("manual guitar is silent",ctx -> voices("e"+player())==0)
            .waitUntil("the others continue",ctx -> voices("e"+mob)>0 && voices("b"+KEYS.asLong())>0)
            .step("stop",ctx -> click(312,212)).ticks(15)
            .check("all seats stop",ctx -> voices("e"+mob)==0 && voices("b"+KEYS.asLong())==0)
            .step("close roster",ctx -> Minecraft.getInstance().setScreen(null)).ticks(6)
            .step("open the box",ctx -> {
                var mc=Minecraft.getInstance();
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(BOX),Direction.NORTH,BOX,false));
            }).waitUntil("music box opens",ctx -> Minecraft.getInstance().screen instanceof JamScreen)
            .ticks(4).step("move lineup and roll into the box",ctx -> {
                session = ((JamScreen)Minecraft.getInstance().screen).id;
                click(300,42);
            }).ticks(7).screenshot("box_roster")
            .check("score moved out of inventory",ctx -> Minecraft.getInstance().player.getInventory().getItem(1).isEmpty())
            .step("loop",ctx -> click(215,212)).ticks(4)
            .step("start the box",ctx -> click(310,212)).ticks(5)
            .step("leave during playback",ctx -> click(48,229)).ticks(6)
            .waitUntil("unattended duo keeps playing",ctx -> voices("b"+KEYS.asLong())>0 && voices("e"+mob)>0)
            .check("leaving player has no auto voice",ctx -> voices("e"+player())==0)
            .check("violinist remains in playing pose",ctx -> {
                var who = Minecraft.getInstance().level.getEntity(mob);
                return who instanceof net.minecraft.world.entity.LivingEntity e && JamClient.held(e)==InstrumentKind.VIOLIN
                    && MusicianPoses.of(e)!=null;
            })
            .step("hide hands",ctx -> Minecraft.getInstance().options.hideGui = true)
            .ticks(8).screenshot("music_box_playing")
            .server("listen from the side",ctx -> TestTravel.teleport(ctx.player(),ctx.server().overworld(),
                Vec3.atBottomCenterOf(BOX).add(0,.38,-4.35),0,16))
            .ticks(16).screenshot("ensemble")
            .server("break box",ctx -> ctx.server().overworld().destroyBlock(BOX,false)).ticks(14)
            .check("breaking the box releases both voices",ctx -> voices("e"+mob)==0 && voices("b"+KEYS.asLong())==0);
        s.step("restore language",ctx -> {
            var mc = Minecraft.getInstance();
            mc.options.languageCode = "en_us";
            mc.getLanguageManager().setSelected("en_us");
            mc.reloadResourcePacks();
        }).waitUntil("language restored",ctx -> Minecraft.getInstance().getOverlay()==null && JamClient.tr("title").getString().equals("Jam session"));
        s.teardown("close jam",ctx -> {
            Minecraft.getInstance().options.hideGui = false;
            Minecraft.getInstance().setScreen(null);
        });
    }
}
