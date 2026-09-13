package kat.respect.aegis.indy;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Base64;

public final class IndyTransformer {

    public static final String BSM_NAME = "$bsm";
    public static final String BSM_DESC = "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;I)Ljava/lang/invoke/CallSite;";

    public static int transform(ClassNode cn, int seed) {
        if ((cn.access & Opcodes.ACC_INTERFACE) != 0) return 0;

        int transformed = 0;
        Handle bsmHandle = new Handle(
                Opcodes.H_INVOKESTATIC,
                cn.name,
                BSM_NAME,
                BSM_DESC,
                false
        );

        for (MethodNode mn : cn.methods) {
            if ((mn.access & Opcodes.ACC_ABSTRACT) != 0 || mn.name.equals("<clinit>") || mn.instructions == null) continue;

            for (AbstractInsnNode insn : mn.instructions.toArray()) {
                if (insn instanceof MethodInsnNode min) {
                    if (min.name.equals("<init>") || min.name.equals("<clinit>")) continue;
                    if (min.owner.startsWith("java/lang/invoke/")) continue;
                    if (min.name.equals(BSM_NAME)) continue;

                    int tag;
                    String methodDesc = min.desc;

                    if (min.getOpcode() == Opcodes.INVOKESTATIC) {
                        tag = Opcodes.H_INVOKESTATIC;
                    } else if (min.getOpcode() == Opcodes.INVOKEVIRTUAL || min.getOpcode() == Opcodes.INVOKEINTERFACE) {
                        tag = min.itf ? Opcodes.H_INVOKEINTERFACE : Opcodes.H_INVOKEVIRTUAL;
                        // Prepend owner type to descriptor for dynamic invocation receiver
                        methodDesc = "(L" + min.owner + ";" + min.desc.substring(1);
                    } else {
                        continue;
                    }

                    // Pack owner, target, desc, tag into encrypted payload
                    String meta = min.owner.replace('/', '.') + "#" + min.name + "#" + min.desc + "#" + tag;
                    int key = (seed ^ min.name.hashCode()) | 1;
                    String encoded = xor(meta, key);

                    InvokeDynamicInsnNode indy = new InvokeDynamicInsnNode(
                            "call",
                            methodDesc,
                            bsmHandle,
                            encoded,
                            key
                    );

                    mn.instructions.set(min, indy);
                    transformed++;
                }
            }
        }

        if (transformed > 0) {
            injectBsm(cn);
        }

        return transformed;
    }

    private static String xor(String s, int key) {
        byte[] b = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (int i = 0; i < b.length; i++) b[i] ^= (byte) (key + i);
        return Base64.getEncoder().encodeToString(b);
    }

