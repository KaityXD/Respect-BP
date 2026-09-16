import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.util.*;
import kat.respect.aegis.string.StringEncryptor;
import kat.respect.aegis.cff.ControlFlowFlattener;
import kat.respect.aegis.predicate.OpaquePredicates;
import kat.respect.aegis.scrub.MetadataScrubber;

public class test_aegis_debug {
    public static void main(String[] args) throws Exception {
        byte[] raw = Files.readAllBytes(Path.of("modules/build/classes/java/main/kat/respect/b2/module/modules/combat/XbowCart$Mode.class"));
        ClassReader cr = new ClassReader(raw);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        int seed = 12345;
        System.out.println("Strings encrypted: " + StringEncryptor.transform(cn, seed));
        System.out.println("Predicates: " + OpaquePredicates.transform(cn, seed));
        System.out.println("CFF: " + ControlFlowFlattener.transform(cn, seed));

        for (MethodNode mn : cn.methods) {
            if (mn.instructions != null) {
                for (Iterator<AbstractInsnNode> it = mn.instructions.iterator(); it.hasNext(); ) {
                    if (it.next() instanceof FrameNode) it.remove();
                }
            }
        }

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String t1, String t2) {
                try { return super.getCommonSuperClass(t1, t2); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        MetadataScrubber scrubber = new MetadataScrubber(cw);
        cn.accept(scrubber);
        byte[] out = cw.toByteArray();

        ClassReader cr2 = new ClassReader(out);
        ClassNode cn2 = new ClassNode();
        cr2.accept(cn2, 0);
        for (MethodNode mn : cn2.methods) {
            System.out.println("Method " + mn.name + ":");
            int frameCount = 0;
            for (AbstractInsnNode insn : mn.instructions.toArray()) {
                if (insn instanceof FrameNode) frameCount++;
            }
            System.out.println("  Frame count: " + frameCount);
        }
    }
}
