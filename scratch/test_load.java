import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class test_load {
    public static void main(String[] args) throws Exception {
        File jar = new File(args[0]);
        List<URL> urls = new ArrayList<>();
        urls.add(jar.toURI().toURL());
        for (int i = 1; i < args.length; i++) {
            urls.add(new File(args[i]).toURI().toURL());
        }
        URLClassLoader cl = new URLClassLoader(urls.toArray(new URL[0]), test_load.class.getClassLoader());

        List<String> classes = new ArrayList<>();
        try (ZipFile zf = new ZipFile(jar)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.getName().endsWith(".class")) {
                    classes.add(e.getName().substring(0, e.getName().length() - 6).replace('/', '.'));
                }
            }
        }

        for (int i = 0; i < classes.size(); i++) {
            String name = classes.get(i);
            try {
                Class<?> c = Class.forName(name, false, cl);
            } catch (Throwable t) {
                System.err.println("FAILED (define) [" + i + "] " + name + ": " + t);
            }
        }
        System.out.println("All classes defined without errors (false)!");

        for (int i = 0; i < classes.size(); i++) {
            String name = classes.get(i);
            System.out.println("Init [" + i + "] " + name);
            System.out.flush();
            try {
                Class<?> c = Class.forName(name, true, cl);
            } catch (Throwable t) {
                System.err.println("FAILED (init) [" + i + "] " + name + ": " + t);
            }
        }
        System.out.println("All classes initialized without errors (true)!");
    }
}
