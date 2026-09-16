import java.io.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

public class verify_all_classes {
    public static void main(String[] args) throws Exception {
        List<URL> urls = new ArrayList<>();
        File gameDir = new File("server/tools/game");
        for (File f : gameDir.listFiles()) {
            if (f.getName().endsWith(".jar")) urls.add(f.toURI().toURL());
        }
        // Add obf jar
        File obfJar = new File(args[0]);
        urls.add(obfJar.toURI().toURL());

        URLClassLoader cl = new URLClassLoader(urls.toArray(new URL[0]), verify_all_classes.class.getClassLoader());

        System.out.println("Verifying obf jar: " + obfJar.getName());
        verifyJar(obfJar, cl);

        if (args.length > 1) {
            File modDir = new File(args[1]);
            for (File f : modDir.listFiles()) {
                if (f.getName().endsWith(".jar") && !f.getName().startsWith("modules-")) {
                    verifyJar(f, cl);
                }
            }
        }
    }

    private static void verifyJar(File jar, ClassLoader cl) {
        int errs = 0;
        int checked = 0;
        try (ZipFile zf = new ZipFile(jar)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.getName().endsWith(".class")) continue;
                checked++;
                byte[] bytes;
                try (InputStream is = zf.getInputStream(e)) {
                    bytes = is.readAllBytes();
                }
                ClassReader cr = new ClassReader(bytes);
                ClassNode cn = new ClassNode();
                cr.accept(cn, 0);

                SimpleVerifier verifier = new SimpleVerifier(
                    Type.getObjectType(cn.name),
                    cn.superName == null ? null : Type.getObjectType(cn.superName),
                    null,
                    (cn.access & Opcodes.ACC_INTERFACE) != 0
                );
                verifier.setClassLoader(cl);

                for (MethodNode mn : cn.methods) {
                    if (mn.instructions == null || mn.instructions.size() == 0) continue;
                    Analyzer<BasicValue> a = new Analyzer<>(verifier);
                    try {
                        a.analyze(cn.name, mn);
                    } catch (Throwable t) {
                        System.err.println("VERIFY FAILURE in " + jar.getName() + " -> " + cn.name + "." + mn.name + mn.desc + ": " + t.getMessage());
                        errs++;
                    }
                }
            }
        } catch (Exception ex) {
            System.err.println("Error reading " + jar + ": " + ex);
        }
        if (errs > 0) {
            System.err.println(">> " + jar.getName() + ": " + errs + " verification errors out of " + checked + " classes!");
        } else {
            System.out.println(">> " + jar.getName() + ": OK (" + checked + " classes)");
        }
    }
}
