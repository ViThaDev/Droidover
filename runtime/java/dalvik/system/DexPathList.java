// dalvik.system.DexPathList -- ART's internal list of dex/native-lib elements
// that backs a BaseDexClassLoader (the `pathList` field). It is package-private
// in AOSP, but a number of plugin/hotfix frameworks (Tinker, RePlugin, etc.)
// reach it BY REFLECTION: they read BaseDexClassLoader.pathList, then mutate its
// `dexElements` / `nativeLibraryDirectories` arrays to inject patched code. A
// missing class makes those `Class.forName("dalvik.system.DexPathList")` /
// field-type lookups fail.
//
// AOSP shape we mirror (the fields the reflection-based hotfix tools name):
//   Element[] dexElements (including the JNI array descriptor)
//   List<File> nativeLibraryDirectories
//   plus String findLibrary(String) / getDexPaths() helpers.
//
// URLClassLoader serves the original class path. BaseDexClassLoader also asks
// these elements on a miss, so native SDKs can install real in-memory DEX code
// through the Android reflection API.
package dalvik.system;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class DexPathList {

    /** AOSP field name. Reflective hotfix tools index/replace this array. We
     *  start it empty (our real loading is URLClassLoader-backed). */
    Element[] dexElements = new Element[0];

    /** AOSP field name (list of dirs searched for native libs). */
    List<File> nativeLibraryDirectories = new ArrayList<>();

    /** AOSP-internal Element type; reflection-based tools sometimes construct
     *  these. We keep a minimal shape so getDeclaredFields succeeds. */
    static final class Element {
        final File path;
        final DexFile dexFile;
        Element(DexFile dexFile) { this.path = null; this.dexFile = dexFile; }
        Element(File path) {
            this.path = path;
            DexFile opened = null;
            if (path.isFile()) {
                try { opened = DexFile.macapkFromClassPathFile(path); }
                catch (java.io.IOException ignored) { /* resource-only / unusable code element */ }
            }
            this.dexFile = opened;
        }
        @Override public String toString() {
            return "dex file \"" + (path != null ? path : dexFile) + "\"";
        }
    }

    DexPathList() {}

    DexPathList(ClassLoader definingContext, String dexPath,
                String librarySearchPath, File optimizedDirectory) {
        if (librarySearchPath != null && !librarySearchPath.isEmpty()) {
            for (String p : librarySearchPath.split(File.pathSeparator)) {
                if (!p.isEmpty()) nativeLibraryDirectories.add(new File(p));
            }
        }
        if (dexPath != null && !dexPath.isEmpty()) {
            List<Element> els = new ArrayList<>();
            for (String p : dexPath.split(File.pathSeparator)) {
                if (!p.isEmpty()) els.add(new Element(new File(p)));
            }
            dexElements = els.toArray(new Element[0]);
        }
    }

    /** Android's legacy native-SDK entry point. Each successful buffer yields
     *  a usable code element; malformed DEX is reported through the supplied
     *  list instead of fabricated success. */
    public static Element[] makeInMemoryDexElements(java.nio.ByteBuffer[] dexFiles,
                                                    List<java.io.IOException> suppressedExceptions) {
        if (dexFiles == null) throw new NullPointerException("dexFiles == null");
        List<Element> elements = new ArrayList<>();
        for (java.nio.ByteBuffer buffer : dexFiles) {
            if (buffer == null) throw new NullPointerException("dexFiles contains a null buffer");
            try { elements.add(new Element(DexFile.macapkFromBuffers(new java.nio.ByteBuffer[]{buffer}))); }
            catch (java.io.IOException failure) { suppressedExceptions.add(failure); }
        }
        return elements.toArray(new Element[0]);
    }

    Class<?> macapkFindClass(String name, ClassLoader loader) {
        Element[] elements = dexElements;
        if (elements != null) for (Element element : elements) {
            if (element == null || element.dexFile == null) continue;
            Class<?> found = element.dexFile.loadClassBinaryName(name, loader, null);
            if (found != null) return found;
        }
        return null;
    }

    /** AOSP: search the native-library directories for a lib. Mac.apk resolves
     *  native libs in AppClassLoader.findLibrary, not here, so this returns null
     *  (callers fall back to the loader's findLibrary). */
    public String findLibrary(String libraryName) {
        return null;
    }

    /** AOSP: the configured dex code paths, joined. */
    public String getDexPaths() {
        StringBuilder sb = new StringBuilder();
        for (Object e : dexElements) {
            if (sb.length() > 0) sb.append(File.pathSeparator);
            sb.append(e);
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return "DexPathList[" + getDexPaths() + ",nativeLibraryDirectories="
                + nativeLibraryDirectories + "]";
    }
}
