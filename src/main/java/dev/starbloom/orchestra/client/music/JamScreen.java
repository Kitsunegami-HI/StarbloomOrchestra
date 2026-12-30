package dev.starbloom.orchestra.client.music;

import dev.starbloom.orchestra.music.InstrumentKind;
import dev.starbloom.orchestra.music.RollInfo;
import dev.starbloom.orchestra.music.orchestra.JamPackets;
import dev.starbloom.orchestra.music.orchestra.Orchestra;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import static dev.starbloom.orchestra.client.music.JamClient.tr;
import static dev.starbloom.orchestra.music.orchestra.JamPackets.Action.*;

/** 临时与固定合奏共用一张谱单。界面只发请求，显示以服务端返回的队伍为准。 */
final class JamScreen extends Screen {
    private static final int W = 390, H = 258;
    private static final int INK = Parchment.INK, DIM = Parchment.INK_HINT, TEAL = 0xFF255550, RED = 0xFF852D27;
    final UUID id;
    private CompoundTag data;
    private final ListTag nearby;
    private final List<Hit> hits = new ArrayList<>();
    private boolean browse;
    private long confirmUntil;
    private float zoom;
    private int left, top, mx, my;
    private Component hint;
    private record Hit(int x, int y, int w, int h, Runnable click) {
        boolean has(double u, double v) { return u >= x && v >= y && u < x+w && v < y+h; }
    }

    JamScreen(CompoundTag tag) {
        super(tr("title"));
        id = tag.getUUID("id");
        data = tag;
        nearby = tag.getList("nearby", Tag.TAG_COMPOUND);
        browse = !nearby.isEmpty() && nearby.getCompound(0).getBoolean("invited");
    }

    void update(CompoundTag tag) { data = tag; }

    @Override public boolean isPauseScreen() { return false; }

    private void send(JamPackets.Action action, int value) {
        request(action, id, value);
        if (action == LEAVE || action == DISBAND) onClose();
    }

    private void request(JamPackets.Action action, UUID group, int value) {
        PacketDistributor.sendToServer(new JamPackets.Request(action, group, BlockPos.ZERO, value));
    }

    private void label(GuiGraphics g, Component text, int x, int y, int w, int color) {
        String raw = text.getString();
        boolean crop = font.width(raw) > w;
        g.drawString(font, crop ? font.plainSubstrByWidth(raw, w-7) + "…" : raw, x, y, color, false);
        if (crop && mx >= x && mx < x+w && Math.abs(my-y-4) < 7) hint = text;
    }

    private void button(GuiGraphics g, int x, int y, int w, Component text, int color, boolean active, Runnable press) {
        var hit = new Hit(x,y,w,14,press);
        boolean hot = active && hit.has(mx,my);
        if (active) hits.add(hit);
        g.fill(x,y,x+w,y+14,active ? hot ? 0xFFAF7B32 : color : 0x48735030);
        g.renderOutline(x,y,w,14,active ? 0xA8382114 : 0x4459341C);
        int length = font.width(text);
        if (length > w - 4 && hot) hint = text;
        String str = length > w - 4 ? font.plainSubstrByWidth(text.getString(), w-6) : text.getString();
        g.drawString(font, str, x+(w-font.width(str))/2, y+3, active ? 0xFFFFF0C4 : DIM, false);
    }

    private void action(GuiGraphics g, int x, int y, int w, String text, JamPackets.Action action, boolean enabled) {
        button(g,x,y,w,tr(text),TEAL,enabled,() -> send(action,0));
    }

