import java.nio.file.*;
import java.security.MessageDigest;
import jdk.internal.org.objectweb.asm.*;

public final class BuildReplacements {
    private static final String AGENT = "org/macapk/playfix/PlayDeviceCompatAgent";

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        patchClass(root, "ActivityManager", "getDeviceConfigurationInfo",
                "()Landroid/content/pm/ConfigurationInfo;");
        patchPackageManager(root);
        patchSystemClient(root);
    }

    private static void patchClass(Path root, String simple, String targetMethod, String targetDesc) throws Exception {
        byte[] stock = Files.readAllBytes(root.resolve("stock").resolve(simple + ".class"));
        Files.write(root.resolve("classes").resolve(simple + ".sha256"),
                MessageDigest.getInstance("SHA-256").digest(stock));
        ClassReader cr = new ClassReader(stock);
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                if (!name.equals(targetMethod) || !desc.equals(targetDesc)) return mv;
                hits[0]++;
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitInsn(int opcode) {
                        if (opcode == Opcodes.ARETURN) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "deviceConfig",
                                    "(Landroid/content/pm/ConfigurationInfo;)Landroid/content/pm/ConfigurationInfo;", false);
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        if (hits[0] != 1) throw new IllegalStateException("Expected 1 hit in " + simple + ", got " + hits[0]);
        Files.write(root.resolve("classes").resolve(simple + ".replacement"), cw.toByteArray());
    }

    private static void patchPackageManager(Path root) throws Exception {
        byte[] stock = Files.readAllBytes(root.resolve("stock/MacApkPackageManager.class"));
        Files.write(root.resolve("classes/MacApkPackageManager.sha256"),
                MessageDigest.getInstance("SHA-256").digest(stock));
        ClassReader cr = new ClassReader(stock);
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                boolean hasFeat = name.equals("hasSystemFeature") && desc.equals("(Ljava/lang/String;I)Z");
                boolean avail = name.equals("getSystemAvailableFeatures") && desc.equals("()[Landroid/content/pm/FeatureInfo;");
                if (!hasFeat && !avail) return mv;
                hits[0]++;
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitInsn(int opcode) {
                        if (hasFeat && opcode == Opcodes.IRETURN) {
                            super.visitVarInsn(Opcodes.ALOAD, 1);
                            super.visitVarInsn(Opcodes.ILOAD, 2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "hasFeature",
                                    "(ZLjava/lang/String;I)Z", false);
                        } else if (avail && opcode == Opcodes.ARETURN) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "availableFeatures",
                                    "([Landroid/content/pm/FeatureInfo;)[Landroid/content/pm/FeatureInfo;", false);
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        if (hits[0] != 2) throw new IllegalStateException("Expected 2 hits in MacApkPackageManager, got " + hits[0]);
        Files.write(root.resolve("classes/MacApkPackageManager.replacement"), cw.toByteArray());
    }

    private static void patchSystemClient(Path root) throws Exception {
        byte[] stock = Files.readAllBytes(root.resolve("stock/SystemClient.class"));
        Files.write(root.resolve("classes/SystemClient.sha256"),
                MessageDigest.getInstance("SHA-256").digest(stock));
        ClassReader cr = new ClassReader(stock);
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                if (!name.equals("apkOf") || !desc.equals("(Ljava/lang/String;)Ljava/lang/String;")) return mv;
                hits[0]++;
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitInsn(int opcode) {
                        if (opcode == Opcodes.ARETURN) {
                            super.visitVarInsn(Opcodes.ALOAD, 0);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "resolveApkOf",
                                    "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", false);
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        if (hits[0] != 1) throw new IllegalStateException("Expected 1 hit in SystemClient.apkOf, got " + hits[0]);
        Files.write(root.resolve("classes/SystemClient.replacement"), cw.toByteArray());
    }
}
