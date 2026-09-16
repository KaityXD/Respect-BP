package kat.respect.aegis.predicate;

import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.Random;

public final class OpaquePredicates {

    public static int transform(ClassNode cn, int seed) {
        if ((cn.access & Opcodes.ACC_INTERFACE) != 0) return 0;

        int inserted = 0;
        Random rnd = new Random(seed);

        for (MethodNode mn : cn.methods) {
            if ((mn.access & Opcodes.ACC_ABSTRACT) != 0 || mn.instructions == null || mn.instructions.size() < 10) continue;
            if (mn.name.equals("<init>") || mn.name.equals("<clinit>") || mn.name.equals("$d")) continue;
            if (mn.tryCatchBlocks != null && !mn.tryCatchBlocks.isEmpty()) continue;

            AbstractInsnNode[] array = mn.instructions.toArray();
            for (int i = 0; i < array.length - 1; i++) {
                AbstractInsnNode insn = array[i];

                // Inject after an assignment or statement end (void call, return, store)
                if (insn.getOpcode() == Opcodes.ASTORE || insn.getOpcode() == Opcodes.ISTORE) {
                    if (rnd.nextInt(100) < 25) { // 25% chance per eligible store
                        InsnList bogus = createOpaquePredicateBranch(mn, rnd);
                        mn.instructions.insert(insn, bogus);
                        inserted++;
                        i += 8; // skip injected instructions
                    }
                }
            }
        }

        return inserted;
    }

    private static InsnList createOpaquePredicateBranch(MethodNode mn, Random rnd) {
        InsnList list = new InsnList();
        LabelNode normalPath = new LabelNode();
        LabelNode deadPath = new LabelNode();

        int val = 1000 + rnd.nextInt(9000);

        // Compute invariant: (val * (val + 1)) & 1 == 0 (Always true)
        list.add(new LdcInsnNode(val));
        list.add(new InsnNode(Opcodes.DUP));
        list.add(new InsnNode(Opcodes.ICONST_1));
        list.add(new InsnNode(Opcodes.IADD));
        list.add(new InsnNode(Opcodes.IMUL));
        list.add(new InsnNode(Opcodes.ICONST_1));
        list.add(new InsnNode(Opcodes.IAND));

        // If not zero (impossible), jump to dead path
        list.add(new JumpInsnNode(Opcodes.IFNE, deadPath));
        list.add(new JumpInsnNode(Opcodes.GOTO, normalPath));

        // Dead code path (never executed, confuses decompiler)
        list.add(deadPath);
        list.add(new InsnNode(Opcodes.ACONST_NULL));
        list.add(new InsnNode(Opcodes.ATHROW));

        list.add(normalPath);
        return list;
    }
}
