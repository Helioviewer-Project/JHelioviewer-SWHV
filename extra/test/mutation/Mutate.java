import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.LineNumber;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// Writes copies of a class, each with one conditional branch reversed.
// Arguments: class file, output folder, comma-separated source lines to change.
// Prints a line for each copy: its classpath folder, and the method and line changed.
public final class Mutate {

    private final ClassModel model;
    private final Set<Integer> lines;
    private int branches;
    private String changed;
    private int line;
    private String method;

    private Mutate(ClassModel _model, Set<Integer> _lines) {
        model = _model;
        lines = _lines;
    }

    public static void main(String[] args) throws IOException {
        ClassModel model = ClassFile.of().parse(Path.of(args[0]));
        Mutate mutate = new Mutate(model, Stream.of(args[2].split(",")).map(Integer::valueOf).collect(Collectors.toSet()));
        String name = model.thisClass().asInternalName();
        mutate.reverse(-1);
        int count = mutate.branches;
        for (int i = 0; i < count; i++) {
            byte[] bytes = mutate.reverse(i);
            Path folder = Path.of(args[1], name.replace('/', '.') + '-' + i);
            Path file = folder.resolve(name + ".class");
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
            System.out.println(folder + "\t" + name.substring(name.lastIndexOf('/') + 1) + '.' + mutate.changed);
        }
    }

    // The class with one of its branches reversed; counts them all.
    private byte[] reverse(int target) {
        branches = 0;
        CodeTransform code = (builder, element) -> {
            if (element instanceof LineNumber number)
                line = number.line();
            if (element instanceof BranchInstruction branch && branch.opcode() != Opcode.GOTO && branch.opcode() != Opcode.GOTO_W &&
                    lines.contains(line) && branches++ == target) {
                changed = method + ':' + line;
                builder.with(BranchInstruction.of(opposite(branch.opcode()), branch.target()));
            } else
                builder.with(element);
        };
        return ClassFile.of().transformClass(model, (builder, element) -> {
            if (element instanceof MethodModel methodModel) {
                method = methodModel.methodName().stringValue();
                builder.transformMethod(methodModel, (methodBuilder, methodElement) -> {
                    if (methodElement instanceof CodeModel codeModel)
                        methodBuilder.transformCode(codeModel, code);
                    else
                        methodBuilder.with(methodElement);
                });
            } else
                builder.with(element);
        });
    }

    private static Opcode opposite(Opcode opcode) {
        return switch (opcode) {
            case IFEQ -> Opcode.IFNE;
            case IFNE -> Opcode.IFEQ;
            case IFLT -> Opcode.IFGE;
            case IFGE -> Opcode.IFLT;
            case IFGT -> Opcode.IFLE;
            case IFLE -> Opcode.IFGT;
            case IF_ICMPEQ -> Opcode.IF_ICMPNE;
            case IF_ICMPNE -> Opcode.IF_ICMPEQ;
            case IF_ICMPLT -> Opcode.IF_ICMPGE;
            case IF_ICMPGE -> Opcode.IF_ICMPLT;
            case IF_ICMPGT -> Opcode.IF_ICMPLE;
            case IF_ICMPLE -> Opcode.IF_ICMPGT;
            case IF_ACMPEQ -> Opcode.IF_ACMPNE;
            case IF_ACMPNE -> Opcode.IF_ACMPEQ;
            case IFNULL -> Opcode.IFNONNULL;
            case IFNONNULL -> Opcode.IFNULL;
            default -> throw new IllegalArgumentException(opcode.toString());
        };
    }

}
