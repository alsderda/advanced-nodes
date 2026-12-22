package alsderda.advancednodes.patches;

import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ProcessorName;

import java.util.Set;

/**
 * Lets Mixins target the classes the patches add. The loader's Mixin step skips a class that
 * has no file in the game's jars, even when an earlier processor supplied it, so this runs
 * that step again for them.
 */
final class AddedClassMixins implements ClassProcessor {

    private final NodeworksPatches.Index index;
    private ClassProcessor mixin;

    AddedClassMixins(NodeworksPatches.Index index) {
        this.index = index;
    }

    @Override
    public ProcessorName name() {
        return new ProcessorName("advanced_nodes", "added_class_mixins");
    }

    @Override
    public Set<ProcessorName> runsAfter() {
        return Set.of(ClassProcessorIds.COMPUTING_FRAMES, ClassProcessorIds.MIXIN);
    }

    @Override
    public void link(LinkContext context) {
        mixin = context.processors().get(ClassProcessorIds.MIXIN);
    }

    @Override
    public boolean handlesClass(SelectionContext context) {
        return context.empty()
            && index.added().contains(context.type().getClassName())
            && mixin.handlesClass(new SelectionContext(context.type(), false));
    }

    @Override
    public ComputeFlags processClass(TransformationContext context) {
        return mixin.processClass(context);
    }

    @Override
    public void afterProcessing(AfterProcessingContext context) {
        mixin.afterProcessing(context);
    }
}
