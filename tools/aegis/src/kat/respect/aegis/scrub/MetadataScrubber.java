package kat.respect.aegis.scrub;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

public final class MetadataScrubber extends ClassVisitor {

    public MetadataScrubber(ClassVisitor cv) {
        super(Opcodes.ASM9, cv);
    }

    @Override
    public void visitSource(String source, String debug) {
        // Strip original source file name and debug extensions
        super.visitSource("SourceFile", null);
    }

    @Override
    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
        MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
        return new MethodVisitor(Opcodes.ASM9, mv) {
            @Override
            public void visitLineNumber(int line, org.objectweb.asm.Label start) {
                // Strip line numbers
            }

            @Override
            public void visitLocalVariable(String name, String descriptor, String signature,
                                           org.objectweb.asm.Label start, org.objectweb.asm.Label end, int index) {
                // Strip local variable names and debugging types
            }

            @Override
            public void visitParameter(String name, int access) {
                // Strip parameter names
            }
        };
    }
}