    static String parts(int mask) {
        if (mask == 0) return "–";
        var parts = new ArrayList<String>();
        for (int i = 0; i < 16; i++) if ((mask & 1 << i) != 0) parts.add(Integer.toString(i+1));
        return String.join("+",parts);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float dt) {
        renderBackground(g,mouseX,mouseY,dt);
        zoom = Math.min(1, Math.min(width / (float) W, height / (float) H));
        left = (int) ((width-W*zoom)/2);
        top = (int) ((height-H*zoom)/2);
        mx = (int) ((mouseX-left)/zoom);
        my = (int) ((mouseY-top)/zoom);
        g.pose().pushPose();
        g.pose().translate(left,top,0);
        g.pose().scale(zoom,zoom,1);
        Parchment.draw(g,0,0,W,H,22);
        hits.clear();
        hint = null;
        var uid = minecraft.player.getUUID();
        boolean host = uid.equals(data.getUUID("owner"));
        boolean box = data.getBoolean("box"), playing = data.getBoolean("playing");
        ListTag seats = data.getList("seats", Tag.TAG_COMPOUND);
        g.renderItem(new ItemStack(box ? Orchestra.BOX_ITEM.get() : Orchestra.FORK.get()),19,15);
        label(g, tr(box ? "box" : "title"),39,19,126,INK);
        label(g,Component.literal(seats.size()+"/8"),169,19,27,DIM);
        button(g,202,16,82,tr(browse ? "roster" : "people"),TEAL,true,() -> browse = !browse);
        button(g,288,16,64,tr(JamClient.click ? "click_on" : "click_off"),JamClient.click ? TEAL : DIM,true,() -> JamClient.click = !JamClient.click);
        button(g,354,16,16,Component.literal("×"),RED,true,this::onClose);
        if (browse) {
            directory(g,host);
        } else {
            boolean score = data.hasUUID("roll");
            label(g, score ? Component.literal(data.getString("title")) : tr(box ? "empty_box" : "no_score"),22,39,157,TEAL);
            int ms = JamClient.position(id);
            String time = RollInfo.clock(Math.max(0,ms)) + (score ? " / " + RollInfo.clock(data.getInt("duration")) : "");
            label(g,Component.literal(time),181,39,85,DIM);
            if (box && data.getBoolean("import")) action(g,268,36,102,"import",IMPORT,host);
            else action(g,268,36,102,box ? "box_slot" : "select",SCORE,host && !box && !playing);
            g.fill(22,52,368,53,0x806E4B27);
            if (playing && score) g.fill(22,51,22+Math.clamp((int)(346.0*ms/Math.max(1,data.getInt("duration"))),0,346),54,TEAL);
            boolean mine = false;
            for (int i=0; i<seats.size(); i++) {
                var s = seats.getCompound(i);
                boolean self = s.hasUUID("player") && uid.equals(s.getUUID("player"));
                mine |= self;
                row(g,s,i,self,host);
            }
            if (seats.isEmpty()) {
                label(g,tr("help1"),34,93,318,INK);
                label(g,tr("help2"),34,111,318,DIM);
                label(g,tr("help3"),34,129,318,DIM);
            }
            if (playing && seats.size()<=6) JamClient.meter(g,id,22,151,346);
            if (data.getInt("next") >= 0 && seats.size()<8) label(g,tr("waiting"),26,174,330,TEAL);
            action(g,21,189,60,"self",SELF,!mine);
            action(g,84,189,66,"gather",NEARBY,host);
            action(g,153,189,78,data.getBoolean("adaptive") ? "adaptive" : "original",ARRANGE,host && !playing);
            action(g,234,189,64,"reset",RESET,host);
            action(g,301,189,68,data.getBoolean("open") ? "public" : "private",SHARE,host);
            button(g,21,206,18,Component.literal("−"),DIM,host,() -> send(TEMPO,-1));
            label(g,Component.literal(data.getInt("tempo")+"%"),44,209,33,INK);
            button(g,77,206,18,Component.literal("+"),DIM,host,() -> send(TEMPO,1));
            action(g,98,206,80,data.getBoolean("count") ? "count_on" : "count_off",COUNT,host);
            action(g,181,206,69,data.getBoolean("loop") ? "loop_on" : "loop_off",LOOP,host && score);
            button(g,254,206,115,tr(playing ? "stop" : "start"),playing ? RED : TEAL,host && (playing || !seats.isEmpty()),() -> send(PLAY,0));
            action(g,21,223,64,"leave",LEAVE,true);
            boolean confirm = System.nanoTime() < confirmUntil;
            button(g,88,223,76,tr(confirm ? "confirm" : box ? "clear" : "disband"),RED,host,() -> {
                if (confirm) send(DISBAND,0);
                else confirmUntil = System.nanoTime()+2_500_000_000L;
            });
            label(g,tr(box ? "box_hint" : "mode_hint"),168,226,201,DIM);
        }
        g.pose().popPose();
        if (hint != null) g.renderTooltip(font,hint,mouseX,mouseY);
    }

