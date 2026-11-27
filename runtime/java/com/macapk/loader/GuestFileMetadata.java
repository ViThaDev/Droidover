package com.macapk.loader;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;

/**
 * File metadata and command resolution for guest Unix/Android system paths.
 * The host's /usr/bin tools belong to macOS, not the Android installation.
 * App bytecode uses this adapter; framework/host integrations still use
 * java.io.File, java.lang.Runtime, and java.lang.ProcessBuilder directly.
 * This is namespace translation, not a security sandbox or an integrity verdict.
 */
public final class GuestFileMetadata {
    private GuestFileMetadata() {}

    private static final String[] GUEST_NAMESPACES = {
        "/usr", "/bin", "/sbin", "/system", "/system_ext",
        "/vendor", "/odm", "/apex", "/product", "/su",
        "/cache", "/data/local"
    };

    private static final String GUEST_DEFAULT_PATH =
        "/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:"
        + "/system_ext/bin:/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin:"
        + "/bin:/usr/bin:/sbin";

    private static final String GUEST_ENV_PATH =
        "/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:"
        + "/system_ext/bin:/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin";

    static File resolve(File file) {
        if (file == null) throw new NullPointerException("file");
        Path path = file.toPath().normalize();
        if (!path.isAbsolute()) return file;
        String value = path.toString();
        for (String namespace : GUEST_NAMESPACES) {
            if (value.equals(namespace) || value.startsWith(namespace + "/")) {
                return new File(SharedStorage.androidRoot(), value.substring(1));
            }
        }
        return file;
    }

    public static boolean exists(File file) { return resolve(file).exists(); }
    public static boolean isFile(File file) { return resolve(file).isFile(); }
    public static boolean isDirectory(File file) { return resolve(file).isDirectory(); }
    public static boolean canRead(File file) { return resolve(file).canRead(); }
    public static boolean canWrite(File file) { return resolve(file).canWrite(); }
    public static boolean canExecute(File file) { return resolve(file).canExecute(); }
    public static long length(File file) { return resolve(file).length(); }
    public static long lastModified(File file) { return resolve(file).lastModified(); }

    public static String getenv(String name) {
        if ("PATH".equals(name)) {
            return GUEST_ENV_PATH;
        }
        return System.getenv(name);
    }

    public static Map<String, String> getenv() {
        Map<String, String> copy = new LinkedHashMap<>(System.getenv());
        copy.put("PATH", GUEST_ENV_PATH);
        return Collections.unmodifiableMap(copy);
    }

    public static Process exec(Runtime runtime, String command) throws IOException {
        return exec(runtime, command, null, null);
    }

    public static Process exec(Runtime runtime, String command, String[] envp) throws IOException {
        return exec(runtime, command, envp, null);
    }

    public static Process exec(Runtime runtime, String command, String[] envp, File dir)
            throws IOException {
        if (runtime == null) throw new NullPointerException("runtime");
        if (command.isEmpty()) throw new IllegalArgumentException("Empty command");
        StringTokenizer st = new StringTokenizer(command);
        String[] cmdarray = new String[st.countTokens()];
        for (int i = 0; st.hasMoreTokens(); i++) {
            cmdarray[i] = st.nextToken();
        }
        return exec(runtime, cmdarray, envp, dir);
    }

    public static Process exec(Runtime runtime, String[] cmdarray) throws IOException {
        return exec(runtime, cmdarray, null, null);
    }

    public static Process exec(Runtime runtime, String[] cmdarray, String[] envp)
            throws IOException {
        return exec(runtime, cmdarray, envp, null);
    }

    public static Process exec(Runtime runtime, String[] cmdarray, String[] envp, File dir)
            throws IOException {
        if (runtime == null) throw new NullPointerException("runtime");
        ProcessBuilder pb = new ProcessBuilder(cmdarray);
        if (envp != null) {
            Map<String, String> env = pb.environment();
            env.clear();
            for (String entry : envp) {
                if (entry == null) throw new NullPointerException("envp entry");
                int sep = entry.indexOf('=');
                if (sep != -1) {
                    env.put(entry.substring(0, sep), entry.substring(sep + 1));
                }
            }
        }
        pb.directory(dir);
        return start(pb);
    }

    public static Process start(ProcessBuilder pb) throws IOException {
        if (pb == null) throw new NullPointerException("pb");
        List<String> cmd = pb.command();
        if (cmd.isEmpty()) throw new IndexOutOfBoundsException("Empty command");
        String prog = cmd.get(0);
        if (prog == null) throw new NullPointerException("program");

        File origDir = pb.directory();
        File resolvedDir = origDir != null ? resolve(origDir) : null;
        Map<String, String> env = pb.environment();
        String origPath = env.get("PATH");
        boolean hadPath = env.containsKey("PATH");
        String hostPath = System.getenv("PATH");
        String effectiveGuestPath = (origPath != null && !origPath.equals(hostPath))
            ? origPath
            : GUEST_DEFAULT_PATH;

        String resolvedProg = resolveProgram(prog, effectiveGuestPath, resolvedDir);
        String resolvedChildPath = resolveGuestPathList(effectiveGuestPath);

        cmd.set(0, resolvedProg);
        if (resolvedDir != null) pb.directory(resolvedDir);
        env.put("PATH", resolvedChildPath);
        try {
            return pb.start();
        } finally {
            cmd.set(0, prog);
            pb.directory(origDir);
            if (hadPath) {
                env.put("PATH", origPath);
            } else {
                env.remove("PATH");
            }
        }
    }

    private static String resolveProgram(String prog, String pathEnv, File resolvedDir) {
        if (prog.isEmpty()) return prog;
        if (prog.indexOf('/') >= 0) {
            File f = new File(prog);
            if (f.isAbsolute()) {
                return resolve(f).getPath();
            }
            if (resolvedDir != null) {
                return new File(resolvedDir, prog).getPath();
            }
            return prog;
        }
        if (pathEnv != null && !pathEnv.isEmpty()) {
            for (String entry : pathEnv.split(":")) {
                if (entry.isEmpty()) continue;
                File dir = resolve(new File(entry));
                File candidate = new File(dir, prog);
                if (candidate.isFile() && candidate.canExecute()) {
                    return candidate.getAbsolutePath();
                }
            }
        }
        return new File(SharedStorage.androidRoot(), "system/bin/" + prog).getAbsolutePath();
    }

    private static String resolveGuestPathList(String pathEnv) {
        if (pathEnv == null || pathEnv.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String entry : pathEnv.split(":")) {
            if (entry.isEmpty()) continue;
            File resolved = resolve(new File(entry));
            if (sb.length() > 0) sb.append(':');
            sb.append(resolved.getAbsolutePath());
        }
        return sb.toString();
    }
}
