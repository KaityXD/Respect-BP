package kat.respect.aegis.cff;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.Frame;

import java.util.*;

public final class ControlFlowFlattener {

    public static int transform(ClassNode cn, int seed) {
        if ((cn.access & Opcodes.ACC_INTERFACE) != 0) return 0;

        int flattened = 0;
        for (MethodNode mn : cn.methods) {
            if ((mn.access & Opcodes.ACC_ABSTRACT) != 0 || mn.instructions == null || mn.instructions.size() < 12) continue;
            if (mn.name.equals("<init>") || mn.name.equals("<clinit>") || mn.name.equals("$d")
                    || mn.name.equals("onEnable") || mn.name.equals("onDisable")) continue;
            if (mn.tryCatchBlocks != null && !mn.tryCatchBlocks.isEmpty()) continue; // Preserve exception handler tables

            if (flattenMethod(cn.name, mn, seed + mn.name.hashCode())) {
                flattened++;
            }
        }
        return flattened;
    }

    private static boolean flattenMethod(String owner, MethodNode mn, int seed) {
        // Skip methods that already have switch statements
        for (AbstractInsnNode insn : mn.instructions.toArray()) {
            if (insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode) {
                return false;
            }
        }

        // Run ASM Analyzer to inspect operand stack depth and local variable types
        Frame<BasicValue>[] frames;
        try {
            Analyzer<BasicValue> analyzer = new Analyzer<>(new BasicInterpreter());
            frames = analyzer.analyze(owner, mn);
        } catch (Throwable t) {
            return false;
        }

        AbstractInsnNode[] insns = mn.instructions.toArray();
        Set<LabelNode> jumpTargets = new HashSet<>();
        for (AbstractInsnNode insn : insns) {
            if (insn instanceof JumpInsnNode jin) {
                jumpTargets.add(jin.label);
            }
        }

        // Strict verification: ALL jump target labels must have operand stack depth == 0
        for (int i = 0; i < insns.length; i++) {
            if (insns[i] instanceof LabelNode ln && jumpTargets.contains(ln)) {
                Frame<BasicValue> f = frames[i];
                if (f == null || f.getStackSize() > 0) {
                    return false; // Inter-block stack passing (e.g. ternary operator), skip
                }
            }
        }

        // Check local variable slots consistency across basic blocks
        // Restrict local variables beyond parameters to primitive types to guarantee zero type decay in JVM verifier
        int firstLocalSlot = ((mn.access & Opcodes.ACC_STATIC) != 0) ? 0 : 1;
        for (Type arg : Type.getArgumentTypes(mn.desc)) {
            firstLocalSlot += arg.getSize();
        }
        int maxLocals = mn.maxLocals;
        BasicValue[] slotTypes = new BasicValue[maxLocals];

        for (Frame<BasicValue> f : frames) {
            if (f == null) continue;
            for (int slot = firstLocalSlot; slot < maxLocals; slot++) {
                if (slot >= f.getLocals()) break;
                BasicValue v = f.getLocal(slot);
                if (v != null && v != BasicValue.UNINITIALIZED_VALUE) {
                    if (v.getType() != null) {
                        int sort = v.getType().getSort();
                        if (sort == Type.OBJECT || sort == Type.ARRAY) {
                            return false; // Skip methods with non-primitive local variables to prevent verifier type decay
                        }
                    }
                    if (slotTypes[slot] == null) {
                        slotTypes[slot] = v;
                    } else if (!slotTypes[slot].equals(v)) {
                        return false; // Reused slot with conflicting types across blocks
                    }
                }
            }
        }

        // Partition into basic blocks
        List<List<AbstractInsnNode>> blocks = new ArrayList<>();
        Map<LabelNode, Integer> labelToBlock = new HashMap<>();
        List<AbstractInsnNode> cur = new ArrayList<>();

        for (AbstractInsnNode insn : insns) {
            if (insn instanceof LabelNode ln && jumpTargets.contains(ln)) {
                if (!cur.isEmpty()) {
                    blocks.add(cur);
                    cur = new ArrayList<>();
                }
                labelToBlock.put(ln, blocks.size());
            }

            cur.add(insn);

            if (isBlockEnd(insn)) {
                blocks.add(cur);
                cur = new ArrayList<>();
            }
        }
        if (!cur.isEmpty()) {
            blocks.add(cur);
        }

        if (blocks.size() < 3) return false;

        for (LabelNode target : jumpTargets) {
            if (!labelToBlock.containsKey(target)) {
                return false;
            }
        }

        Random rnd = new Random(seed);
        int[] states = new int[blocks.size()];
        for (int i = 0; i < states.length; i++) {
            states[i] = 1000 + i * 37 + rnd.nextInt(31);
        }

        int stateVar = mn.maxLocals++;
        InsnList newInsns = new InsnList();

        // 1. Initialize local variable slots with default values for definite assignment
        for (int slot = firstLocalSlot; slot < maxLocals; slot++) {
            BasicValue v = slotTypes[slot];
            if (v != null && v.getType() != null) {
                switch (v.getType().getSort()) {
                    case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> {
                        newInsns.add(new InsnNode(Opcodes.ICONST_0));
                        newInsns.add(new VarInsnNode(Opcodes.ISTORE, slot));
                    }
                    case Type.LONG -> {
                        newInsns.add(new InsnNode(Opcodes.LCONST_0));
                        newInsns.add(new VarInsnNode(Opcodes.LSTORE, slot));
                    }
                    case Type.FLOAT -> {
                        newInsns.add(new InsnNode(Opcodes.FCONST_0));
                        newInsns.add(new VarInsnNode(Opcodes.FSTORE, slot));
                    }
                    case Type.DOUBLE -> {
                        newInsns.add(new InsnNode(Opcodes.DCONST_0));
                        newInsns.add(new VarInsnNode(Opcodes.DSTORE, slot));
                    }
                    case Type.ARRAY, Type.OBJECT -> {
                        newInsns.add(new InsnNode(Opcodes.ACONST_NULL));
                        newInsns.add(new VarInsnNode(Opcodes.ASTORE, slot));
                    }
                }
            }
        }

        // Initialize stateVar = states[0]
        newInsns.add(new LdcInsnNode(states[0]));
        newInsns.add(new VarInsnNode(Opcodes.ISTORE, stateVar));

        LabelNode loopHead = new LabelNode();
        LabelNode defaultCase = new LabelNode();
        LabelNode[] caseLabels = new LabelNode[blocks.size()];
        for (int i = 0; i < blocks.size(); i++) {
            caseLabels[i] = new LabelNode();
        }

        newInsns.add(new JumpInsnNode(Opcodes.GOTO, loopHead));

        // Dispatcher loop
        newInsns.add(loopHead);
        newInsns.add(new VarInsnNode(Opcodes.ILOAD, stateVar));
        newInsns.add(new LookupSwitchInsnNode(defaultCase, states, caseLabels));

        // Generate switch cases
        for (int i = 0; i < blocks.size(); i++) {
            newInsns.add(caseLabels[i]);
            List<AbstractInsnNode> block = blocks.get(i);
            AbstractInsnNode last = block.get(block.size() - 1);

            if (isTerminal(last)) {
                for (AbstractInsnNode in : block) {
                    newInsns.add(in);
                }
            } else if (last.getOpcode() == Opcodes.GOTO) {
                for (int k = 0; k < block.size() - 1; k++) {
                    newInsns.add(block.get(k));
                }
                LabelNode target = ((JumpInsnNode) last).label;
                int targetBlock = labelToBlock.get(target);
                newInsns.add(new LdcInsnNode(states[targetBlock]));
                newInsns.add(new VarInsnNode(Opcodes.ISTORE, stateVar));
                newInsns.add(new JumpInsnNode(Opcodes.GOTO, loopHead));
            } else if (last instanceof JumpInsnNode jin && isConditionalJump(last)) {
                for (int k = 0; k < block.size() - 1; k++) {
                    newInsns.add(block.get(k));
                }
                LabelNode target = jin.label;
                int targetBlock = labelToBlock.get(target);
                int nextBlock = i + 1;

                LabelNode taken = new LabelNode();
                newInsns.add(new JumpInsnNode(jin.getOpcode(), taken));

                // Fallthrough path
                if (nextBlock < states.length) {
                    newInsns.add(new LdcInsnNode(states[nextBlock]));
                    newInsns.add(new VarInsnNode(Opcodes.ISTORE, stateVar));
                    newInsns.add(new JumpInsnNode(Opcodes.GOTO, loopHead));
                } else {
                    newInsns.add(getMatchingReturn(mn.desc));
                }

                // Taken path
                newInsns.add(taken);
                newInsns.add(new LdcInsnNode(states[targetBlock]));
                newInsns.add(new VarInsnNode(Opcodes.ISTORE, stateVar));
                newInsns.add(new JumpInsnNode(Opcodes.GOTO, loopHead));
            } else {
                // Fallthrough to next block
                for (AbstractInsnNode in : block) {
                    newInsns.add(in);
                }
                if (i + 1 < states.length) {
                    newInsns.add(new LdcInsnNode(states[i + 1]));
                    newInsns.add(new VarInsnNode(Opcodes.ISTORE, stateVar));
                    newInsns.add(new JumpInsnNode(Opcodes.GOTO, loopHead));
                } else {
                    newInsns.add(getMatchingReturn(mn.desc));
                }
            }
        }

        // Default case
        newInsns.add(defaultCase);
        newInsns.add(getMatchingReturn(mn.desc));

        mn.instructions = newInsns;
        return true;
    }

