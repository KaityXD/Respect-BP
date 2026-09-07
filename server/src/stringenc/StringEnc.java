// Per-user string obfuscation for module jars.
//
// Runs AFTER the ProGuard rename pass (server/src/obfuscate.ts) so every
// string constant pushed by an ldc instruction inside the obfuscated module
// classes is replaced with a base64 blob XOR-encrypted under a per-user-set
// key, followed by a call into a generated decryptor class that is injected
// into every jar of the set:
//
//     ldc "KillAura"            →   ldc "GqK+Lg=="
//                                  invokestatic red0dc48b/x9.d(String)String
//
// The decryptor class itself is generated from scratch with ASM and contains
// no string constants, so it stays fully encrypted too. Class names, member
// names and stackmap frames are untouched, so the rename mapping produced by
// ProGuard keeps working and the JVM verifier sees identical types on the
// stack (the decrypt call is stack-neutral: pops one String, pushes one
// String).
//
// Only ldc-loaded strings are rewritten. Strings that are structural — inside
// annotations, invokedynamic bootstrap arguments (string-concat recipes,
// string-switch salts) and ConstantValue attributes on fields — are left
// alone because no decrypt call can be inserted for them. Module code is
// compiled with -XDstringConcat=inline (see modules/build.gradle) so concat
// literals become plain ldcs and are covered; annotations/ConstantValue
// strings do not occur in module code today and are reported loudly when they
// ever do.
//
// Encrypt/decrypt scheme (symmetric, pure java.base):
//   base64 of UTF-8 bytes, each byte XORed with the low byte of a
//   xorshift32 stream seeded from (key ^ 0x9E3779B9) | 1.
//
// Requires ASM (org.ow2.asm) on the classpath, e.g. server/tools/game/asm-9.9.jar.
//
// Usage: stringenc.StringEnc <root-package> <key> <jar> [<jar>...]
//   root-package  slash form, e.g. "red0dc48b"; the decryptor is added there
//   key           per-user-set int seed
//   jars          module jars, rewritten in place
//
// Prints "DECRYPTOR <internal-name>" on stdout so the caller knows the class
// name that was chosen (randomized, collision-checked against all jars).

