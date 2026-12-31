package dev.starbloom.orchestra.client.music;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 给有手肘的外部骨架使用。局部坐标以脚为原点，朝北，向右为 +x，向上为 +y，16 像素一格。
 * 先按凳面高度摆好身体，再交入两肩位置和臂长；返回握点供外部骨架解肘，最后在同一帧画道具。
 */
public final class PerformerFrame {
    private final MusicianPoses.Musician pose;
    private final LivingEntity player;
    private record Prop(Matrix4f matrix,HeldModel model) {}
    private final List<Prop> props=new ArrayList<>(2);

    private PerformerFrame(MusicianPoses.Musician pose,LivingEntity player) {
        this.pose=pose;
        this.player=player;
    }

    public static @Nullable PerformerFrame of(LivingEntity player) {
        var pose=MusicianPoses.of(player);
        return pose==null ? null : new PerformerFrame(pose,player);
    }

    public String mode() { return pose.mode().name(); }
    public float seat() { return pose.standing()?0:pose.seat(); }
    public float edge() { return pose.edge(); }

    private void prop(Matrix4f local, @Nullable Matrix4f part, @Nullable HeldModel model) {
        if (part!=null && model!=null) props.add(new Prop(new Matrix4f(local).mul(part),model));
    }

    private Vector3f mallet(Matrix4f local,Vector3f shoulder,float reach,@Nullable Vector3f at) {
        if (at==null) return shoulder.add(0,-reach,.5f);
        var kind=pose.kind();
        float grip=StationPoses.toolGrip(kind), head=StationPoses.toolHead(kind);
        var delta=new Vector3f(at).sub(shoulder);
        float length=delta.length();
        if (length<.001f) return shoulder;
        var hand=delta.mul(Math.clamp(length-(head-grip)*.75f,reach*.35f,reach)/length).add(shoulder);
        prop(local,HeldRig.along(hand,at,grip,head), StationPoses.tool(kind,player));
        return hand;
    }

    /** 在 right、left 上原地写回右手、左手的握点。 */
    public void grips(Vector3f right,Vector3f left,float reach,float age) {
        props.clear();
        var kind=pose.kind();
        if (pose.mode()==MusicianPoses.Mode.HANDHELD) {
            var body=new Vector3f(right).lerp(left,.5f);
            float scale=reach/9f;
            var local=new Matrix4f().translate(body).scale(-scale,-scale,scale).translate(0,-2,0);
            var place=HeldRig.place(kind,new Matrix4f(),new Matrix4f(),false,age,pose.move(),player);
            var held=HandheldPoses.heldFor(kind,player,pose.move());
            prop(local,place.instrument(),held.instrument());
            prop(local,place.bow(),held.bow());
            local.transformPosition(right.set(place.mainHand()));
            local.transformPosition(left.set(place.offHand()));
            return;
        }
        var feet=pose.feet();
        var local=new Matrix4f().translation(-feet.x,-feet.y,-feet.z);
        right.add(feet);
        left.add(feet);
        if (pose.mode()==MusicianPoses.Mode.BOWED) {
            var place=HeldRig.seatedBlock(kind,right,left,reach,age,pose.move());
            prop(local,place.bow(),HandheldPoses.bowFor(kind,player,pose.move()).bow());
            right.set(place.mainHand());
            left.set(place.offHand());
        } else if (pose.mode()==MusicianPoses.Mode.MALLETS) {
            right.set(mallet(local,right,reach,pose.right()));
            left.set(mallet(local,left,reach,pose.left()));
        } else {
            right.set(pose.right());
            left.set(pose.left());
        }
        right.sub(feet);
        left.sub(feet);
    }

    /** 当前矩阵应是乐手朝向下的世界方块单位，原点在脚下。 */
    public void draw(PoseStack stack,MultiBufferSource buffers,int light) {
        for (var prop:props) {
            stack.pushPose();
            try {
                stack.scale(.0625f,.0625f,.0625f);
                stack.mulPose(prop.matrix());
                stack.scale(16,16,16);
                prop.model().render(stack,buffers,light);
            } finally {
                stack.popPose();
            }
        }
    }
}