    private static boolean isBlockEnd(AbstractInsnNode insn) {
        int op = insn.getOpcode();
        return isTerminal(insn) || op == Opcodes.GOTO || isConditionalJump(insn);
    }

    private static boolean isTerminal(AbstractInsnNode insn) {
        int op = insn.getOpcode();
        return (op >= Opcodes.IRETURN && op <= Opcodes.RETURN) || op == Opcodes.ATHROW;
    }

    private static boolean isConditionalJump(AbstractInsnNode insn) {
        int op = insn.getOpcode();
        return (op >= Opcodes.IFEQ && op <= Opcodes.IF_ACMPNE) || op == Opcodes.IFNULL || op == Opcodes.IFNONNULL;
    }

    private static InsnList getMatchingReturn(String desc) {
        InsnList list = new InsnList();
        Type ret = Type.getReturnType(desc);
        switch (ret.getSort()) {
            case Type.VOID -> list.add(new InsnNode(Opcodes.RETURN));
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> {
                list.add(new InsnNode(Opcodes.ICONST_0));
                list.add(new InsnNode(Opcodes.IRETURN));
            }
            case Type.LONG -> {
                list.add(new InsnNode(Opcodes.LCONST_0));
                list.add(new InsnNode(Opcodes.LRETURN));
            }
            case Type.FLOAT -> {
                list.add(new InsnNode(Opcodes.FCONST_0));
                list.add(new InsnNode(Opcodes.FRETURN));
            }
            case Type.DOUBLE -> {
                list.add(new InsnNode(Opcodes.DCONST_0));
                list.add(new InsnNode(Opcodes.DRETURN));
            }
            default -> {
                list.add(new InsnNode(Opcodes.ACONST_NULL));
                list.add(new InsnNode(Opcodes.ARETURN));
            }
        }
        return list;
    }
}
