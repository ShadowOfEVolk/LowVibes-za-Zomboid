import java.util.*;
import java.util.stream.IntStream;
import org.lwjgl.util.vector.Quaternion;
import org.lwjgl.util.vector.Vector3f;
import pz.AnimationStore;
import zombie.core.skinnedmodel.animation.*;
import zombie.iso.Vector2;

// Run via Build.ps1 so the checks use the same agent as the server.
class TrackCheck {
    static Keyframe make(int bone, int i) {
        Keyframe f = new Keyframe();
        f.bone = bone;
        f.boneName = bone == 0 ? "root" : "translation";
        f.time = 0.5f * i;
        f.position = new Vector3f(i, -0.0f, i * 2);
        f.rotation = new Quaternion(i * 0.3f, -0.75f, 0.25f, i * 0.125f);
        if (bone == 59 && i == 1) f.scale.set(0.5f, -1, 2);
        return f;
    }

    static void same(Keyframe a, Keyframe b) {
        assert a.bone == b.bone && a.boneName == b.boneName && a.time == b.time;
        assert a.position.x == b.position.x && Float.compare(a.position.y, b.position.y) == 0 && a.position.z == b.position.z;
        assert a.rotation.x == b.rotation.x && a.rotation.y == b.rotation.y && a.rotation.z == b.rotation.z && a.rotation.w == b.rotation.w;
        assert a.scale.x == b.scale.x && a.scale.y == b.scale.y && a.scale.z == b.scale.z;
    }

    public static void main(String[] args) {
        var frames = List.of(make(0,0), make(0,1), make(0,2), make(59,0), make(59,1), make(59,2));
        var clip = new AnimationClip(1, frames, "walk", true);
        AnimationStore.pack(clip);
        assert clip.getBoneFramesAt(1).length == 0;
        var translation = clip.getTotalTranslation("TRANSLATION", BoneAxis.Y, new Vector2());
        assert translation.x == 2 && translation.y == -4;
        assert clip.getTranslationLength("translation", BoneAxis.Y) == (float)Math.sqrt(20);
        var tracks = IntStream.range(0,32).parallel().mapToObj(i -> clip.getBoneFramesAt(0)).toList();
        for (Keyframe[] track : tracks) assert track == tracks.getFirst();
        for (int i=0; i<frames.size(); i++) {
            Keyframe restored = clip.getKeyframe(i);
            same(frames.get(i), restored);
            assert restored == clip.getBoneFramesAt(restored.bone)[i % 3];
        }
        clip.getKeyframes()[1].bone = 2;
        clip.recalculateKeyframesByBoneIndex();
        assert clip.getBoneFramesAt(2)[0] == clip.getKeyframe(1);
        var ragdoll = new AnimationClip(1, frames, "ragdoll", true, true);
        AnimationStore.pack(ragdoll);
        assert ragdoll.getBoneFramesAt(0)[2] == frames.get(2);
        var trimmed = new AnimationClip(1, frames, "trim", false);
        AnimationStore.pack(trimmed);
        assert trimmed.getBoneFramesAt(0).length == 2 && trimmed.getKeyframes().length == 6;
        var mixed = new AnimationClip(1, List.of(frames.get(4), frames.get(1), make(65,3)), "mixed", true);
        AnimationStore.pack(mixed);
        assert mixed.getKeyframe(0) == frames.get(4) && mixed.getKeyframe(2).bone == 65;
        var duplicate = new AnimationClip(1, List.of(make(1,0), make(1,1), make(1,2), make(59,3), make(59,4), make(59,5)), "sharedName", true);
        AnimationStore.pack(duplicate);
        assert duplicate.getTotalTranslation("translation", BoneAxis.Y, new Vector2()).x == 5;
        var copy = new AnimationClip(1, frames, "copy", true);
        AnimationStore.pack(copy);
        var byIndex = copy.getKeyframesForBone(59, new Keyframe[3]);
        assert byIndex[1] == copy.getKeyframe(4);
        same(frames.get(4), byIndex[1]);
        System.out.println("OK: movement, scale, rotation, concurrent first access, order, identity, remapping, ragdoll and trimming");
    }
}
