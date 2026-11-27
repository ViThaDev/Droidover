import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class GuestFileMetadataFixture {
    public static boolean exists(String path) { return new File(path).exists(); }
    public static boolean isFile(String path) { return new File(path).isFile(); }
    public static long length(String path) { return new File(path).length(); }

    public static String getenvPath() { return System.getenv("PATH"); }
    public static Map<String, String> getenvMap() { return System.getenv(); }

    public static int execArrayStatus(String[] cmd) throws IOException, InterruptedException {
        Process p = Runtime.getRuntime().exec(cmd);
        return p.waitFor();
    }

    public static String execArrayStdout(String[] cmd) throws IOException, InterruptedException {
        Process p = Runtime.getRuntime().exec(cmd);
        byte[] out = p.getInputStream().readAllBytes();
        p.waitFor();
        return new String(out, StandardCharsets.UTF_8).trim();
    }

    public static String execStringStdout(String cmd) throws IOException, InterruptedException {
        Process p = Runtime.getRuntime().exec(cmd);
        byte[] out = p.getInputStream().readAllBytes();
        p.waitFor();
        return new String(out, StandardCharsets.UTF_8).trim();
    }

    public static String processBuilderStdout(String... cmd) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Process p = pb.start();
        byte[] out = p.getInputStream().readAllBytes();
        p.waitFor();
        return new String(out, StandardCharsets.UTF_8).trim();
    }
}
