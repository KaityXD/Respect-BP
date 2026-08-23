package kat.respect.b2.loader;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Defines module classes straight from decrypted byte arrays. Nothing module
 * related ever touches disk — classes exist only in memory and die with the
 * process. All module jars share this single loader, so cross-module
 * references resolve naturally.
 *
 * Hardening:
 *  - raw class bytes are ZEROED and dropped the moment the class is defined,
 *    so a heap dump can't harvest plaintext module code from this map
 *  - the per-account watermark of every jar is retained in a small marks map
 *    (identifies the session that pulled a given jar if someone does manage
 *    to scrape the loader)
 */
public final class ModuleClassLoader extends ClassLoader {

    private final Map<String, byte[]> classes = new ConcurrentHashMap<>();
    private final Map<String, java.security.ProtectionDomain> domains = new ConcurrentHashMap<>();
    private final Set<String> defined = ConcurrentHashMap.newKeySet();
    private final Map<String, String> marks = new ConcurrentHashMap<>();

    public ModuleClassLoader(ClassLoader parent) {
        super(parent);
    }

    /** Registers a class's bytes without defining it yet. */
    public void addClass(String name, byte[] bytes) {
        classes.put(name, bytes);
    }

    public boolean hasClass(String name) {
        return defined.contains(name) || classes.containsKey(name);
    }

    /** Retains the per-account watermark for a jar (small, kept for tracing). */
    public void addMark(String jarName, String watermark) {
        marks.put(jarName, watermark);
    }

    public Map<String, String> getMarks() {
        return marks;
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        byte[] bytes = classes.get(name);
        if (bytes == null) {
            return super.findClass(name);
        }
        try {
            java.security.ProtectionDomain domain = domains.computeIfAbsent(name,
                    n -> new java.security.ProtectionDomain(null, null, this, null));
            Class<?> c = defineClass(name, bytes, 0, bytes.length, domain);
            defined.add(name);
            return c;
        } finally {
            classes.remove(name);
            java.util.Arrays.fill(bytes, (byte) 0);
        }
    }

    /** Wipes any not-yet-defined class bytes (module reset/kick). */
    public void wipePending() {
        for (byte[] b : classes.values()) {
            java.util.Arrays.fill(b, (byte) 0);
        }
        classes.clear();
        domains.clear();
        marks.clear();
    }
}
