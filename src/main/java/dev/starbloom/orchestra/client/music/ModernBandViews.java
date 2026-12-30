package dev.starbloom.orchestra.client.music;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import dev.starbloom.orchestra.TestTravel;
import dev.starbloom.orchestra.music.Benches;
import dev.starbloom.orchestra.music.InstrumentBlock;
import dev.starbloom.orchestra.music.InstrumentKind;
import dev.starbloom.orchestra.music.InstrumentPosts;
import dev.starbloom.orchestra.music.Instruments;
import dev.starbloom.orchestra.music.MusicStandBlock;
import dev.starbloom.orchestra.music.PedalboardBlock;
import dev.starbloom.orchestra.music.StarbloomBenchBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** 现代乐队：检查三种持琴方式、两种大型乐器、实际按键出声与乐手的演奏姿势。 */
@LDLRegisterClient(name = "modern_band_ui", group = "instrument", registry = UIScenario.REGISTRY, environment = RegistrationEnvironment.DEV_ONLY)
public class ModernBandViews implements UIScenario {
    private static final BlockPos ORIGIN = new BlockPos(311, 239, 137);
    private static final BlockPos STAND = ORIGIN.offset(-4, 0, 0);
    private static final BlockPos BOARD = ORIGIN.offset(-2, 0, 1);
    private static final BlockPos STOOL = ORIGIN.offset(1, 0, 1);
    private static final BlockPos KEYS = ORIGIN.offset(4, 0, -1);
    private static final BlockPos KIT = ORIGIN.offset(0, 0, -3);

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("instrument", "art").guiScale(3).defaultTimeoutMs(90000).scenarioTimeoutMs(240000);
    }

    private static void put(ServerLevel level, BlockPos pos, InstrumentBlock block, Direction facing) {
        var state = block.defaultBlockState().setValue(InstrumentBlock.FACING, facing);
        level.setBlockAndUpdate(pos, state);
        block.setPlacedBy(level, pos, state, null, ItemStack.EMPTY);
    }

    private static Mob musician(ServerLevel level, BlockPos pos) {
        var mob = EntityType.HUSK.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        if (mob == null) throw new AssertionError("no musician");
        mob.setNoAi(true);
        mob.setPos(Vec3.atBottomCenterOf(pos));
        level.addFreshEntity(mob);
        return mob;
    }

    private static void camera(ScenarioBuilder s, String name, double x, double y, double z, float yaw, float pitch) {
        s.server("camera " + name, ctx -> {
            TestTravel.teleport(ctx.player(), ctx.server().overworld(), Vec3.atBottomCenterOf(ORIGIN).add(x, y, z), yaw, pitch);
            ctx.player().getAbilities().flying = true;
            ctx.player().onUpdateAbilities();
        }).ticks(22).screenshot(name);
    }

    /** 直接量声音实例的变化，不依赖系统音量、声卡或麦克风。 */
    private static boolean effects() {
        var buffer = SampleMaps.sound("instrument/electric_bass/s40");
        var manager = Minecraft.getInstance().getSoundManager();
        for (int i = 0; i <= 3; i++) {
            var note = new VoiceBank.DirectSound(buffer, 1, 1, Vec3.ZERO, 40, i == 2 ? 6 : 0, false);
            note.effect = i;
            note.resolve(manager);
            float volume = note.getVolume();
            note.tick();
            if (i == 0 && (note.getVolume() != 1 || note.getPitch() != 1)) return false;
            if (i == 1 && note.getVolume() >= volume) return false;
            if (i == 2 && !(note.getVolume() > volume && note.getVolume() < 1)) return false;
            if (i == 3 && note.getPitch() <= 1) return false;
            for (int tick = 1; tick < 10; tick++) note.tick();
            if (Math.abs(note.getVolume() - 1) > 0.001 || Math.abs(note.getPitch() - 1) > 0.001) return false;
        }
        return true;
    }

    private static void play(ScenarioBuilder s, String name, BlockPos pos, char a, char b, char c) {
        s.server("approach " + name, ctx -> TestTravel.teleport(ctx.player(), ctx.server().overworld(),
                Vec3.atBottomCenterOf(pos).add(0, 0.5, 2.6), 180, 22))
            .ticks(12)
            .step("use " + name, ctx -> {
                var mc = Minecraft.getInstance();
                mc.options.hideGui = false;
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false));
            }).waitUntil(name + " opened", ctx -> Minecraft.getInstance().screen instanceof InstrumentScreen)
            .keyDown(a).keyDown(b).keyDown(c).ticks(3)
            .check(name + " voices", ctx -> VoiceBank.sounding(MusicClient.liveKey(pos)) >= 3)
            .screenshot(name + "_play")
            .keyUp(a).keyUp(b).keyUp(c)
            .step("close " + name, ctx -> Minecraft.getInstance().setScreen(null)).ticks(6);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE).runCommand("difficulty normal").runCommand("time set noon").runCommand("weather clear")
            .step("hide HUD", ctx -> Minecraft.getInstance().options.hideGui = true)
            .server("stage", ctx -> {
                var level = ctx.server().overworld();
                ctx.player().getInventory().clearContent();
                level.getEntitiesOfClass(Mob.class, new AABB(ORIGIN).inflate(13)).forEach(Mob::discard);
                for (int x = -13; x <= 13; x++) for (int z = -9; z <= 11; z++) {
                    BlockPos p = ORIGIN.offset(x, 0, z);
                    for (int y = 0; y <= 7; y++) level.setBlock(p.above(y), Blocks.AIR.defaultBlockState(), 2);
                    level.setBlockAndUpdate(p.below(), (z == 2 || z == -2 ? Blocks.DARK_OAK_PLANKS : Blocks.SPRUCE_PLANKS).defaultBlockState());
                }
                // 木格栅与铜色压条衬出细琴弦，舞台边缘用灯标记。
                for (int x = -13; x <= 13; x++) {
                    for (int y = 0; y <= 7; y++) {
                        var material = y == 0 || y == 7 ? Blocks.DARK_OAK_PLANKS
                            : x % 4 == 0 ? Blocks.STRIPPED_DARK_OAK_LOG : Blocks.CYAN_TERRACOTTA;
                        if (x % 4 == 0 && (y == 2 || y == 6)) material = Blocks.CUT_COPPER;
                        if (x % 4 == 0 && y == 4) material = Blocks.OCHRE_FROGLIGHT;
                        level.setBlockAndUpdate(ORIGIN.offset(x, y, -8), material.defaultBlockState());
                    }
                    if (x % 3 == 0) level.setBlockAndUpdate(ORIGIN.offset(x, -1, 3), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
                }
                put(level, STAND, Instruments.MUSIC_STAND.get(), Direction.NORTH);
                InstrumentBlock.entityAt(level, STAND).setInstrument(new ItemStack(Instruments.ELECTRIC_GUITAR.get()));
                level.setBlockAndUpdate(STAND, level.getBlockState(STAND).setValue(MusicStandBlock.HOLDS, MusicStandBlock.Holds.ELECTRIC_GUITAR));
                put(level, BOARD, Benches.PEDALBOARD.get(), Direction.SOUTH);
                put(level, STOOL, Benches.AUTUMN.get(), Direction.SOUTH);
                put(level, KEYS, Instruments.ELECTRONIC_KEYBOARD.get(), Direction.NORTH);
                put(level, KIT, Instruments.DRUM_KIT.get(), Direction.SOUTH);
                TestTravel.teleport(ctx.player(), level, Vec3.atBottomCenterOf(ORIGIN).add(0, 0.6, 7), 180, 10);
            }).waitUntil("stage loaded", ctx -> MusicClient.kindAt(KIT) == InstrumentKind.DRUM_KIT)
            .ticks(48).screenshot("band_instruments")
            .server("performers", ctx -> {
                var level = ctx.server().overworld();
                level.setBlockAndUpdate(BOARD, level.getBlockState(BOARD).setValue(PedalboardBlock.EFFECT, 1));
                var bassist = musician(level, BOARD);
                bassist.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Instruments.ELECTRIC_BASS.get()));
                var acoustic = musician(level, STOOL);
                acoustic.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Instruments.ACOUSTIC_GUITAR.get()));
                if (!StarbloomBenchBlock.sit(level, BOARD, bassist) || !StarbloomBenchBlock.sit(level, STOOL, acoustic)
                    || !InstrumentPosts.take(level, STAND, musician(level, STAND.north()))
                    || !InstrumentPosts.take(level, KIT, musician(level, KIT.north()))
                    || !InstrumentPosts.take(level, KEYS, musician(level, KEYS.north()))) throw new AssertionError("missing station");
            }).ticks(30)
            .check("guitar lifted from stand", ctx -> Minecraft.getInstance().level.getBlockState(STAND).getValue(MusicStandBlock.IN_HAND))
            .check("pedalboard plays bass", ctx -> MusicClient.kindAt(BOARD) == InstrumentKind.ELECTRIC_BASS)
            .check("bench plays acoustic guitar", ctx -> MusicClient.kindAt(STOOL) == InstrumentKind.ACOUSTIC_GUITAR);
        s.check("pedal modulation and bypass", ctx -> effects())
            .check("bass routed through tremolo", ctx -> VoiceBank.pedalEffect(BOARD, -1) == 1)
            .check("nearby guitar bypasses the pedal", ctx -> VoiceBank.pedalEffect(STAND, -1) == 0);
        camera(s, "band_stage", 0, 1.05, 5.35, 180, 13);
        camera(s, "band_guitars", -3.13, 0.34, 3.7, 180, 16);
        camera(s, "band_acoustic", 2.3, 0.25, 3.25, 153, 22);
        camera(s, "band_drums", -1.3, 1.5, -1.36, 208, 39);
        camera(s, "band_keys", 5.6, 1.4, 1.2, 153, 34);
        play(s, "pedalboard", BOARD, 'Z', 'C', 'B');
        play(s, "guitar_stand", STAND, 'Z', 'C', 'B');
        play(s, "drum_kit", KIT, 'A', 'F', 'Q');
        play(s, "electronic_keyboard", KEYS, 'Z', 'C', 'B');
        s.teardown("restore HUD", ctx -> Minecraft.getInstance().options.hideGui = false);
    }
}
