package kat.respect.aegis.string;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

public final class StringEncryptor {

    private static final int SEED_XOR = 0x9E3779B9;
    public static final String DEC_METHOD = "$d";
    public static final String DEC_DESC = "(Ljava/lang/String;I)Ljava/lang/String;";

    public static int transform(ClassNode cn, int baseSeed) {
        if ((cn.access & Opcodes.ACC_INTERFACE) != 0) return 0;

        int encryptedCount = 0;
        int idx = 0;

        for (MethodNode mn : cn.methods) {
            if ((mn.access & Opcodes.ACC_ABSTRACT) != 0 || mn.instructions == null) continue;

            int methodSeed = mn.name.hashCode() ^ mn.desc.hashCode();

            for (AbstractInsnNode insn : mn.instructions.toArray()) {
                if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String s) {
                    if (s.isEmpty() || s.length() > 32767) continue;

                    idx++;
                    int key = (baseSeed ^ methodSeed ^ (idx * 0x45D9F3B)) | 1;
                    String encoded = encode(s, key);

                    InsnList patch = new InsnList();
                    patch.add(new LdcInsnNode(encoded));
                    patch.add(new LdcInsnNode(key));
                    patch.add(new MethodInsnNode(Opcodes.INVOKESTATIC, cn.name, DEC_METHOD, DEC_DESC, false));

                    mn.instructions.insertBefore(ldc, patch);
                    mn.instructions.remove(ldc);
                    encryptedCount++;
                }
            }
        }

        if (encryptedCount > 0) {
            injectDecryptor(cn);
        }

        return encryptedCount;
    }

    private static String encode(String plain, int key) {
        byte[] in = plain.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[in.length];
        int x = (key ^ SEED_XOR) | 1;
        for (int i = 0; i < in.length; i++) {
            x ^= x << 13;
            x ^= x >>> 17;
            x ^= x << 5;
            out[i] = (byte) (in[i] ^ (byte) x);
        }
        return Base64.getEncoder().encodeToString(out);
    }

    private static void injectDecryptor(ClassNode cn) {
        MethodNode mn = new MethodNode(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                DEC_METHOD, DEC_DESC, null, null);

        MethodVisitor m = mn;
        m.visitCode();

        // Caller stack validation: ensure caller class is cn.name
        Label valid = new Label();
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Thread", "currentThread",
                "()Ljava/lang/Thread;", false);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Thread", "getStackTrace",
                "()[Ljava/lang/StackTraceElement;", false);
        m.visitInsn(Opcodes.ICONST_2);
        m.visitInsn(Opcodes.AALOAD);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StackTraceElement", "getClassName",
                "()Ljava/lang/String;", false);
        m.visitLdcInsn(cn.name.replace('/', '.'));
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals",
                "(Ljava/lang/Object;)Z", false);
        m.visitJumpInsn(Opcodes.IFNE, valid);

        // Tamper response if called from external reflection/scraper
        m.visitLdcInsn("");
        m.visitInsn(Opcodes.ARETURN);

        m.visitLabel(valid);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Base64", "getDecoder",
                "()Ljava/util/Base64$Decoder;", false);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Base64$Decoder", "decode",
                "(Ljava/lang/String;)[B", false);
        m.visitVarInsn(Opcodes.ASTORE, 2);

        m.visitVarInsn(Opcodes.ILOAD, 1);
        m.visitLdcInsn(SEED_XOR);
        m.visitInsn(Opcodes.IXOR);
        m.visitInsn(Opcodes.ICONST_1);
        m.visitInsn(Opcodes.IOR);
        m.visitVarInsn(Opcodes.ISTORE, 3);

        m.visitInsn(Opcodes.ICONST_0);
        m.visitVarInsn(Opcodes.ISTORE, 4);

        Label loop = new Label();
        Label done = new Label();

        m.visitLabel(loop);
        m.visitVarInsn(Opcodes.ILOAD, 4);
        m.visitVarInsn(Opcodes.ALOAD, 2);
        m.visitInsn(Opcodes.ARRAYLENGTH);
        m.visitJumpInsn(Opcodes.IF_ICMPGE, done);

        // x ^= x << 13
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitIntInsn(Opcodes.BIPUSH, 13);
        m.visitInsn(Opcodes.ISHL);
        m.visitInsn(Opcodes.IXOR);
        m.visitVarInsn(Opcodes.ISTORE, 3);

        // x ^= x >>> 17
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitIntInsn(Opcodes.BIPUSH, 17);
        m.visitInsn(Opcodes.IUSHR);
        m.visitInsn(Opcodes.IXOR);
        m.visitVarInsn(Opcodes.ISTORE, 3);

        // x ^= x << 5
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitIntInsn(Opcodes.BIPUSH, 5);
        m.visitInsn(Opcodes.ISHL);
        m.visitInsn(Opcodes.IXOR);
        m.visitVarInsn(Opcodes.ISTORE, 3);

        // raw[i] ^= (byte) x
        m.visitVarInsn(Opcodes.ALOAD, 2);
        m.visitVarInsn(Opcodes.ILOAD, 4);
        m.visitVarInsn(Opcodes.ALOAD, 2);
        m.visitVarInsn(Opcodes.ILOAD, 4);
        m.visitInsn(Opcodes.BALOAD);
        m.visitVarInsn(Opcodes.ILOAD, 3);
        m.visitInsn(Opcodes.I2B);
        m.visitInsn(Opcodes.IXOR);
        m.visitInsn(Opcodes.I2B);
        m.visitInsn(Opcodes.BASTORE);

        // i++
        m.visitVarInsn(Opcodes.ILOAD, 4);
        m.visitInsn(Opcodes.ICONST_1);
        m.visitInsn(Opcodes.IADD);
        m.visitVarInsn(Opcodes.ISTORE, 4);
        m.visitJumpInsn(Opcodes.GOTO, loop);

        m.visitLabel(done);
        m.visitTypeInsn(Opcodes.NEW, "java/lang/String");
        m.visitInsn(Opcodes.DUP);
        m.visitVarInsn(Opcodes.ALOAD, 2);
        m.visitFieldInsn(Opcodes.GETSTATIC, "java/nio/charset/StandardCharsets", "UTF_8",
                "Ljava/nio/charset/Charset;");
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>",
                "([BLjava/nio/charset/Charset;)V", false);
        m.visitInsn(Opcodes.ARETURN);

        m.visitMaxs(0, 0);
        m.visitEnd();

        cn.methods.add(mn);
    }
}
