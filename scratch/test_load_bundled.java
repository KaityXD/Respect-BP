import java.io.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import com.google.gson.*;

public class test_load_bundled {
    public static void main(String[] args) throws Exception {
        File obfJar = new File(args[0]);
        List<URL> urls = new ArrayList<>();
        urls.add(obfJar.toURI().toURL());

        File prismLibs = new File("/home/kaity/.local/share/PrismLauncher/libraries");
        addJars(prismLibs, urls);

        File gameDir = new File("server/tools/game");
        addJars(gameDir, urls);
        urls.add(new File("/home/kaity/.gradle/caches/modules-2/files-2.1/org.lwjgl/lwjgl-nanovg/3.4.1/39b4f765a6b29fd3d21cea30d6a11ac52238ad2/lwjgl-nanovg-3.4.1.jar").toURI().toURL());

        URLClassLoader cl = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());

        // Now read assets/respect/modules/manifest.json from obfJar
        byte[] manifestBytes = null;
        Map<String, byte[]> moduleJars = new HashMap<>();
        try (ZipFile zf = new ZipFile(obfJar)) {
            ZipEntry me = zf.getEntry("assets/respect/modules/manifest.json");
            if (me != null) {
                manifestBytes = zf.getInputStream(me).readAllBytes();
            }
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (ze.getName().startsWith("assets/respect/modules/") && ze.getName().endsWith(".jar")) {
                    String fn = ze.getName().substring("assets/respect/modules/".length());
                    moduleJars.put(fn, zf.getInputStream(ze).readAllBytes());
                }
            }
        }

        if (manifestBytes == null) {
            System.err.println("assets/respect/modules/manifest.json NOT FOUND in " + obfJar);
            return;
        }

        System.out.println("Found manifest and " + moduleJars.size() + " module jars in obf jar!");

        JsonArray modules = JsonParser.parseString(new String(manifestBytes, StandardCharsets.UTF_8)).getAsJsonArray();

        // Create ModuleClassLoader using reflection
        Class<?> mclClass = Class.forName("kat.respect.b2.loader.ModuleClassLoader", true, cl);
        ClassLoader loader = (ClassLoader) mclClass.getConstructor(ClassLoader.class).newInstance(cl);
        java.lang.reflect.Method defineClassDirect = mclClass.getMethod("defineClassDirect", String.class, byte[].class);

        // Define all module classes
        int totalDefined = 0;
        for (JsonElement el : modules) {
            JsonObject mod = el.getAsJsonObject();
            String jarName = mod.get("jar").getAsString();
            byte[] jarBytes = moduleJars.get(jarName);
            if (jarBytes == null) {
                System.err.println("Missing jar: " + jarName);
                continue;
            }
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(jarBytes))) {
                ZipEntry entry;
                byte[] buf = new byte[8192];
                while ((entry = zis.getNextEntry()) != null) {
                    if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    int n;
                    while ((n = zis.read(buf)) != -1) out.write(buf, 0, n);
                    String className = entry.getName().replace('/', '.').substring(0, entry.getName().length() - 6);
                    try {
                        defineClassDirect.invoke(loader, className, out.toByteArray());
                        totalDefined++;
                    } catch (Throwable t) {
                        System.err.println("Error defining " + className + ": " + t);
                    }
                }
            }
        }
        System.out.println("Defined " + totalDefined + " classes in ModuleClassLoader.");

        // Now try instantiating each module!
        int failed = 0;
        int success = 0;
        for (JsonElement el : modules) {
            JsonObject mod = el.getAsJsonObject();
            String mainClass = mod.get("mainClass").getAsString();
            String id = mod.get("id").getAsString();
            try {
                Class<?> clazz = Class.forName(mainClass, true, loader);
                Object inst = clazz.getDeclaredConstructor().newInstance();
                if ("render.freecam".equals(id) || "render.freelook".equals(id) || "client.clickgui".equals(id)) {
                    java.util.List<?> settings = (java.util.List<?>) inst.getClass().getMethod("getSettings").invoke(inst);
                    System.out.println(">>> " + id + " loaded! Settings (" + settings.size() + "):");
                    for (Object s : settings) {
                        String sName = (String) s.getClass().getMethod("getName").invoke(s);
                        Object sVal = s.getClass().getMethod("getValue").invoke(s);
                        System.out.println("    - " + sName + " (" + s.getClass().getSimpleName() + "): " + sVal);
                    }
                }
                success++;
            } catch (Throwable t) {
                Throwable cause = (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null) ? t.getCause() : t;
                System.err.println("FAILED module " + id + " (" + mainClass + "): " + cause);
                cause.printStackTrace(System.err);
                failed++;
            }
        }
        System.out.println("Modules loaded: " + success + " SUCCESS, " + failed + " FAILED.");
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
