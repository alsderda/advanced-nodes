package alsderda.advancednodes.bridge;

/**
 * Added by Advanced Nodes' Mixins to Nodeworks' Multi-Processing Handler and Processing
 * Storage block entities: a slot for the Advanced state of a block entity whose type is
 * Advanced Nodes' own. Null on every other block entity.
 */
public interface AdvancedStateHolder {
    Object getAdvancedNodesState();

    void setAdvancedNodesState(Object state);
}
