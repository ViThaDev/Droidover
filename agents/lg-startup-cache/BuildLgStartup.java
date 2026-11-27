import java.nio.file.*;
import java.security.MessageDigest;
import jdk.internal.org.objectweb.asm.*;

public final class BuildLgStartup {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        byte[] stock = Files.readAllBytes(root.resolve("stock/SecurityCheckerUtil.class"));
        Files.write(root.resolve("classes/SecurityCheckerUtil.sha256"),
                MessageDigest.getInstance("SHA-256").digest(stock));

        ClassReader cr = new ClassReader(stock);
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        int[] hits = {0};
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if (name.equals("decryptString") && desc.equals("(Ljava/lang/String;)Ljava/lang/String;")) {
                    hits[0]++;
                    MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                    mv.visitCode();
                    mv.visitLdcInsn(Type.getObjectType("com/lge/securitychecker/util/SecurityCheckerUtil"));
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC,
                            "macapk/lg/LgStartupCompatibility", "decryptMemoized",
                            "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/String;", false);
                    mv.visitInsn(Opcodes.ARETURN);
                    mv.visitMaxs(0, 0);
                    mv.visitEnd();
                    return null;
                }
                return super.visitMethod(access, name, desc, sig, ex);
            }
        }, 0);
        if (hits[0] != 1) throw new IllegalStateException("Expected 1 hit in SecurityCheckerUtil, got " + hits[0]);
        Files.write(root.resolve("classes/SecurityCheckerUtil.replacement"), cw.toByteArray());
    }
}
