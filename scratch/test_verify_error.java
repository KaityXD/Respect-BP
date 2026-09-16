import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.*;

public class test_verify_error {
    public static void main(String[] args) throws Exception {
        File obfJar = new File(args[0]);
        List<URL> urls = new ArrayList<>();
        urls.add(obfJar.toURI().toURL());

        File prismLibs = new File("/home/kaity/.local/share/PrismLauncher/libraries");
        addJars(prismLibs, urls);

        File gameDir = new File("server/tools/game");
        addJars(gameDir, urls); urls.add(new File("/home/kaity/.gradle/caches/modules-2/files-2.1/org.lwjgl/lwjgl-nanovg/3.4.1/39b4f765a6b29fd3d21cea30d6a11ac52238ad2/lwjgl-nanovg-3.4.1.jar").toURI().toURL());

        System.out.println("Loaded " + urls.size() + " jars into classpath.");

        URLClassLoader cl = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());

        String[] testClasses = {
            "kat.respect.b2.gui.ClickGuiScreen",
            "kat.respect.b2.gui.PanelModeGui",
            "kat.respect.b2.gui.CategoryPanel",
            "kat.respect.b2.gui.ModuleButton",
            "kat.respect.b2.gui.SettingComponent",
            "kat.respect.b2.keybind.KeybindManager",
            "kat.respect.b2.RespectB2",
            "kat.respect.b2.module.ModuleManager"
        };

        for (String c : testClasses) {
            System.out.print("Testing " + c + "... ");
            System.out.flush();
            try {
                Class<?> cls = Class.forName(c, true, cl);
                System.out.println("SUCCESS!");
            } catch (Throwable t) {
                System.out.println("FAILED!");
                t.printStackTrace(System.out);
            }
        }
    }

    private static void addJars(File dir, List<URL> urls) throws Exception {
        if (!dir.exists()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) addJars(f, urls);
            else if (f.getName().endsWith(".jar")) urls.add(f.toURI().toURL());
        }
    }
}
