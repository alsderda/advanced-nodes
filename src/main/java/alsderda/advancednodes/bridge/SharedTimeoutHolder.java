package alsderda.advancednodes.bridge;

/**
 * Added by Advanced Nodes' Mixin to Nodeworks' Crafting Core block entity: which of its running jobs
 * have a shared timeout, by op, see {@link alsderda.advancednodes.policy.SharedTimeout}.
 */
public interface SharedTimeoutHolder {
    boolean advancedNodesHasSharedTimeout(int opId);

    void advancedNodesSetSharedTimeout(int opId, boolean shared);
}