    private void row(GuiGraphics g, CompoundTag s, int i, boolean self, boolean host) {
        int y = 56+i*16;
        g.fill(21,y,369,y+15,self ? 0x38347567 : i%2 == 0 ? 0x16613316 : 0x10FFFFFF);
        int ordinal = s.getInt("kind");
        if (ordinal >= 0) {
            var kind = InstrumentKind.values()[ordinal];
            var item = BuiltInRegistries.ITEM.get(dev.starbloom.orchestra.StarbloomOrchestra.id(kind.blockId()));
            g.renderItem(new ItemStack(item),22,y);
            label(g,Component.translatable(kind.nameKey()),41,y+4,89,INK);
        }
        var p = s.hasUUID("player") ? minecraft.level.getPlayerByUUID(s.getUUID("player")) : null;
        label(g,p != null ? p.getDisplayName() : Component.literal(s.getString("name")),133,y+4,90,DIM);
        int mask = s.getInt("mask");
        var part = Component.literal((s.getInt("lock") < 0 ? "♪ " : "• ")+parts(mask));
        button(g,225,y,58,part,DIM,host && data.hasUUID("roll"),() -> send(PART,i));
        if (mx>=225 && mx<283 && my>=y && my<y+15) {
            var names = data.getList("parts",Tag.TAG_STRING);
            List<String> chosen = new ArrayList<>();
            for (int k=0;k<names.size();k++) if ((mask & (1<<k)) != 0) chosen.add((k+1)+" "+names.getString(k));
            hint = chosen.isEmpty() ? tr("rest") : Component.literal(String.join(" · ",chosen));
        }
        button(g,286,y,61,tr(s.getBoolean("away") ? "away" : "mode"+s.getInt("mode")),TEAL,self,() -> send(MODE,i));
        button(g,350,y,18,Component.literal("×"),RED,host,() -> send(REMOVE,i));
    }

    private void directory(GuiGraphics g, boolean host) {
        label(g,tr("near"),24,40,310,INK);
        int y = 55;
        for (int i=0; i<nearby.size() && y<190; i++) {
            var row = nearby.getCompound(i);
            UUID other = row.getUUID("id");
            boolean invited = row.getBoolean("invited");
            label(g, tr(invited ? "invitation" : "group",row.getString("name")),26,y+3,213,INK);
            button(g,244,y,57,tr("join"),TEAL,true,() -> request(JOIN,other,0));
            if (invited) action(g,304,y,61,"decline",DECLINE,true);
            y+=17;
        }
        if (host) for (var p : minecraft.level.players()) {
            if (p==minecraft.player || p.isSpectator() || p.distanceToSqr(minecraft.player)>1024 || y>=202) continue;
            label(g,p.getDisplayName(),26,y+3,240,INK);
            actionInvite(g,y,p.getId());
            y+=17;
        }
        if (y==55) label(g,tr("nobody"),26,84,325,DIM);
        action(g,23,220,73,"refresh",REFRESH,true);
        label(g,tr("join_hint"),102,223,264,DIM);
    }

    private void actionInvite(GuiGraphics g,int y,int player) {
        button(g,295,y,70,tr("invite"),TEAL,true,() -> send(INVITE,player));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) for (var hit : hits) if (hit.has((x-left)/zoom,(y-top)/zoom)) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK,1));
            hit.click.run();
            return true;
        }
        return super.mouseClicked(x,y,button);
    }
}
