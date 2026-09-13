package kat.respect.b2.injector;

import kat.respect.b2.auth.DrmProtection;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Path;

/**
 * JVM Agent entrypoint for dynamic runtime injection into an active Minecraft process.
 */
public final class RespectAgent {

    private static volatile boolean injected = false;

    private RespectAgent() {}

    public static void agentmain(String agentArgs, Instrumentation inst) {
        if (injected) {
            System.out.println("[RespectAgent] Already injected, skipping.");
            return;
        }

        System.out.println("[RespectAgent] Initializing runtime injection...");
        DrmProtection.setAuthorizedInjector(true);

        try {
            File jarFile = new File(RespectAgent.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (inst != null) {
                try {
                    inst.appendToSystemClassLoaderSearch(new java.util.jar.JarFile(jarFile));
                } catch (Throwable t) {
                    System.err.println("[RespectAgent] Warning: appendToSystemClassLoaderSearch failed: " + t);
                }
            }

            ClassLoader knotClassLoader = findKnotClassLoader();

            if (knotClassLoader == null) {
                System.err.println("[RespectAgent] KnotClassLoader not found, attempting fallback to thread context...");
                knotClassLoader = Thread.currentThread().getContextClassLoader();
            }

            if (knotClassLoader != null) {
                boolean added = injectCodeSource(knotClassLoader, jarFile.toPath(), jarFile.toURI().toURL());
                System.out.println("[RespectAgent] Injected code source into game classloader: " + added);
            }

            // Install bytecode transformer for runtime retransformation if ASM is present
            boolean hasAsm = false;
            try {
                Class.forName("org.objectweb.asm.ClassVisitor", false, knotClassLoader != null ? knotClassLoader : RespectAgent.class.getClassLoader());
                hasAsm = true;
            } catch (Throwable ignored) {}

            if (inst != null && inst.isRetransformClassesSupported() && hasAsm) {
                RespectClassTransformer transformer = new RespectClassTransformer();
                inst.addTransformer(transformer, true);

                for (Class<?> clazz : inst.getAllLoadedClasses()) {
                    if (inst.isModifiableClass(clazz) && RespectClassTransformer.isTargetClass(clazz.getName().replace('.', '/'))) {
                        try {
                            inst.retransformClasses(clazz);
                            System.out.println("[RespectAgent] Successfully retransformed: " + clazz.getName());
                        } catch (Throwable t) {
                            System.err.println("[RespectAgent] Retransform failed on " + clazz.getName() + ": " + t);
                        }
                    }
                }
            }

            // Initialize client framework through the game's classloader
            ClassLoader targetLoader = knotClassLoader != null ? knotClassLoader : RespectAgent.class.getClassLoader();
            try {
                Class<?> modClass = targetLoader.loadClass("kat.respect.b2.RespectB2Mod");
                Object mod = modClass.getDeclaredConstructor().newInstance();
                Method init = modClass.getMethod("onInitializeClient");
                init.invoke(mod);
                System.out.println("[RespectAgent] RespectB2Mod.onInitializeClient() invoked successfully!");
            } catch (Throwable t) {
                System.out.println("[RespectAgent] Direct mod init fallback: " + t);
                Class<?> clientClass = targetLoader.loadClass("kat.respect.b2.RespectB2");
                Method getInstance = clientClass.getMethod("getInstance");
                Object instance = getInstance.invoke(null);
                Method init = clientClass.getMethod("init");
                init.invoke(instance);
                System.out.println("[RespectAgent] RespectB2.getInstance().init() invoked successfully!");
            }

            injected = true;
            System.out.println("[RespectAgent] Dynamic injection completed successfully! Enjoy.");
        } catch (Throwable t) {
            System.err.println("[RespectAgent] Fatal error during injection: " + t);
            t.printStackTrace();
        }
    }

    private static boolean injectCodeSource(ClassLoader knot, Path jarPath, URL jarUrl) {
        try {
            Class<?> delegateClass = Class.forName("net.fabricmc.loader.impl.launch.knot.KnotClassDelegate", true, knot);
            Field delegateField = knot.getClass().getDeclaredField("delegate");
            delegateField.setAccessible(true);
            Object delegate = delegateField.get(knot);

            try {
                Method addCodeSource = delegateClass.getDeclaredMethod("addCodeSource", Path.class);
                addCodeSource.setAccessible(true);
                addCodeSource.invoke(delegate, jarPath);
                return true;
            } catch (NoSuchMethodException e) {
                Field codeSourcesField = delegateClass.getDeclaredField("codeSources");
                codeSourcesField.setAccessible(true);
                Object codeSources = codeSourcesField.get(delegate);
                Method add = codeSources.getClass().getMethod("add", Object.class);
                add.invoke(codeSources, jarPath);

                Method addUrlFwd = knot.getClass().getDeclaredMethod("addUrlFwd", URL.class);
                addUrlFwd.setAccessible(true);
                addUrlFwd.invoke(knot, jarUrl);
                return true;
            }
        } catch (Throwable t) {
            System.err.println("[RespectAgent] Could not inject into KnotClassDelegate: " + t);
            return false;
        }
    }

    private static ClassLoader findKnotClassLoader() {
        try {
            Class<?> knotClass = Class.forName("net.fabricmc.loader.impl.launch.knot.KnotClassLoader");
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                ClassLoader cl = t.getContextClassLoader();
                if (cl != null && knotClass.isInstance(cl)) {
                    return cl;
                }
            }
        } catch (Throwable ignored) {}

        // Secondary search: check all loaded classloaders in thread group
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            ClassLoader cl = t.getContextClassLoader();
            if (cl != null && cl.getClass().getName().contains("KnotClassLoader")) {
                return cl;
            }
        }

        return null;
    }
}
