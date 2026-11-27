import java.nio.file.*;
import java.security.MessageDigest;
import jdk.internal.org.objectweb.asm.*;

public final class BuildAuthCompat {
    private static final String TARGET_DESC =
            "(Ljava/lang/String;Lorg/chromium/net/BidirectionalStream$Callback;Ljava/util/concurrent/Executor;)"
            + "Lorg/chromium/net/ExperimentalBidirectionalStream$Builder;";

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        byte[] stock = Files.readAllBytes(root.resolve("stock/lma.class"));
        Files.write(root.resolve("classes/lma.sha256"),
                MessageDigest.getInstance("SHA-256").digest(stock));

        ClassReader cr = new ClassReader(stock);
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if (name.equals("newBidirectionalStreamBuilder") && desc.equals(TARGET_DESC)) {
                    hits[0]++;
                    MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                    mv.visitCode();
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitVarInsn(Opcodes.ALOAD, 2);
                    mv.visitVarInsn(Opcodes.ALOAD, 3);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC,
                            "macapk/auth/AuthenticatorCompatibility", "newStreamBuilder",
                            "(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Object;Ljava/util/concurrent/Executor;)Ljava/lang/Object;",
                            false);
                    mv.visitTypeInsn(Opcodes.CHECKCAST, "org/chromium/net/ExperimentalBidirectionalStream$Builder");
                    mv.visitInsn(Opcodes.ARETURN);
                    mv.visitMaxs(0, 0);
                    mv.visitEnd();
                    return null;
                }
                return super.visitMethod(access, name, desc, sig, ex);
            }
        }, 0);
        if (hits[0] != 1) throw new IllegalStateException("Expected 1 hit in lma, got " + hits[0]);
        Files.write(root.resolve("classes/lma.replacement"), cw.toByteArray());
    }
}
