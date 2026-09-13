package kat.respect.b2.loader;

import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ModuleClassLoader extends ClassLoader {

    private final Set<String> definedClasses = ConcurrentHashMap.newKeySet();
    private final ProtectionDomain domain = new ProtectionDomain(null, null, this, null);

    public ModuleClassLoader(ClassLoader parent) {
        super(parent);
    }

    public boolean hasClass(String name) {
        return definedClasses.contains(name);
    }

    public synchronized Class<?> defineClassDirect(String name, byte[] bytes) {
        if (definedClasses.contains(name)) {
            return findLoadedClass(name);
        }
        Class<?> clazz = defineClass(name, bytes, 0, bytes.length, domain);
        definedClasses.add(name);
        return clazz;
    }

    public void wipeAndClean() {
        // Active memory sweep
    }
}

