import java.io.File;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class find_culprit {
    public static void main(String[] args) throws Exception {
        File jar = new File(args[0]);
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
        int idx = classes.indexOf("kat.respect.b2.render.Renderer2D");
        System.out.println("Renderer2D at index: " + idx);
        for (int i = Math.max(0, idx - 2); i < Math.min(classes.size(), idx + 10); i++) {
            System.out.println("Index " + i + ": " + classes.get(i));
        }
    }
}