    private static void injectBsm(ClassNode cn) {
        MethodNode bsm = new MethodNode(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                BSM_NAME,
                BSM_DESC,
                null,
                new String[]{"java/lang/Throwable"}
        );

        var m = bsm;
        m.visitCode();

        // Decode meta string: String raw = new String(Base64.getDecoder().decode(arg0))
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Base64", "getDecoder",
                "()Ljava/util/Base64$Decoder;", false);
        m.visitVarInsn(Opcodes.ALOAD, 3); // encoded string
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/Base64$Decoder", "decode",
                "(Ljava/lang/String;)[B", false);
        m.visitVarInsn(Opcodes.ASTORE, 5); // bytes

        // Unxor bytes
        m.visitInsn(Opcodes.ICONST_0);
        m.visitVarInsn(Opcodes.ISTORE, 6); // i = 0
        org.objectweb.asm.Label loop = new org.objectweb.asm.Label();
        org.objectweb.asm.Label endLoop = new org.objectweb.asm.Label();

        m.visitLabel(loop);
        m.visitVarInsn(Opcodes.ILOAD, 6);
        m.visitVarInsn(Opcodes.ALOAD, 5);
        m.visitInsn(Opcodes.ARRAYLENGTH);
        m.visitJumpInsn(Opcodes.IF_ICMPGE, endLoop);

        m.visitVarInsn(Opcodes.ALOAD, 5);
        m.visitVarInsn(Opcodes.ILOAD, 6);
        m.visitVarInsn(Opcodes.ALOAD, 5);
        m.visitVarInsn(Opcodes.ILOAD, 6);
        m.visitInsn(Opcodes.BALOAD);
        m.visitVarInsn(Opcodes.ILOAD, 4); // key
        m.visitVarInsn(Opcodes.ILOAD, 6);
        m.visitInsn(Opcodes.IADD);
        m.visitInsn(Opcodes.IXOR);
        m.visitInsn(Opcodes.I2B);
        m.visitInsn(Opcodes.BASTORE);

        m.visitIincInsn(6, 1);
        m.visitJumpInsn(Opcodes.GOTO, loop);

        m.visitLabel(endLoop);
        m.visitTypeInsn(Opcodes.NEW, "java/lang/String");
        m.visitInsn(Opcodes.DUP);
        m.visitVarInsn(Opcodes.ALOAD, 5);
        m.visitFieldInsn(Opcodes.GETSTATIC, "java/nio/charset/StandardCharsets", "UTF_8",
                "Ljava/nio/charset/Charset;");
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/String", "<init>",
                "([BLjava/nio/charset/Charset;)V", false);
        m.visitVarInsn(Opcodes.ASTORE, 7); // decoded string

        // String[] parts = meta.split("#")
        m.visitVarInsn(Opcodes.ALOAD, 7);
        m.visitLdcInsn("#");
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "split",
                "(Ljava/lang/String;)[Ljava/lang/String;", false);
        m.visitVarInsn(Opcodes.ASTORE, 8);

        // parts[0] = owner, parts[1] = name, parts[2] = desc, parts[3] = tag
        m.visitVarInsn(Opcodes.ALOAD, 8);
        m.visitInsn(Opcodes.ICONST_0);
        m.visitInsn(Opcodes.AALOAD);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Class", "forName",
                "(Ljava/lang/String;)Ljava/lang/Class;", false);
        m.visitVarInsn(Opcodes.ASTORE, 9); // targetClass

        m.visitVarInsn(Opcodes.ALOAD, 8);
        m.visitInsn(Opcodes.ICONST_1);
        m.visitInsn(Opcodes.AALOAD);
        m.visitVarInsn(Opcodes.ASTORE, 10); // targetName

        // MethodType mt = MethodType.fromMethodDescriptorString(parts[2], lookup.lookupClass().getClassLoader())
        m.visitVarInsn(Opcodes.ALOAD, 8);
        m.visitInsn(Opcodes.ICONST_2);
        m.visitInsn(Opcodes.AALOAD);
        m.visitVarInsn(Opcodes.ALOAD, 0); // lookup
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/invoke/MethodHandles$Lookup", "lookupClass",
                "()Ljava/lang/Class;", false);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getClassLoader",
                "()Ljava/lang/ClassLoader;", false);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/invoke/MethodType", "fromMethodDescriptorString",
                "(Ljava/lang/String;Ljava/lang/ClassLoader;)Ljava/lang/invoke/MethodType;", false);
        m.visitVarInsn(Opcodes.ASTORE, 11); // targetType

        // int tag = Integer.parseInt(parts[3])
        m.visitVarInsn(Opcodes.ALOAD, 8);
        m.visitInsn(Opcodes.ICONST_3);
        m.visitInsn(Opcodes.AALOAD);
        m.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Integer", "parseInt",
                "(Ljava/lang/String;)I", false);
        m.visitVarInsn(Opcodes.ISTORE, 12);

        // if (tag == H_INVOKESTATIC) lookup.findStatic else lookup.findVirtual
        org.objectweb.asm.Label staticBranch = new org.objectweb.asm.Label();
        org.objectweb.asm.Label virtualBranch = new org.objectweb.asm.Label();

        m.visitVarInsn(Opcodes.ILOAD, 12);
        m.visitIntInsn(Opcodes.BIPUSH, Opcodes.H_INVOKESTATIC);
        m.visitJumpInsn(Opcodes.IF_ICMPEQ, staticBranch);

        // Virtual / Interface branch
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 9);
        m.visitVarInsn(Opcodes.ALOAD, 10);
        m.visitVarInsn(Opcodes.ALOAD, 11);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/invoke/MethodHandles$Lookup", "findVirtual",
                "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;", false);
        m.visitVarInsn(Opcodes.ASTORE, 13);
        m.visitJumpInsn(Opcodes.GOTO, virtualBranch);

        m.visitLabel(staticBranch);
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitVarInsn(Opcodes.ALOAD, 9);
        m.visitVarInsn(Opcodes.ALOAD, 10);
        m.visitVarInsn(Opcodes.ALOAD, 11);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/invoke/MethodHandles$Lookup", "findStatic",
                "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;", false);
        m.visitVarInsn(Opcodes.ASTORE, 13);

        m.visitLabel(virtualBranch);
        // return new ConstantCallSite(mh.asType(type))
        m.visitTypeInsn(Opcodes.NEW, "java/lang/invoke/ConstantCallSite");
        m.visitInsn(Opcodes.DUP);
        m.visitVarInsn(Opcodes.ALOAD, 13);
        m.visitVarInsn(Opcodes.ALOAD, 2); // callsite type
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/invoke/MethodHandle", "asType",
                "(Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;", false);
        m.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/invoke/ConstantCallSite", "<init>",
                "(Ljava/lang/invoke/MethodHandle;)V", false);
        m.visitInsn(Opcodes.ARETURN);

        m.visitMaxs(0, 0);
        m.visitEnd();

        cn.methods.add(bsm);
    }
}
