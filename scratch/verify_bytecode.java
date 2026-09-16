import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.util.CheckClassAdapter;

public class verify_bytecode {
    public static void main(String[] args) throws Exception {
        for (String arg : args) {
            File file = new File(arg);
            if (!file.exists()) continue;
            if (file.isDirectory()) {
                File[] jars = file.listFiles((d, name) -> name.endsWith(".jar") && !name.startsWith("modules-"));
                if (jars != null) {
                    for (File jar : jars) checkJar(jar);
                }
            } else {
                checkJar(file);
            }
        }
    }

    private static void checkJar(File jar) {
        System.out.println("Checking jar: " + jar.getName());
        int classes = 0;
        int errors = 0;
        try (ZipFile zf = new ZipFile(jar)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.getName().endsWith(".class")) continue;
                classes++;
                try (InputStream is = zf.getInputStream(e)) {
                    byte[] bytes = is.readAllBytes();
                    ClassReader cr = new ClassReader(bytes);
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    try {
                        CheckClassAdapter.verify(cr, false, pw);
                        if (sw.toString().contains("AnalyzerException") || sw.toString().contains("Error")) {
                            System.err.println("  [ERROR] " + e.getName() + ":\n" + sw);
                            errors++;
                        }
                    } catch (Throwable t) {
                        System.err.println("  [EXCEPTION] " + e.getName() + ": " + t);
                        t.printStackTrace(System.err);
                        errors++;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Error reading " + jar + ": " + e);
        }
        System.out.println("  Checked " + classes + " classes, " + errors + " errors.");
    }
}
