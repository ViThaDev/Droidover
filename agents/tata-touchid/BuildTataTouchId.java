import java.nio.file.*;
import java.security.MessageDigest;
import jdk.internal.org.objectweb.asm.*;

public final class BuildTataTouchId {
    private static final String AGENT = "macapk/tata/TataTouchIdCompatibility";

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        patchPackageManager(root);
        patchFingerprintManager(root);
        patchAuthPolicy(root);
        patchBiometricPrompt(root);
        patchTataCallback(root);
    }

    private static ClassReader beginPatch(Path root, String stockName, String outName) throws Exception {
        byte[] stock = Files.readAllBytes(root.resolve("stock").resolve(stockName));
        Files.write(root.resolve("classes").resolve(outName + ".sha256"),
                MessageDigest.getInstance("SHA-256").digest(stock));
        return new ClassReader(stock);
    }

    private static void finishPatch(Path root, String outName, byte[] bytes, int hits, int expected, String label) throws Exception {
        if (hits != expected) {
            throw new IllegalStateException("Expected " + expected + " hits in " + label + ", got " + hits);
        }
        Files.write(root.resolve("classes").resolve(outName + ".replacement"), bytes);
    }

    private static void patchPackageManager(Path root) throws Exception {
        ClassReader cr = beginPatch(root, "MacApkPackageManager.class", "MacApkPackageManager");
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
        finishPatch(root, "MacApkPackageManager", cw.toByteArray(), hits[0], 2, "MacApkPackageManager");
    }

    private static void patchFingerprintManager(Path root) throws Exception {
        ClassReader cr = beginPatch(root, "FingerprintManager.class", "FingerprintManager");
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if (name.equals("isHardwareDetected") && desc.equals("()Z")) {
                    hits[0]++;
                    MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                    mv.visitCode();
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "isHardwareDetected", "()Z", false);
                    mv.visitInsn(Opcodes.IRETURN);
                    mv.visitMaxs(0, 0);
                    mv.visitEnd();
                    return null;
                }
                if (name.equals("hasEnrolledFingerprints") && desc.equals("()Z")) {
                    hits[0]++;
                    MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                    mv.visitCode();
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "hasEnrolledFingerprints", "()Z", false);
                    mv.visitInsn(Opcodes.IRETURN);
                    mv.visitMaxs(0, 0);
                    mv.visitEnd();
                    return null;
                }
                if (name.equals("authenticate") && desc.startsWith("(Landroid/hardware/fingerprint/FingerprintManager$CryptoObject;")) {
                    hits[0]++;
                    MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitVarInsn(Opcodes.ALOAD, 2);
                    mv.visitVarInsn(Opcodes.ILOAD, 3);
                    mv.visitVarInsn(Opcodes.ALOAD, 4);
                    mv.visitVarInsn(Opcodes.ALOAD, 5);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "authenticate", desc, false);
                    mv.visitInsn(Opcodes.RETURN);
                    mv.visitMaxs(0, 0);
                    mv.visitEnd();
                    return null;
                }
                return super.visitMethod(access, name, desc, sig, ex);
            }
        }, 0);
        finishPatch(root, "FingerprintManager", cw.toByteArray(), hits[0], 3, "FingerprintManager");
    }

    private static void patchAuthPolicy(Path root) throws Exception {
        ClassReader cr = beginPatch(root, "AndroidKeyStoreAuthPolicy.class", "AndroidKeyStoreAuthPolicy");
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if (name.equals("begin") && desc.equals("(Ljava/lang/Object;)V")) {
                    hits[0]++;
                    MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/macapk/loader/UserVerificationBridge",
                            "beginKeyOperation", "(Ljava/lang/Object;)V", false);
                    mv.visitInsn(Opcodes.RETURN);
                    mv.visitMaxs(1, 2);
                    mv.visitEnd();
                    return null;
                }
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                if (!name.equals("from")) return mv;
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                        if (mName.equals("isInvalidatedByBiometricEnrollment") && mDesc.equals("()Z")) {
                            hits[0]++;
                            super.visitInsn(Opcodes.POP);
                            super.visitInsn(Opcodes.ICONST_0);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface);
                    }
                };
            }
        }, 0);
        finishPatch(root, "AndroidKeyStoreAuthPolicy", cw.toByteArray(), hits[0], 3, "AndroidKeyStoreAuthPolicy");
    }

    private static void patchBiometricPrompt(Path root) throws Exception {
        ClassReader cr = beginPatch(root, "BiometricPrompt.class", "BiometricPrompt");
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                if (!name.equals("lambda$authenticateInternal$1")) return mv;
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitIntInsn(int opcode, int operand) {
                        if (opcode == Opcodes.BIPUSH && operand == 13) {
                            hits[0]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, AGENT, "mapCancelToNegative", "(I)I", false);
                        }
                        super.visitIntInsn(opcode, operand);
                    }
                };
            }
        }, 0);
        finishPatch(root, "BiometricPrompt", cw.toByteArray(), hits[0], 1, "BiometricPrompt");
    }

    private static void patchTataCallback(Path root) throws Exception {
        ClassReader cr = beginPatch(root, "yf_c.class", "yf_c");
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        int[] returnsSeen = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                if (!name.equals("a") || !desc.equals("(ILjava/lang/CharSequence;)V")) return mv;
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitInsn(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            returnsSeen[0]++;
                            if (returnsSeen[0] == 2) {
                                hits[0]++;
                                super.visitVarInsn(Opcodes.ALOAD, 0);
                                super.visitFieldInsn(Opcodes.GETFIELD, "yf/c", "b", "Lyf/e;");
                                super.visitFieldInsn(Opcodes.GETFIELD, "yf/e", "c", "Lyf/a;");
                                super.visitMethodInsn(Opcodes.INVOKEINTERFACE, "yf/a", "g", "()V", true);
                            }
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        finishPatch(root, "yf_c", cw.toByteArray(), hits[0], 1, "yf/c");
    }
}
