package alsderda.advancednodes.patches;

import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HexFormat;
import java.util.Set;

/** Puts the patched Nodeworks classes in place before any Mixin sees them. */
final class PatchProcessor implements ClassProcessor {

    private final NodeworksPatches.Index index;

    PatchProcessor(NodeworksPatches.Index index) {
        this.index = index;
    }

    @Override
    public ProcessorName name() {
        return new ProcessorName("advanced_nodes", "nodeworks_patches");
    }

    @Override
    public Set<ProcessorName> runsBefore() {
        return Set.of(ClassProcessorIds.COMPUTING_FRAMES, ClassProcessorIds.MIXIN);
    }

    @Override
    public Set<ProcessorName> runsAfter() {
        return Set.of();
    }

    /** The loader only looks for a class in packages it knows. */
    @Override
    public Set<String> generatesPackages() {
        return index.packages();
    }

    @Override
    public OrderingHint orderingHint() {
        return OrderingHint.EARLY;
    }

    @Override
    public boolean handlesClass(SelectionContext context) {
        String name = context.type().getClassName();
        return index.changed().containsKey(name) || index.added().contains(name);
    }

    @Override
    public ComputeFlags processClass(TransformationContext context) {
        String name = context.type().getClassName();
        String expected = index.changed().get(name);
        boolean official = expected == null
            ? context.empty()
            : expected.equals(HexFormat.of().formatHex(context.initialSha256()));
        if (!official) {
            throw new IllegalStateException("Advanced Nodes only works with the official Nodeworks jar of the exact version it "
                + "was made for. The installed one is a different build (" + name + " differs), for example the alsderda fork. "
                + "Replace it with the official jar.");
        }
        ClassNode patched = new ClassNode();
        new ClassReader(index.classBytes(name)).accept(patched, ClassReader.EXPAND_FRAMES);
        replace(context.node(), patched);
        context.audit("patched");
        return ComputeFlags.SIMPLE_REWRITE;
    }

    /** The loader keeps the node it passed in, so its contents are swapped rather than the node. */
    private static void replace(ClassNode target, ClassNode source) {
        try {
            for (Field field : ClassNode.class.getFields()) {
                if (!Modifier.isStatic(field.getModifiers())) field.set(target, field.get(source));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
