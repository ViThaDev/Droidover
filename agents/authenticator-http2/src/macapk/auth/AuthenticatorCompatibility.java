package macapk.auth;

import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;

public final class AuthenticatorCompatibility {
    private static final String[] ADAPTER_CLASSES = {
        "AuthenticatorStream$Failure",
        "AuthenticatorStream$Block",
        "AuthenticatorStream$Info",
        "AuthenticatorStream",
        "AuthenticatorStream$Builder"
    };
    private static final Map<ClassLoader, Constructor<?>> BUILDERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    public static void premain(String args, Instrumentation inst) throws Exception {
        byte[] expectedSha = res("lma.sha256");
        byte[] replacement = res("lma.replacement");
        inst.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> cls,
                    ProtectionDomain domain, byte[] original) {
                if (!"lma".equals(name)) return null;
                try {
                    byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
                    if (!MessageDigest.isEqual(digest, expectedSha)) {
                        System.err.println("[auth-compat] Skipping lma (APK build changed)");
                        return null;
                    }
                    return replacement;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
    }

    public static Object newStreamBuilder(Object engine, String url, Object callback, Executor executor) {
        try {
            Class<?> engineCls = engine.getClass();
            ClassLoader loader = engineCls.getClassLoader();
            Constructor<?> builderCtor;
            synchronized (BUILDERS) {
                builderCtor = BUILDERS.get(loader);
                if (builderCtor == null) {
                    MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(engineCls, MethodHandles.lookup());
                    Class<?> builderCls = null;
                    for (String cn : ADAPTER_CLASSES) {
                        Class<?> defined = lookup.defineClass(res("adapter/" + cn + ".class"));
                        if ("AuthenticatorStream$Builder".equals(cn)) builderCls = defined;
                    }
                    Class<?> cbCls = Class.forName("org.chromium.net.BidirectionalStream$Callback", false, loader);
                    builderCtor = builderCls.getConstructor(String.class, cbCls, Executor.class);
                    BUILDERS.put(loader, builderCtor);
                }
            }
            return builderCtor.newInstance(url, callback, executor);
        } catch (java.lang.reflect.InvocationTargetException ite) {
            if (ite.getCause() instanceof RuntimeException re) throw re;
            throw new IllegalStateException("Failed to create HTTP/2 BidirectionalStream builder", ite.getCause());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create HTTP/2 BidirectionalStream builder", e);
        }
    }

    private static byte[] res(String name) throws IOException {
        try (var in = AuthenticatorCompatibility.class.getResourceAsStream("/" + name)) {
            if (in == null) throw new IOException("Missing resource: " + name);
            return in.readAllBytes();
        }
    }
}
