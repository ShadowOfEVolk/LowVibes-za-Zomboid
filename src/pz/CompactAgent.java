package pz;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Set;
import org.objectweb.asm.*;
import static org.objectweb.asm.Opcodes.*;

public final class CompactAgent implements ClassFileTransformer {
    private static final String BASE = "zombie/core/skinnedmodel/";
    private static final String ASSET = BASE + "model/AnimationAsset";
    private static final String CLIP = BASE + "animation/AnimationClip";
    private static final String TRACK = CLIP + "$KeyframeByBoneIndexElement";
    private static final String FRAMES = "[L" + BASE + "animation/Keyframe;";
    private static final String STORE = "pz/AnimationStore";
    private static final String CHUNKS = "zombie/network/ClientChunkRequest";
    private static final String MAP = "zombie/network/ServerMap";
    private static final String REQUEST = "zombie/network/packets/RequestDataPacket";
    private static final String LOS = "zombie/network/ServerLOS";
    private static final String WORLDGEN = "zombie/iso/worldgen/zombie/";
    private static final String VORONOI = WORLDGEN + "ZombieVoronoi";
    private static final String SELECTION = "L" + WORLDGEN + "ClosestSelection;";
    private static final Set<String> TARGETS = Set.of(TRACK, CLIP, ASSET, CHUNKS, MAP, REQUEST, LOS, VORONOI);
    private final Set<String> applied = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public static void premain(String options, Instrumentation instrumentation) throws ClassNotFoundException {
        CompactAgent agent = new CompactAgent();
        instrumentation.addTransformer(agent);
        try {
            // Loading without initialization lets us reject a partial patch before GameServer starts.
            for (String target : TARGETS) {
                Class.forName(target.replace('/', '.'), false, ClassLoader.getSystemClassLoader());
                if (!agent.applied.contains(target)) throw new IllegalStateException("Incompatible game class: " + target);
            }
        } finally {
            instrumentation.removeTransformer(agent);
        }
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> previous, ProtectionDomain domain, byte[] bytes) {
        if (loader != ClassLoader.getSystemClassLoader() || name == null || !TARGETS.contains(name)) return null;
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        Hooks hooks = new Hooks(writer, name);
        reader.accept(hooks, 0);
        if (!hooks.complete()) return null;
        byte[] result = writer.toByteArray();
        applied.add(name);
        return result;
    }

    private static final class Hooks extends ClassVisitor {
        final String target;
        int fields, imports, allReads, namedReads, trackReads, cacheHooks, noiseHooks;

        Hooks(ClassWriter writer, String target) {
            super(ASM9, writer);
            this.target = target;
        }

        @Override
        public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
            if (FRAMES.equals(desc) && ((target.equals(CLIP) && name.equals("keyframeArray"))
                    || (target.equals(TRACK) && name.equals("keyframes")))) {
                access = (access & ~ACC_FINAL) | ACC_VOLATILE;
                fields++;
            }
            return super.visitField(access, name, desc, signature, value);
        }

