package dev.starbloom.orchestra.music.orchestra;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import dev.starbloom.orchestra.music.InstrumentKind;
import dev.starbloom.orchestra.music.MusicRoll;
import java.util.List;
import org.junit.jupiter.api.Test;

class JamSessionTest {
    private static OrchestraArranger.Member auto(InstrumentKind kind) {
        return new OrchestraArranger.Member(kind, 0, -1);
    }

    @Test void unisonRespectsRestsAndNeverSendsMelodyToDrums() {
        var roll = new MusicRoll("Test", "", 12000, 4, 4,
            List.of(new MusicRoll.Part("Violin", 40)), List.of(MusicRoll.Event.note(0, 0, 67, 80, 400)));
        var members = List.of(auto(InstrumentKind.VIOLIN), auto(InstrumentKind.ACOUSTIC_GUITAR),
            auto(InstrumentKind.DRUM_KIT), new OrchestraArranger.Member(InstrumentKind.FLUTE, 0, 0));
        assertArrayEquals(new int[]{1, 1, 0, 0}, JamArranger.arrange(roll, members, true));
        assertArrayEquals(new int[]{1, 0, 0, 0}, JamArranger.arrange(roll, members, false));
    }

    @Test void originalKeepsProgramAndPercussionAssignments() {
        var roll = new MusicRoll("Test", "", 10000, 4, 4, List.of(
            new MusicRoll.Part("Bass", 33), new MusicRoll.Part("Drums", MusicRoll.DRUMS), new MusicRoll.Part("Violin", 40)),
            List.of(MusicRoll.Event.note(0,0,36,90,200), MusicRoll.Event.note(0,1,36,90,200), MusicRoll.Event.note(0,2,72,90,200)));
        assertArrayEquals(new int[]{1, 2, 4}, JamArranger.arrange(roll, List.of(auto(InstrumentKind.ELECTRIC_BASS),
            auto(InstrumentKind.DRUM_KIT), auto(InstrumentKind.VIOLIN)), false));
    }

    @Test void handAssignmentSurvivesAutomaticArrangement() {
        var roll = new MusicRoll("Test", "", 12000, 4, 4, List.of(
            new MusicRoll.Part("Guitar", 24), new MusicRoll.Part("Flute", 73)),
            List.of(MusicRoll.Event.note(0,0,60,100,800), MusicRoll.Event.note(0,1,72,100,800)));
        var members = List.of(new OrchestraArranger.Member(InstrumentKind.ELECTRIC_GUITAR, 0, 2), auto(InstrumentKind.FLUTE));
        assertEquals(2, JamArranger.arrange(roll, members, true)[0]);
        assertEquals(2, JamArranger.arrange(roll, members, false)[0]);
    }
}
