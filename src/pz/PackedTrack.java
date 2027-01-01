package pz;

import org.lwjgl.util.vector.Quaternion;
import org.lwjgl.util.vector.Vector3f;
import zombie.core.skinnedmodel.animation.Keyframe;

public final class PackedTrack {
    final String name;
    private final int bone;
    private final int stride;
    private final float[] data;

    PackedTrack(Keyframe[] keys) {
        name = keys[0].boneName;
        bone = keys[0].bone;
        stride = unitScale(keys) ? 8 : 11;
        data = new float[keys.length * stride];
        int i = 0;
        for (Keyframe f : keys) {
            data[i++] = f.time;
            data[i++] = f.position.x;
            data[i++] = f.position.y;
            data[i++] = f.position.z;
            data[i++] = f.rotation.x;
            data[i++] = f.rotation.y;
            data[i++] = f.rotation.z;
            data[i++] = f.rotation.w;
            if (stride == 11) {
                data[i++] = f.scale.x;
                data[i++] = f.scale.y;
                data[i++] = f.scale.z;
            }
        }
    }

    private static boolean unitScale(Keyframe[] keys) {
        for (Keyframe f : keys) {
            if (f.scale.x != 1 || f.scale.y != 1 || f.scale.z != 1) return false;
        }
        return true;
    }

    Keyframe[] unpack() {
        Keyframe[] keys = new Keyframe[data.length / stride];
        for (int i = 0, p = 0; i < keys.length; i++, p += stride) {
            Keyframe f = new Keyframe();
            f.bone = bone;
            f.boneName = name;
            f.time = data[p];
            f.position = new Vector3f(data[p+1], data[p+2], data[p+3]);
            f.rotation = new Quaternion(data[p+4], data[p+5], data[p+6], data[p+7]);
            if (stride == 11) f.scale.set(data[p+8], data[p+9], data[p+10]);
            keys[i] = f;
        }
        return keys;
    }
}
