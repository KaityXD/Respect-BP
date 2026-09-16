package kat.respect.aegis;

import kat.respect.aegis.cff.ControlFlowFlattener;
import kat.respect.aegis.indy.IndyTransformer;
import kat.respect.aegis.predicate.OpaquePredicates;
import kat.respect.aegis.scrub.MetadataScrubber;
import kat.respect.aegis.string.StringEncryptor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.*;
import java.nio.file.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class Aegis {

    public static ClassLoader targetClassLoader = Aegis.class.getClassLoader();

    public static void main(String[] args) throws Exception {
        Path inJar = null;
        Path outJar = null;
        Path dirPath = null;
        int seed = 0x5F3759DF;
        boolean enableCff = true;
        boolean enableStrings = true;
        boolean enablePredicates = true;
        boolean enableIndy = false;
        boolean enableScrub = true;
        List<String> exclusions = new ArrayList<>();
        List<String> cpEntries = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--in" -> inJar = Path.of(args[++i]);
                case "--out" -> outJar = Path.of(args[++i]);
                case "--dir" -> dirPath = Path.of(args[++i]);
                case "--seed" -> seed = Integer.parseInt(args[++i]);
                case "--no-cff" -> enableCff = false;
                case "--no-strings" -> enableStrings = false;
                case "--no-predicates" -> enablePredicates = false;
                case "--enable-indy" -> enableIndy = true;
                case "--no-scrub" -> enableScrub = false;
                case "--exclude" -> exclusions.add(args[++i]);
                case "--cp" -> cpEntries.addAll(Arrays.asList(args[++i].split(File.pathSeparator)));
            }
        }

        List<URL> urls = new ArrayList<>();
        if (inJar != null && Files.exists(inJar)) {
            urls.add(inJar.toUri().toURL());
        }
        if (dirPath != null && Files.exists(dirPath)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath, "*.jar")) {
                for (Path p : stream) {
                    urls.add(p.toUri().toURL());
                }
            }
        }
        for (String entry : cpEntries) {
            Path p = Path.of(entry);
            if (Files.exists(p)) {
                urls.add(p.toUri().toURL());
            }
        }
        if (!urls.isEmpty()) {
            targetClassLoader = new URLClassLoader(urls.toArray(new URL[0]), Aegis.class.getClassLoader());
        }

        if (dirPath != null) {
            System.out.println("[Aegis] Processing batch directory: " + dirPath);
            long totalStart = System.currentTimeMillis();
            int jarsProcessed = 0;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath, "*.jar")) {
                for (Path jar : stream) {
                    if (jar.getFileName().toString().startsWith("modules-") || jar.getFileName().toString().endsWith(".tmp")) {
                        continue;
                    }
                    Path tmp = jar.resolveSibling(jar.getFileName() + ".tmp");
                    processSingleJar(jar, tmp, seed ^ jar.getFileName().toString().hashCode(),
                            enableCff, enableStrings, enablePredicates, enableIndy, enableScrub, exclusions);
                    Files.deleteIfExists(jar);
                    Files.move(tmp, jar);
                    jarsProcessed++;
                }
            }
            long totalElapsed = System.currentTimeMillis() - totalStart;
            System.out.println("[Aegis] Successfully batch-obfuscated " + jarsProcessed + " jars in " + totalElapsed + "ms!");
            return;
        }

        if (inJar == null || outJar == null) {
            System.err.println("Usage: java kat.respect.aegis.Aegis [--in <in.jar> --out <out.jar> | --dir <directory>] [options]");
            System.exit(1);
        }

        processSingleJar(inJar, outJar, seed, enableCff, enableStrings, enablePredicates, enableIndy, enableScrub, exclusions);
    }

    public static void processSingleJar(Path inJar, Path outJar, int seed,
                                        boolean enableCff, boolean enableStrings, boolean enablePredicates,
                                        boolean enableIndy, boolean enableScrub, List<String> exclusions) throws Exception {
        System.out.println("[Aegis] Starting obfuscation: " + inJar.getFileName() + " -> " + outJar.getFileName());
        long start = System.currentTimeMillis();

        int classCount = 0;
        int stringsEncrypted = 0;
        int cffMethods = 0;
        int predicatesInserted = 0;
        int indyCalls = 0;

        Map<String, byte[]> entries = new LinkedHashMap<>();

        try (ZipFile zf = new ZipFile(inJar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                byte[] raw;
                try (InputStream is = zf.getInputStream(entry)) {
                    raw = is.readAllBytes();
                }

                String name = entry.getName();
                if (name.endsWith(".class")) {
                    String className = name.substring(0, name.length() - 6);
                    boolean isExcluded = false;
                    for (String ex : exclusions) {
                        if (className.startsWith(ex) || className.equals(ex)) {
                            isExcluded = true;
                            break;
                        }
                    }

                    if (!isExcluded) {
                        try {
                            ClassReader cr = new ClassReader(raw);
                            ClassNode cn = new ClassNode();
                            cr.accept(cn, 0);

                            if (enableStrings) {
                                stringsEncrypted += StringEncryptor.transform(cn, seed);
                            }
                            if (enablePredicates) {
                                predicatesInserted += OpaquePredicates.transform(cn, seed);
                            }
                            if (enableCff) {
                                cffMethods += ControlFlowFlattener.transform(cn, seed);
                            }
                            if (enableIndy) {
                                indyCalls += IndyTransformer.transform(cn, seed);
                            }
                            // Strip old compiler FrameNodes so COMPUTE_FRAMES computes fresh, consistent frames
                            for (MethodNode mn : cn.methods) {
                                if (mn.instructions != null) {
                                    for (Iterator<AbstractInsnNode> it = mn.instructions.iterator(); it.hasNext(); ) {
                                        if (it.next() instanceof FrameNode) {
                                            it.remove();
                                        }
                                    }
                                }
                            }

                            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
                                @Override
                                protected String getCommonSuperClass(String type1, String type2) {
                                    try {
                                        Class<?> c1 = Class.forName(type1.replace('/', '.'), false, targetClassLoader);
                                        Class<?> c2 = Class.forName(type2.replace('/', '.'), false, targetClassLoader);
                                        if (c1.isAssignableFrom(c2)) return type1;
                                        if (c2.isAssignableFrom(c1)) return type2;
                                        if (c1.isInterface() || c2.isInterface()) return "java/lang/Object";
                                        do {
                                            c1 = c1.getSuperclass();
                                        } while (c1 != null && !c1.isAssignableFrom(c2));
                                        return c1 == null ? "java/lang/Object" : c1.getName().replace('.', '/');
                                    } catch (Throwable t) {
                                        return "java/lang/Object";
                                    }
                                }
                            };
                            if (enableScrub) {
                                MetadataScrubber scrubber = new MetadataScrubber(cw);
                                cn.accept(scrubber);
                            } else {
                                cn.accept(cw);
                            }

                            raw = cw.toByteArray();
                            classCount++;
                        } catch (Throwable t) {
                            System.err.println("[Aegis] Warning: failed to transform " + name + ": " + t);
                            t.printStackTrace();
                        }
                    }
                }

                entries.put(name, raw);
            }
        }

        if (outJar.getParent() != null) {
            Files.createDirectories(outJar.getParent());
        }

        Path tmp = outJar.resolveSibling(outJar.getFileName() + ".tmp");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmp))) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(e.getKey());
                ze.setTime(0);
                zos.putNextEntry(ze);
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }

        Files.deleteIfExists(outJar);
        Files.move(tmp, outJar, StandardCopyOption.REPLACE_EXISTING);
        long elapsed = System.currentTimeMillis() - start;

        System.out.println("[Aegis] Obfuscation complete in " + elapsed + "ms!");
        System.out.println("        Classes processed:    " + classCount);
        System.out.println("        Strings encrypted:    " + stringsEncrypted);
        System.out.println("        CFF flattened:        " + cffMethods + " methods");
        System.out.println("        Opaque predicates:    " + predicatesInserted);
        if (enableIndy) {
            System.out.println("        Indy calls converted: " + indyCalls);
        }
    }
}
