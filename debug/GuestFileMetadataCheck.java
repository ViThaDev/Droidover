import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Map;
import java.util.stream.Stream;
import com.macapk.loader.ClassFileRewriter;
import com.macapk.loader.GuestFileMetadata;

public final class GuestFileMetadataCheck extends ClassLoader {
    private Class<?> fixture(byte[] bytes) {
        return defineClass("GuestFileMetadataFixture", bytes, 0, bytes.length);
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("droidover-guest-files-");
        System.setProperty("macapk.android.root", root.toString());
        Path guest = root.resolve("usr/bin/su");
        Path host = Files.createTempFile("droidover-host-file-", ".txt");
        try {
            check(!GuestFileMetadata.exists(new File("/usr/bin/su")), "host tool must not leak");
            check(GuestFileMetadata.exists(host.toFile()), "host file picker paths preserved");
            Files.createDirectories(guest.getParent());
            Files.writeString(guest, "guest");
            check(GuestFileMetadata.exists(new File("/usr/bin/su")), "guest file must remain visible");
            check(GuestFileMetadata.length(new File("/usr/bin/su")) == 5, "guest metadata");
            check(!GuestFileMetadata.exists(new File("/usr/bin/../sbin/missing")), "normalized path");
            check(!GuestFileMetadata.exists(new File("/system/bin/missing")), "Android system namespace");
            check(!GuestFileMetadata.exists(new File("/su/bin/su")), "Android /su namespace");
            check(!GuestFileMetadata.exists(new File("/data/local/bin/su")), "Android /data/local namespace");
            byte[] original = Files.readAllBytes(Path.of(args[0]));
            ClassFileRewriter.Result result = ClassFileRewriter.maybeRewrite(original, "GuestFileMetadataFixture");
            check(result.rewritten, "class-load rewrite was triggered");
            Class<?> fixture = new GuestFileMetadataCheck().fixture(result.bytes);
            check((Boolean) fixture.getMethod("exists", String.class).invoke(null, "/usr/bin/su"), "rewritten exists");
            check((Boolean) fixture.getMethod("isFile", String.class).invoke(null, "/usr/bin/su"), "rewritten isFile");
            check((Long) fixture.getMethod("length", String.class).invoke(null, "/usr/bin/su") == 5, "rewritten long result");
            Files.delete(guest);
            check(!(Boolean) fixture.getMethod("exists", String.class).invoke(null, "/usr/bin/su"), "missing guest file");

            String guestPath = (String) fixture.getMethod("getenvPath").invoke(null);
            check(guestPath != null && guestPath.contains("/system/bin") && !guestPath.contains("/opt/homebrew"),
                "rewritten getenv(PATH) returns guest PATH");
            @SuppressWarnings("unchecked")
            Map<String, String> envMap = (Map<String, String>) fixture.getMethod("getenvMap").invoke(null);
            check(guestPath.equals(envMap.get("PATH")), "rewritten getenv() map returns guest PATH");

            boolean missingWhichThrew = false;
            try {
                fixture.getMethod("execArrayStdout", String[].class)
                    .invoke(null, (Object) new String[] {"which", "su"});
            } catch (InvocationTargetException e) {
                check(e.getCause() instanceof IOException, "missing guest command throws IOException");
                missingWhichThrew = true;
            }
            check(missingWhichThrew, "host /usr/bin/which must not be resolved for guest exec");

            Path guestTool = root.resolve("system/bin/guest_echo");
            Files.createDirectories(guestTool.getParent());
            Files.writeString(guestTool, "#!/bin/sh\necho \"guest-ok:$1\"\nexit 7\n");
            Files.setPosixFilePermissions(guestTool, EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE));

            String out1 = (String) fixture.getMethod("execStringStdout", String.class)
                .invoke(null, "guest_echo hello");
            check("guest-ok:hello".equals(out1), "rewritten Runtime.exec(String) runs real guest tool");
            String out2 = (String) fixture.getMethod("processBuilderStdout", String[].class)
                .invoke(null, (Object) new String[] {"/system/bin/guest_echo", "pb"});
            check("guest-ok:pb".equals(out2), "rewritten ProcessBuilder.start runs real guest tool");
            int exitCode = (Integer) fixture.getMethod("execArrayStatus", String[].class)
                .invoke(null, (Object) new String[] {"guest_echo", "status"});
            check(exitCode == 7, "rewritten Runtime.exec preserves real exit status");

            System.out.println("PASS: guest metadata isolation, command resolution, real guest files, host paths, verified call-site routing");
        } finally {
            try (Stream<Path> walk = Files.walk(root)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
            }
            Files.deleteIfExists(host);
        }
    }
}
