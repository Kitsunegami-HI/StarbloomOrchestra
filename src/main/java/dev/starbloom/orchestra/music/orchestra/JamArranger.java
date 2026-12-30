package dev.starbloom.orchestra.music.orchestra;

import dev.starbloom.orchestra.music.MusicRoll;
import java.util.List;

/** 即兴合奏的纯声部分配。只依赖总谱和乐器描述，独立运行时不加载 Forge 的实体与世界类。 */
final class JamArranger {
    private JamArranger() {}

    static int[] arrange(MusicRoll roll, List<OrchestraArranger.Member> members, boolean adaptive) {
        if (adaptive) {
            int[] masks = OrchestraArranger.assign(roll, members);
            if (roll.parts().size() == 1 && !roll.parts().get(0).drums() && !OrchestraScore.of(roll).split()) {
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
}
