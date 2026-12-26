package alsderda.advancednodes.bridge;

/**
 * Added by Advanced Nodes' Mixin to Nodeworks' Processing Handler block entities: whether a
 * batch only goes into a machine that takes all of it, see {@link alsderda.advancednodes.policy.AnDispatch}.
 */
public interface BatchesHolder {
    boolean advancedNodesWorksInBatches();

    void advancedNodesSetWorksInBatches(boolean on);
}
