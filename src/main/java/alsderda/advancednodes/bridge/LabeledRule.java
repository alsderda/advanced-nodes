package alsderda.advancednodes.bridge;

import org.jspecify.annotations.Nullable;

/** On every handler a script registers for many recipes. Null unless it asked for recipe labels. */
public interface LabeledRule {
    @Nullable Object getAdvancedNodesLabels();

    void setAdvancedNodesLabels(@Nullable Object labels);
}