        @Override
        public void visitEnd() {
            if (target.equals(TRACK)) {
                cv.visitField(ACC_PRIVATE | ACC_SYNTHETIC, "pz$packed", "Lpz/PackedTrack;", null, null).visitEnd();
            }
            super.visitEnd();
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
            MethodVisitor method = super.visitMethod(access, name, desc, signature, exceptions);
            if (target.equals(VORONOI) && name.equals("evaluateNoise")
                    && desc.equals("(DDLjava/util/Random;Ljava/util/List;)D")) {
                return new MethodVisitor(ASM9, method) {
                    private void loadField(String field, String type) {
                        super.visitVarInsn(ALOAD, 0);
                        super.visitFieldInsn(GETFIELD, VORONOI, field, type);
                    }

                    @Override
                    public void visitCode() {
                        super.visitCode();
                        // Preserve the original method for custom selectors and invalid inputs.
                        Label original = new Label();
                        loadField("closestPoint", SELECTION);
                        loadField("numberPoints", "I");
                        super.visitVarInsn(DLOAD, 1);
                        super.visitVarInsn(DLOAD, 3);
                        super.visitMethodInsn(INVOKESTATIC, "pz/VoronoiNoise", "supports",
                                "(" + SELECTION + "IDD)Z", false);
                        super.visitJumpInsn(IFEQ, original);
                        loadField("closestPoint", SELECTION);
                        loadField("numberPoints", "I");
                        super.visitVarInsn(DLOAD, 1);
                        super.visitVarInsn(DLOAD, 3);
                        loadField("seed", "J");
                        super.visitVarInsn(ALOAD, 5);
                        super.visitMethodInsn(INVOKESTATIC, "pz/VoronoiNoise", "sample",
                                "(" + SELECTION + "IDDJLjava/util/Random;)D", false);
                        super.visitInsn(DRETURN);
                        super.visitLabel(original);
                        super.visitFrame(F_SAME, 0, null, 0, null);
                        noiseHooks++;
                    }
                };
            }
            if (target.equals(CHUNKS) && name.equals("<clinit>")) {
                return new MethodVisitor(ASM9, method) {
                    static final String QUEUE = "java/util/concurrent/ConcurrentLinkedQueue";
                    static final String BOUNDED = "pz/BufferPool";
                    boolean buffers, replaced;

                    @Override
                    public void visitTypeInsn(int opcode, String type) {
                        if (buffers && opcode == NEW && type.equals(QUEUE)) {
                            type = BOUNDED;
                            replaced = true;
                        }
                        super.visitTypeInsn(opcode, type);
                    }

                    @Override
                    public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        if (replaced && op == INVOKESPECIAL && owner.equals(QUEUE) && name.equals("<init>")) {
                            owner = BOUNDED;
                        }
                        super.visitMethodInsn(op, owner, name, desc, itf);
                    }

                    @Override
                    public void visitFieldInsn(int op, String owner, String field, String desc) {
                        if (op == PUTSTATIC && owner.equals(CHUNKS)) {
                            if (replaced && field.equals("freeBuffers") && desc.equals("L" + QUEUE + ";")) cacheHooks++;
                            buffers = field.equals("freeChunks");
                            replaced = false;
                        }
                        super.visitFieldInsn(op, owner, field, desc);
                    }
                };
            }
            if (target.equals(LOS) && name.equals("removePlayer") && desc.equals("(Lzombie/characters/IsoPlayer;)V")) {
                return new MethodVisitor(ASM9, method) {
                    @Override
                    public void visitInsn(int opcode) {
                        if (opcode == RETURN) {
                            super.visitVarInsn(ALOAD, 1);
                            super.visitMethodInsn(INVOKESTATIC, "pz/ServerCaches", "forgetSight", desc, false);
                            cacheHooks++;
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
            boolean tick = target.equals(MAP) && name.equals("postupdate") && desc.equals("()V");
            boolean request = target.equals(REQUEST) && name.equals("doProcessRequest")
                    && desc.equals("(Lzombie/core/raknet/UdpConnection;)V");
            if (tick || request) {
                return new MethodVisitor(ASM9, method) {
                    @Override
                    public void visitCode() {
                        super.visitCode();
                        super.visitVarInsn(ALOAD, 0);
                        if (tick) {
                            super.visitMethodInsn(INVOKESTATIC, "pz/ServerCaches", "tick", "(L" + MAP + ";)V", false);
                        } else {
                            // Some request kinds assume the login buffer still exists.
                            super.visitMethodInsn(INVOKEVIRTUAL, REQUEST, "allocateLargeFileBB", "()V", false);
                        }
                        cacheHooks++;
                    }
                };
            }
            boolean imported = target.equals(ASSET) && name.equals("onLoadedX")
                    && desc.equals("(L" + BASE + "model/jassimp/ProcessedAiScene;)V");
            if (!imported && !target.equals(CLIP)) return method;
            boolean byName = name.equals("getKeyframesForBone") && desc.equals("(Ljava/lang/String;)L" + TRACK + ";");
            return new MethodVisitor(ASM9, method) {
                @Override
                public void visitInsn(int opcode) {
                    if (imported && opcode == RETURN) {
                        super.visitVarInsn(ALOAD, 0);
                        super.visitMethodInsn(INVOKESTATIC, STORE, "afterImport", "(L" + ASSET + ";)V", false);
                        imports++;
                    }
                    super.visitInsn(opcode);
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String field, String type) {
                    if (opcode == GETFIELD && type.equals(FRAMES)) {
                        if (owner.equals(TRACK) && field.equals("keyframes")) {
                            super.visitMethodInsn(INVOKESTATIC, STORE, "frames", "(Ljava/lang/Object;)" + FRAMES, false);
                            trackReads++;
                            return;
                        }
                        if (owner.equals(CLIP) && field.equals("keyframeArray")) {
                            if (byName) {
                                super.visitVarInsn(ALOAD, 1);
                                super.visitMethodInsn(INVOKESTATIC, STORE, "candidates", "(L" + CLIP + ";Ljava/lang/String;)" + FRAMES, false);
                                namedReads++;
                            } else {
                                super.visitMethodInsn(INVOKESTATIC, STORE, "all", "(L" + CLIP + ";)" + FRAMES, false);
                                allReads++;
                            }
                            return;
                        }
                    }
                    super.visitFieldInsn(opcode, owner, field, type);
                }
            };
        }

        boolean complete() {
            return switch (target) {
                case TRACK -> fields == 1;
                case CLIP -> fields == 1 && trackReads == 5 && allReads == 3 && namedReads == 1;
                case ASSET -> imports == 1;
                case CHUNKS, MAP, REQUEST, LOS -> cacheHooks == 1;
                case VORONOI -> noiseHooks == 1;
                default -> false;
            };
        }
    }
}
