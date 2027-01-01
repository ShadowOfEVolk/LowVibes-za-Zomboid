package pz;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import zombie.core.skinnedmodel.ModelManager;
import zombie.core.skinnedmodel.animation.AnimationClip;
import zombie.core.skinnedmodel.animation.Keyframe;
import zombie.core.skinnedmodel.model.AnimationAsset;
import zombie.util.StringUtils;

public final class AnimationStore {
    private static final VarHandle ALL = field(AnimationClip.class, "keyframeArray");
    private static final VarHandle TRACKS = field(AnimationClip.class, "keyFramesByBoneIndex");
    private static final Class<?> TRACK = TRACKS.varType().componentType();
    private static final VarHandle FRAMES = field(TRACK, "keyframes");
    private static final VarHandle PACKED = field(TRACK, "pz$packed");
    private static final Keyframe[] EMPTY = new Keyframe[0];

    private static VarHandle field(Class<?> owner, String name) {
        try {
            return MethodHandles.privateLookupIn(owner, MethodHandles.lookup()).unreflectVarHandle(owner.getDeclaredField(name));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static void afterImport(AnimationAsset asset) {
        if (ModelManager.noOpenGL) {
            for (AnimationClip clip : asset.animationClips.values()) pack(clip);
        }
    }

    // Only before publication, after the importer interns bone names. The original
    // flat array can be reconstructed only if the tracks partition it in order.
    public static void pack(AnimationClip clip) {
        Keyframe[] flat = (Keyframe[]) ALL.getVolatile(clip);
        if (clip.isRagdoll || !clip.keepLastFrame || flat == null) return;
        Object[] tracks = (Object[]) TRACKS.get(clip);
        int offset = 0;
        for (Object track : tracks) {
            Keyframe[] keys = (Keyframe[]) FRAMES.getVolatile(track);
            for (Keyframe key : keys) {
                if (key != flat[offset++] || key.boneName != keys[0].boneName) return;
            }
        }
        if (offset != flat.length) return;
        for (Object track : tracks) {
            Keyframe[] keys = (Keyframe[]) FRAMES.getVolatile(track);
            // Two-frame default tracks can share mutable vectors.
            if (keys.length <= 2) continue;
            PACKED.setVolatile(track, new PackedTrack(keys));
            FRAMES.setVolatile(track, null);
        }
        ALL.setVolatile(clip, null);
    }

    public static Keyframe[] frames(Object track) {
        Keyframe[] keys = (Keyframe[]) FRAMES.getVolatile(track);
        if (keys != null) return keys;
        synchronized (track) {
            keys = (Keyframe[]) FRAMES.getVolatile(track);
            if (keys == null) {
                keys = ((PackedTrack) PACKED.get(track)).unpack();
                FRAMES.setVolatile(track, keys);
                PACKED.setVolatile(track, null);
            }
            return keys;
        }
    }

    // Preserve the game's name comparison and duplicate-name handling. Don't
    // materialize the whole skeleton for a root-motion query.
    public static Keyframe[] candidates(AnimationClip clip, String name) {
        Keyframe[] flat = (Keyframe[]) ALL.getVolatile(clip);
        if (flat != null) return flat;
        Keyframe[] result = EMPTY;
        for (Object track : (Object[]) TRACKS.get(clip)) {
            PackedTrack packed = (PackedTrack) PACKED.getVolatile(track);
            if (packed != null && !StringUtils.equalsIgnoreCase(packed.name, name)) continue;
            Keyframe[] keys = frames(track);
            for (Keyframe key : keys) {
                if (!StringUtils.equalsIgnoreCase(key.boneName, name)) continue;
                if (result.length == 0) result = keys;
                else {
                    int oldLength = result.length;
                    result = Arrays.copyOf(result, oldLength + keys.length);
                    System.arraycopy(keys, 0, result, oldLength, keys.length);
                }
                break;
            }
        }
        return result;
    }

    public static Keyframe[] all(AnimationClip clip) {
        Keyframe[] flat = (Keyframe[]) ALL.getVolatile(clip);
        if (flat != null) return flat;
        synchronized (clip) {
            flat = (Keyframe[]) ALL.getVolatile(clip);
            if (flat == null) {
                Object[] tracks = (Object[]) TRACKS.get(clip);
                int length = 0;
                for (Object track : tracks) length += frames(track).length;
                flat = new Keyframe[length];
                int offset = 0;
                for (Object track : tracks) {
                    Keyframe[] keys = frames(track);
                    System.arraycopy(keys, 0, flat, offset, keys.length);
                    offset += keys.length;
                }
                ALL.setVolatile(clip, flat);
            }
            return flat;
        }
    }
}
