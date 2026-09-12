package kat.respect.b2.loader;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ModuleClassLoader extends ClassLoader {

    private final Map<String, byte[]> classes = new ConcurrentHashMap<>();
    private final Map<String, java.security.ProtectionDomain> domains = new ConcurrentHashMap<>();

    public ModuleClassLoader(ClassLoader parent) {
        super(parent);
    }

    public void addClass(String name, byte[] bytes) {
        classes.put(name, bytes);
    }

    public boolean hasClass(String name) {
        return classes.containsKey(name);
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        byte[] bytes = classes.get(name);
        if (bytes == null) {
            return super.findClass(name);
        }
        java.security.ProtectionDomain domain = domains.computeIfAbsent(name,
                n -> new java.security.ProtectionDomain(null, null, this, null));
        return defineClass(name, bytes, 0, bytes.length, domain);
    }
}