package stringenc;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class StringEnc {

    private static final String DEC_METHOD = "d";
    private static final String DEC_DESC = "(Ljava/lang/String;)Ljava/lang/String;";

    /** 2^32 * 1/phi — classic xorshift32 init constant. */
    private static final int SEED_XOR = 0x9E3779B9;

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: stringenc.StringEnc <root-package> <key> <jar> [<jar>...]");
            System.exit(2);
        }
        String rootPackage = args[0];
        int key = Integer.parseInt(args[1]);

        // collect every class name across all jars so the decryptor name can't collide
        Set<String> existing = new HashSet<>();
        for (int i = 2; i < args.length; i++) {
            collectClassNames(Path.of(args[i]), existing);
        }
        String decClass = pickDecryptorName(rootPackage, existing);

        int classes = 0;
        int strings = 0;
        int empty = 0;
        int constValues = 0;
        byte[] decBytes = generateDecryptor(decClass, key);

        for (int i = 2; i < args.length; i++) {
            Path jar = Path.of(args[i]);
            Stats s = processJar(jar, decClass, key, decBytes);
            classes += s.classes;
            strings += s.strings;
            empty += s.empty;
            constValues += s.constValues;
        }

        System.out.println("DECRYPTOR " + decClass);
        System.out.println("stringenc: encrypted " + strings + " ldc strings across " + classes
                + " classes in " + (args.length - 2) + " jars"
                + (empty > 0 ? " (skipped " + empty + " empty)" : ""));
        if (constValues > 0) {
            System.err.println("stringenc WARNING: " + constValues
                    + " static String ConstantValue fields were NOT encrypted (no decrypt hook exists "
                    + "for field constants; they stay visible via reflection)");
        }
    }

    // ------------------------------------------------------------------
    // Per-jar transformation
    // ------------------------------------------------------------------

    private static final class Stats {
        int classes;
        int strings;
        int empty;
        int constValues;
    }

    private static Stats processJar(Path jar, String decClass, int key, byte[] decBytes) throws IOException {
        Stats stats = new Stats();
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                byte[] bytes;
                try (InputStream in = zf.getInputStream(e)) {
                    bytes = in.readAllBytes();
                }
                String name = e.getName();
                if (name.equals(decClass + ".class")) {
                    throw new IOException("decryptor name collision in " + jar + ": " + name);
                }
                if (name.endsWith(".class")) {
                    Transformed t = transformClass(bytes, decClass, key);
                    if (t != null) {
                        bytes = t.bytes;
                        stats.classes++;
                        stats.strings += t.strings;
                        stats.empty += t.empty;
                        stats.constValues += t.constValues;
                    }
                }
                entries.put(name, bytes);
            }
        }

        entries.put(decClass + ".class", decBytes);

        // rewrite atomically-ish: write next to the jar, then move over it
        Path tmp = jar.resolveSibling(jar.getFileName() + ".se-tmp");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmp))) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(e.getKey());
                ze.setTime(0);
                zos.putNextEntry(ze);
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
        return stats;
    }

    private static final class Transformed {
        final byte[] bytes;
        final int strings;
        final int empty;
        final int constValues;

        Transformed(byte[] bytes, int strings, int empty, int constValues) {
            this.bytes = bytes;
            this.strings = strings;
            this.empty = empty;
            this.constValues = constValues;
        }
    }

    /** Rewrites every ldc-string of one class. Returns null if the class has none. */
    private static Transformed transformClass(byte[] in, String decClass, int key) throws IOException {
        ClassReader cr = new ClassReader(in);
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        Counter[] c = {new Counter()};

        ClassVisitor cv = new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                if (value instanceof String) {
                    c[0].constValues++;
                    System.err.println("stringenc WARNING: plaintext ConstantValue String on field "
                            + cr.getClassName() + "." + name + " stays visible");
                }
                return super.visitField(access, name, desc, signature, value);
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitLdcInsn(Object cst) {
                        if (cst instanceof String s) {
                            if (s.isEmpty()) {
                                c[0].empty++;
                                super.visitLdcInsn(cst);
                                return;
                            }
                            String enc = encode(s, key);
                            c[0].strings++;
                            super.visitLdcInsn(enc);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, decClass, DEC_METHOD, DEC_DESC, false);
                        } else {
                            super.visitLdcInsn(cst);
                        }
                    }
                };
            }
        };
        cr.accept(cv, 0);

        if (c[0].strings == 0 && c[0].empty == 0) return null;
        byte[] out = cw.toByteArray();
        return new Transformed(out, c[0].strings, c[0].empty, c[0].constValues);
    }

    private static final class Counter {
        int strings;
        int empty;
        int constValues;
    }

    // ------------------------------------------------------------------
    // XOR stream (identical bytecode emitted inside the decryptor)
    // ------------------------------------------------------------------

    private static int step(int x) {
        x ^= x << 13;
        x ^= x >>> 17;
        x ^= x << 5;
        return x;
    }

    private static String encode(String plain, int key) {
        byte[] in = plain.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[in.length];
        int x = (key ^ SEED_XOR) | 1;
        for (int i = 0; i < in.length; i++) {
            x = step(x);
            out[i] = (byte) (in[i] ^ (byte) x);
        }
        String b64 = Base64.getEncoder().encodeToString(out);
        if (b64.length() > 65535) {
            throw new IllegalStateException("encrypted string too long for constant pool: " + plain.length()
                    + " bytes plaintext -> " + b64.length() + " b64 (max 65535 modified-UTF8)");
        }
        return b64;
    }

    // ------------------------------------------------------------------
    // Decryptor class generation (pure ASM, no strings, java.base only)
    // ------------------------------------------------------------------

    /**
     * Generates: public final class red0dc48b/x9 {
     *     public static String d(String s) {
     *         byte[] b = Base64.getDecoder().decode(s);
     *         int x = (key ^ 0x9E3779B9) | 1;
     *         for (int i = 0; i < b.length; i++) {
     *             x ^= x << 13; x ^= x >>> 17; x ^= x << 5;
     *             b[i] ^= (byte) x;
     *         }
     *         return new String(b, StandardCharsets.UTF_8);
     *     }
     * }
     */
    private static byte[] generateDecryptor(String internalName, int key) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V25, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                internalName, null, "java/lang/Object", null);

        MethodVisitor m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                DEC_METHOD, DEC_DESC, null, null);
        m.visitCode();

        // byte[] b = Base64.getDecoder().decode(s)
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Base64", "getDecoder",
                "()Ljava/util/Base64$Decoder;", false);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Base64$Decoder", "decode",
                "(Ljava/lang/String;)[B", false);
        m.visitVarInsn(Opcodes.ASTORE, 1);

        // int x = (key ^ 0x9E3779B9) | 1
        m.visitLdcInsn(key);
        m.visitLdcInsn(SEED_XOR);
        m.visitInsn(Opcodes.IXOR);
        m.visitInsn(Opcodes.ICONST_1);
        m.visitInsn(Opcodes.IOR);
        m.visitVarInsn(Opcodes.ISTORE, 2);

        // int i = 0
        m.visitInsn(Opcodes.ICONST_0);
        m.visitVarInsn(Opcodes.ISTORE, 3);

        Label head = new Label();
        Label end = new Label();
        m.visitLabel(head);
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitInsn(Opcodes.ARRAYLENGTH);
        m.visitJumpInsn(Opcodes.IF_ICMPGE, end);

        // x ^= x << 13
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitIntInsn(Opcodes.BIPUSH, 13);
        m.visitInsn(Opcodes.ISHL);
        m.visitInsn(Opcodes.IXOR);
        m.visitVarInsn(Opcodes.ISTORE, 2);
        // x ^= x >>> 17
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitIntInsn(Opcodes.BIPUSH, 17);
        m.visitInsn(Opcodes.IUSHR);
        m.visitInsn(Opcodes.IXOR);
        m.visitVarInsn(Opcodes.ISTORE, 2);
        // x ^= x << 5
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitIntInsn(Opcodes.BIPUSH, 5);
        m.visitInsn(Opcodes.ISHL);
        m.visitInsn(Opcodes.IXOR);
        m.visitVarInsn(Opcodes.ISTORE, 2);

        // b[i] ^= (byte) x
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitInsn(Opcodes.BALOAD);
        m.visitVarInsn(Opcodes.ILOAD, 2);
        m.visitInsn(Opcodes.I2B);
        m.visitInsn(Opcodes.IXOR);
        m.visitInsn(Opcodes.I2B);
        m.visitInsn(Opcodes.BASTORE);

        // i++
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitInsn(Opcodes.ICONST_1);
        m.visitInsn(Opcodes.IADD);
        m.visitVarInsn(Opcodes.ISTORE, 3);
        m.visitJumpInsn(Opcodes.GOTO, head);

        m.visitLabel(end);
        // return new String(b, StandardCharsets.UTF_8)
        m.visitTypeInsn(Opcodes.NEW, "java/lang/String");
        m.visitInsn(Opcodes.DUP);
        m.visitVarInsn(Opcodes.ALOAD, 1);
        m.visitFieldInsn(Opcodes.GETSTATIC, "java/nio/charset/StandardCharsets", "UTF_8",
                "Ljava/nio/charset/Charset;");
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>",
                "([BLjava/nio/charset/Charset;)V", false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    // ------------------------------------------------------------------
    // Decryptor name selection
    // ------------------------------------------------------------------

    private static void collectClassNames(Path jar, Set<String> names) throws IOException {
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (n.endsWith(".class")) {
                    names.add(n.substring(0, n.length() - 6));
                }
            }
        }
    }

    /** Picks rootPackage + random lowercase letters, avoiding collisions with existing classes. */
    private static String pickDecryptorName(String rootPackage, Set<String> existing) {
        Random rnd = new Random();
        for (int attempt = 0; attempt < 32; attempt++) {
            int len = 2 + rnd.nextInt(3); // 2..4 letters
            StringBuilder sb = new StringBuilder(len);
            for (int i = 0; i < len; i++) {
                sb.append((char) ('a' + rnd.nextInt(26)));
            }
            String name = rootPackage + "/" + sb;
            if (!existing.contains(name)) return name;
        }
        throw new IllegalStateException("could not pick a collision-free decryptor name in " + rootPackage);
    }
}
