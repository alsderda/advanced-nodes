package alsderda.advancednodes.bridge;

/**
 * Added by Advanced Nodes' Mixin to Nodeworks' Processing Handler block entities: whether the
 * ingredients of a batch stay together in one machine, see {@link alsderda.advancednodes.policy.AnDispatch}.
 */
public interface BatchesHolder {
    boolean advancedNodesWorksInBatches();

    void advancedNodesSetWorksInBatches(boolean on);
}
